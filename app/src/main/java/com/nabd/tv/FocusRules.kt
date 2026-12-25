package com.nabd.tv

import android.view.KeyEvent

/** Pure rules for where the remote's focus may go; kept free of Compose so they can be unit-tested on the JVM. */
object FocusRules {
    /** How long after a key press a focus change still counts as caused by it. */
    const val KEY_WINDOW_MS = 400L

    /**
     * The viewer is on the side menu only when they moved onto it: the last key was the arrow pointing at the menu, just now.
     * When a card disappears or a dialog closes, Android hands the focus to whatever it finds first, often the menu;
     * that is not the viewer asking for it.
     */
    fun menuAskedFor(lastKey: Int, ageMs: Long, rtl: Boolean): Boolean {
        val toMenu = if (rtl) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
        return lastKey == toMenu && ageMs in 0..KEY_WINDOW_MS
    }

    /** Whether the viewer is still using the side menu after [key] was pressed on it. Back keeps the state: its own handler leaves the menu. */
    fun menuOpenAfterKey(key: Int, open: Boolean, rtl: Boolean): Boolean = when (key) {
        if (rtl) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT -> false
        KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_ESCAPE -> open
        else -> true
    }

    /** Keys of the cards beside card [i] in a list of [size]: the next one first, then the previous one. */
    fun neighbours(i: Int, size: Int, key: (Int) -> String): List<String> =
        listOf(i + 1, i - 1).filter { it in 0 until size }.map(key)

    /** Card to land on when entering the page: the last one used, else the one that was beside it, else the first of the page. */
    fun entry(last: String?, beside: List<String>, first: String?, onScreen: (String) -> Boolean): String? =
        (listOf(last) + beside + first).firstOrNull { it != null && onScreen(it) }
}
