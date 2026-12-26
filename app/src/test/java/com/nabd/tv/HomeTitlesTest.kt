package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeTitlesTest {
    @Test fun providerTagsAreRemoved() {
        assertEquals("The Matrix", HomeTitles.clean("|AR| The Matrix (1999) [1080p]"))
        assertEquals("Dune", HomeTitles.clean("EN - Dune 4K HEVC"))
        assertEquals("الفيل الأزرق", HomeTitles.clean("الفيل الأزرق (2014) FHD"))
        assertEquals("From", HomeTitles.clean("AR: From_WEB-DL"))
    }

    @Test fun ordinaryNamesStayAsTheyAre() {
        for (n in listOf("1917", "Blade Runner 2049", "It: Chapter Two", "Spider-Man", "Mr. Robot", "Arcane")) assertEquals(n, HomeTitles.clean(n))
    }

    @Test fun inTheAppNotesStayAndCodesGo() {
        assertEquals("وعاد الحب", HomeTitles.inApp("وعاد الحب-CL"))
        assertEquals("Frozen (مدبلج)", HomeTitles.inApp("AR - Frozen (مدبلج) 1080p"))
        assertEquals("Naruto (Dubbed)", HomeTitles.inApp("Naruto (Dubbed) [FHD]"))
        assertEquals("Dune", HomeTitles.inApp("Dune (2021)"))
        for (n in listOf("Spider-Man", "X-MEN", "WALL-E", "الاختيار-DUB")) assertEquals(n, HomeTitles.inApp(n))
    }

    @Test fun neverEmpty() {
        assertEquals("(500)", HomeTitles.clean("(500)"))
        assertEquals("4K", HomeTitles.clean(" 4K "))
    }

    @Test fun onlyOurOwnPictureNamesAreServed() {
        assertTrue(HomeArt.validName(WatchNext.keyOf("http://img/1") + ".jpg"))
        for (n in listOf(null, "", "../shared_prefs/nabd2.xml", "nabd.db", "0123.jpg")) assertFalse(HomeArt.validName(n))
    }
}
