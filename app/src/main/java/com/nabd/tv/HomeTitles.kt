package com.nabd.tv

/** What may be shown outside the app (TV home screen, phone widget), and how its name is written there. */
object HomeTitles {
    /** Hidden, over-age and PIN-locked titles stay inside the app, even while they are unlocked in it. */
    fun allowed(store: Store): (Channel) -> Boolean {
        val parental = Parental(store)   // a fresh, locked instance: an unlocked session never leaks out
        val hidden = store.hiddenChannels
        val locked = if (store.hasPin) store.lockedGroups else emptySet()
        return { c -> c.url !in hidden && c.group !in locked && parental.visible(c) }
    }

    private val BRACKETS = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\}|\\|[^|]{1,14}\\|")
    private val PREFIX = Regex("^\\s*(AR|EN|FR|DE|TR|NL|ES|PT|PL|KU|VO|VOSTFR|4K)\\s*[-:|]\\s*(?=\\S)")
    private val QUALITY = Regex("(?i)(?<![\\p{L}\\d])(2160p|1080p|720p|480p|4k|uhd|fhd|hdr10|hdr|hd|web[- ]?dl|webrip|blu-?ray|brrip|hdrip|hdcam|x264|x265|h264|h265|hevc|10bit)(?![\\p{L}\\d])")
    /** A two or three letter provider code stuck to the end of an Arabic name ("-CL"). DUB and SUB say something, they stay. */
    private val TAIL = Regex("(?<=[\\u0600-\\u06FF])\\s*[-_|]\\s*(?!DUB|SUB)[A-Z]{2,3}\\s*$")
    /** Notes worth keeping in the app: anything in Arabic (dubbed, part two), and the same in English. */
    private val NOTE = Regex("(?i)[\\u0600-\\u06FF]|\\b(dub|dubbed|sub|subbed|part|season|vol|extended|uncut)\\b")
    private val SPACES = Regex("[_\\s]+")

    /** Provider name without language prefix, brackets and quality tags; the name as it is when nothing would be left. */
    fun clean(raw: String): String {
        return tidy(raw, raw.replace(BRACKETS, " "))
    }

    /** The same inside the app, where notes that tell two entries apart stay. */
    fun inApp(raw: String): String = tidy(raw, raw.replace(BRACKETS) { m -> if (NOTE.containsMatchIn(m.value)) m.value else " " })

    private fun tidy(raw: String, name: String): String {
        val s = name.replace(PREFIX, "").replace(QUALITY, " ").replace(TAIL, "").replace(SPACES, " ").trim(' ', '-', '|', ':', '·')
        return if (s.any { it.isLetterOrDigit() }) s else raw.trim()
    }
}
