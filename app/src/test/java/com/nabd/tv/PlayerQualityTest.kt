package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerQualityTest {
    private fun c(h: Int, br: Int = 1000, ok: Boolean = true, key: Int = h + br) = QualityCandidate(h, br, ok, key)

    @Test fun tallestFirst() {
        assertEquals(listOf(1080, 720, 360), qualityLadder(listOf(c(360), c(1080), c(720))).map { it.height })
    }

    @Test fun sameHeightKeepsHighestBitrate() {
        val l = qualityLadder(listOf(c(720, 2_000, key = 1), c(720, 3_500, key = 2), c(480, 1_200, key = 3)))
        assertEquals(listOf(720, 480), l.map { it.height })
        assertEquals(2, l.first().key)
    }

    @Test fun unsupportedAndUnknownHeightsAreDropped() {
        val l = qualityLadder(listOf(c(2160, ok = false), c(0), c(-1), c(1080)))
        assertEquals(listOf(1080), l.map { it.height })
    }

    @Test fun singleQualityStreamOffersNoChoice() {
        assertTrue(qualityLadder(listOf(c(720))).size < 2)
        assertTrue(qualityLadder(emptyList()).isEmpty())
    }

    @Test fun labelsAndBadges() {
        assertEquals("720p", qualityLabel(720))
        assertEquals("SD", qualityBadge(480))
        assertEquals("HD", qualityBadge(720))
        assertEquals("FHD", qualityBadge(1080))
        assertEquals("4K", qualityBadge(2160))
    }
}
