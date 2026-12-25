package com.nabd.tv

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusRulesTest {
    @Test fun menuOpensOnlyForTheArrowThatPointsAtIt() {
        assertTrue(FocusRules.menuAskedFor(KeyEvent.KEYCODE_DPAD_RIGHT, 20, rtl = true))
        assertTrue(FocusRules.menuAskedFor(KeyEvent.KEYCODE_DPAD_LEFT, 20, rtl = false))
        assertFalse(FocusRules.menuAskedFor(KeyEvent.KEYCODE_DPAD_LEFT, 20, rtl = true))
        assertFalse(FocusRules.menuAskedFor(KeyEvent.KEYCODE_DPAD_CENTER, 20, rtl = true))
        assertFalse(FocusRules.menuAskedFor(KeyEvent.KEYCODE_BACK, 20, rtl = false))
    }

    @Test fun anOldArrowPressDoesNotOpenTheMenu() {
        assertFalse(FocusRules.menuAskedFor(KeyEvent.KEYCODE_DPAD_RIGHT, FocusRules.KEY_WINDOW_MS + 1, rtl = true))
    }

    @Test fun arrowTowardsThePageClosesTheMenuAndBackLeavesItToItsHandler() {
        assertFalse(FocusRules.menuOpenAfterKey(KeyEvent.KEYCODE_DPAD_LEFT, open = true, rtl = true))
        assertFalse(FocusRules.menuOpenAfterKey(KeyEvent.KEYCODE_DPAD_RIGHT, open = true, rtl = false))
        assertTrue(FocusRules.menuOpenAfterKey(KeyEvent.KEYCODE_DPAD_DOWN, open = false, rtl = true))
        assertTrue(FocusRules.menuOpenAfterKey(KeyEvent.KEYCODE_BACK, open = true, rtl = true))
        assertFalse(FocusRules.menuOpenAfterKey(KeyEvent.KEYCODE_BACK, open = false, rtl = true))
    }

    @Test fun neighboursAreTheNextThenThePreviousCard() {
        val k = { i: Int -> "k$i" }
        assertEquals(listOf("k2", "k0"), FocusRules.neighbours(1, 3, k))
        assertEquals(listOf("k1"), FocusRules.neighbours(0, 3, k))
        assertEquals(listOf("k1"), FocusRules.neighbours(2, 3, k))
        assertTrue(FocusRules.neighbours(0, 1, k).isEmpty())
    }

    @Test fun removedCardHandsOverToTheOneBesideItThenToTheFirst() {
        val beside = listOf("c", "a")
        assertEquals("b", FocusRules.entry("b", beside, "a") { it in setOf("a", "b", "c") })
        assertEquals("c", FocusRules.entry("b", beside, "a") { it in setOf("a", "c") })
        assertEquals("a", FocusRules.entry("b", beside, "f") { it in setOf("a", "f") })
        assertEquals("f", FocusRules.entry("b", beside, "f") { it == "f" })
        assertNull(FocusRules.entry(null, emptyList(), null) { true })
    }
}
