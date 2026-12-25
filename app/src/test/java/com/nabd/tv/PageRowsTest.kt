package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PageRowsTest {
    @Test fun firstRowStaysFirstWhenANewOneAppearsAboveIt() {
        val p = PageRows()
        p.goTo(listOf("a", "b"), 0)
        assertNull(p.key)
        assertEquals(0, p.indexIn(listOf("new", "a", "b")))
    }

    @Test fun theViewerStaysOnTheSameRow() {
        val p = PageRows()
        p.goTo(listOf("a", "b", "c"), 1)
        assertEquals(2, p.indexIn(listOf("new", "a", "b", "c")))
        assertEquals(0, p.indexIn(listOf("b", "c")))
    }

    @Test fun aRowThatWentAwayLeavesTheViewerAtItsHeight() {
        val p = PageRows()
        p.goTo(listOf("a", "b", "c"), 2)
        assertEquals(1, p.indexIn(listOf("a", "b")))
        assertEquals(0, p.indexIn(emptyList()))
    }

    @Test fun continueWatchingComesAfterTrending() {
        val ch = Channel(1, "x", "u", null, "g")
        val trend = Shelf("t", listOf(ch), ranked = true)
        val cat = Shelf("c", listOf(ch), group = "g", scope = "Movies|")
        val item = ContinueItem("k", Kind.Movie, "x", "", "", null, 0.5f, ch, null, "u", 0, 0, "g", 0L, null)
        assertEquals(listOf("titles|t", "continue|c", "titles|Movies|g"), vodRows(listOf(trend, cat), listOf(item), "c").map { it.key })
        assertEquals(listOf("titles|t", "titles|Movies|g"), vodRows(listOf(trend, cat), emptyList(), "c").map { it.key })
    }

    @Test fun categoriesWithTheSameCleanNameAreDifferentRows() {
        val a = Shelf("Drama", emptyList(), group = "AR| Drama")
        val b = Shelf("Drama", emptyList(), group = "EN| Drama")
        assertEquals(2, setOf(PageRow.Titles(a).key, PageRow.Titles(b).key).size)
    }
}
