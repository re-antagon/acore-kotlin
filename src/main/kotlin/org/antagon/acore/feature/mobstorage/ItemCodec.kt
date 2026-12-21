package org.antagon.acore.feature.mobstorage

import org.bukkit.inventory.ItemStack
import java.nio.ByteBuffer
import java.util.zip.CRC32C

internal class InvalidStorage(val slot: Int?, reason: String) :
    IllegalArgumentException("slot=${slot ?: "header"} $reason")

// Each of the 54 positions contains a length, then CRC32C and Paper bytes for nonempty stacks
internal object SlotFormat {
    const val VERSION = 1
    const val MAX_BYTES = 64 * 1024 * 1024
    private const val MAX_ITEM_BYTES = 8 * 1024 * 1024

    private fun checksum(bytes: ByteArray) = CRC32C().apply { update(bytes) }.value.toInt()

    fun encode(slots: List<ByteArray?>): ByteArray {
        require(slots.size <= StorageSettings.CAPACITY)
        var length = StorageSettings.CAPACITY * Int.SIZE_BYTES
        slots.forEachIndexed { index, bytes ->
            if (bytes != null) {
                if (bytes.size !in 1..MAX_ITEM_BYTES) throw InvalidStorage(index, "invalid stack length")
                length += Int.SIZE_BYTES + bytes.size
                if (length > MAX_BYTES) throw InvalidStorage(index, "storage too large")
            }
        }
        val buffer = ByteBuffer.allocate(length)
        repeat(StorageSettings.CAPACITY) { index ->
            val bytes = slots.getOrNull(index)
            buffer.putInt(bytes?.size ?: 0)
            if (bytes != null) buffer.putInt(checksum(bytes)).put(bytes)
        }
        return buffer.array()
    }

    fun decode(version: Int, bytes: ByteArray): List<ByteArray?> {
        if (version != VERSION) throw InvalidStorage(null, "unsupported format $version")
        if (bytes.size > MAX_BYTES) throw InvalidStorage(null, "storage too large")
        val buffer = ByteBuffer.wrap(bytes)
        val slots = List(StorageSettings.CAPACITY) { index ->
            if (buffer.remaining() < Int.SIZE_BYTES) throw InvalidStorage(index, "missing length")
            val length = buffer.int
            if (length == 0) return@List null
            if (length !in 1..MAX_ITEM_BYTES || length > buffer.remaining() - Int.SIZE_BYTES) {
                throw InvalidStorage(index, "invalid stack length")
            }
            val expected = buffer.int
            val stack = ByteArray(length).also { buffer.get(it) }
            if (checksum(stack) != expected) throw InvalidStorage(index, "checksum mismatch")
            stack
        }
        if (buffer.hasRemaining()) throw InvalidStorage(StorageSettings.CAPACITY, "trailing data")
        return slots
    }
}

// Only called on the server thread. Never log deserializer exceptions that can include raw NBT.
internal object ItemCodec {
    fun encode(contents: Array<out ItemStack?>): ByteArray =
        SlotFormat.encode(contents.mapIndexed { index, item ->
            if (item == null || item.isEmpty) return@mapIndexed null
            try {
                item.serializeAsBytes()
            } catch (_: Exception) {
                throw InvalidStorage(index, "Paper could not serialize the stack")
            }
        })

    fun decode(version: Int, bytes: ByteArray): List<ItemStack?> =
        SlotFormat.decode(version, bytes).mapIndexed { index, stack ->
            if (stack == null) return@mapIndexed null
            try {
                ItemStack.deserializeBytes(stack).also { require(!it.isEmpty) }
            } catch (_: Exception) {
                throw InvalidStorage(index, "Paper could not deserialize the stack")
            }
        }
}