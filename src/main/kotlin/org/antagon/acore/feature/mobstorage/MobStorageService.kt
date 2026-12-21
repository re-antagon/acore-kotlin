package org.antagon.acore.feature.mobstorage

import io.lumine.mythic.bukkit.MythicBukkit
import org.antagon.acore.Acore
import org.bukkit.Location
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.HandlerList
import org.bukkit.event.Listener
import org.bukkit.event.entity.EntityDeathEvent
import org.bukkit.event.entity.EntityRemoveEvent
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryCloseEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.event.inventory.InventoryOpenEvent
import org.bukkit.event.player.PlayerInteractAtEntityEvent
import org.bukkit.event.player.PlayerMoveEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerTeleportEvent
import org.bukkit.inventory.EquipmentSlot
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.ItemStack
import org.bukkit.scheduler.BukkitTask
import java.io.File
import java.util.UUID

internal class MobStorageService(
    private val plugin: Acore,
    private val settings: StorageSettings,
    private val bridge: ZMenuStorageBridge
) : Listener {
    private val dao = MobStorageDao(plugin.databaseManager)
    private val known = dao.storedIds().toMutableSet()
    private val queue = StorageQueue(dao, File(plugin.dataFolder, "mob-storage-recovery"), plugin.logger)
    private val chests = mutableMapOf<UUID, Chest>()
    private val viewing = mutableMapOf<Player, Chest>()
    private val lastOpened = mutableMapOf<UUID, Long>()
    private val recovery = mutableSetOf<UUID>()
    private val cancelled = mutableSetOf<InventoryClickEvent>()
    private var task: BukkitTask? = null
    private var nextCheckpoint = System.nanoTime()

    private class Chest(val mob: LivingEntity) {
        val uuid = mob.uniqueId
        val session = StorageSession(StorageKey(uuid))
        val viewers = linkedMapOf<Player, Location>()
        var opener: Player? = null
        var waitingSince = 0
        var top: Inventory? = null
        var initial: StorageRecord? = null
        var original = emptyList<ItemStack?>()
        var previous = emptyList<ItemStack?>()
    }

    fun start() {
        bridge.register()
        plugin.server.pluginManager.registerEvents(this, plugin)
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { tick() }, 1L, 1L)
    }

    private fun matches(mob: LivingEntity): Boolean {
        if (mob is Player || !mob.isValid || mob.isDead || settings.mobIds.isEmpty()) return false
        val active = MythicBukkit.inst().mobManager.getActiveMob(mob.uniqueId).orElse(null) ?: return false
        return active.type.internalName in settings.mobIds
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun onInteract(event: PlayerInteractAtEntityEvent) {
        val mob = event.rightClicked as? LivingEntity ?: return
        if (!matches(mob)) return
        event.isCancelled = true
        if (event.hand != EquipmentSlot.HAND) return
        val player = event.player
        val uuid = mob.uniqueId
        val chest = chests[uuid]
        val openedAt = lastOpened[player.uniqueId]
        when {
            !player.hasPermission(PERMISSION) -> message(player, "no-access")
            uuid in recovery -> message(player, "recovery")
            player in viewing || !nearby(player, mob) -> return
            openedAt != null && System.nanoTime() - openedAt < OPEN_COOLDOWN_NANOS ->
                player.sendActionBar(plugin.localizationManager.getComponent("mob-storage-cooldown", player))
            chest == null -> {
                val created = Chest(mob)
                chests[uuid] = created
                known.add(uuid)
                track(created, player)
                queue.load(created.session) { result ->
                    result.fold({ prepare(created, it) }, { block(created, it) })
                }
            }
            chest.mob !== mob || chest.session.state == StorageState.SAVING -> message(player, "busy")
            chest.session.state == StorageState.LOADING -> track(chest, player)
            chest.session.state == StorageState.OPEN -> join(chest, player)
        }
    }

    private fun nearby(player: Player, mob: LivingEntity): Boolean =
        player.isOnline && !player.isDead && mob.isValid && !mob.isDead &&
            player.world === mob.world && player.location.distanceSquared(mob.location) <= 64.0

    private fun track(chest: Chest, player: Player) {
        viewing[player] = chest
        chest.viewers[player] = player.location
    }

    private fun prepare(chest: Chest, record: StorageRecord) {
        try {
            val contents = ItemCodec.decode(record.format, record.slots)
            chest.initial = record
            chest.original = contents.take(settings.visibleSize(contents.indexOfLast { it != null }))
            chest.previous = chest.original
        } catch (e: Exception) {
            block(chest, e)
        }
    }

    private fun openFirst(chest: Chest) {
        val player = chest.viewers.keys.firstOrNull() ?: return finish(chest)
        if (!player.hasPermission(PERMISSION) || !matches(chest.mob)) return leave(player)
        chest.opener = player
        chest.waitingSince = plugin.server.currentTick
        try {
            bridge.open(player, chest.original.size) { top ->
                if (top == null || viewing[player] !== chest || !nearby(player, chest.mob) ||
                    !player.hasPermission(PERMISSION) || !matches(chest.mob)) {
                    if (viewing[player] === chest) leave(player)
                    false
                } else {
                    populate(chest, player, top)
                }
            }
        } catch (e: Exception) {
            failedOpen(player, chest, e)
        }
    }

    private fun populate(chest: Chest, player: Player, top: Inventory): Boolean {
        try {
            top.contents = chest.original.map { it?.clone() }.toTypedArray()
        } catch (e: Exception) {
            block(chest, e)
            return false
        }
        chest.top = top
        chest.opener = null
        chest.session.opened()
        chest.viewers[player] = player.location
        onOpened(player, top)
        // Multiple right-clicks may have arrived while the SQL reservation or zMenu open was pending
        for (other in chest.viewers.keys.toList()) {
            if (other !== player) join(chest, other)
        }
        return true
    }

    private fun join(chest: Chest, player: Player) {
        val top = chest.top ?: return
        if (chest.session.state != StorageState.OPEN || !nearby(player, chest.mob) ||
            !player.hasPermission(PERMISSION)) return leave(player)
        track(chest, player)
        try {
            if (bridge.join(player, top)) onOpened(player, top) else leave(player)
        } catch (e: Exception) {
            failedOpen(player, chest, e)
        }
    }

    private fun onOpened(player: Player, top: Inventory) {
        lastOpened[player.uniqueId] = System.nanoTime()
        if (top.size > settings.size) message(player, "overflow")
    }

    private fun failedOpen(player: Player, chest: Chest, failure: Exception) {
        plugin.logger.warning("zMenu open failed mob=${chest.uuid} ${failure.message}")
        message(player, "load-failed")
        leave(player)
    }

    private fun tick() {
        queue.poll()
        val now = System.nanoTime()
        val checkpointDue = now >= nextCheckpoint
        if (checkpointDue) {
            nextCheckpoint = now + 4_000_000_000L
            lastOpened.values.removeIf { now - it >= OPEN_COOLDOWN_NANOS }
        }
        for (chest in chests.values.toList()) {
            if (chest.session.state == StorageState.SAVING) continue
            for (player in chest.viewers.keys.toList()) {
                val top = chest.top
                if (!nearby(player, chest.mob) || (top != null && player.openInventory.topInventory !== top)) {
                    leave(player)
                    if (player.openInventory.topInventory === top) player.closeInventory()
                }
            }
            when (chest.session.state) {
                StorageState.LOADING -> {
                    val opener = chest.opener
                    if (opener == null && chest.initial != null) openFirst(chest)
                    else if (opener != null && plugin.server.currentTick - chest.waitingSince >= 40) leave(opener)
                }
                StorageState.OPEN -> if (checkpointDue) checkpoint(chest)
                else -> Unit
            }
        }
    }

    private fun checkpoint(chest: Chest) {
        val contents = chest.top!!.contents
        if (chest.previous == contents.asList()) return
        try {
            val snapshot = ItemCodec.encode(contents)
            chest.previous = contents.map { it?.clone() }
            queue.checkpoint(chest.session, snapshot) {
                chest.viewers.keys.forEach { message(it, "save-failed") }
                finish(chest)
            }
        } catch (e: Exception) {
            block(chest, e)
        }
    }

    private fun leave(player: Player) {
        val chest = viewing.remove(player) ?: return
        chest.viewers.remove(player)
        if (chest.opener === player) {
            bridge.cancel(player.uniqueId)
            chest.opener = null
        }
        if (chest.viewers.isEmpty()) finish(chest)
    }

    private fun finish(chest: Chest) {
        if (chest.session.state !in setOf(StorageState.OPEN, StorageState.LOADING)) return
        val final = try {
            chest.top?.let {
                val contents = it.contents
                if (chest.original == contents.asList()) checkNotNull(chest.initial).slots
                else ItemCodec.encode(contents)
            }
        } catch (e: Exception) {
            block(chest, e)
            return
        }
        queue.finish(chest.session, final) { success ->
            chests.remove(chest.uuid, chest)
            if (!success) recovery.add(chest.uuid)
        }
        closeViewers(chest)
    }

    private fun closeViewers(chest: Chest) {
        chest.opener?.let { bridge.cancel(it.uniqueId) }
        val players = chest.viewers.keys.toList()
        chest.viewers.clear()
        players.forEach { viewing.remove(it, chest) }
        for (player in players) {
            if (player.openInventory.topInventory === chest.top) player.closeInventory()
        }
    }

    private fun block(chest: Chest, failure: Throwable) {
        chest.session.complete(false)
        chests.remove(chest.uuid, chest)
        recovery.add(chest.uuid)
        val reservation = if (chest.session.revision >= 0) {
            " revision=${chest.session.revision} session=${chest.session.key.token}"
        } else ""
        plugin.logger.severe("Mob storage blocked uuid=${chest.uuid}$reservation ${failure.message}")
        chest.viewers.keys.forEach { message(it, "recovery") }
        closeViewers(chest)
    }

    private fun message(player: Player, reason: String) {
        if (player.isOnline) plugin.localizationManager.send(player, "mob-storage-$reason")
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onOtherOpen(event: InventoryOpenEvent) {
        val player = event.player as? Player ?: return
        val chest = viewing[player] ?: return
        if (chest.session.state == StorageState.LOADING && !bridge.expects(player, event.inventory)) leave(player)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onClose(event: InventoryCloseEvent) {
        val player = event.player as? Player ?: return
        if (viewing[player]?.top === event.view.topInventory) leave(player)
    }

    @EventHandler(priority = EventPriority.MONITOR)
    fun onQuit(event: PlayerQuitEvent) = leave(event.player)

    @EventHandler(priority = EventPriority.MONITOR)
    fun onRemove(event: EntityRemoveEvent) {
        if (event.entity is LivingEntity) chests[event.entity.uniqueId]?.let { finish(it) }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    fun onDeath(event: EntityDeathEvent) {
        val mob = event.entity
        if (mob is Player) return leave(mob)
        // MythicMobs can unregister the active mob before Paper finishes the death event
        val uuid = mob.uniqueId
        if (!known.remove(uuid)) return
        chests[uuid]?.let { finish(it) }
        val location = mob.location
        queue.drop(uuid) { record ->
            val items = ItemCodec.decode(record.format, record.slots).filterNotNull()
            val world = checkNotNull(location.world)
            items.forEachIndexed { index, item ->
                check(world.dropItemNaturally(location, item).isValid) {
                    "Spawn rejected at ${location.blockX} ${location.blockY} ${location.blockZ}, dropped $index of ${items.size}"
                }
            }
        }
    }

    private fun restoreOrigin(player: Player) {
        val chest = viewing[player] ?: return
        val top = chest.top ?: return
        if (player.openInventory.topInventory === top) bridge.restoreOrigin(top, chest.viewers.getValue(player))
    }

    @EventHandler(priority = EventPriority.LOWEST)
    fun onMove(event: PlayerMoveEvent) = restoreOrigin(event.player)

    @EventHandler(priority = EventPriority.LOWEST)
    fun onTeleport(event: PlayerTeleportEvent) = restoreOrigin(event.player)

    // zMenu 1.1.2.1 assigns the cancellation flag at NORMAL even if an earlier listener denied the click
    @EventHandler(priority = EventPriority.LOW)
    fun beforeClick(event: InventoryClickEvent) {
        val player = event.whoClicked as? Player ?: return
        if (viewing[player]?.top !== event.view.topInventory) return
        restoreOrigin(player)
        if (event.isCancelled) cancelled.add(event)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onClick(event: InventoryClickEvent) {
        if (cancelled.remove(event)) event.isCancelled = true
        val player = event.whoClicked as? Player ?: return
        val chest = viewing[player] ?: return
        val top = event.view.topInventory
        if (chest.top !== top) return
        if (chest.session.state != StorageState.OPEN || !nearby(player, chest.mob) ||
            !settings.allows(top.size, event.rawSlot, event.action)) {
            event.isCancelled = true
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun onDrag(event: InventoryDragEvent) {
        val player = event.whoClicked as? Player ?: return
        if (viewing[player]?.top === event.view.topInventory) event.isCancelled = true
    }

    fun shutdown() {
        task?.cancel()
        task = null
        chests.values.toList().forEach { finish(it) }
        HandlerList.unregisterAll(this)
        queue.shutdown()
        bridge.unregister()
        chests.clear()
    }

    companion object {
        const val PERMISSION = "acore.storage.use"
        private const val OPEN_COOLDOWN_NANOS = 2_000_000_000L
    }
}