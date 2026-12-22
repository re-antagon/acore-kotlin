package org.antagon.acore.feature.mobstorage

import org.antagon.acore.Acore
import org.bukkit.NamespacedKey
import org.bukkit.entity.LivingEntity
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import org.bukkit.persistence.PersistentDataHolder
import org.bukkit.persistence.PersistentDataType.BYTE_ARRAY
import java.io.File

internal data class StorageAddress(val owner: PersistentDataHolder, val key: NamespacedKey, val legacyKey: String? = null)

internal class StorageData(private val plugin: Acore) {
    private val legacy = LegacyStorage(plugin.databaseManager)
    private val bag = NamespacedKey(plugin, "storage/bag")
    private val mainWorld = plugin.server.worlds.first()

    fun address(mob: LivingEntity?, player: Player?, settings: StorageSettings): StorageAddress? {
        val id = settings.id
        return when {
            settings.personal -> player?.let {
                StorageAddress(it, NamespacedKey(plugin, "storage/personal/$id"), "p_${it.uniqueId}_$id")
            }
            id != null -> StorageAddress(mainWorld, NamespacedKey(plugin, "storage/shared/$id"))
            else -> mob?.let(::bagOf)
        }
    }

    fun bagOf(mob: LivingEntity) = StorageAddress(mob, bag, mob.uniqueId.toString())

    private fun lock(address: StorageAddress) = NamespacedKey(plugin, "failed/${address.key.key}")

    fun markFailed(address: StorageAddress) {
        address.owner.persistentDataContainer.set(lock(address), BYTE_ARRAY, byteArrayOf(1))
    }

    fun read(address: StorageAddress): Array<ItemStack?> {
        val data = address.owner.persistentDataContainer
        check(!data.has(lock(address))) { "Storage requires recovery after a failed write" }
        val bytes = data.get(address.key, BYTE_ARRAY)
        if (bytes != null) {
            val items = ItemStack.deserializeItemsFromBytes(bytes)
            require(items.size <= StorageSettings.CAPACITY)
            return Array(items.size) { items[it].takeUnless(ItemStack::isEmpty) }
        }
        val old = address.legacyKey ?: return emptyArray()
        if (!legacy.contains(old)) return emptyArray()
        check(!File(plugin.dataFolder, "mob-storage-recovery/$old").exists())
        return legacy.read(old).also { write(address, it) }
    }

    fun write(address: StorageAddress, contents: Array<ItemStack?>) {
        val data = address.owner.persistentDataContainer
        // An imported chest must retain an empty value too, or its old SQL row could reappear.
        if (contents.none { it != null && !it.isEmpty } && address.legacyKey?.let(legacy::contains) != true) {
            data.remove(address.key)
        } else {
            data.set(address.key, BYTE_ARRAY, ItemStack.serializeItemsAsBytes(contents))
        }
        data.remove(lock(address))
    }
}
