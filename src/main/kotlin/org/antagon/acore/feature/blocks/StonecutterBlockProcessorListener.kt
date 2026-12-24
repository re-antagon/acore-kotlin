package org.antagon.acore.feature.blocks

import org.antagon.acore.Acore
import org.antagon.acore.core.AcoreModule
import org.antagon.acore.core.ConfigManager
import org.antagon.acore.util.ConfigItem
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.NamespacedKey
import org.bukkit.Tag
import org.bukkit.block.BlockFace
import org.bukkit.entity.Item
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.inventory.ItemStack
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.scheduler.BukkitTask

class StonecutterBlockProcessorListener(
    private val plugin: JavaPlugin = Acore.instance,
    private val config: ConfigManager = ConfigManager.getInstance()
) : AcoreModule, Listener {
    override val name = "Stonecutter Block Processor"
    override fun shouldEnable() = config.getBoolean("stonecutterBlockProcessor.enabled", true)

    private data class Craft(
        val key: String,
        val matches: (ItemStack) -> Boolean,
        val inputAmount: Int,
        val output: ConfigItem,
        val outputAmount: Int
    )

    private val crafts = mutableListOf<Craft>()
    private val tracked = mutableSetOf<Item>()
    private var task: BukkitTask? = null

    override fun enable() {
        val section = config.getSection("stonecutterBlockProcessor.crafts") ?: return
        for (key in section.getKeys(false)) {
            val recipe = section.getConfigurationSection(key) ?: continue
            val matches = inputMatcher(recipe.getString("input")?.trim() ?: "")
            val output = ConfigItem.parse(recipe.getString("output"))
            val inputAmount = recipe.getInt("inputAmount", 1)
            val outputAmount = recipe.getInt("outputAmount", 1)
            if (matches == null || output == null || inputAmount <= 0 || outputAmount <= 0) {
                plugin.logger.warning("Invalid stonecutter recipe '$key'. Check input, output and amounts.")
                continue
            }
            crafts.add(Craft(key, matches, inputAmount, output, outputAmount))
        }
        if (crafts.isEmpty()) return
        registerEvents(plugin)
        task = plugin.server.scheduler.runTaskTimer(plugin, Runnable { processItems() }, 0L, 5L)
    }

    private fun inputMatcher(input: String): ((ItemStack) -> Boolean)? {
        if (!input.startsWith('#')) return ConfigItem.parse(input)?.let { it::matches }
        val key = NamespacedKey.fromString(input.drop(1)) ?: return null
        val tag = Bukkit.getTag(Tag.REGISTRY_ITEMS, key, Material::class.java)
            ?: Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material::class.java) ?: return null
        return { tag.isTagged(it.type) && !it.hasItemMeta() }
    }

    override fun disable() {
        super.disable()
        task?.cancel()
        tracked.clear()
        crafts.clear()
    }

    @EventHandler(ignoreCancelled = true)
    fun onItemSpawn(event: ItemSpawnEvent) {
        val stack = event.entity.itemStack
        if (crafts.any { it.matches(stack) }) tracked.add(event.entity)
    }

    private fun processItems() {
        // Dropping the output can synchronously trigger another ItemSpawnEvent.
        for (item in tracked.toList()) {
            if (!item.isValid) {
                tracked.remove(item)
                continue
            }
            val block = item.location.block
            if (block.type != Material.STONECUTTER && block.getRelative(BlockFace.DOWN).type != Material.STONECUTTER) continue
            val stack = item.itemStack
            val craft = crafts.firstOrNull { stack.amount >= it.inputAmount && it.matches(stack) } ?: continue
            tracked.remove(item)
            val count = Math.multiplyExact(stack.amount / craft.inputAmount, craft.outputAmount)
            if (!craft.output.drop(item.location, count)) {
                plugin.logger.warning("Failed to drop output for '${craft.key}'. Input left intact.")
                continue
            }
            val remainder = stack.amount % craft.inputAmount
            if (remainder == 0) item.remove() else item.itemStack = stack.asQuantity(remainder)
        }
    }
}
