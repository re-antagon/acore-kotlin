package org.antagon.acore.feature.mobstorage

import org.antagon.acore.core.DatabaseManager
import org.bukkit.inventory.ItemStack
import java.io.DataInputStream
import java.util.zip.CRC32C

/** Read-only upgrade bridge for existing 1.7 and preview installations. */
internal class LegacyStorage(private val database: DatabaseManager) {
    private val keys = database.execute { db ->
        db.createStatement().use { stmt ->
            val exists = stmt.executeQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='mob_storage'")
                .use { it.next() }
            if (!exists) return@execute emptySet()
            stmt.executeQuery("SELECT uuid FROM mob_storage").use { rows ->
                buildSet { while (rows.next()) add(rows.getString(1)) }
            }
        }
    }

    fun contains(key: String) = key in keys

    fun read(key: String): Array<ItemStack?> {
        val bytes = database.execute { db ->
            db.prepareStatement("SELECT slots FROM mob_storage WHERE uuid=? AND active_session IS NULL AND format_version=1 AND length(slots)<=67108864").use {
                it.setString(1, key)
                it.executeQuery().use { rows ->
                    check(rows.next()) { "Locked, missing or unsupported legacy storage $key" }
                    rows.getBytes(1)
                }
            }
        }
        val input = DataInputStream(bytes.inputStream())
        val contents = Array<ItemStack?>(StorageSettings.CAPACITY) {
            val length = input.readInt()
            if (length == 0) return@Array null
            require(length in 1..8388608 && length <= input.available() - 4)
            val checksum = input.readInt()
            val stack = input.readNBytes(length)
            require(CRC32C().apply { update(stack) }.value.toInt() == checksum)
            ItemStack.deserializeBytes(stack).also { require(!it.isEmpty) }
        }
        require(input.available() == 0)
        return contents
    }
}
