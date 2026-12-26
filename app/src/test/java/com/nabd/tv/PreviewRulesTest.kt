package com.nabd.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewRulesTest {
    private fun ok(on: Boolean = true, film: Boolean = true, locked: Boolean = false, onPicture: Boolean = true, busy: Boolean = false) =
        PreviewRules.allowed(on, film, locked, onPicture, busy)

    @Test fun playsOnlyForAnOpenFilmPicture() {
        assertTrue(ok())
        assertFalse(ok(on = false))
        assertFalse(ok(film = false))
        assertFalse(ok(onPicture = false))
    }

    @Test fun givesWayToLocksAndOtherStreams() {
        assertFalse(ok(locked = true))
        assertFalse(ok(busy = true))
    }
}
