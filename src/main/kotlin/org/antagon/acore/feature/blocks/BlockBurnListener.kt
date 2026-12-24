package org.antagon.acore.feature.blocks

import org.antagon.acore.Acore
import org.antagon.acore.core.ConfigManager
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.util.ConfigItem
import org.bukkit.Material
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBurnEvent
import org.bukkit.plugin.Plugin
import kotlin.random.Random

class BlockBurnListener(
    private val plugin: Plugin = Acore.instance,
    private val config: ConfigManager = ConfigManager.getInstance()
) : AcoreModule, Listener {

    override val name: String = "Fire Adjustment"

    override fun shouldEnable(): Boolean {
        return config.getBoolean("fireAdjustment.enabled", true)
    }

    override fun enable() {
        registerEvents(plugin)
    }
    private data class Drop(val item: ConfigItem, val min: Int, val max: Int, val chance: Double)
    private val drops = mutableMapOf<Material, Drop>()

    init {
        config.getSection("fireAdjustment.block-drops")?.getKeys(false)?.forEach { category ->
            val path = "fireAdjustment.block-drops.$category"
            val item = ConfigItem.parse(config.getString("$path.item"))
            val min = config.getInt("$path.min-amount", 1)
            val max = config.getInt("$path.max-amount", min)
            if (item == null || min < 0 || max < min || max == Int.MAX_VALUE) {
                plugin.logger.warning("Invalid item or amount in $path")
                return@forEach
            }
            val drop = Drop(item, min, max, config.getDouble("$path.chance", 0.0))
            config.getStringList("$path.blocks").forEach { name -> Material.matchMaterial(name)?.let { drops[it] = drop } }
        }
    }

    @EventHandler
    fun onBurn(event: BlockBurnEvent) {
        if (!config.getBoolean("fireAdjustment.enabled", true)) return
        val drop = drops[event.block.type] ?: return
        if (Random.nextDouble() < drop.chance) {
            val amount = Random.nextInt(drop.min, drop.max + 1)
            if (amount > 0) drop.item.drop(event.block.location, amount, naturally = true)
        }
    }
}
