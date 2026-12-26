package com.nabd.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** Width of the side menu (icons only). The page content is inset by this much. */
internal val RAIL_W: Dp = 76.dp
private const val RAIL_PAD_V = 24
private const val RAIL_GAP = 4
private const val CAPSULE_PAD = 6

private fun tabIcon(t: Tab): Ic = when (t) {
    Tab.Home -> Ic.Home
    Tab.Live -> Ic.Live
    Tab.Movies -> Ic.Movies
    Tab.Series -> Ic.Series
    Tab.Guide -> Ic.Guide
    Tab.Recordings, Tab.Downloads -> Ic.Library
}

/**
 * Optional TV navigation on the start edge instead of the tab bar on top: glass capsules of icons, the Google account and search above, the sections in
 * the middle, refresh and settings below. Recordings and downloads share one entry (see [LibraryTab]). It never covers
 * the page. When [tucked] it waits outside the edge and slides in while the viewer is on it ([onOpen]). The remote gets onto it only with the arrow; focus that lands here by itself, after a card was removed or a dialog closed, is sent back to the page ([enterPage] is the fallback for pages without cards). The arrow towards the page, Back and
 * choosing an entry leave it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun SideRail(vm: AppViewModel, onSearch: () -> Unit, overArt: Boolean, enterPage: () -> Unit, modifier: Modifier = Modifier, tucked: Boolean = false, onOpen: (Boolean) -> Unit = {}) {
    val tabs = visibleTabs(vm).filter { it !in MoreTabs }
    val reqs = remember { Tab.entries.associateWith { FocusRequester() } }
    val libraryReq = remember { FocusRequester() }
    val inLibrary = vm.tab in MoreTabs
    var libraryTab by remember { mutableStateOf(Tab.Downloads) }      // the library opens on the part used last
    LaunchedEffect(vm.tab) { if (vm.tab in MoreTabs) libraryTab = vm.tab }
    var hasFocus by remember { mutableStateOf(false) }
    var askedFor by remember { mutableStateOf(false) }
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
    BackHandler(enabled = hasFocus && askedFor) { askedFor = false }
    val leave = { askedFor = false }            // the effect above then moves the remote to the page
    val open = hasFocus && askedFor
    LaunchedEffect(open) { onOpen(open) }
    val out by animateDpAsState(if (tucked && !open) RAIL_W else 0.dp, tween(180), label = "railOut")
    // Full-size buttons; only when every entry is on and the screen is short do they shrink, just enough to fit.
    val profiles = vm.profileList.size > 1
    val entries = tabs.size + 4 + (if (profiles) 1 else 0) + (if (vm.account != null) 1 else 0)
    val spare = 2 * RAIL_PAD_V + 6 * CAPSULE_PAD + RAIL_GAP * (tabs.size + 3) + 16
    val item = ((LocalDevice.current.heightDp - spare) / entries.toFloat()).coerceIn(30f, 40f).dp
    Box(modifier) {
        Column(
            Modifier.offset { IntOffset(-out.roundToPx(), 0) }.width(RAIL_W).fillMaxHeight()
                .background(if (overArt) Color.Transparent else Bg)
                .onFocusChanged {
                    if (it.hasFocus && !hasFocus) askedFor = FocusRules.menuAskedFor(vm.lastKey, android.os.SystemClock.uptimeMillis() - vm.lastKeyAt, rtl)
                    hasFocus = it.hasFocus
                }
                .onPreviewKeyEvent {
                    if (it.type == KeyEventType.KeyDown) askedFor = FocusRules.menuOpenAfterKey(it.nativeKeyEvent.keyCode, askedFor, rtl)
                    false
                }
                .focusProperties {
                    enter = { if (vm.tab in MoreTabs) libraryReq else reqs[vm.tab] ?: FocusRequester.Default }
                    exit = { dir -> if (dir == toContent) vm.contentEntry() ?: FocusRequester.Default else FocusRequester.Default }
                }
                .focusGroup()
                .padding(vertical = RAIL_PAD_V.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Capsule {
                if (vm.account != null) AccountItem(item) { vm.openSettings(SettingsPage.Account) }
                RailItem(Ic.Search, tr(R.string.rail_search), selected = false, size = item) { onSearch() }
            }
            Capsule {
                tabs.forEach { t ->
                    RailItem(tabIcon(t), tr(t.labelRes), selected = vm.tab == t, size = item, requester = reqs.getValue(t)) { leave(); vm.selectTab(t) }
                }
                RailItem(Ic.Library, tr(R.string.rail_library), selected = inLibrary, size = item, requester = libraryReq) { leave(); vm.selectTab(libraryTab) }
            }
            Capsule {
                RailItem(Ic.Refresh, tr(R.string.nav_reload), selected = false, size = item) { leave(); if (!vm.loading) vm.refreshAccount() }
                if (profiles) RailItem(Ic.User, tr(R.string.rail_profiles), selected = false, size = item) { vm.openProfiles() }
                RailItem(Ic.Settings, tr(R.string.rail_settings), selected = false, size = item) { vm.openSettings() }
            }
        }
    }
}

/** Glass surface of the side menu and the category panel; the darker layer keeps what is on it readable over bright artwork. */
internal fun Modifier.glassCapsule(shape: Shape): Modifier =
    if (Ui.dark) clip(shape).background(Bg.copy(alpha = 0.55f)).background(Ink.copy(alpha = 0.10f)).border(1.dp, Ink.copy(alpha = 0.18f), shape)
    else clip(shape).background(Color.White.copy(alpha = 0.90f)).border(1.dp, Ink.copy(alpha = 0.12f), shape)

/** Rounded glass strip that holds one group of buttons. */
@Composable
private fun Capsule(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(50)
    Column(
        Modifier.glassCapsule(shape).padding(CAPSULE_PAD.dp),
        verticalArrangement = Arrangement.spacedBy(RAIL_GAP.dp),
        content = content
    )
}

/** The picture of the signed-in Google account (its first letter until it loads, or when it has none); opens the account settings. */
@Composable
private fun AccountItem(size: Dp, onClick: () -> Unit) {
    val user = GoogleAuth.user() ?: return
    val name = user.displayName?.takeIf { it.isNotBlank() } ?: user.email.orEmpty()
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier.size(size)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Ink else Color.Transparent)      // seen as a light ring around the picture
            .semantics { contentDescription = name }
            .clickable(onClick = onClick)
            .padding(3.dp)
            .clip(CircleShape)
            .background(Accent),
        contentAlignment = Alignment.Center
    ) {
        Text(name.take(1).uppercase(), color = OnAccent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        user.photoUrl?.let {
            AsyncImage(model = it.toString(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun RailItem(
    ic: Ic, label: String, selected: Boolean, size: Dp,
    requester: FocusRequester? = null, onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val tint = when {
        focused -> Bg          // solid light circle with a dark icon: unmistakable from the sofa
        selected -> Ambient.accent
        else -> TextSecondary
    }
    Box(
        Modifier.size(size)
            .then(if (requester != null) Modifier.focusRequester(requester) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(CircleShape)
            .background(if (focused) Ink else if (selected) Ambient.accent.copy(alpha = 0.20f) else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { NIcon(ic, tint, 21.dp) }
}
