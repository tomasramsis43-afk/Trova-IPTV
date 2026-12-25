package com.nabd.tv

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeExtraTest {
    @Test fun eachSourceFillsWhatTheOtherLacks() {
        val m = mergeExtras(
            mapOf(1 to EpisodeExtra("t1", "story"), 2 to EpisodeExtra("t2", "")),
            mapOf(1 to EpisodeExtra("m1", "english"), 2 to EpisodeExtra(null, "english"), 3 to EpisodeExtra("m3"))
        )
        assertEquals(EpisodeExtra("m1", "story"), m[1])
        assertEquals(EpisodeExtra("t2", "english"), m[2])
        assertEquals(EpisodeExtra("m3", ""), m[3])
    }

    @Test fun summariesLoseTheirTags() =
        assertEquals("Tom & Ann's \"day\" ends.", plainText("<p>Tom &amp; <b>Ann</b>&#39;s &quot;day&quot;\n ends.</p>"))

    @Test fun blurKeepsAFlatPictureAndSpreadsAPoint() {
        val flat = IntArray(15) { 0xFF204060.toInt() }
        assertArrayEquals(flat, boxBlur(flat, 5, 3, 2))
        val dot = IntArray(25) { 0xFF000000.toInt() }.also { it[12] = 0xFFFFFFFF.toInt() }
        val out = boxBlur(dot, 5, 5, 1)
        assertTrue(out[12] and 0xFF in 1..60)
        assertEquals(out[12], out[6])
        assertEquals(0xFF000000.toInt(), out[0])
    }
}
