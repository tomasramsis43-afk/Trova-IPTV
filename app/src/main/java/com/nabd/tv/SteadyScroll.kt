package com.nabd.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * How lists and pages follow the remote on TV. Android's own rule for TV boxes slides the page on every step, to keep the
 * focused item at the same point of the screen; here nothing moves while the item is in view, and near an edge the page moves
 * just enough to show it with [margin] pixels (its caption, a part of the next item) after it.
 */
@OptIn(ExperimentalFoundationApi::class)
internal class SteadyScroll(private val margin: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
        steadyScroll(offset, size, containerSize, margin)
}

/** [SteadyScroll] on TV, the platform's own rule elsewhere. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun followRemote(d: Device): BringIntoViewSpec {
    val own = LocalBringIntoViewSpec.current
    val margin = with(LocalDensity.current) { 64.dp.toPx() }
    return remember(d.tv, own, margin) { if (d.tv) SteadyScroll(margin) else own }
}

/** Distance to scroll for an item at [offset] of [size] in a view of [container]; 0 when it is already in view. */
internal fun steadyScroll(offset: Float, size: Float, container: Float, margin: Float): Float {
    val room = margin.coerceAtMost((container - size) / 2).coerceAtLeast(0f)
    val before = offset - room                          // negative: cut at the start
    val after = offset + size + room - container        // positive: cut at the end
    return when {
        before >= 0f && after <= 0f -> 0f
        before < 0f && after > 0f -> 0f                 // larger than the view and filling it
        abs(before) < abs(after) -> before
        else -> after
    }
}

/** Size of an item under the pointer or the remote. On TV it keeps its size, the accent ring alone marks it, so the page stays still. */
@Composable
internal fun focusScale(focused: Boolean, zoom: Float, ms: Int = 150): State<Float> =
    animateFloatAsState(if (focused && !LocalDevice.current.tv) zoom else 1f, tween(ms), label = "focusScale")
