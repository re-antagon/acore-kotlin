package org.antagon.acore.feature.duel

import com.mojang.brigadier.arguments.StringArgumentType
import io.papermc.paper.command.brigadier.Commands
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.event.ClickEvent
import net.kyori.adventure.text.format.NamedTextColor.*
import org.antagon.acore.feature.godmenu.ScreenRefresh
import org.antagon.acore.feature.godmenu.nexoGlyph
import org.antagon.acore.Acore
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.feature.economy.ExcellentEconomyHook
import org.antagon.acore.feature.economy.TransferEconomy
import org.bukkit.Bukkit
import io.papermc.paper.connection.PlayerGameConnection
import io.papermc.paper.event.player.PlayerCustomClickEvent
import net.kyori.adventure.key.Key
import org.bukkit.entity.Player
import org.bukkit.event.*
import org.bukkit.event.inventory.*
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.scheduler.BukkitTask
import java.util.UUID

internal fun Player.tell(message: String) = sendMessage(Component.text(message, GOLD))
internal fun Player.available() = isOnline && !isDead && !isInsideVehicle && !Acore.instance.vanish.isHidden(uniqueId)

internal class DuelModule : AcoreModule, Listener {
    companion object {
        private var current: DuelModule? = null
        private val cooldown = mutableMapOf<Pair<UUID, UUID>, Long>()

        fun register(commands: Commands) {
            commands.register(Commands.literal("duel").requires { it.sender is Player }
                .executes { (it.source.sender as Player).tell("/duel <имя игрока>"); 1 }
                .then(Commands.argument("args", StringArgumentType.greedyString())
                    .suggests { ctx, builder ->
                        val p = ctx.source.sender as Player
                        Bukkit.getOnlinePlayers().filter { it != p && p.canSee(it) && it.name.startsWith(builder.remaining, true) }
                            .forEach { builder.suggest(it.name) }
                        builder.buildFuture()
                    }.executes {
                        val p = it.source.sender as Player
                        current?.challenge(p, StringArgumentType.getString(it, "args"))
                            ?: p.tell("Дуэли отключены.")
                        1
                    }).build())
        }
    }

    private val plugin = Acore.instance
    override val name = "Duels"
    private val config get() = plugin.configManager
    private lateinit var catalog: DuelCatalog
    private val invites = mutableMapOf<UUID, Invite>()
    private val menus = mutableSetOf<DuelMenu>()
    private lateinit var combat: Combat
    private lateinit var task: BukkitTask
    private var glyph: ((String) -> Component?)? = null
    private var screen: ScreenRefresh? = null
    private var assets: DuelAssets? = null
    private val blocker get() = config.getString("duels.blocker", "StaticGodBlocker_Full")
    private val economy: TransferEconomy?
        get() = if (!Bukkit.getPluginManager().isPluginEnabled("ExcellentEconomy")) null else runCatching {
            ExcellentEconomyHook.connect(config.getString("duels.currency", "antacoin"), plugin.name, requireCurrency = true)
        }.getOrNull()

    private class Invite(val from: Player, val to: Player) {
        val token = UUID.randomUUID().toString()
        val expires = System.currentTimeMillis() + 60_000
    }

    override fun shouldEnable() = config.getBoolean("duels.enabled", true)
    override fun enable() {
        catalog = DuelCatalog(plugin)
        combat = Combat(plugin)
        assets = DuelAssets(plugin).also { installer ->
            installer.bind(config.getBoolean("duels.install-assets", true)) {
                glyph = ::nexoGlyph
                screen = runCatching { ScreenRefresh() }
                    .onFailure { plugin.logger.warning("Duel screen: $it") }.getOrNull()
            }
        }
        registerEvents(plugin)
        registerEvents(plugin, combat)
        combat.bind()
        current = this
        task = Bukkit.getScheduler().runTaskTimer(plugin, Runnable {
            val now = System.currentTimeMillis()
            cooldown.values.removeIf { it <= now }
            invites.values.removeIf { it.expires <= now }
            menus.filter { it.expires <= now }.forEach { cancel(it) }
            combat.tick(now)
            menus.toList().forEach { refreshArena(it) }
        }, 10L, 10L)
    }

    override fun disable() {
        current = null
        task.cancel()
        menus.toList().forEach { cancel(it) }
        combat.shutdown()
        assets?.close()
        assets = null
        glyph = null
        screen = null
    }

    private fun busy(p: Player) = !p.available() || combat.busy(p) || menus.any { p in it.players }

    @EventHandler
    fun response(e: PlayerCustomClickEvent) {
        if (e.identifier.namespace() != "acore") return
        val p = (e.commonConnection as? PlayerGameConnection)?.player ?: return
        val id = e.identifier.value()
        val action = id.substringBefore('/')
        if (action !in listOf("duel_accept", "duel_decline")) return
        val now = System.currentTimeMillis()
        val invite = invites.values.find { it.to == p && it.token == id.substringAfter('/') && now < it.expires }
            ?: return p.tell("Вызов уже недействителен.")
        val from = invite.from
        invites.remove(from.uniqueId)
        if (action == "duel_decline") {
            cooldown[from.uniqueId to p.uniqueId] = now + 300_000
            from.tell("${p.name} отклонил вызов. Повторный вызов через 5 минут.")
            return p.tell("Вызов отклонён.")
        }
        if (busy(from) || busy(p) || !p.canSee(from) || !from.canSee(p)) return p.tell("Один из участников недоступен.")
        val menu = DuelMenu(from, p, screen, glyph, catalog.kits(), catalog.arenas(combat.regionFinder))
        invites.values.removeIf { it.from in menu.players || it.to in menu.players }
        menus.add(menu)
        render(menu)
        for (who in menu.players) {
            who.tell("Правила выбирает ${p.name}. Поражение или выход из боя означает потерю всех личных вещей!")
            if (menu !in menus || who.openInventory(menu.inventory) == null) return cancel(menu)
        }
    }

    private fun challenge(p: Player, name: String) {
        if (plugin.vanish.isHidden(p.uniqueId)) return p.tell("Чтобы вызвать игрока на дуэль, выйдите из ваниша.")
        val to = Bukkit.getPlayerExact(name)?.takeIf { it != p && p.canSee(it) && !plugin.vanish.isHidden(it.uniqueId) }
            ?: return p.tell("Укажите имя другого игрока в сети.")
        if (!to.canSee(p)) return p.tell("Вы скрыты от игрока. Сначала отключите невидимость.")
        if (busy(p) || busy(to)) return p.tell("Один из участников сейчас недоступен.")
        val now = System.currentTimeMillis()
        val left = (cooldown[p.uniqueId to to.uniqueId] ?: 0L) - now
        if (left > 0) return p.tell("Повторный вызов через ${(left + 999) / 1000} сек.")
        if (p.uniqueId in invites) return p.tell("У вас уже есть исходящий вызов.")
        val invite = Invite(p, to)
        invites[p.uniqueId] = invite
        p.tell("Вызов отправлен игроку ${to.name} на 60 секунд.")
        to.tell("${p.name} вызывает вас на дуэль! Ответьте за 60 секунд.")
        to.sendMessage(Component.text("[Принять]", GREEN).clickEvent(ClickEvent.custom(Key.key("acore", "duel_accept/${invite.token}")))
            .append(Component.space()).append(Component.text("[Отклонить]", RED)
                .clickEvent(ClickEvent.custom(Key.key("acore", "duel_decline/${invite.token}")))))
        to.tell("Вы сможете настроить правила битвы")
    }

    private fun limit(m: DuelMenu, eco: TransferEconomy?) = if (eco == null) 0 else
        runCatching { m.players.minOf { eco.getBalance(it).toInt().coerceAtLeast(0) } }.getOrDefault(0)

    private fun render(m: DuelMenu) {
        val eco = economy
        m.render(limit(m, eco), eco != null, hasBlocker(blocker), combat.occupied(m.arena))
    }

    private fun refreshArena(m: DuelMenu) {
        if (combat.occupied(m.arena) != m.occupied) {
            m.ready.clear()
            render(m)
        }
    }

    @EventHandler
    fun drag(e: InventoryDragEvent) {
        if (e.inventory.getHolder(false) is DuelMenu) e.isCancelled = true
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    fun click(e: InventoryClickEvent) {
        val m = e.inventory.getHolder(false) as? DuelMenu ?: return
        e.isCancelled = true
        val p = e.whoClicked as? Player ?: return
        if (m !in menus || p !in m.players || m.ready.size == 2) return
        val delta = if (e.isRightClick) -1 else 1
        if (e.rawSlot == 20 && p == m.host) {
            val max = limit(m, economy)
            m.stake = when (e.click) {
                ClickType.DROP -> max
                ClickType.CONTROL_DROP -> 0
                ClickType.LEFT, ClickType.RIGHT, ClickType.SHIFT_LEFT, ClickType.SHIFT_RIGHT ->
                    (m.stake.toLong() + delta * (if (e.isShiftClick) 100 else 1)).coerceIn(0, max.toLong()).toInt()
                else -> return
            }
            m.ready.clear()
        } else {
            if (e.click != ClickType.LEFT && e.click != ClickType.RIGHT) return
            when (e.rawSlot) {
                47, 51 -> {
                    if (m.players[(e.rawSlot - 47) / 4] != p) return p.tell("Нажмите галочку со своей стороны.")
                    refreshArena(m)
                    if (m.occupied) return
                    if (!m.ready.add(p)) m.ready.remove(p)
                    if (m.ready.size == 2) later { start(m) }
                }
                21, 22, 23, 24 -> {
                    if (p != m.host) return p.tell("Правила выбирает ${m.host.name}.")
                    when (e.rawSlot) {
                        21 -> if (!m.gods || hasBlocker(blocker)) m.gods = !m.gods else return p.tell("Блокиратор недоступен.")
                        22 -> m.build = !m.build
                        23 -> m.kit = m.kits[(m.kits.indexOf(m.kit) + delta).mod(m.kits.size)]
                        24 -> {
                            val options = listOf(null) + m.arenas
                            if (options.size == 1) return p.tell("Арены ещё не настроены.")
                            m.selected = options[(options.indexOf(m.selected) + delta).mod(options.size)]
                        }
                    }
                    m.ready.clear()
                }
                else -> return
            }
        }
        render(m)
    }

    private fun later(action: () -> Unit) { Bukkit.getScheduler().runTask(plugin, Runnable(action)) }

    private fun start(m: DuelMenu) {
        refreshArena(m)
        if (m.ready.size != 2 || m.occupied || !menus.remove(m)) return
        if (m.players.any { it.openInventory.topInventory.getHolder(false) !== m }) return close(m)
        close(m)
        val eco = economy
        val points = m.selected?.points ?: m.players.map { it.location }
        val error = when {
            m.players.any { busy(it) || !it.itemOnCursor.isEmpty } -> "Игрок недоступен."
            m.stake > limit(m, eco) -> "Недостаточно антакоинов."
            else -> combat.start(m, points, eco, blocker, m.selected?.let {
                combat.regionFinder?.invoke(points.first().world, it.region)
            })
        }
        if (error != null) m.players.forEach { it.tell(error) }
    }

    private fun close(m: DuelMenu) = m.players.forEach {
        if (it.openInventory.topInventory.getHolder(false) === m) it.closeInventory()
    }
    private fun cancel(m: DuelMenu) {
        menus.remove(m)
        close(m)
    }

    @EventHandler
    fun closed(e: InventoryCloseEvent) {
        val m = e.inventory.getHolder(false) as? DuelMenu ?: return
        if (menus.remove(m)) later { close(m) }
    }

    @EventHandler
    fun quit(e: PlayerQuitEvent) {
        invites.values.removeIf { it.from == e.player || it.to == e.player }
    }
}
