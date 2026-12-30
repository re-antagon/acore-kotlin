package org.antagon.acore.feature.godmenu

import kotlin.test.*

class AltarGridTest {
    private data class Stack(val id: Int, var amount: Int)
    private class Menu(mask: Int) {
        val slots = mutableMapOf<Int, Stack>()
        val start = AltarGrid.slots.mapIndexedNotNull { i, slot ->
            if ((mask and (1 shl i)) == 0) null
            else Stack(i, if (i % 2 == 0) 64 else 1).also { slots[slot] = it.copy() }
        }
        val grid = AltarGrid<Stack>(slots::get, { it.copy() }, { slots.remove(it) })
        val returned = mutableListOf<Stack>()
        val paid = mutableListOf<Stack>()
        fun close() { returned += grid.close() }
        fun confirm(check: () -> Unit = {}, effect: () -> Unit = {}) {
            grid.consume({ check(); it }) { paid += it; effect() }
        }
        fun verify() {
            assertEquals(start, (returned + paid + slots.values).sortedBy { it.id })
        }
    }

    @Test fun allOccupanciesAndOrders() {
        for (mask in 0..511) for (sequence in 0..63) {
            val m = Menu(mask)
            repeat(6) { i ->
                if (sequence and (1 shl i) == 0) m.confirm() else m.close()
                m.verify()
            }
            m.close()
            m.verify()
            assertEquals(m.start, if (sequence and 1 == 0) m.paid else m.returned)
        }
    }

    @Test fun closeDuringLookupWins() {
        val m = Menu(511)
        m.confirm(check = { m.close(); m.confirm() })
        m.close()
        assertEquals(m.start, m.returned)
        m.verify()
    }

    @Test fun nestedConfirmAndCloseDuringCommit() {
        val m = Menu(511)
        m.confirm(check = { m.confirm() }, effect = { m.confirm(); m.close() })
        assertEquals(m.start, m.paid)
        m.verify()
    }

    @Test fun inPlaceChangeOrReplacementInvalidatesPayment() {
        for (slot in AltarGrid.slots) {
            val m = Menu(511)
            m.confirm(check = { m.slots.getValue(slot).amount++ })
            m.confirm(check = { m.slots[slot] = Stack(91, 1) })
            assertTrue(m.paid.isEmpty())
            assertEquals(9, m.slots.size)
        }
    }

    @Test fun failedPreparationAndAbortedPayment() {
        val m = Menu(511)
        assertFails { m.confirm(check = { error("lookup") }) }
        m.grid.consume<Unit>({ null }) { fail() }
        m.close()
        m.verify()
    }

    @Test fun postDebitFailureCannotPayOrReturnTwice() {
        val m = Menu(511)
        assertFails { m.confirm(effect = { error("after payment") }) }
        m.confirm()
        m.close()
        m.verify()
    }

    @Test fun nextBatchInSameMenu() {
        val m = Menu(1)
        m.confirm()
        m.slots[3] = Stack(99, 3)
        m.close()
        assertEquals(m.start, m.paid)
        assertEquals(listOf(Stack(99, 3)), m.returned)
    }

    @Test fun slotPolicyAndMixedDrags() {
        val usable = setOf(3,4,5,12,13,14,21,22,23)
        for (a in -1..80) for (b in -1..80) {
            fun blocked(i: Int) = i in 0..44 && i !in usable
            assertEquals(blocked(a) || blocked(b), listOf(a,b).any { AltarGrid.isProtected(it) })
        }
        assertFalse(AltarGrid.isProtected(-999))
    }
}
