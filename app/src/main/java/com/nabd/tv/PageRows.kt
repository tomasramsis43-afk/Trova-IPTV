package com.nabd.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/** One row of a TV page that shows a single row at a time. [key] tells it apart while rows come and go around it. */
internal sealed class PageRow(val key: String) {
    class Continue(val title: String, val items: List<ContinueItem>) : PageRow("continue|$title")
    class Today(val matches: List<Matches.Match>) : PageRow("matches")
    class Titles(val shelf: Shelf) : PageRow("titles|" + shelf.id)
    class Soon(val title: String, val items: List<UpcomingItem>) : PageRow("soon|$title")
}

/** Where the viewer is on such a page. */
internal class PageRows {
    /** Row the viewer went to, by key; null = the first row, whichever that is. */
    var key by mutableStateOf<String?>(null)
        private set
    private var index = 0
    /** Title under the remote (or put on screen by the rotation); the big picture follows it. */
    var title by mutableStateOf<Channel?>(null)
    /** Set together with the row when the remote must land on it once it is on screen. */
    @JvmField var takeFocus = false

    /** Position of the row in [keys]. A row that went away leaves the viewer at the same height of the page. */
    fun indexIn(keys: List<String>): Int {
        if (key == null || keys.isEmpty()) return 0
        val i = keys.indexOf(key)
        return if (i >= 0) i.also { index = it } else index.coerceIn(0, keys.lastIndex)
    }

    /** Counts fresh starts, so the page on screen picks up the row positions that were cleared with it. */
    var visit by mutableIntStateOf(0)
        private set

    /** A fresh start on the first card of the first row. */
    fun reset() { index = 0; key = null; title = null; takeFocus = false; visit++ }

    fun goTo(keys: List<String>, i: Int) {
        index = i; takeFocus = true
        key = if (i == 0) null else keys[i]
    }
}

/**
 * TV pages with one row at a time. The title area stays where it is; under it only ONE row is on screen,
 * nothing of the next one. Down / Up on the remote fade the row out and the next / previous one in
 * (continue watching, trending movies, trending series, ...). Up on the first row falls through to the poster and the
 * header as before; Down on the last row does nothing. The row you were on (and the card in it) is remembered when you
 * open a title and come back. A row of a whole category ends with a card that opens all of it ([onSeeAll]).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun OneRowPage(vm: AppViewModel, d: Device, rows: List<PageRow>, page: PageRows, modifier: Modifier, onSeeAll: (String) -> Unit = {}) {
    if (rows.isEmpty()) return
    val edge = edgePad(d)
    val keys = rows.map { it.key }
    val idx = page.indexIn(keys)
    val target = rows[idx].key
    val lastKey = remember(page) { HashMap<String, String>() }
    var shownKey by remember(page) { mutableStateOf(target) }       // the row on screen (changes only while it is faded out)
    val shown = rows.firstOrNull { it.key == shownKey } ?: rows[idx]
    fun firstKeyOf(r: PageRow): String? = (r as? PageRow.Titles)?.shelf?.let { sh -> sh.items.firstOrNull()?.let { sh.id + "|" + it.url + it.id } }

    val rowFocus = remember { FocusRequester() }
    val fade = remember { Animatable(1f) }

    // Entry point for "go to the content" from the header / after returning from a title.
    SideEffect { vm.firstKey = firstKeyOf(shown) ?: "home-row" }
    DisposableEffect(Unit) {
        vm.cardFocus["home-row"] = rowFocus
        onDispose { if (vm.cardFocus["home-row"] === rowFocus) vm.cardFocus.remove("home-row") }
    }

    LaunchedEffect(target) {
        if (shownKey != target) {
            fade.animateTo(0f, tween(110))
            shownKey = target
        }
        if (page.takeFocus) {
            page.takeFocus = false
            // The new row is composed after the swap: take focus as soon as one of its cards exists.
            for (attempt in 0 until 12) {
                delay(35)
                val fr = lastKey[target]?.let { vm.cardFocus[it] } ?: firstKeyOf(rows[idx])?.let { vm.cardFocus[it] } ?: rowFocus
                if (runCatching { fr.requestFocus(); true }.getOrDefault(false)) break
            }
        }
        fade.animateTo(1f, tween(140))
    }

    BoxWithConstraints(
        modifier.focusRequester(rowFocus).focusGroup().onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val held = e.nativeKeyEvent.repeatCount > 0     // holding the key does not race through all the rows
            when (e.key) {
                Key.DirectionDown -> { if (!held && idx < rows.lastIndex) page.goTo(keys, idx + 1); true }
                Key.DirectionUp -> if (idx > 0) { if (!held) page.goTo(keys, idx - 1); true } else false
                else -> false
            }
        }
    ) {
        // Card width from the height that is really left (row title + caption + padding ~ 101dp).
        val cardW = ((maxHeight - 101.dp) * (16f / 9f)).coerceIn(120.dp, d.shelfPoster * 2.6f)
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = fade.value }.padding(top = 8.dp)) {
            when (shown) {
                is PageRow.Soon -> UpcomingRow(vm, d, shown.title, shown.items, edge.start, edge.end, cardW)
                is PageRow.Today -> MatchesRow(vm, d, shown.matches, edge.start, edge.end, cardW)
                // key: each row keeps its own scroll position instead of inheriting the other one's.
                is PageRow.Continue -> key(shown.key) {
                    ContinueRow(vm, d, shown.title, shown.items, edge.start, edge.end, cardWidth = cardW) { k ->
                        lastKey[shown.key] = k
                        shown.items.firstOrNull { contKey(it) == k }?.let { page.title = it.titleChannel() }
                    }
                }
                is PageRow.Titles -> {
                    val shelf = shown.shelf
                    Text(
                        shelf.title, fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth().padding(start = edge.start, end = edge.end, bottom = 2.dp)
                    )
                    val rowState = remember(page.visit, shelf.id) { vm.listState("row:" + shelf.id) }
                    LazyRow(
                        state = rowState,
                        horizontalArrangement = Arrangement.spacedBy(d.gap),
                        contentPadding = PaddingValues(start = edge.start, end = edge.end, top = 4.dp, bottom = 4.dp)
                    ) {
                        itemsIndexed(shelf.items) { i, c -> HomeCard(vm, d, page, shelf, c, i, cardW) { k -> lastKey[shown.key] = k } }
                        shelf.group?.let { g -> item { SeeAllCard(vm, shelf, cardW, { k -> lastKey[shown.key] = k }) { onSeeAll(g) } } }
                    }
                    WarmAhead(vm, rowState, shelf.items, landscape = !d.portrait, thumb = !d.tv)
                }
            }
        }
    }
}

/** Last card of a category row: opens every title of the category. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SeeAllCard(vm: AppViewModel, shelf: Shelf, width: Dp, onFocused: (String) -> Unit, onClick: () -> Unit) {
    val key = shelf.id + "|see-all"
    val fr = rememberCardFocus(vm, key)
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(Radius.poster)
    Box(
        Modifier.width(width).aspectRatio(16f / 9f).focusRequester(fr)
            .onFocusChanged {
                focused = it.isFocused
                if (it.isFocused) { vm.cardFocused(key, listOfNotNull(shelf.items.lastOrNull()?.let { c -> shelf.id + "|" + c.url + c.id })); onFocused(key) }
                else vm.cardLeft(key)
            }
            .glass(shape, focused = focused)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            NIcon(Ic.Grid, if (focused) Accent else Ink, 28.dp)
            Text(tr(R.string.see_all), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink, maxLines = 1)
            if (shelf.total > 0) Text("${shelf.total}", fontSize = 13.sp, color = TextSecondary, maxLines = 1)
        }
    }
}
