package org.antagon.acore.feature.godmenu

/** Main-thread only. read, snapshot and clear are local inventory operations without callbacks. */
internal class AltarGrid<T : Any>(
    private val read: (Int) -> T?,
    private val snapshot: (T) -> T,
    private val clear: (Int) -> Unit
) {
    companion object {
        val slots = listOf(3, 4, 5, 12, 13, 14, 21, 22, 23)
        fun isProtected(slot: Int) = slot in 0..44 && slot !in slots
    }

    private enum class Phase { OPEN, CHECKING, CLOSED }
    private var phase = Phase.OPEN
    val available get() = phase == Phase.OPEN

    fun close(): List<T> {
        if (phase == Phase.CLOSED) return emptyList()
        phase = Phase.CLOSED
        return slots.mapNotNull { slot -> read(slot)?.also { clear(slot) } }
    }

    fun <R : Any> consume(prepare: (List<T>) -> R?, commit: (R) -> Unit) {
        if (!available) return
        phase = Phase.CHECKING
        try {
            // Snapshots are for comparison and pricing only, never for returning items.
            val before = slots.map { read(it)?.let(snapshot) }
            val items = before.filterNotNull()
            if (items.isEmpty()) return
            val result = prepare(items) ?: return
            if (phase != Phase.CHECKING || slots.indices.any { read(slots[it]) != before[it] }) return
            slots.forEach(clear)
            commit(result)
        } finally {
            if (phase == Phase.CHECKING) phase = Phase.OPEN
        }
    }
}
