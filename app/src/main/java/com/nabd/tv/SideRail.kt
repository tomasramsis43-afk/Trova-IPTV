package com.nabd.tv

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay

/** Width of the collapsed side menu (icons only). The page content is inset by this much; the expanded menu draws over it. */
internal val RAIL_W: Dp = 76.dp
private val RAIL_OPEN_W: Dp = 220.dp

private fun tabIcon(t: Tab): Ic = when (t) {
    Tab.Home -> Ic.Home
    Tab.Live -> Ic.Live
    Tab.Movies -> Ic.Movies
    Tab.Series -> Ic.Series
    Tab.Guide -> Ic.Guide
    Tab.Recordings -> Ic.Rec
    Tab.Downloads -> Ic.Download
}

/**
 * Optional TV navigation: a vertical menu on the start edge instead of the tab bar on top. Icons only while the remote is
 * on the page. It opens over the content (nothing is pushed around) only when the viewer moves onto it with the arrow;
 * focus that lands here by itself, after a card was removed or a dialog closed, is sent back to the page ([enterPage] is
 * the fallback for pages without cards) and the menu stays closed.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
internal fun SideRail(vm: AppViewModel, onSearch: () -> Unit, overArt: Boolean, enterPage: () -> Unit, modifier: Modifier = Modifier) {
    val tabs = visibleTabs(vm)
    val reqs = remember { Tab.entries.associateWith { FocusRequester() } }
    var hasFocus by remember { mutableStateOf(false) }
    var askedFor by remember { mutableStateOf(false) }
    val expanded = hasFocus && askedFor
    val w by animateDpAsState(if (expanded) RAIL_OPEN_W else RAIL_W, tween(170), label = "railW")
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val toContent = if (rtl) FocusDirection.Left else FocusDirection.Right
    LaunchedEffect(hasFocus, askedFor) {
        if (!hasFocus || askedFor) return@LaunchedEffect
        repeat(60) { n ->                       // stops as soon as the focus leaves the menu
            vm.enterContent()
            delay(if (n < 10) 40L else 250L)
            if (n == 5) enterPage()
        }
    }
    val many = tabs.size > 5                    // every section on: tighter rows, so the menu still fits a 540dp screen
    val rowH = if (many) 42.dp else 48.dp
    Box(modifier.fillMaxSize().drawBehind { if (expanded) drawRect(Color.Black.copy(alpha = 0.5f)) }) {
        Column(
            Modifier.width(w).fillMaxHeight()
                .background(if (expanded) Surf else if (overArt) Color.Transparent else Bg)
                .onFocusChanged {
                    if (it.hasFocus && !hasFocus) askedFor = FocusRules.menuAskedFor(vm.lastKey, android.os.SystemClock.uptimeMillis() - vm.lastKeyAt, rtl)
                    hasFocus = it.hasFocus
                }
                .onPreviewKeyEvent { if (it.type == KeyEventType.KeyDown) askedFor = true; false }   // pressing keys on the menu is using it
                .focusProperties {
                    enter = { reqs[vm.tab] ?: FocusRequester.Default }
                    exit = { dir -> if (dir == toContent) vm.contentEntry() ?: FocusRequester.Default else FocusRequester.Default }
                }
                .focusGroup()
                .padding(horizontal = 10.dp, vertical = if (many) 14.dp else 22.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            RailItem(Ic.Search, tr(R.string.rail_search), selected = false, expanded = expanded, height = rowH) { onSearch() }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                tabs.forEach { t ->
                    RailItem(tabIcon(t), tr(t.labelRes), selected = vm.tab == t, expanded = expanded, height = rowH, requester = reqs.getValue(t)) { vm.selectTab(t) }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RailItem(Ic.Refresh, tr(R.string.rail_refresh), selected = false, expanded = expanded, height = rowH) { vm.refresh() }
                if (vm.profileList.size > 1) RailItem(Ic.User, tr(R.string.rail_profiles), selected = false, expanded = expanded, height = rowH) { vm.openProfiles() }
                RailItem(Ic.Settings, tr(R.string.rail_settings), selected = false, expanded = expanded, height = rowH) { vm.openSettings() }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun RailItem(
    ic: Ic, label: String, selected: Boolean, expanded: Boolean, height: Dp,
    requester: FocusRequester? = null, onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val tint = when {
        focused -> Bg          // solid light row with dark text: unmistakable from the sofa
        selected -> Accent
        else -> TextSecondary
    }
    Row(
        Modifier.fillMaxWidth().height(height)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Ink else if (selected) Accent.copy(alpha = 0.16f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        NIcon(ic, tint, 24.dp)
        if (expanded) {
            Spacer(Modifier.width(14.dp))
            Text(
                label, fontSize = 16.sp, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium,
                color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

