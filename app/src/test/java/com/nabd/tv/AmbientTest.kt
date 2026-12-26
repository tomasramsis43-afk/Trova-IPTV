package com.nabd.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AmbientTest {
    private val hues = listOf(Color(0xFFE64040), Color(0xFFE6A040), Color(0xFF40E640), Color(0xFF4040E6), Color(0xFFB040E6), Color(0xFF202020))
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test fun buttonTextStaysReadableOnEveryHue() {
        for (c in hues) {
            assertTrue(contrast(ambientTone(c, dark = true), Color(0xFF06121F)) >= 4.5f)
            assertTrue(contrast(ambientTone(c, dark = false), Color(0xFFF5F6FA)) >= 4.5f)
        }
    }

    @Test fun pageStaysDarkOrLight() {
        for (c in hues) {
            assertTrue(contrast(ambientPage(c, Color(0xFF06121F), dark = true, black = false), Color(0xFFB4C4D4)) >= 4.5f)
            assertTrue(contrast(ambientPage(c, Color(0xFFF5F6FA), dark = false, black = false), Color(0xFF4F5566)) >= 4.5f)
        }
        assertEquals(Color.Black, ambientPage(hues[0], Color.Black, dark = true, black = true))
    }

    @Test fun screenSaverComesBeforeTheBoxSleeps() {
        assertEquals(300_000L, IdleRules.after(0))
        assertEquals(300_000L, IdleRules.after(900_000))
        assertEquals(280_000L, IdleRules.after(300_000))
        assertEquals(60_000L, IdleRules.after(30_000))
        assertEquals(4, (0..3).map { IdleRules.place(it) }.distinct().size)
    }
}
