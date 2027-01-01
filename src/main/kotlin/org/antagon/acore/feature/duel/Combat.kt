package org.antagon.acore.feature.duel

import net.kyori.adventure.text.Component
import org.antagon.acore.Acore
import org.antagon.acore.feature.economy.TransferEconomy
import org.bukkit.*
import org.bukkit.entity.*
import org.bukkit.event.*
import org.bukkit.event.block.*
import org.bukkit.event.entity.*
import org.bukkit.event.inventory.*
import org.bukkit.event.player.*
import org.bukkit.inventory.ItemStack
import org.bukkit.util.BoundingBox
import java.io.File
import java.util.UUID
import kotlin.math.abs

private class Fight(val menu: DuelMenu, val center: Location, val radius: Int, val economy: TransferEconomy?, val region: ArenaRegion?) {
    val players = menu.players
    val states = mutableMapOf<Player, DuelState>()
    val homes = players.associateWith { it.location }
    val borders = players.associateWith { it.worldBorder }
    val originals = mutableMapOf<Player, Array<ItemStack?>>()
    val paid = mutableSetOf<Player>()
    var blocker: Entity? = null
    var begins = Long.MAX_VALUE
    var ends = Long.MAX_VALUE
    val bounds = region?.bounds ?: BoundingBox.of(center, radius.toDouble(), radius.toDouble(), radius.toDouble())
    val changes = ArenaChanges(center.world, menu.arena)
    fun inside(l: Location) = region?.inside(l) ?: local(l)
    private fun local(l: Location) = l.world == center.world && abs(l.x - center.x) < radius &&
        abs(l.z - center.z) < radius && abs(l.y - center.y) < radius
}

internal class Combat(private val plugin: Acore) : Listener {
    var regionFinder: ((World, String) -> ArenaRegion?)? = null
        private set
    private val active = mutableMapOf<Player, Fight>()
    private val returning = mutableMapOf<UUID, Location>()
    private val radius = plugin.configManager.getInt("duels.radius", 16).coerceIn(5, 22)
    private val duration = plugin.configManager.getInt("duels.fight-seconds", 300).coerceIn(10, 3600)
    private val backups = File(plugin.dataFolder, "duel-inventories")
    fun busy(p: Player) = p in active || backup(p).exists()
    fun occupied(name: String?) = name != null && (ArenaChanges.pending(name) || active.values.any { it.menu.arena == name })

    fun buildRegion(p: Player): ArenaRegion? = active[p]?.takeIf {
        it.menu.build && System.currentTimeMillis() >= it.begins
    }?.region

    fun safeSpawn(at: Location) = at.world.worldBorder.isInside(at) && at.block.isPassable &&
        at.clone().add(0.0, 1.0, 0.0).block.isPassable && at.clone().subtract(0.0, 0.1, 0.0).block.type.isSolid

    private fun backup(p: Player) = File(backups, "${p.uniqueId}.bin")

    fun bind() {
        ArenaChanges.recover(plugin)
        if (Bukkit.getPluginManager().isPluginEnabled("WorldGuard")) {
            val regions = WorldGuardArenas(this)
            regionFinder = regions::find
            Bukkit.getPluginManager().registerEvents(regions, plugin)
        }
        Bukkit.getOnlinePlayers().forEach(::recover)
        // Optional PvPManager 4.x. Only suppress tags between the two participants.
        val manager = Bukkit.getPluginManager()
        val pvp = manager.getPlugin("PvPManager") ?: return
        runCatching {
            val type = pvp.javaClass.classLoader.loadClass("me.chancesd.pvpmanager.event.PlayerTagEvent").asSubclass(Event::class.java)
            val player = type.getMethod("getPlayer")
            val enemy = type.getMethod("getEnemy")
            manager.registerEvent(type, this, EventPriority.HIGHEST, { _, event ->
                val f = active[player.invoke(event) as? Player ?: return@registerEvent] ?: return@registerEvent
                if (enemy.invoke(event) in f.players) (event as Cancellable).isCancelled = true
            }, plugin)
        }.onFailure { plugin.logger.warning("PvPManager tag hook unavailable: $it") }
    }

    private fun recover(p: Player) {
        val file = backup(p)
        if (!file.isFile || p.isDead) return
        runCatching {
            p.inventory.contents = ItemStack.deserializeItemsFromBytes(file.readBytes())
            p.saveData()
            check(file.delete())
            p.tell("Личное снаряжение восстановлено после прерванной дуэли.")
        }.onFailure { plugin.logger.severe("Cannot restore $file: $it") }
    }

    fun distanceError(points: List<Location>): String? {
        if (points.size != 2 || points[0].world != points[1].world ||
            points[0].distance(points[1]) !in 2.0..(2 * radius - 2).toDouble())
            return "Для боя нужна дистанция от 2 до ${2 * radius - 2} блоков в одном мире."
        return null
    }

    fun start(m: DuelMenu, points: List<Location>, eco: TransferEconomy?, blocker: String, region: ArenaRegion?): String? {
        if (m.arena == null) distanceError(points)?.let { return it }
        else if (region == null || points.size != 2 || points.any { !region.coversSpawn(it) } ||
            points[0].distance(points[1]) < 2) return "Проверьте границы региона и точки появления."
        if (occupied(m.arena)) return "Идёт битва на арене."
        val midpoint = points[0].clone().add(points[1]).multiply(0.5)
        val center = region?.center?.apply { y = midpoint.y } ?: midpoint
        val f = Fight(m, center, radius, eco, region)
        if (!m.gods && region != null && (!region.inside(center) ||
            region.bounds.widthX * region.bounds.widthX + region.bounds.widthZ * region.bounds.widthZ > 6400))
            return "Для этой арены не хватает радиуса блокиратора. Включите богов."
        if (!center.world.pvp || points.any { !it.world.worldBorder.isInside(it) ||
                !it.block.isPassable || !it.clone().add(0.0, 1.0, 0.0).block.isPassable })
            return "На арене нет места или PvP отключено."
        if (m.arena != null && points.any { !safeSpawn(it) })
            return "Проверьте пол под точками старта арены."
        if (active.values.any { it.center.world == center.world &&
                (it.bounds.overlaps(f.bounds) || ((!it.menu.gods || !m.gods) && it.center.distance(center) < 80)) })
            return "Место занято другой дуэлью."
        if (!m.gods && (!hasBlocker(blocker) || center.getNearbyPlayers(40.0).any { it !in m.players }))
            return "Блокиратор недоступен или в радиусе 40 блоков есть посторонние."
        if (m.gods && center.world.players.any { it !in m.players && f.inside(it.location) })
            return "Освободите площадку от посторонних."
        try {
            if (m.stake > 0) {
                val bank = requireNotNull(eco)
                for (p in f.players) {
                    check(bank.withdraw(p, m.stake.toDouble())) { "withdrawal failed" }
                    f.paid.add(p)
                }
            }
            if (m.arena != null) f.players.forEachIndexed { i, p ->
                check(p.teleport(points[i]) && f.inside(p.location)) { "teleport failed" }
            }
            if (!m.gods) f.blocker = requireNotNull(spawnBlocker(blocker, center))
            for (p in f.players) {
                f.states[p] = DuelState(p)
                if (m.kit != Kit.OWN) {
                    val items = p.inventory.contents.map { it?.clone() }.toTypedArray()
                    backups.mkdirs()
                    java.nio.file.Files.write(backup(p).toPath(), ItemStack.serializeItemsAsBytes(items),
                        java.nio.file.StandardOpenOption.CREATE_NEW)
                    f.originals[p] = items
                    m.kit.equip(p, m.build)
                }
                f.states.getValue(p).prepare(p)
                if (region == null) p.worldBorder = Bukkit.createWorldBorder().apply {
                    setCenter(center.x, center.z)
                    size = radius * 2.0
                    warningDistance = 1
                }
                active[p] = f
            }
            f.begins = System.currentTimeMillis() + 3000
            f.ends = f.begins + duration * 1000L
            f.players.forEach { it.tell("Бой через 3 секунды! Выход засчитывается как поражение.") }
            return null
        } catch (e: Exception) {
            plugin.logger.warning("Duel start failed: $e")
            finish(f, null)
            return "Не удалось начать бой. Проверьте ставку и арену."
        }
    }

    private fun pay(f: Fight, p: Player, amount: Double) {
        if (amount <= 0) return
        if (!runCatching { f.economy!!.deposit(p, amount) }.getOrDefault(false)) {
            val record = "${java.time.Instant.now()} ${p.uniqueId} ${p.name} $amount ${f.economy?.name}"
            plugin.logger.severe("Duel payment needs manual review: $record")
            runCatching { File(plugin.dataFolder, "duel-payments.log").appendText("$record\n") }
            p.tell("Ошибка выплаты $amount. Обратитесь к администратору.")
        }
    }

    private fun finish(f: Fight, loser: Player?, death: Boolean = false) {
        f.changes.restore(plugin)
        f.players.forEach { active.remove(it) }
        val winner = loser?.let { f.players.first { p -> p != it } }
        val loot = loser?.let { f.originals[it]?.toList() ?: (it.inventory.contents.toList() + it.itemOnCursor) }?.filterNotNull()
            ?.filterNot { it.isEmpty }?.map { it.clone() }.orEmpty()
        f.blocker?.remove()
        for (p in f.players) {
            p.worldBorder = f.borders[p]
            if (p == loser || p in f.originals) {
                p.setItemOnCursor(null)
                p.inventory.clear()
            }
            if (p != loser) f.originals[p]?.let { p.inventory.contents = it }
            f.states[p]?.restore(p, p == loser && death)
            if (p in f.originals) {
                p.saveData()
                if (!backup(p).delete()) plugin.logger.severe("Stale duel backup: ${backup(p)}")
            }
            if (f.menu.arena != null) {
                val home = f.homes.getValue(p)
                if (p == loser && death) returning[p.uniqueId] = home
                else if (!p.teleport(home)) p.tell("Возврат с арены заблокирован.")
            }
        }
        if (winner == null) {
            f.paid.forEach { pay(f, it, f.menu.stake.toDouble()) }
            f.players.forEach { it.tell("Дуэль отменена без победителя.") }
        } else {
            pay(f, winner, f.menu.stake * 2.0)
            for (item in loot) winner.inventory.addItem(item).values.forEach {
                winner.world.dropItemNaturally(winner.location, it).owner = winner.uniqueId
            }
            f.players.forEach { it.tell("Дуэль завершена. Победитель — ${winner.name}. Банк: ${2L * f.menu.stake}.") }
        }
    }

    fun tick(now: Long) {
        active.values.toSet().forEach { f ->
            when {
                now >= f.ends || f.blocker?.isValid == false -> finish(f, null)
                f.players.any { !it.isOnline } -> finish(f, f.players.first { !it.isOnline })
                else -> f.players.forEach {
                    val text = if (now < f.begins) "До боя: ${(f.begins - now + 999)/1000}"
                        else "Дуэль • ${(f.ends - now + 999)/1000} сек."
                    it.sendActionBar(Component.text(text))
                }
            }
        }
    }

    fun shutdown() { active.values.toSet().forEach { finish(it, null) } }

    // PvPManager processes drops and transfers at HIGH. Reserve both sources before it runs.
    private val dying = mutableMapOf<PlayerDeathEvent, Pair<Array<ItemStack?>, ItemStack>>()

    @EventHandler(priority = EventPriority.LOWEST)
    fun reserve(e: PlayerDeathEvent) {
        if (e.entity !in active) return
        dying[e] = e.entity.inventory.contents.map { it?.clone() }.toTypedArray() to e.entity.itemOnCursor.clone()
        e.entity.setItemOnCursor(null)
        e.entity.inventory.clear()
        e.drops.clear()
        e.itemsToKeep.clear()
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun death(e: PlayerDeathEvent) {
        val items = dying.remove(e) ?: return
        val f = active[e.entity] ?: return
        e.entity.inventory.contents = items.first
        e.entity.setItemOnCursor(items.second)
        if (e.isCancelled) return
        e.drops.clear()
        e.itemsToKeep.clear()
        e.keepInventory = false
        finish(f, e.entity, true)
    }

    @EventHandler fun quit(e: PlayerQuitEvent) { active[e.player]?.let { finish(it, e.player) } }
    @EventHandler fun join(e: PlayerJoinEvent) = recover(e.player)
    @EventHandler fun respawn(e: PlayerRespawnEvent) {
        returning.remove(e.player.uniqueId)?.let { e.respawnLocation = it }
    }

    private fun participant(entity: Entity): Fight? {
        if (entity is Player) return active[entity]
        if (entity is Projectile) return (entity.shooter as? Entity)?.takeUnless { it is Projectile }?.let(::participant)
        val owner = summonOwner(entity) ?: return null
        return active[owner]?.takeIf { it.inside(entity.location) }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun damage(e: EntityDamageEvent) {
        if (active.values.any { it.blocker == e.entity }) { e.isCancelled = true; return }
        if (active.isEmpty()) return
        val source = e.damageSource.causingEntity ?: (e as? EntityDamageByEntityEvent)?.damager
        val victim = participant(e.entity)
        val attacker = source?.let(::participant)
        if (victim == null && attacker == null) return
        if ((source != null && victim !== attacker) || System.currentTimeMillis() < (victim ?: attacker!!).begins)
            e.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun move(e: PlayerMoveEvent) {
        if (active.isEmpty()) return
        val f = active[e.player]
        if (f != null) {
            if (!f.inside(e.to) || (System.currentTimeMillis() < f.begins && e.hasChangedPosition())) e.isCancelled = true
        } else if (active.values.any { fight ->
                fun restricted(at: Location) = fight.inside(at) ||
                    (!fight.menu.gods && at.world == fight.center.world && at.distanceSquared(fight.center) <= 1600)
                restricted(e.to) && !restricted(e.from)
            }) e.isCancelled = true
    }

    @EventHandler fun teleport(e: PlayerTeleportEvent) {
        if (e.player in active) e.isCancelled = true else move(e)
    }
    @EventHandler fun gameMode(e: PlayerGameModeChangeEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun bucket(e: PlayerBucketEmptyEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun fill(e: PlayerBucketFillEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun stand(e: PlayerArmorStandManipulateEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun command(e: PlayerCommandPreprocessEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun drop(e: PlayerDropItemEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun pickup(e: EntityPickupItemEvent) { if (e.entity in active) e.isCancelled = true }
    @EventHandler fun open(e: InventoryOpenEvent) { if (e.player in active) e.isCancelled = true }
    @EventHandler fun click(e: InventoryClickEvent) {
        if (e.whoClicked !in active) return
        // The personal view includes armour and offhand, but also has a 2x2 crafting grid.
        if (e.view.type != InventoryType.CRAFTING || e.clickedInventory != e.whoClicked.inventory ||
            e.click == ClickType.DROP || e.click == ClickType.CONTROL_DROP ||
            e.action.name.startsWith("DROP_")) e.isCancelled = true
    }

    @EventHandler fun drag(e: InventoryDragEvent) {
        if (e.whoClicked in active && (e.view.type != InventoryType.CRAFTING ||
            e.rawSlots.any { e.view.getInventory(it) != e.whoClicked.inventory })) e.isCancelled = true
    }

    private fun area(at: Location) = active.values.firstOrNull { it.inside(at) }

    private fun edit(p: Player, states: List<org.bukkit.block.BlockState>): Boolean {
        val f = active[p] ?: return states.none { area(it.location) != null }
        if (!f.menu.build || System.currentTimeMillis() < f.begins ||
            states.any { !f.inside(it.location) }) return false
        return f.changes.record(states)
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun place(e: BlockPlaceEvent) {
        if (active.isEmpty()) return
        val states = if (e is BlockMultiPlaceEvent) e.replacedBlockStates else listOf(e.blockReplacedState)
        if (!edit(e.player, states)) e.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun destroy(e: BlockBreakEvent) {
        if (active.isEmpty()) return
        if (!edit(e.player, listOf(e.block.state))) e.isCancelled = true
        else if (e.player in active) {
            e.isDropItems = false
            e.expToDrop = 0
        }
    }

    @EventHandler fun physics(e: BlockPhysicsEvent) {
        if (active.isNotEmpty() && area(e.sourceBlock.location)?.menu?.build == true) e.isCancelled = true
    }
    @EventHandler fun flowing(e: BlockFromToEvent) {
        if (area(e.block.location) != null || area(e.toBlock.location) != null) e.isCancelled = true
    }
    @EventHandler fun falling(e: EntityChangeBlockEvent) {
        if (area(e.block.location) != null) e.isCancelled = true
    }
    @EventHandler fun burn(e: BlockBurnEvent) { if (area(e.block.location) != null) e.isCancelled = true }
    @EventHandler fun ignite(e: BlockIgniteEvent) { if (area(e.block.location) != null) e.isCancelled = true }
    @EventHandler fun blast(e: BlockExplodeEvent) { e.blockList().removeIf { area(it.location) != null } }
    @EventHandler fun blast(e: EntityExplodeEvent) { e.blockList().removeIf { area(it.location) != null } }
    @EventHandler fun push(e: BlockPistonExtendEvent) {
        if (area(e.block.location) != null || e.blocks.any { area(it.location) != null ||
            area(it.getRelative(e.direction).location) != null }) e.isCancelled = true
    }
    @EventHandler fun pull(e: BlockPistonRetractEvent) {
        if (area(e.block.location) != null || e.blocks.any { area(it.location) != null }) e.isCancelled = true
    }
    @EventHandler fun use(e: PlayerInteractEntityEvent) {
        if (e.player in active || active.values.any { it.blocker == e.rightClicked }) e.isCancelled = true
    }
    @EventHandler fun interact(e: PlayerInteractEvent) {
        if (e.player !in active || e.action != Action.RIGHT_CLICK_BLOCK) return
        e.setUseInteractedBlock(Event.Result.DENY)
        val type = e.item?.type ?: return
        // Tool transformations (e.g. stripping a log) have no BlockPlaceEvent to journal.
        if (type.name.endsWith("_AXE") || type.name.endsWith("_SHOVEL") || type.name.endsWith("_HOE") ||
            type in setOf(Material.BONE_MEAL, Material.HONEYCOMB, Material.FLINT_AND_STEEL, Material.FIRE_CHARGE,
                Material.SHEARS, Material.BRUSH, Material.END_CRYSTAL))
            e.setUseItemInHand(Event.Result.DENY)
    }
    @EventHandler fun shoot(e: EntityShootBowEvent) {
        if (active[e.entity as? Player]?.menu?.kit?.let { it != Kit.OWN } == true)
            (e.projectile as? AbstractArrow)?.pickupStatus = AbstractArrow.PickupStatus.DISALLOWED
    }
}
