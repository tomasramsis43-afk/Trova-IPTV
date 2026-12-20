package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMergeTest {
    private fun m(local: Set<String>, ls: Map<String, Pair<Long, Boolean>>, remote: Set<String>, rs: Map<String, Pair<Long, Boolean>>) =
        SyncMerge.merge(local, ls, remote, rs)

    @Test fun oldDataWithoutStampsIsUnited() {
        assertEquals(setOf("a", "b"), m(setOf("a"), emptyMap(), setOf("b"), emptyMap()).first)
    }

    @Test fun removalOnOtherDeviceIsApplied() {
        // the phone removed "a" at t=5; the TV still has it with no stamp
        val r = m(setOf("b"), mapOf("a" to (5L to false)), setOf("a", "b"), emptyMap())
        assertEquals(setOf("b"), r.first)
        assertEquals(5L to false, r.second["a"])
    }

    @Test fun removalThenReAddKeepsTheNewest() {
        // removed at 5 on the phone, added again at 8 on the TV
        val r = m(emptySet(), mapOf("a" to (5L to false)), setOf("a"), mapOf("a" to (8L to true)))
        assertEquals(setOf("a"), r.first)
    }

    @Test fun addedLaterThanRemovalOnTheOtherSideWinsAndViceVersa() {
        val r = m(setOf("a"), mapOf("a" to (9L to true)), emptySet(), mapOf("a" to (6L to false)))
        assertEquals(setOf("a"), r.first)
        val r2 = m(setOf("a"), mapOf("a" to (3L to true)), emptySet(), mapOf("a" to (6L to false)))
        assertTrue(r2.first.isEmpty())
    }

    @Test fun sameTimePresentWins() {
        assertEquals(setOf("a"), m(setOf("a"), mapOf("a" to (4L to true)), emptySet(), mapOf("a" to (4L to false))).first)
    }

    @Test fun itemNeitherSideKnowsIsNotInvented() {
        assertTrue(m(emptySet(), emptyMap(), emptySet(), emptyMap()).first.isEmpty())
    }
}
