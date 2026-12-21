package org.antagon.acore.feature.mobstorage

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.event.inventory.InventoryAction
import java.util.logging.Logger

internal data class StorageSettings(
    val enabled: Boolean,
    val size: Int,
    val title: String,
    val mobIds: Set<String> = emptySet()
) {
    companion object {
        const val CAPACITY = 54
        private val sizes = 9..CAPACITY step 9

        fun read(section: ConfigurationSection?, previous: StorageSettings?, logger: Logger): StorageSettings? {
            val size = section?.get("size") ?: 27
            val enabled = section?.getBoolean("enabled", false) == true
            if (size !is Int || size !in sizes) {
                logger.warning("Invalid mobStorage.size. Expected an integer in ${sizes.joinToString()}. " +
                    if (enabled && previous?.enabled == true) "Keeping the last valid settings." else "Storage disabled.")
                return if (enabled) previous else previous?.copy(enabled = false)
            }
            val ids = section?.getStringList("mobIds").orEmpty().map(String::trim).filter(String::isNotEmpty).toSet()
            if (enabled && ids.isEmpty()) logger.warning("mobStorage.mobIds is empty. No mobs can open chests.")
            return StorageSettings(enabled, size, section?.getString("title") ?: "Сундук", ids)
        }
    }

    fun visibleSize(lastOccupied: Int): Int {
        require(lastOccupied in -1 until CAPACITY)
        return maxOf(size, (lastOccupied + 9) / 9 * 9)
    }

    fun allows(topSize: Int, rawSlot: Int, action: InventoryAction): Boolean {
        if (topSize <= size || rawSlot < size) return true
        // Vanilla shift-click from below can fill any free slot, including overflow rows
        if (rawSlot >= topSize) return action != InventoryAction.MOVE_TO_OTHER_INVENTORY
        return when (action) {
            InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_HALF,
            InventoryAction.PICKUP_ONE, InventoryAction.PICKUP_SOME,
            InventoryAction.DROP_ALL_SLOT, InventoryAction.DROP_ONE_SLOT,
            InventoryAction.MOVE_TO_OTHER_INVENTORY, InventoryAction.COLLECT_TO_CURSOR -> true
            else -> false
        }
    }
}