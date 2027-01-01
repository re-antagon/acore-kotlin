package org.antagon.acore.feature.duel

import org.antagon.acore.Acore
import org.antagon.acore.util.ConfigItem
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.configuration.ConfigurationSection
import org.bukkit.configuration.file.YamlConfiguration
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.util.BoundingBox
import java.io.File

internal class Arena(val id: String, val label: String, val icon: ItemStack, val region: String, val points: List<Location>)

internal class ArenaRegion(
    val id: String,
    val world: World,
    val bounds: BoundingBox,
    private val contains: (Int, Int, Int) -> Boolean
) {
    val center get() = bounds.center.toLocation(world)
    fun inside(at: Location) = at.world == world && contains(at.blockX, at.blockY, at.blockZ)
    fun coversSpawn(at: Location) = inside(at) && inside(at.clone().add(0.0, 1.0, 0.0))
}

internal class Kit(
    val label: String,
    val icon: ItemStack,
    val description: String,
    private val items: Map<Int, ItemStack>,
    val building: Map<Int, ItemStack>
) {
    companion object {
        val OWN = Kit("Своё", ItemStack(Material.IRON_CHESTPLATE), "Ваш инвентарь, броня и вторая рука", emptyMap(), emptyMap())
    }

    fun armorItems() = Array(4) { items[36 + it] }

    fun equip(player: Player, build: Boolean) {
        val inv = player.inventory
        inv.clear()
        items.forEach { (slot, item) -> inv.setItem(slot, item.clone()) }
        if (build) building.forEach { (slot, item) -> inv.setItem(slot, item.clone()) }
    }
}

internal class DuelCatalog(private val plugin: Acore) {
    private fun load(name: String): YamlConfiguration {
        val file = File(plugin.dataFolder, name)
        if (!file.exists()) plugin.saveResource(name, false)
        return YamlConfiguration.loadConfiguration(file)
    }

    private val arenas = load("duel-arenas.yml")
    private val sets = load("duel-equipment-sets.yml")
    private val warned = mutableSetOf<String>()

    // Resolve against the live item registries when opening the menu. Both players get identical copies.
    private fun <T> YamlConfiguration.entries(file: String, parse: (String, ConfigurationSection) -> T) =
        getKeys(false).mapNotNull { id ->
            try {
                val section = getConfigurationSection(id) ?: error("ожидался раздел")
                if (section.getBoolean("enabled", true)) parse(id, section) else null
            } catch (e: Exception) {
                val message = "$file.yml • $id • ${e.message}"
                if (warned.add(message)) plugin.logger.warning(message)
                null
            }
        }

    private fun ConfigurationSection.item(path: String): ItemStack {
        val key = getString(path) ?: error("не указан $path")
        return ConfigItem.create(key) ?: error("$path — недоступен предмет $key")
    }

    private fun ConfigurationSection.spawn(world: World, key: String): Location {
        getLocation(key)?.let {
            require(it.world == world) { "другой мир в точке $key" }
            it.checkFinite()
            return it
        }
        val point = getConfigurationSection(key) ?: error("нет точки $key")
        fun number(axis: String, default: Double? = null) =
            (point.get(axis) as? Number)?.toDouble() ?: (if (!point.contains(axis)) default else null)
                ?: error("проверьте $key.$axis")
        return Location(world, number("x"), number("y"), number("z"),
            number("yaw", 0.0).toFloat(), number("pitch", 0.0).toFloat()).apply { checkFinite() }
    }

    fun arenas(findRegion: ((World, String) -> ArenaRegion?)?): List<Arena> {
        val used = mutableSetOf<Pair<World, String>>()
        return arenas.entries("duel-arenas") { id, section ->
            val world = section.getString("world")?.let { Bukkit.getWorld(it) }
                ?: section.getLocation("1")?.world?.takeUnless { section.contains("world") }
                ?: error("мир не загружен")
            val name = section.getString("region") ?: id
            val region = findRegion?.invoke(world, name) ?: error("недоступен регион WorldGuard $name")
            val points = listOf(section.spawn(world, "1"), section.spawn(world, "2"))
            require(points.all(region::coversSpawn) && points[0].distance(points[1]) >= 2) {
                "точки должны быть внутри региона на расстоянии от двух блоков"
            }
            val icon = if (section.contains("icon")) section.item("icon") else ItemStack(Material.COMPASS)
            require(used.add(world to region.id)) { "регион $name уже занят другой ареной" }
            Arena(id, section.getString("name") ?: id, icon, region.id, points)
        }
    }

    private fun ConfigurationSection.contents(path: String): Map<Int, ItemStack> {
        val section = getConfigurationSection(path) ?: error("нет раздела $path")
        val result = mutableMapOf<Int, ItemStack>()
        for (key in section.getKeys(false)) {
            val slot = when (key) {
                "boots" -> 36
                "leggings" -> 37
                "chestplate" -> 38
                "helmet" -> 39
                "offhand" -> 40
                else -> key.toIntOrNull()?.takeIf { it in 0..40 } ?: error("неизвестный слот $path.$key")
            }
            val entry = section.getConfigurationSection(key)
            val stack = if (entry == null) section.item(key) else entry.item("item")
            val amount = entry?.get("amount") ?: 1
            require(amount is Int && amount in 1..stack.maxStackSize) { "количество $path.$key должно быть от 1 до ${stack.maxStackSize}" }
            require(result.put(slot, stack.asQuantity(amount)) == null) { "повтор слота $path.$key" }
        }
        return result
    }

    fun kits() = listOf(Kit.OWN) + sets.entries("duel-equipment-sets") { id, section ->
        val items = section.contents("items")
        require(items.isNotEmpty()) { "пустой комплект" }
        val extra = if (section.contains("building")) section.contents("building") else emptyMap()
        require(extra.keys.all { it in 0..35 && it !in items }) { "building требует свободных слотов 0–35" }
        Kit(section.getString("name") ?: id, if (section.contains("icon")) section.item("icon") else items.values.first(),
            section.getString("description") ?: "Выданный комплект", items, extra)
    }
}
