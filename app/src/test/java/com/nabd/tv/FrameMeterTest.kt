package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class FrameMeterTest {
    @Test fun worstPageFirstAndShortVisitsLeftOut() {
        FrameMeter.clear()
        repeat(100) { FrameMeter.add("Home", 10_000_000) }
        repeat(90) { FrameMeter.add("Live", 10_000_000) }
        repeat(10) { FrameMeter.add("Live", 80_000_000) }
        repeat(5) { FrameMeter.add("Guide", 90_000_000) }
        assertEquals(listOf(FrameMeter.Page("Live", 100, 10, 80), FrameMeter.Page("Home", 100, 0, 10)), FrameMeter.report())
        assertEquals(listOf(90, 100), FrameMeter.report().map { it.smooth })
        FrameMeter.clear()
        assertEquals(emptyList<FrameMeter.Page>(), FrameMeter.report())
    }
}
