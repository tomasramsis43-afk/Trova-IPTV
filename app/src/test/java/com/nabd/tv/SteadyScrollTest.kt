package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class SteadyScrollTest {
    private fun move(offset: Float, size: Float = 100f) = steadyScroll(offset, size, container = 1000f, margin = 50f)

    @Test fun nothingMovesWhileTheItemIsInView() {
        assertEquals(0f, move(50f), 0f)
        assertEquals(0f, move(400f), 0f)
        assertEquals(0f, move(850f), 0f)
    }

    @Test fun movesJustEnoughAtTheEdges() {
        assertEquals(50f, move(900f), 0f)
        assertEquals(-80f, move(-30f), 0f)
    }

    @Test fun anItemAlmostAsLargeAsTheViewIsCentred() {
        assertEquals(0f, move(20f, size = 960f), 0f)
        assertEquals(10f, move(30f, size = 960f), 0f)
    }

    @Test fun anItemLargerThanTheViewStaysWhileItFillsIt() {
        assertEquals(0f, move(-100f, size = 1500f), 0f)
    }
}
