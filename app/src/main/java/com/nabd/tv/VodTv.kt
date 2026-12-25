package com.nabd.tv

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * Movies and Series on TV: the same page as the home (big picture, title, one row at a time), with trending, what you watched,
 * the latest and then a row per provider category. The arrow towards the start, on the first card, opens the categories over
 * the start of the page: choosing one opens all its titles as a grid with the panel beside it, where the Home icon leads back
 * here. The panel closes as soon as the remote leaves it. [menuOpen]: the side menu, hidden otherwise, is on screen.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TvVodPage(vm: AppViewModel, d: Device, menuOpen: Boolean) {
    val shelves = vm.vodShelves
    val kind = if (vm.tab == Tab.Movies) Kind.Movie else Kind.Series
    val contTitle = tr(if (kind == Kind.Movie) R.string.shelf_continue_movies else R.string.shelf_continue_series)
    val cont = vm.continueItems
    val rows = remember(shelves, cont, kind, contTitle) { vodRows(shelves, cont.filter { it.kind == kind }, contTitle) }
    if (rows.isEmpty()) return
    val page = vm.page(vm.tab)

    val focus = page.title ?: when (val r = rows.first()) {
        is PageRow.Titles -> r.shelf.items.first()
        is PageRow.Continue -> r.items.first().titleChannel()
        else -> return
    }
    LaunchedEffect(focus.url) { delay(280); vm.loadHomeInfo(focus) }
    // Feed the details that arrived for THIS title into the shared poster/backdrop store.
    LaunchedEffect(focus.url, vm.homeInfo) { vm.homeInfo?.takeIf { vm.homeInfoUrl == focus.url }?.let { ArtStore.put(focus, it.poster, it.backdrop) } }

    var open by remember(vm.tab) { mutableStateOf(false) }
    var onPanel by remember(vm.tab) { mutableStateOf(false) }
    val entry = remember { FocusRequester() }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val aside = if (open) d.sideList + PANEL_START else if (menuOpen) RAIL_W else 0.dp
    val shift = animateFloatAsState(with(LocalDensity.current) { aside.toPx() } * if (rtl) -1 else 1, tween(180), label = "vodShift")
    BackHandler(enabled = open) { if (!vm.enterContent()) open = false }
    LaunchedEffect(open) {
        if (!open) return@LaunchedEffect
        repeat(20) {
            withFrameNanos { }
            if (onPanel) return@LaunchedEffect
            runCatching { entry.requestFocus() }
        }
        if (!onPanel) { open = false; vm.enterContent() }
    }

    Box(Modifier.fillMaxSize()) {
        TvHome(vm, d, focus, 0.dp, shift = { shift.value }) { m -> OneRowPage(vm, d, rows, page, m) { g -> vm.openVodGrid(g) } }
        if (open) {
            val toContent = if (rtl) FocusDirection.Left else FocusDirection.Right
            GroupPanel(
                vm, d, shown = 0,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = PANEL_START, top = 18.dp, bottom = 24.dp).width(d.sideList).fillMaxHeight()
                    .onFocusChanged { if (it.hasFocus) onPanel = true else if (onPanel) { onPanel = false; open = false } }
                    .focusProperties { exit = { dir -> if (dir == toContent) vm.contentEntry() ?: FocusRequester.Default else FocusRequester.Default } }
                    .focusGroup(),
                current = GROUP_HOME, entry = entry
            ) { g -> if (g == GROUP_HOME) vm.enterContent() else vm.openVodGrid(g) }
        }
        // Thin strip between the page and the side menu: the arrow lands here when there is no card left on that side.
        // Focus that Android drops here by itself (a card was removed, a dialog closed) goes back to the page.
        Box(
            Modifier.align(Alignment.CenterStart).width(2.dp).fillMaxHeight()
                .onFocusChanged {
                    if (!it.isFocused) return@onFocusChanged
                    if (FocusRules.menuAskedFor(vm.lastKey, android.os.SystemClock.uptimeMillis() - vm.lastKeyAt, rtl)) open = true
                    else vm.enterContent()
                }
                .focusable(enabled = !onPanel)
        )
    }
}

private val PANEL_START = 16.dp

/** Continue watching goes right after the trending row (first when there is none). */
internal fun vodRows(shelves: List<Shelf>, cont: List<ContinueItem>, contTitle: String): List<PageRow> {
    if (shelves.isEmpty()) return emptyList()
    val top = shelves.takeWhile { it.ranked }
    return top.map { PageRow.Titles(it) } +
        (if (cont.isEmpty()) emptyList() else listOf(PageRow.Continue(contTitle, cont))) +
        shelves.drop(top.size).map { PageRow.Titles(it) }
}
