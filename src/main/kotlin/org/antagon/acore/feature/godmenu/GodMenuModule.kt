package org.antagon.acore.feature.godmenu

import io.lumine.mythic.api.adapters.AbstractEntity
import io.lumine.mythic.api.skills.*
import io.lumine.mythic.api.skills.conditions.ISkillMetaComparisonCondition
import io.lumine.mythic.bukkit.events.MythicConditionLoadEvent
import io.lumine.mythic.bukkit.events.MythicMechanicLoadEvent
import io.papermc.paper.event.server.ServerResourcesReloadedEvent
import java.io.File
import java.util.logging.Level
import org.antagon.acore.Acore
import org.antagon.acore.util.checkOnServerThread
import org.bukkit.GameMode
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.EventPriority
import org.bukkit.event.Listener
import org.bukkit.event.inventory.*
import org.bukkit.event.server.PluginDisableEvent

internal class GodMenuModule(private val plugin: Acore) : Listener {
    private val priceCache = PriceCache()
    private var catalog: Catalog? = null
    private var refresh: ScreenRefresh? = null
    private var layouts = emptyMap<String, MenuLayout>()

    fun bind() {
        plugin.server.pluginManager.registerEvents(this, plugin)
        try {
            val config = plugin.configManager.getSection("godAltarsMenu") ?: error("Missing godAltarsMenu")
            if (!config.getBoolean("enabled")) return
            val file = File(plugin.dataFolder, "god-altars-items-cost.yml")
            if (!file.exists()) plugin.saveResource(file.name, false)
            layouts = gods.associateWith { MenuLayout(config, it) }
            val prices = Catalog(file, priceCache)
            installNexoAssets()
            catalog = prices
            refresh = runCatching { ScreenRefresh() }
                .onFailure { plugin.logger.log(Level.WARNING, "God menu titles and price previews unavailable", it) }.getOrNull()
            plugin.logger.info("God menus enabled (${catalog?.size} price rules)")
        } catch (e: Exception) {
            plugin.logger.log(Level.SEVERE, "God menus disabled. Check config.yml (godAltarsMenu) and god-altars-items-cost.yml", e)
        }
    }

    private fun installNexoAssets() {
        val nexo = plugin.server.pluginManager.getPlugin("Nexo")?.takeIf { it.isEnabled } ?: return
        try {
            val count = AltarAssets.installMissing(nexo.dataFolder.toPath(), plugin::getResource)
            if (count > 0) plugin.logger.info(
                "Installed $count missing god_altars files. Reload Nexo and rebuild its resource pack.")
        } catch (e: java.io.IOException) {
            plugin.logger.log(Level.WARNING, "Cannot install god_altars files in ${nexo.dataFolder}", e)
        }
    }

    fun shutdown() {
        catalog = null
        plugin.server.onlinePlayers.filter { it.openInventory.topInventory.getHolder(false) is GodMenu }
            .forEach {
                val menu = it.openInventory.topInventory.getHolder(false) as GodMenu
                it.closeInventory()
                menu.returnItems()
            }
    }

    @EventHandler
    fun resourcesReloaded(event: ServerResourcesReloadedEvent) {
        // Data packs can change the members of an item tag without touching the price file.
        priceCache.invalidate()
    }

    @EventHandler
    fun disabled(event: PluginDisableEvent) {
        if (event.plugin.name in setOf("MythicMobs", "Nexo")) shutdown()
    }

    @EventHandler
    fun mechanic(event: MythicMechanicLoadEvent) {
        if (!event.mechanicName.equals("openGodMenu", true)) return
        val god = event.config.getString("god", "").lowercase()
        if (god !in gods) plugin.logger.warning("openGodMenu unknown god '$god'")
        event.register(object : ITargetedEntitySkill {
            override fun getThreadSafetyLevel() = ThreadSafetyLevel.SYNC_ONLY
            override fun castAtEntity(data: SkillMetadata, target: AbstractEntity): SkillResult {
                val player = target.bukkitEntity as? Player ?: return SkillResult.INVALID_TARGET
                if (god !in gods) return SkillResult.INVALID_CONFIG
                val prices = catalog ?: return SkillResult.CONDITION_FAILED
                if (!player.isOnline || player.isDead || player.gameMode == GameMode.SPECTATOR)
                    return SkillResult.CONDITION_FAILED
                val layout = layouts.getValue(god)
                val art = runCatching { layout.background() }.onFailure {
                    this@GodMenuModule.plugin.logger.log(Level.WARNING, "Cannot load glyph ${god}_menu", it)
                }.getOrNull()
                val menu = GodMenu(player, god, prices, art, layout, refresh != null && layout.live)
                return if (player.openInventory(menu.inventory) != null) SkillResult.SUCCESS else SkillResult.CONDITION_FAILED
            }
        })
    }

    @EventHandler
    fun condition(event: MythicConditionLoadEvent) {
        if (!event.conditionName.equals("godReputation", true)) return
        val god = event.config.getString("god", "").lowercase()
        val min = event.config.getString("min", "1").toBigDecimalOrNull()
        event.register(ISkillMetaComparisonCondition { data, target ->
            plugin.checkOnServerThread("godReputation") {
                val player = target.bukkitEntity as? Player ?: data.trigger?.bukkitEntity as? Player
                catalog != null && player != null && god in gods && min != null && player.balance(god) >= min
            }
        })
    }

    @EventHandler
    fun close(event: InventoryCloseEvent) {
        val menu = event.inventory.getHolder(false) as? GodMenu ?: return
        if (event.player == menu.player) menu.returnItems(event.reason == InventoryCloseEvent.Reason.DEATH)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun drag(event: InventoryDragEvent) {
        val menu = event.inventory.getHolder(false) as? GodMenu ?: return
        if (!menu.available || event.whoClicked != menu.player || catalog == null ||
            menu.player.openInventory.topInventory.getHolder(false) !== menu ||
            event.rawSlots.any { AltarGrid.isProtected(it) })
            event.isCancelled = true
        scheduleRender(menu)
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    fun click(event: InventoryClickEvent) {
        val menu = event.inventory.getHolder(false) as? GodMenu ?: return
        val player = menu.player
        if (!menu.available || player.openInventory.topInventory.getHolder(false) !== menu ||
            player != event.whoClicked || player.gameMode == GameMode.SPECTATOR || player.isDead || catalog == null) {
            event.isCancelled = true
            return
        }
        // Vanilla handles both inventories, including drag, hotbar swaps and shift-click.
        // Consume synchronously in the cancelled button event, never a later selection.
        if (AltarGrid.isProtected(event.rawSlot)) {
            val confirm = !event.isCancelled && event.rawSlot in menu.buttons &&
                event.click == ClickType.LEFT && event.cursor.isEmpty
            event.isCancelled = true
            if (confirm) menu.confirm()
        }
        scheduleRender(menu)
    }

    private fun scheduleRender(menu: GodMenu) {
        if (!menu.available || menu.pending || refresh == null) return
        menu.pending = true
        plugin.server.scheduler.runTask(plugin, Runnable {
            menu.pending = false
            val player = menu.player
            if (!menu.available || !player.isOnline || player.openInventory.topInventory.getHolder(false) !== menu) return@Runnable
            try {
                menu.render(refresh ?: return@Runnable)
            } catch (e: ReflectiveOperationException) {
                refresh = null
                plugin.logger.log(Level.WARNING, "Disabling god menu previews", e)
            }
        })
    }
}
