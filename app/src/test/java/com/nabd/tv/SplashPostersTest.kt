package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Test

class SplashPostersTest {
    private fun ch(n: Int, kind: String, logo: String? = "http://img/$kind$n", group: String = "g") =
        Channel(n, "$kind$n", "http://s/$kind$n", logo, group, added = n.toLong())

    @Test fun newestFirstMoviesAndSeriesInTurn() {
        val l = SplashPosters.pick((1..3).map { ch(it, "m") }, (1..2).map { ch(it, "s") }) { true }
        assertEquals(listOf("m3", "s2", "m2", "s1", "m1").map { "http://img/$it" }, l)
    }

    @Test fun refusedTitlesAndMissingPicturesAreLeftOut() {
        val l = SplashPosters.pick(listOf(ch(1, "m"), ch(2, "m", group = "locked"), ch(3, "m", logo = null), ch(4, "m", logo = "")), emptyList()) { it.group != "locked" }
        assertEquals(listOf("http://img/m1"), l)
    }

    @Test fun neverMoreThanTheWallHolds() {
        assertEquals(SplashPosters.COUNT, SplashPosters.pick((1..90).map { ch(it, "m") }, (1..90).map { ch(it, "s") }) { true }.size)
    }
}
