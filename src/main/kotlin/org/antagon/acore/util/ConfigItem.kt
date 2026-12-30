package org.antagon.acore.util

import io.lumine.mythic.bukkit.MythicBukkit
import io.papermc.paper.datacomponent.DataComponentTypes
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Item
import org.bukkit.inventory.ItemStack

/** Parse once, resolve custom items against the provider's current registry at use time. */
internal class ConfigItem private constructor(
    private val source: String,
    private val id: String,
    private val material: Material?
) {
    companion object {
        private fun mythicId(stack: ItemStack) =
            MythicBukkit.inst().itemManager.getMythicTypeFromItem(stack)

        private fun nexoApi() = Bukkit.getPluginManager().getPlugin("Nexo")?.takeIf { it.isEnabled }
            ?.javaClass?.classLoader?.loadClass("com.nexomc.nexo.api.NexoItems")

        private fun nexoLookup(api: Class<*>) = api.getMethod("idFromItem", ItemStack::class.java)
        private fun java.lang.reflect.Method.itemId(stack: ItemStack) = invoke(null, stack) as? String

        // Bind once per catalog. Provider failures must abort pricing, never fall back to vanilla.
        fun itemIdentifier(): (ItemStack) -> String {
            val mythic = DependencyHandler.isPluginEnabled("MythicMobs")
            val nexo = nexoApi()?.let(::nexoLookup)
            return identify@{ stack ->
                if (mythic) mythicId(stack)?.takeIf { it.isNotBlank() }?.let { return@identify "mythic:$it" }
                nexo?.itemId(stack)?.takeIf { it.isNotBlank() }?.let { return@identify "nexo:$it" }
                stack.type.asItemType()!!.key().asString()
            }
        }

        fun parse(value: String?): ConfigItem? {
            val key = value?.trim() ?: return null
            val source = key.substringBefore(':', "minecraft").lowercase()
            val id = key.substringAfter(':')
            if (id.isBlank() || id.any(Char::isWhitespace)) return null
            val material = when (source) {
                "minecraft" -> Material.matchMaterial(id)?.takeIf { it.isItem && !it.isAir } ?: return null
                "mythic", "nexo" -> null
                else -> return null
            }
            return ConfigItem(source, id, material)
        }

        fun create(value: String): ItemStack? = parse(value)?.create()
    }

    fun create(): ItemStack? {
        if (material != null) return ItemStack.of(material)
        val stack = when (source) {
            "mythic" -> mythic { MythicBukkit.inst().itemManager.getItemStack(id) }
            "nexo" -> nexo { api ->
                val builder = api.getMethod("itemFromId", String::class.java).invoke(null, id) ?: return@nexo null
                builder.javaClass.getMethod("build").invoke(builder) as? ItemStack
            }
            else -> null
        }
        return stack?.takeUnless { it.isEmpty }?.asQuantity(1)
    }

    fun drop(location: Location, amount: Int, naturally: Boolean = false): Boolean {
        val world = location.world ?: return false
        val item = create() ?: return false
        val spawned = mutableListOf<Item>()
        var left = amount
        while (left > 0) {
            val count = minOf(left, item.maxStackSize)
            val stack = item.asQuantity(count)
            val entity = if (naturally) world.dropItemNaturally(location, stack) else world.dropItem(location, stack)
            if (!entity.isValid) {
                spawned.forEach { it.remove() }
                return false
            }
            spawned.add(entity)
            left -= count
        }
        return true
    }

    fun matches(stack: ItemStack): Boolean {
        if (material != null) return stack.type == material && !stack.hasItemMeta()
        if (!stack.hasItemMeta()) return false
        return when (source) {
            "mythic" -> mythic { mythicId(stack) } == id
            "nexo" -> nexo { nexoLookup(it).itemId(stack) } == id
            else -> false
        }
    }

    private fun <T> mythic(action: () -> T?): T? {
        if (!DependencyHandler.isPluginEnabled("MythicMobs")) return null
        return DependencyHandler.executeSafely("MythicMobs", "mythic:$id", block = action)
    }

    private fun <T> nexo(action: (Class<*>) -> T?): T? {
        if (!DependencyHandler.isPluginEnabled("Nexo")) return null
        return DependencyHandler.executeSafely("Nexo", "nexo:$id") { nexoApi()?.let(action) }
    }
}

// Vanilla quick-move cannot merge into a full, unstackable decorative slot.
internal fun ItemStack.preventSlotMerging() {
    amount = 1
    setData(DataComponentTypes.MAX_STACK_SIZE, 1)
}
