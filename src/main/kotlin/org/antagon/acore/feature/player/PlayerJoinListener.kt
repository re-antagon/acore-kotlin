package org.antagon.acore.feature.player

import org.antagon.acore.Acore
import org.antagon.acore.core.ConfigManager
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.util.ConfigItem
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.plugin.Plugin
import io.papermc.paper.datacomponent.DataComponentTypes
import io.papermc.paper.datacomponent.item.CustomModelData

class PlayerJoinListener(
    private val plugin: Plugin = Acore.instance,
    private val configManager: ConfigManager = ConfigManager.getInstance()
) : AcoreModule, Listener {

    override val name: String = "First Join Item"

    override fun shouldEnable(): Boolean {
        return configManager.getBoolean("firstJoinItem.enabled", true)
    }

    override fun enable() {
        registerEvents(plugin)
    }

    @EventHandler
    fun onPlayerJoin(event: PlayerJoinEvent) {
        val player = event.player
        if (player.hasPlayedBefore()) return

        val id = configManager.getString("firstJoinItem.item", "")
        val item = ConfigItem.create(id) ?: run {
            plugin.logger.warning("Cannot resolve firstJoinItem.item '$id' for ${player.name}")
            return
        }
        val model = configManager.getInt("firstJoinItem.customModelData", 0)
        if (model > 0) {
            item.setData(DataComponentTypes.CUSTOM_MODEL_DATA, CustomModelData.customModelData().addFloat(model.toFloat()).build())
        }
        player.inventory.addItem(item).values.forEach { player.world.dropItemNaturally(player.location, it) }
    }
}
