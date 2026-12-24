package org.antagon.acore.feature.mobstorage

import org.bukkit.configuration.ConfigurationSection
import org.bukkit.event.inventory.InventoryAction
import java.util.logging.Logger

internal enum class DelayScope { PLAYER, MOB, STORAGE }

internal data class StorageSettings(
    val enabled: Boolean,
    val size: Int,
    val title: String,
    val id: String? = null,
    val delayTicks: Int = 0,
    val delayScope: DelayScope = DelayScope.PLAYER,
    val personal: Boolean = false,
    val blockedSlotItem: String = "nexo:empty_item"
) {
    companion object {
        const val CAPACITY = 54

        fun read(section: ConfigurationSection?, previous: StorageSettings?, logger: Logger): StorageSettings? {
            val size = section?.get("defaultSize") ?: 27
            val enabled = section?.getBoolean("enabled", false) == true
            if (size !is Int || size !in 1..CAPACITY) {
                logger.warning("Invalid mobStorage.defaultSize. Expected an integer from 1 to $CAPACITY. " +
                    if (enabled && previous?.enabled == true) "Keeping the last valid settings." else "Storage disabled.")
                return if (enabled) previous else previous?.copy(enabled = false)
            }
            return StorageSettings(enabled, size,
                section?.getString("defaultTitle") ?: "Сундук",
                blockedSlotItem = section?.getString("blockedSlotItem") ?: "nexo:empty_item")
        }
    }

    fun visibleSize(lastOccupied: Int): Int {
        require(lastOccupied in -1 until CAPACITY)
        return (maxOf(size, lastOccupied + 1) + 8) / 9 * 9
    }

    fun allows(topSize: Int, rawSlot: Int, action: InventoryAction, overflow: Boolean): Boolean {
        if (topSize <= size || rawSlot < size) return true
        // Vanilla shift-click from below can fill any free slot, including overflow rows
        if (rawSlot >= topSize) return !overflow || action != InventoryAction.MOVE_TO_OTHER_INVENTORY
        return when (action) {
            InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_HALF,
            InventoryAction.PICKUP_ONE, InventoryAction.PICKUP_SOME,
            InventoryAction.DROP_ALL_SLOT, InventoryAction.DROP_ONE_SLOT,
            InventoryAction.MOVE_TO_OTHER_INVENTORY, InventoryAction.COLLECT_TO_CURSOR -> true
            else -> false
        }
    }
}
