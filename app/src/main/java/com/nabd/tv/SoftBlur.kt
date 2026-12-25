package com.nabd.tv

import android.graphics.Bitmap
import coil.size.Size
import coil.transform.Transformation

/**
 * Soft blur for full-screen backgrounds that works on every Android version (the system blur needs Android 12) and costs almost
 * nothing: the picture is shrunk to a few dozen pixels, smoothed, and the screen stretches it back.
 */
internal object SoftBlur : Transformation {
    override val cacheKey = "soft-blur-1"

    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        val w = 64
        val h = (w * input.height / input.width.coerceAtLeast(1)).coerceIn(1, 128)
        val small = Bitmap.createScaledBitmap(input, w, h, true)
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        return Bitmap.createBitmap(boxBlur(boxBlur(px, w, h, 3), w, h, 3), w, h, Bitmap.Config.ARGB_8888)
    }
}

/** One box blur of opaque ARGB pixels, across and then down; the edges repeat their last pixel. */
internal fun boxBlur(src: IntArray, w: Int, h: Int, radius: Int): IntArray {
    fun pass(from: IntArray, across: Boolean) = IntArray(from.size) { i ->
        val x = i % w; val y = i / w
        var r = 0; var g = 0; var b = 0
        for (d in -radius..radius) {
            val p = if (across) from[y * w + (x + d).coerceIn(0, w - 1)] else from[(y + d).coerceIn(0, h - 1) * w + x]
            r += p shr 16 and 0xFF; g += p shr 8 and 0xFF; b += p and 0xFF
        }
        val n = 2 * radius + 1
        (0xFF shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
    }
    return pass(pass(src, true), false)
}
