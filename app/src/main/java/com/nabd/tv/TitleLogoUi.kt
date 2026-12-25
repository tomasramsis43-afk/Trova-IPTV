package com.nabd.tv

import android.annotation.SuppressLint
import android.graphics.BitmapFactory

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Verified official logo for a title, or null while loading / when none exists. */
@SuppressLint("ProduceStateDoesNotAssignValue") // Explicit this.value assignment is not detected by this lint check.
@Composable
fun rememberTitleLogo(title: String, kind: Kind, year: Int? = null): File? {
    if (kind == Kind.Live) return null
    val st = produceState(initialValue = Logos.cached(title, kind, year), title, kind, year) {
        this.value = Logos.get(title, kind, year)
    }
    return st.value
}

/** Same lookup, plus whether it has finished (a logo, or a definite "none"), so callers can wait instead of flashing a fallback. */
@SuppressLint("ProduceStateDoesNotAssignValue") // Explicit this.value assignment is not detected by this lint check.
@Composable
fun rememberTitleLogoState(title: String, kind: Kind, year: Int? = null): Pair<File?, Boolean> {
    if (kind == Kind.Live) return null to true
    val first = Logos.cached(title, kind, year)
    val st = produceState(initialValue = first to (first != null), title, kind, year) {
        this.value = Logos.get(title, kind, year) to true
    }
    return st.value
}

/**
 * Shows the official logo in a [height] box, or [fallback] (the plain title in the existing text style)
 * when no verified logo exists — never an empty box or a broken image. [onLight]: it stands on a light page, so a white or
 * pale logo (most of them) is drawn in the text colour.
 */
@Composable
fun TitleLogo(
    title: String, kind: Kind, year: Int?, height: Dp, modifier: Modifier = Modifier,
    alignment: Alignment = Alignment.CenterStart, onLight: Boolean = false, fallback: @Composable () -> Unit
) {
    val (f, settled) = rememberTitleLogoState(title, kind, year)
    var failed by remember(f) { mutableStateOf(false) }
    // While the lookup is pending the slot stays empty (no title text that is then swapped for the logo); after 2 s the plain title is used.
    var gaveUp by remember(title) { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(title) { kotlinx.coroutines.delay(2000); gaveUp = true }
    if (!settled && !gaveUp) { Box(modifier.fillMaxWidth().height(height)); return }
    Crossfade(targetState = f != null && !failed, animationSpec = tween(250), label = "titleLogo") { show ->
        if (show && f != null) {
            // Wide wordmarks (pixel fonts, long names) must not cover the artwork: cap the width as well as the height.
            val maxW = if (LocalDevice.current.tv) 380.dp else 280.dp
            val pale by produceState<Boolean?>(if (onLight) null else false, f, onLight) {
                value = onLight && withContext(Dispatchers.IO) { isPale(f) }
            }
            Box(modifier.widthIn(max = maxW).fillMaxWidth().height(height)) {
                AsyncImage(
                    model = f, contentDescription = title, contentScale = ContentScale.Fit, alignment = alignment,
                    colorFilter = if (pale == true) ColorFilter.tint(Ink) else null, alpha = if (pale == null) 0f else 1f,
                    onError = { failed = true }, modifier = Modifier.fillMaxSize()
                )
            }
        } else fallback()
    }
}

/** Whether the visible pixels of a logo are too light for a light page (its average brightness; false when it cannot be read). */
private fun isPale(f: File): Boolean = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(f.path, opts)
    opts.inSampleSize = (maxOf(opts.outWidth, opts.outHeight) / 120).coerceAtLeast(1)
    opts.inJustDecodeBounds = false
    val bmp = BitmapFactory.decodeFile(f.path, opts) ?: return false
    val px = IntArray(bmp.width * bmp.height).also { bmp.getPixels(it, 0, bmp.width, 0, 0, bmp.width, bmp.height) }
    isPale(px)
}.getOrDefault(false)

/**
 * Same on raw ARGB pixels (unit tested). See-through pixels do not count, and a logo with a real share of dark pixels (dark
 * letters on a light plate) is left alone: one flat colour would turn it into a solid block.
 */
internal fun isPale(argb: IntArray): Boolean {
    var sum = 0L; var n = 0; var dark = 0
    for (p in argb) if (p ushr 24 > 128) {
        val light = (299 * (p shr 16 and 0xFF) + 587 * (p shr 8 and 0xFF) + 114 * (p and 0xFF)) / 1000
        sum += light
        n++
        if (light < 90) dark++
    }
    return n > 0 && sum / n > 150 && dark * 10 < n
}
