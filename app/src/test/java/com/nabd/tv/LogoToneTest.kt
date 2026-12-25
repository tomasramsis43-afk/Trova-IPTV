package com.nabd.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LogoToneTest {
    private fun px(vararg c: Long) = IntArray(c.size) { c[it].toInt() }

    @Test fun whiteAndPaleLogosNeedInkOnALightPage() {
        assertTrue(isPale(px(0xFFFFFFFF, 0xFFFFFFFF, 0x00000000)))
        assertTrue(isPale(px(0xFFFFE066)))
    }

    @Test fun darkAndStrongColoursStay() {
        assertFalse(isPale(px(0xFF000000, 0xFF14161D)))
        assertFalse(isPale(px(0xFFD01020)))
    }

    @Test fun transparentPixelsDoNotCount() {
        assertFalse(isPale(px(0x00FFFFFF, 0x20FFFFFF, 0xFF101010)))
        assertFalse(isPale(px(0x00FFFFFF)))
    }

    @Test fun darkLettersOnALightPlateStay() =
        assertFalse(isPale(px(0xFFFFFFFF, 0xFFFFFFFF, 0xFFFFFFFF, 0xFF000000)))
}
