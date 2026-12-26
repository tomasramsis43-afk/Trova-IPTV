package com.nabd.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewRulesTest {
    private fun ok(browsing: Boolean = true, covered: Boolean = false, locked: Boolean = false, busy: Boolean = false) =
        PreviewRules.allowed(browsing, covered, locked, busy)

    @Test fun playsOnlyWhileTheCardsAreInView() {
        assertTrue(ok())
        assertFalse(ok(browsing = false))
        assertFalse(ok(covered = true))
    }

    @Test fun givesWayToLocksAndOtherStreams() {
        assertFalse(ok(locked = true))
        assertFalse(ok(busy = true))
    }
}
