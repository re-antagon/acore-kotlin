package org.antagon.acore.feature.godmenu

import io.papermc.paper.registry.RegistryKey
import io.papermc.paper.registry.tag.TagKey
import net.kyori.adventure.key.Key
import org.antagon.acore.util.ConfigItem
import org.bukkit.Registry

private val customId = Regex("(mythic|nexo):[^\\s*]+")

internal class Catalog(file: java.io.File, cache: PriceCache) {
    private val prices = cache.load(file.toPath()) { id ->
        when {
            id.startsWith("#") -> {
                val key = TagKey.create(RegistryKey.ITEM, Key.key(id.drop(1)))
                require(Registry.ITEM.hasTag(key)) { "Unknown item tag $id" }
                Registry.ITEM.getTag(key).map { it.key().asString() }
            }
            id == "minecraft:*" -> Registry.ITEM.map { it.key().asString() }
            id.startsWith("minecraft:") -> {
                require(Registry.ITEM.get(Key.key(id)) != null) { "Unknown item $id" }
                listOf(id)
            }
            else -> {
                require(id.matches(customId)) { "Invalid item $id" }
                listOf(id)
            }
        }
    }

    val size get() = prices.size

    val identify = ConfigItem.itemIdentifier()

    fun price(god: String, id: String) = prices.price(god, id)
}
