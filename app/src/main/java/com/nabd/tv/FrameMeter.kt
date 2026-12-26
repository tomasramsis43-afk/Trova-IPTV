package com.nabd.tv

import android.app.Activity
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window

/**
 * How smoothly the pages move on this device: every drawn frame is counted under the page it belongs to and shown in the
 * settings. Nothing is saved or sent. The player is left out, its frames say nothing about browsing.
 */
internal object FrameMeter {
    /** Frames of one page: all of them, those a viewer sees as a hitch, and the longest one. */
    data class Page(val name: String, val frames: Int, val slow: Int, val worstMs: Int) {
        val smooth: Int get() = if (frames == 0) 100 else ((frames - slow) * 100L / frames).toInt()
    }

    private const val SLOW_NS = 32_000_000L        // two frames of a 60 Hz screen
    private val pages = LinkedHashMap<String, Page>()

    fun add(page: String, ns: Long) = synchronized(pages) {
        val p = pages[page] ?: Page(page, 0, 0, 0)
        pages[page] = p.copy(frames = p.frames + 1, slow = p.slow + if (ns > SLOW_NS) 1 else 0, worstMs = maxOf(p.worstMs, (ns / 1_000_000).toInt()))
    }

    /** Pages with enough frames to judge, the least smooth first. */
    fun report(least: Int = 60): List<Page> = synchronized(pages) { pages.values.filter { it.frames >= least }.sortedBy { it.smooth } }
    fun clear() = synchronized(pages) { pages.clear() }

    /** Starts counting for [act]; [page] names what is on screen, null = not counted. Returns what stops it. */
    fun watch(act: Activity, page: () -> String?): () -> Unit {
        val thread = HandlerThread("frames").apply { start() }
        val listener = Window.OnFrameMetricsAvailableListener { _, m, _ ->
            if (m.getMetric(FrameMetrics.FIRST_DRAW_FRAME) != 1L) page()?.let { add(it, m.getMetric(FrameMetrics.TOTAL_DURATION)) }
        }
        act.window.addOnFrameMetricsAvailableListener(listener, Handler(thread.looper))
        return { runCatching { act.window.removeOnFrameMetricsAvailableListener(listener) }; thread.quitSafely() }
    }
}
