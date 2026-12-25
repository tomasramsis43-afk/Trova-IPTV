package com.nabd.tv

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text

/**
 * "Continue watching": landscape cards. A series shows its CURRENT EPISODE (that episode's own image, S/E badge,
 * episode title) — never the series poster — and can be moved to the next / previous episode with the arrows
 * (touch) or the long-press menu (TV remote). Movies show their backdrop (poster as a fallback).
 */
@Composable
fun ContinueRow(vm: AppViewModel, d: Device, title: String, items: List<ContinueItem>, start: Dp, end: Dp, modifier: Modifier = Modifier, cardWidth: Dp? = null, onFocused: (String) -> Unit = {}) {
    if (items.isEmpty()) return
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(start = start, end = end, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title, fontSize = if (d.tv) 19.sp else 15.sp, fontWeight = FontWeight.Bold, color = Ink,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            if (!d.tv) Text("${items.size}", fontSize = 12.sp, color = TextMuted)
        }
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(d.gap),
            contentPadding = PaddingValues(start = start, end = end, top = 4.dp, bottom = 6.dp)
        ) {
            itemsIndexed(items, key = { _, it -> it.key }) { i, it ->
                ContinueCard(vm, d, it, Modifier.width(cardWidth ?: (d.shelfPoster * 1.5f)), { contBeside(items, i) }, onFocused)
            }
        }
    }
}

/** Continue watching as the rows shown on Home: series and movies apart, a row only when it has something in it. */
@Composable
internal fun continueRows(items: List<ContinueItem>): List<Pair<String, List<ContinueItem>>> {
    val series = tr(R.string.shelf_continue_series)
    val movies = tr(R.string.shelf_continue_movies)
    return remember(items, series, movies) {
        val (s, m) = items.partition { it.kind == Kind.Series }
        listOf(series to s, movies to m).filter { it.second.isNotEmpty() }
    }
}

/** The movie or series itself (not the episode) behind a Continue watching entry. */
internal fun ContinueItem.titleChannel(): Channel = if (seriesUrl != null) Channel(-1, title, seriesUrl, poster, group) else play

/** Focus key of a Continue watching card, and the keys of the cards beside card [i]. */
internal fun contKey(item: ContinueItem) = "cont|" + item.key
internal fun contBeside(items: List<ContinueItem>, i: Int) = FocusRules.neighbours(i, items.size) { contKey(items[it]) }

/**
 * One unfinished title: its artwork and a progress line, nothing drawn over the picture. On TV the name and the episode
 * show under the card the remote is on; on touch screens they are always there.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ContinueCard(
    vm: AppViewModel, d: Device, item: ContinueItem, modifier: Modifier = Modifier,
    beside: () -> List<String> = { emptyList() }, onFocused: (String) -> Unit = {}
) {
    val shape = RoundedCornerShape(Radius.poster)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The title's own wide artwork (movie or series), same shape for both: never an episode still.
    val artCh = remember(item.key) { item.titleChannel() }
    val key = contKey(item)
    val fr = rememberCardFocus(vm, key)
    var focused by remember { mutableStateOf(false) }
    val sc by animateFloatAsState(if (focused) 1.08f else 1f, tween(150), label = "contZoom")
    val sub = listOf(item.badge, item.subtitle).filter { it.isNotEmpty() }.joinToString("  ·  ")
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).scale(sc)
                .focusRequester(fr)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) { vm.cardFocused(key, beside()); onFocused(key) } else vm.cardLeft(key)
                }
                .clip(shape).background(SurfHigh)
                .semantics(mergeDescendants = true) { contentDescription = if (sub.isEmpty()) item.title else item.title + ", " + sub }
                .remoteLongPress { vm.continueMenu(item) }
                .combinedClickable(onClick = { vm.playContinue(item) }, onLongClick = { vm.continueMenu(item) }, role = Role.Button)
        ) {
            AdaptiveArtImage(vm, artCh, landscape = true, cropFallback = true, modifier = Modifier.fillMaxSize())
            if (item.progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x99000000))) {
                Box(Modifier.fillMaxWidth(item.progress.coerceIn(0f, 1f)).height(4.dp).background(Color.White))
            }
            if (!d.tv && item.seriesUrl != null) {
                StepButton(if (rtl) "\u203A" else "\u2039", Modifier.align(Alignment.CenterStart)) { vm.continueStep(item, -1) }
                StepButton(if (rtl) "\u2039" else "\u203A", Modifier.align(Alignment.CenterEnd)) { vm.continueStep(item, 1) }
            }
            if (focused) Box(Modifier.matchParentSize().border(FocusRing, Accent, shape))
        }
        CardCaption(item.title, sub, visible = focused || !d.tv)
    }
}

@Composable
private fun StepButton(glyph: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.padding(4.dp).size(34.dp).clip(CircleShape).background(Scrim.copy(alpha = 0.65f)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(glyph, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold) }
}
