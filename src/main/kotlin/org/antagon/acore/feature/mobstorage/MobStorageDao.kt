package org.antagon.acore.feature.mobstorage

import org.antagon.acore.core.DatabaseManager
import java.util.UUID

internal data class StorageKey(val uuid: UUID, val token: UUID = UUID.randomUUID())
internal class StorageConflict(message: String) : IllegalStateException(message)

internal class StorageRecord(
    val revision: Long,
    val format: Int,
    val slots: ByteArray
)

internal class MobStorageDao(private val database: DatabaseManager) {
    // A generation that exceeded its shutdown deadline must leave its leases for recovery
    @Volatile
    var expired = false

    // Load just the identifiers on startup. A mob can die before anybody opens it again
    fun storedIds(): Set<UUID> = database.execute { conn ->
        conn.createStatement().use { stmt ->
            stmt.executeQuery("SELECT uuid FROM mob_storage").use { rows ->
                buildSet { while (rows.next()) add(UUID.fromString(rows.getString(1))) }
            }
        }
    }

    fun reserve(key: StorageKey): StorageRecord = database.transaction { conn ->
        check(!expired)
        conn.prepareStatement(
            """INSERT INTO mob_storage(uuid, format_version, slots, updated_at)
               VALUES (?, ?, ?, ?) ON CONFLICT(uuid) DO NOTHING"""
        ).use {
            it.setString(1, key.uuid.toString())
            it.setInt(2, SlotFormat.VERSION)
            it.setBytes(3, SlotFormat.encode(emptyList()))
            it.setLong(4, System.currentTimeMillis())
            it.executeUpdate()
        }
        val record = conn.prepareStatement(
            """SELECT revision, format_version, length(slots) AS bytes, slots, active_session
               FROM mob_storage WHERE uuid = ?"""
        ).use {
            it.setString(1, key.uuid.toString())
            it.executeQuery().use { rows ->
                check(rows.next())
                val revision = rows.getLong("revision")
                if (rows.getString("active_session") != null) {
                    throw StorageConflict("revision=$revision active_session already set")
                }
                if (rows.getLong("format_version") != SlotFormat.VERSION.toLong()) {
                    throw StorageConflict("revision=$revision slot=header unsupported format")
                }
                if (rows.getLong("bytes") > SlotFormat.MAX_BYTES) {
                    throw StorageConflict("revision=$revision slot=header storage too large")
                }
                StorageRecord(revision, rows.getInt("format_version"), rows.getBytes("slots"))
            }
        }
        conn.prepareStatement(
            "UPDATE mob_storage SET active_session = ? WHERE uuid = ? AND active_session IS NULL"
        ).use {
            it.setString(1, key.token.toString())
            it.setString(2, key.uuid.toString())
            verifyUpdate(it.executeUpdate())
        }
        record
    }

    fun save(key: StorageKey, revision: Long, slots: ByteArray, final: Boolean) {
        database.transaction { conn ->
            conn.prepareStatement(
                """UPDATE mob_storage
                   SET slots = ?, revision = revision + 1, updated_at = ?, active_session = ?
                   WHERE uuid = ? AND revision = ? AND active_session = ?"""
            ).use {
                it.setBytes(1, slots)
                it.setLong(2, System.currentTimeMillis())
                it.setString(3, if (final) null else key.token.toString())
                it.setString(4, key.uuid.toString())
                it.setLong(5, revision)
                it.setString(6, key.token.toString())
                verifyUpdate(it.executeUpdate())
            }
        }
    }

    fun confirmDrop(key: StorageKey, revision: Long) {
        database.transaction { conn ->
            conn.prepareStatement(
                "DELETE FROM mob_storage WHERE uuid = ? AND revision = ? AND active_session = ?"
            ).use {
                it.setString(1, key.uuid.toString())
                it.setLong(2, revision)
                it.setString(3, key.token.toString())
                verifyUpdate(it.executeUpdate())
            }
        }
    }

    // Aborted before the first item was displayed. Leave even the original byte representation intact
    fun release(key: StorageKey, revision: Long) {
        database.transaction { conn ->
            conn.prepareStatement(
                """UPDATE mob_storage SET active_session = NULL
                   WHERE uuid = ? AND revision = ? AND active_session = ?"""
            ).use {
                it.setString(1, key.uuid.toString())
                it.setLong(2, revision)
                it.setString(3, key.token.toString())
                verifyUpdate(it.executeUpdate())
            }
        }
    }

    private fun verifyUpdate(count: Int) {
        if (expired || count != 1) throw StorageConflict("expired session or revision conflict")
    }
}