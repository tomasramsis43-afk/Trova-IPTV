package com.nabd.tv

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.annotation.StringRes

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Settings are split into areas, not one long list.
 *
 * TV: the areas stay on the start side and the options of the one under the remote show beside them ([TvSettings]).
 * Touch: one card per area; opening a card pushes a sub-page with only the options of that area.
 */
enum class SettingsPage(@StringRes val titleRes: Int,@StringRes val subtitleRes: Int, val icon: Ic) {
    Appearance(R.string.set_look, R.string.set_look_sub, Ic.Palette),
    Playback(R.string.set_play, R.string.set_play_sub, Ic.Play),
    Subtitles(R.string.set_subs, R.string.set_subs_sub, Ic.Subtitles),
    Account(R.string.set_server, R.string.set_server_sub, Ic.User),
    Profiles(R.string.set_people, R.string.set_people_sub, Ic.Profiles),
    Storage(R.string.set_data, R.string.set_data_sub, Ic.Storage),
    About(R.string.a_859c31b9, R.string.a_8b616260, Ic.Info);

    val title: String get() = S(titleRes)
    val subtitle: String get() = S(subtitleRes)

}

/**
 * Number of edits made on the settings screen so far. The Store is plain SharedPreferences (not observable) and every argument
 * the pages receive keeps its identity, so Compose skips them and they keep showing old values. Every page and every [Group]
 * reads this local instead: a change invalidates exactly those readers, even when their parents were skipped, and nodes and
 * focus stay where they are (no re-creation, so the TV remote keeps its place).
 */
private val LocalSettingsRev = compositionLocalOf { 0 }

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val dash = LocalDevice.current
    val s = vm.store
    var page by remember { mutableStateOf<SettingsPage?>(null) }
    var lastPage by remember { mutableStateOf<SettingsPage?>(null) }
    val reqs = remember { SettingsPage.entries.associateWith { FocusRequester() } }

    // The Store is plain SharedPreferences, not observable: the counter makes this screen
    // recompose (and re-read every value) after a change. The comparison never happens.
    var tick by remember { mutableIntStateOf(0) }
    fun upd(f: () -> Unit) { f(); tick++ }
    if (tick < 0) return

    if (dash.tv) {
        CompositionLocalProvider(LocalSettingsRev provides tick) { TvSettings(vm, s, dash, ::upd) }
        return
    }

    BackHandler { if (page != null) page = null else vm.closeSettings() }

    // Returning from a sub-page lands on the card that was opened.
    LaunchedEffect(page) {
        val target = lastPage
        if (page == null && target != null) {
            delay(70)
            runCatching { reqs[target]?.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (page == null) {
            Dashboard(
                vm, dash, reqs,
                onOpen = { p -> lastPage = p; page = p },
                onBack = { vm.closeSettings() }
            )
        } else {
            CompositionLocalProvider(LocalSettingsRev provides tick) {
                page?.let { pg -> PageView(vm, s, pg, dash, onBack = { page = null }, upd = ::upd, rev = tick) }
            }
        }
    }
}

/* ───────────────────────── TV: areas beside their options ───────────────────────── */

/**
 * Moving over an area shows its options at once; the arrow towards them goes in, and coming back always lands on the area
 * that is open. Back steps from the options to the areas, then leaves.
 */
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalComposeUiApi::class)
@Composable
private fun TvSettings(vm: AppViewModel, s: Store, d: Device, upd: (() -> Unit) -> Unit) {
    var page by rememberSaveable { mutableStateOf(vm.settingsStart ?: SettingsPage.entries.first()) }
    var inOptions by remember { mutableStateOf(false) }
    val reqs = remember { SettingsPage.entries.associateWith { FocusRequester() } }
    LaunchedEffect(Unit) { reqs.getValue(page).focusWhenReady() }
    BackHandler { if (inOptions) runCatching { reqs.getValue(page).requestFocus() } else vm.closeSettings() }

    Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 48.dp, top = 24.dp)) {
        Column(Modifier.width(250.dp).fillMaxHeight()) {
            Text(
                S(R.string.a_90b6c869), fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, color = Ink,
                modifier = Modifier.padding(start = 14.dp, bottom = 12.dp)
            )
            Column(
                Modifier.weight(1f).focusProperties { enter = { reqs.getValue(page) } }.focusGroup()
                    .verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                SettingsPage.entries.forEach { p ->
                    AreaRow(p, selected = p == page, Modifier.focusRequester(reqs.getValue(p))) { page = p }
                }
            }
        }
        Spacer(Modifier.width(32.dp))
        key(page) {
            Column(
                Modifier.weight(1f).fillMaxHeight().onFocusChanged { inOptions = it.hasFocus }.focusGroup()
                    .verticalScroll(rememberScrollState()).padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Column {
                    Text(page.title, fontSize = 22.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text(page.subtitle, fontSize = 14.sp, lineHeight = 20.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                PageContent(vm, s, page, upd)
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AreaRow(p: SettingsPage, selected: Boolean, modifier: Modifier, onShow: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val rtl = androidx.compose.ui.platform.LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    val fg = if (focused) Bg else if (selected) Accent else Ink
    Row(
        modifier.fillMaxWidth().height(44.dp)
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onShow() }
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) Ink else if (selected) Accent.copy(alpha = 0.14f) else Color.Transparent)
            // OK does the same as the arrow: into the options of this area.
            .clickable(role = Role.Tab) {
                onShow()
                focus.moveFocus(if (rtl) androidx.compose.ui.focus.FocusDirection.Left else androidx.compose.ui.focus.FocusDirection.Right)
            }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        NIcon(p.icon, fg, 20.dp)
        Text(
            p.title, fontSize = 16.sp, fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Normal, color = fg,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

/* ───────────────────────── touch: dashboard ───────────────────────── */

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Dashboard(
    vm: AppViewModel,
    d: Device,
    reqs: Map<SettingsPage, FocusRequester>,
    onOpen: (SettingsPage) -> Unit,
    onBack: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(start = d.pad, end = d.pad, top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(S(R.string.a_90b6c869), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(
                    S(R.string.a_8983b03b),
                    fontSize = 12.sp, color = TextSecondary, modifier = Modifier.padding(top = 2.dp)
                )
            }
            MBtn(S(R.string.a_328ddce5), filled = false) { onBack() }
        }
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(d.dashboardColumns),
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(bottom = 28.dp)
        ) {
            items(SettingsPage.entries.toList(), key = { it.name }) { p ->
                SettingsCard(page = p, focusRequester = reqs.getValue(p)) { onOpen(p) }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingsCard(
    page: SettingsPage,
    focusRequester: FocusRequester,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val sc by focusScale(focused, 1.03f, 140)
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .scale(sc)
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) SurfHigh else Surf)
            .then(if (focused) Modifier.border(FocusRing, Accent, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                .background(Accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) { NIcon(page.icon, Accent, 21.dp) }
        Spacer(Modifier.height(12.dp))
        Text(
            page.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Ink,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
        Text(
            page.subtitle, fontSize = 12.sp, lineHeight = 16.sp, color = TextSecondary, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp)
        )
    }
}

/* ───────────────────────── sub-pages ───────────────────────── */

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PageView(
    vm: AppViewModel,
    s: Store,
    page: SettingsPage,
    d: Device,
    onBack: () -> Unit,
    upd: (() -> Unit) -> Unit,
    /** Changes after every edit so this frame is not skipped; the pages and groups inside follow [LocalSettingsRev]. */
    @Suppress("UNUSED_PARAMETER") rev: Int = 0
) {
    Column(Modifier.fillMaxSize().padding(start = d.pad, end = d.pad, top = 6.dp)) {
        Row(
            Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            MBtn(S(R.string.a_328ddce5), filled = false) { onBack() }
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(11.dp))
                    .background(Accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) { NIcon(page.icon, Accent, 19.dp) }
            Column(Modifier.weight(1f)) {
                Text(page.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Ink)
                Text(page.subtitle, fontSize = 12.sp, color = TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(14.dp))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 34.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            PageContent(vm, s, page, upd)
        }
    }
}

@Composable
private fun PageContent(vm: AppViewModel, s: Store, page: SettingsPage, upd: (() -> Unit) -> Unit) {
    when (page) {
        SettingsPage.Appearance -> AppearancePage(vm, s, upd)
        SettingsPage.Playback -> PlaybackPage(vm, s, upd)
        SettingsPage.Subtitles -> SubtitlePage(vm, s, upd)
        SettingsPage.Account -> AccountPage(vm, s, upd)
        SettingsPage.Profiles -> { ProfilePage(vm, upd); ParentalPage(vm, s, upd) }
        SettingsPage.Storage -> { StoragePage(vm, s, upd); NotificationPage(s, upd) }
        SettingsPage.About -> AboutPage(vm, upd)
    }
}

/* ───────────────────────── shared controls ───────────────────────── */

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-run the rows below after every edit (see LocalSettingsRev)
    Column {
        Text(
            title, fontSize = if (LocalDevice.current.tv) 14.sp else 12.sp, fontWeight = FontWeight.Bold, color = TextSecondary,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(Surf)
                .padding(vertical = 4.dp),
            content = content
        )
    }
}

/**
 * One option row. The one under the remote is solid light, like the rows of the live list and the side menu.
 * [checked] turns the row into an on/off switch (drawn as a switch and announced as one by screen readers).
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Row2(
    label: String,
    value: String = "",
    enabled: Boolean = true,
    checked: Boolean? = null,
    onClick: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val showFocus = focused && onClick != null
    val tv = LocalDevice.current.tv
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 1.dp)
            .clip(shape)
            .background(if (showFocus) Ink else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .then(
                if (onClick == null) Modifier
                else if (checked != null) Modifier
                    .semantics { toggleableState = androidx.compose.ui.state.ToggleableState(checked) }
                    .clickable(enabled = enabled, role = Role.Switch, onClick = onClick)
                else Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            )
            .padding(horizontal = 10.dp, vertical = if (tv) 12.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, fontSize = if (tv) 16.sp else 14.sp, lineHeight = if (tv) 22.sp else 18.sp,
            color = if (!enabled) TextMuted else if (showFocus) Bg else Ink, modifier = Modifier.weight(1f)
        )
        if (checked != null) {
            Spacer(Modifier.width(12.dp))
            SwitchPill(checked, enabled)
        } else if (value.isNotEmpty()) {
            Spacer(Modifier.width(12.dp))
            Text(
                value, fontSize = if (tv) 14.sp else 12.5.sp, fontWeight = FontWeight.SemiBold,
                color = if (!enabled) TextMuted else if (showFocus) Bg.copy(alpha = 0.72f) else Accent, maxLines = 1
            )
        }
    }
}

/** A small on/off switch (visual only; the whole row is the control). */
@Composable
private fun SwitchPill(on: Boolean, enabled: Boolean) {
    val t by animateFloatAsState(if (on) 1f else 0f, tween(140), label = "switch")
    val track = if (on) AccentFill else SurfHigh
    Box(
        Modifier.size(width = 40.dp, height = 22.dp).clip(RoundedCornerShape(11.dp))
            .background(if (enabled) track else track.copy(alpha = 0.4f))
            .border(1.dp, if (on) Color.Transparent else GlassBorder, RoundedCornerShape(11.dp))
            .padding(3.dp)
    ) {
        // Knob slides with the reading direction (start = off, end = on).
        Box(Modifier.fillMaxHeight().aspectRatio(1f).align(androidx.compose.ui.BiasAlignment(-1f + 2f * t, 0f))
            .clip(RoundedCornerShape(8.dp)).background(if (on) Color.White else TextSecondary))
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Toggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row2(label, checked = on) { onChange(!on) }

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun Note(text: String) {
    Text(
        text, fontSize = if (LocalDevice.current.tv) 13.sp else 12.sp, lineHeight = if (LocalDevice.current.tv) 19.sp else 17.sp, color = TextMuted,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

private fun langLabel(code: String): String = when (code) {
    "ar" -> S(R.string.a_9970632f); "en" -> S(R.string.a_10c4fe32); "fr" -> S(R.string.a_3c43e065); "tr" -> S(R.string.a_3c806cbc); "es" -> S(R.string.a_af7387d1)
    else -> code
}

/* ───────────────────────── page content ───────────────────────── */

/** Choices for the automatic refresh of the lists, in hours; 0 = off. */
private val REFRESH_HOURS = listOf(3, 5, 8, 12, 24, 0)

private fun refreshLabel(h: Int): String = when {
    h <= 0 -> S(R.string.refresh_off)
    h <= 10 -> S(R.string.refresh_hours_few, h)     // Arabic: "ساعات" up to ten, "ساعة" above
    else -> S(R.string.refresh_hours_many, h)
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AppearancePage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val cx = LocalContext.current
    Group(S(R.string.a_768ba958)) {
        Toggle(S(R.string.a_3318a3c3), vm.darkPref) { vm.setDark(it) }
        Toggle(S(R.string.amoled_label), vm.store.amoled) { vm.setAmoled(it); upd {} }
        if (LocalDevice.current.tv) Toggle(S(R.string.side_nav_label), vm.sideNavOn) { vm.applySideNav(it); upd {} }
        if (LocalDevice.current.tv) {
            Toggle(S(R.string.art_light), Ui.artLight) { vm.applyArtLight(it); upd {} }
            Toggle(S(R.string.idle_screen), vm.idleOn) { vm.applyIdle(it); upd {} }
            Toggle(S(R.string.nav_sound), s.navSound) { upd { s.navSound = it } }
            Toggle(S(R.string.film_preview), vm.previewOn) { vm.applyPreview(it); upd {}; if (it) vm.say(S(R.string.film_preview_note)) }
        }
        val accentNames = listOf(R.string.accent_brand, R.string.accent_teal, R.string.accent_rose, R.string.accent_amber, R.string.accent_green, R.string.accent_orange, R.string.accent_indigo)
        Row2(S(R.string.accent_label), S(accentNames[Ui.accent.coerceIn(0, accentNames.lastIndex)])) {
            vm.menu = MenuRequest(S(R.string.accent_label), accentNames.mapIndexed { i, n -> Lang.str(cx, n) to { vm.setAccent(i); upd {} } })
        }
        Toggle(S(R.string.x_hide_titles), vm.hidePosterTitles) { vm.applyHidePosterTitles(it) }
        if (LocalDevice.current.tv && android.os.Build.VERSION.SDK_INT >= 26) {
            // Switched on but hidden by the launcher: let the system ask the viewer to show the row.
            Toggle(S(R.string.home_channel), s.homeChannel) { on ->
                upd { s.homeChannel = on }
                vm.syncHomeChannel {
                    if (on) HomeChannel.askToShowIntent(s)?.let { ask -> runCatching { cx.findActivity()?.startActivityForResult(ask, 7311) } }
                }
            }
        }
        Row2(S(R.string.a_ca5c3624), tr(Tab.valueOf(s.startSection).labelRes)) {
            vm.menu = MenuRequest(S(R.string.a_ca5c3624), Tab.entries.map { t -> Lang.str(cx, t.labelRes) to { upd { s.startSection = t.name } } })
        }
    }
    Group(S(R.string.a_8a62656e)) {
        Row2(S(R.string.a_7f272eba), if (Lang.code == "ar") S(R.string.a_9970632f) else "English") {
            vm.menu = MenuRequest(S(R.string.a_7f272eba), listOf(
                S(R.string.a_9970632f) to { Lang.set(cx.applicationContext, "ar") },
                "English" to { Lang.set(cx.applicationContext, "en") }
            ))
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SubtitlePage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    Group(S(R.string.a_bb8d46f9)) {
        Row2(S(R.string.a_17ea7fb2), langLabel(s.prefSubLang)) {
            vm.menu = MenuRequest(S(R.string.a_9eb26ff7), listOf("ar", "en", "fr", "tr", "es").map { l -> langLabel(l) to { upd { s.prefSubLang = l } } })
        }
    }
    Group(S(R.string.a_1d4f0efa)) {
        Row2(S(R.string.a_32a44b18), if (s.subColor == 0xFFFFFFFF.toInt()) S(R.string.a_ec42045b) else S(R.string.a_62b07216)) {
            upd { s.subColor = if (s.subColor == 0xFFFFFFFF.toInt()) 0xFFFFE066.toInt() else 0xFFFFFFFF.toInt() }
        }
        Toggle(S(R.string.a_8ab83264), s.subBackground) { upd { s.subBackground = it } }
        Row2(S(R.string.a_1acfde50), "${(s.subSize * 100).toInt()}%") {
            vm.menu = MenuRequest(S(R.string.a_1acfde50), (5..14).map { v -> "$v%" to { upd { s.subSize = v / 100f } } })
        }
        Row2(S(R.string.a_b8ffdfa3), S(R.string.x_from_bottom, (s.subPosition * 100).toInt())) {
            vm.menu = MenuRequest(S(R.string.a_b8ffdfa3), listOf(4, 8, 12, 18, 24, 32).map { v -> "$v%" to { upd { s.subPosition = v / 100f } } })
        }
    }
    Group(S(R.string.a_d4a99514)) {
        Row2(S(R.string.a_28dd6cac), if (s.osKey.isBlank()) "—" else "••••") {
            vm.prompt = PromptRequest(S(R.string.a_98cebfb2), s.osKey, secret = true) { v -> upd { s.osKey = v } }
        }
        Row2(S(R.string.a_794f68a2), s.osUser.ifBlank { "—" }) {
            vm.prompt = PromptRequest(S(R.string.a_9887f559), s.osUser) { v -> upd { s.osUser = v } }
        }
        Row2(S(R.string.a_7ba22cf7), if (s.osPass.isBlank()) "—" else "••••") {
            vm.prompt = PromptRequest(S(R.string.a_3860b4d0), "", secret = true) { v -> upd { s.osPass = v } }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun PlaybackPage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val touch = !LocalDevice.current.tv
    Group(S(R.string.a_0ee01a2d)) {
        Row2(S(R.string.a_fab55504), ResumeMode.of(s.resumeMode).label) {
            vm.menu = MenuRequest(S(R.string.a_fab55504), ResumeMode.entries.map { m -> m.label to { upd { s.resumeMode = m.name } } })
        }
        Toggle(S(R.string.a_954384b8), s.autoNext) { upd { s.autoNext = it } }
        Toggle(S(R.string.auto_skip_intro), s.autoSkip) { upd { s.autoSkip = it } }
        Toggle(S(R.string.auto_skip_credits), s.autoSkipCredits) { upd { s.autoSkipCredits = it } }
        Row2(S(R.string.a_608dc8b8), S(R.string.x_seconds, s.seekInterval)) {
            vm.menu = MenuRequest(S(R.string.a_6d0922bc), SEEK_INTERVALS.map { v -> S(R.string.x_seconds, v) to { upd { s.seekInterval = v } } })
        }
        if (touch) Row2(S(R.string.a_101bb468), OrientationPref.of(s.playerOrientation).label) {
            vm.menu = MenuRequest(S(R.string.a_7fba6576), OrientationPref.entries.map { p -> p.label to { upd { s.playerOrientation = p.name } } })
        }
        if (touch) Toggle(S(R.string.a_c17a4bc9), s.gesturesEnabled) { upd { s.gesturesEnabled = it } }
    }
    Group(S(R.string.a_beb4436d)) {
        Row2(S(R.string.a_6b558ffd), langLabel(s.prefAudioLang)) {
            vm.menu = MenuRequest(S(R.string.a_31c39c9d), listOf("ar", "en", "fr", "tr", "es").map { l -> langLabel(l) to { upd { s.prefAudioLang = l } } })
        }
        Toggle(S(R.string.night_audio), s.nightAudio) { on -> upd { s.nightAudio = on; NightAudioBus.on = on } }
    }
    Group(S(R.string.a_8d771a1c)) {
        Row2(S(R.string.a_2d31f780), BufferProfile.of(s.bufferProfile).label) {
            vm.menu = MenuRequest(S(R.string.a_2d31f780), BufferProfile.entries.map { p ->
                "${p.label} — ${p.detail}" to { upd { s.bufferProfile = p.name } }
            })
        }
        Row2(S(R.string.a_5cfcffb9), DecoderMode.of(s.decoderMode).label) {
            vm.menu = MenuRequest(S(R.string.a_e032dd98), DecoderMode.entries.map { m -> m.label to { upd { s.decoderMode = m.name } } })
        }
        Row2(S(R.string.ts_read_mode), S(if (s.tsStandard) R.string.ts_read_standard else R.string.ts_read_fast)) {
            vm.menu = MenuRequest(S(R.string.ts_read_mode), listOf(false, true).map { std ->
                S(if (std) R.string.ts_read_standard else R.string.ts_read_fast) to { upd { s.tsStandard = std } }
            })
        }
        Note(S(R.string.ts_read_detail))
        Row2(S(R.string.a_326e8081), when (s.afrMode) { "off" -> S(R.string.a_0a390cb7); "switch" -> S(R.string.a_2d19b33b); else -> S(R.string.a_bbf6d1eb) }) {
            vm.menu = MenuRequest(S(R.string.a_198c2624), listOf(
                S(R.string.a_0a390cb7) to "off",
                S(R.string.a_5a20ebd4) to "seamless",
                S(R.string.a_5da14665) to "switch"
            ).map { (label, v) -> label to { upd { s.afrMode = v } } })
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AccountPage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val gctx = LocalContext.current
    val gscope = rememberCoroutineScope()
    var gUser by remember { mutableStateOf(GoogleAuth.user()) }
    Group(S(R.string.gauth_title)) {
        val act = gctx as? android.app.Activity
        if (gUser == null) {
            Row2(S(R.string.gauth_sign_in), enabled = act != null) {
                act?.let { a -> gscope.launch { if (vm.signInWithGoogleAndSync(a)) gUser = GoogleAuth.user() } }
            }
        } else {
            Row2(gUser?.displayName ?: "Google", gUser?.email ?: "")
            val busy = vm.syncBusy          // read first: a finished sync (or a new passphrase) re-draws these rows
            Row2(if (busy) S(R.string.sync_running) else S(R.string.sync_now), CloudData.lastError?.let { vm.syncErrorText(it) } ?: S(R.string.sync_e2e)) {
                if (!busy) gscope.launch { vm.syncAccount() }
            }
            Row2(S(R.string.gauth_sign_out), enabled = act != null) {
                act?.let { a -> gscope.launch { vm.signOutGoogle(a); gUser = null } }
            }
        }
    }
    Group(S(R.string.a_19471ecc)) {
        Row2(S(R.string.a_7e8da771), runCatching { java.net.URI(vm.savedUrl).host }.getOrNull()?.takeIf { it.isNotBlank() } ?: "—")
        Row2(S(R.string.nav_reload)) { vm.refreshAccount() }
        Row2(S(R.string.refresh_every), refreshLabel(s.refreshHours)) {
            vm.menu = MenuRequest(S(R.string.refresh_every), REFRESH_HOURS.map { h ->
                refreshLabel(h) to { upd { s.refreshHours = h }; RefreshWorker.schedule(gctx.applicationContext, h) }
            })
        }
        Row2(S(R.string.a_b20500e6)) { vm.openSetup() }
        Row2(if (vm.diagBusy) S(R.string.a_bf15efb7) else S(R.string.a_61809fbd)) { if (!vm.diagBusy) vm.runDiag() }
        vm.diag?.let { Note(it) }
    }
    val sources = vm.savedSources()
    Group(S(R.string.sources_title)) {
        val cur = vm.currentSourceId()
        sources.forEach { src ->
            Row2(src.label, if (src.id == cur) S(R.string.sources_active) else "") {
                vm.menu = MenuRequest(src.label, listOf(
                    S(R.string.sources_switch) to { upd { vm.switchSource(src) } },
                    S(R.string.sources_rename) to {
                        vm.prompt = PromptRequest(S(R.string.sources_rename), src.name) { n -> upd { vm.editSource(src, n, src.icon, src.color) } }
                    },
                    S(R.string.sources_icon) to {
                        vm.menu = MenuRequest(S(R.string.sources_icon), (listOf("") + SOURCE_ICONS).map { ic ->
                            (ic.ifEmpty { S(R.string.sources_none) }) to { upd { vm.editSource(src, src.name, ic, src.color) } }
                        })
                    },
                    S(R.string.sources_color) to {
                        vm.menu = MenuRequest(S(R.string.sources_color), SOURCE_DOTS.mapIndexed { i, d ->
                            d to { upd { vm.editSource(src, src.name, src.icon, i) } }
                        })
                    },
                    S(R.string.sources_delete) to { upd { vm.forgetSource(src) } }
                ))
            }
        }
        Row2(S(R.string.sources_add)) { vm.openSetup() }
    }
    Group(S(R.string.set_lists)) {
        Toggle(S(R.string.epg_toggle), s.epgEnabled) { upd { s.epgEnabled = it; if (it) vm.reloadEpg() } }
        Toggle(S(R.string.a_9f355a70), s.mergeDuplicates) { upd { s.mergeDuplicates = it; vm.listsChanged() } }
        Toggle(S(R.string.merge_vod_label), s.mergeVodDuplicates) { upd { s.mergeVodDuplicates = it; vm.listsChanged() } }
        Toggle(S(R.string.a_6a5e5b61), s.hideDead) { upd { s.hideDead = it; vm.clearHealth() } }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ProfilePage(vm: AppViewModel, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    Group(S(R.string.a_ace4080f)) {
        Row2(S(R.string.a_7ae8d996), vm.profile.name + if (vm.profile.kids) S(R.string.a_204b9073) else "") { vm.openProfiles() }
        Row2(S(R.string.a_fafed82e)) {
            vm.prompt = PromptRequest(S(R.string.a_1a2b479a), "") { n ->
                if (n.isNotBlank()) vm.menu = MenuRequest(n.trim(), listOf(
                    S(R.string.a_1600cda7) to { vm.addProfile(n, false); upd {} },
                    S(R.string.a_f6141f05) to { vm.addProfile(n, true); upd {} }
                ))
            }
        }
        vm.profileList.filter { it.id != "main" }.forEach { pr ->
            Row2(S(R.string.x_delete_profile, pr.name)) {
                // Deleting a profile drops its favourites and history: ask first.
                vm.menu = MenuRequest(S(R.string.x_delete_profile_q, pr.name), listOf(
                    S(R.string.a_494feab7) to { vm.deleteProfile(pr.id); upd {} },
                    S(R.string.a_e776b020) to { }
                ))
            }
        }
    }
    Note(S(R.string.a_76665c67))
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ParentalPage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    Group(S(R.string.a_64d8acb6)) {
        Row2(if (s.hasPin) S(R.string.a_4100db18) else S(R.string.a_24f46537)) {
            val set = {
                vm.prompt = PromptRequest(S(R.string.a_d6723b7e), "", secret = true) { c ->
                    if (c.length in 4..6 && c.all { it.isDigit() }) upd { vm.setPin(c) } else vm.say(S(R.string.a_724a2256))
                }
            }
            if (s.hasPin) vm.requirePin(S(R.string.a_7094a57a)) { set() } else set()
        }
        if (s.hasPin) Row2(S(R.string.a_33f45dba)) { vm.clearPin(); upd {} }
        if (s.hasPin) Row2(S(R.string.a_9c81af58)) { vm.lockNow(); vm.say(S(R.string.a_8c9ad634)) }
    }
    Group(S(R.string.a_1711387d)) {
        Row2(S(R.string.a_ee5c76c8), when (s.parentalLevel) {
            Maturity.Kids -> S(R.string.a_babe43c8); Maturity.Teen -> S(R.string.a_4e681301); Maturity.Adult -> S(R.string.a_11fdef2d)
        }) {
            vm.menu = MenuRequest(S(R.string.a_7d47ce12), listOf(
                S(R.string.a_f92e3bc7) to { vm.setLevel(Maturity.Kids); upd {} },
                S(R.string.a_4e681301) to { vm.setLevel(Maturity.Teen); upd {} },
                S(R.string.a_11fdef2d) to { vm.setLevel(Maturity.Adult); upd {} }
            ))
        }
        Toggle(S(R.string.a_ed1dafca), s.hideLocked) { upd { s.hideLocked = it; vm.lockNow() } }
        Row2(S(R.string.a_8492be05), if (s.limitMinutes == 0) S(R.string.a_4a46afc8) else S(R.string.x_min_short, s.limitMinutes)) {
            vm.requirePin(S(R.string.a_24a4b868)) {
                vm.menu = MenuRequest(S(R.string.a_9d379939), listOf(0, 60, 120, 180, 240).map { m ->
                    (if (m == 0) S(R.string.a_7b9dba3c) else S(R.string.x_minutes, m)) to { upd { s.limitMinutes = m } }
                })
            }
        }
    }
    Group(S(R.string.a_d2effde4)) {
        Row2(S(R.string.a_fa8509bf), "${s.hiddenGroups.size}") { vm.unhideAllGroups(); upd {} }
        Row2(S(R.string.a_21100b97), "${s.hiddenChannels.size}") { vm.unhideAllChannels(); upd {} }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun NotificationPage(s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val ctx = LocalContext.current
    Group(S(R.string.a_1711387d)) {
        Toggle(S(R.string.a_ee5a6d49), s.notifyNewEpisodes) { upd { s.notifyNewEpisodes = it } }
    }
    Group(S(R.string.a_6d0ff9f6)) {
        Toggle(S(R.string.a_0562016b), UpdatePrefs.auto(ctx)) {
            upd { UpdatePrefs.setAuto(ctx, it); UpdateWorker.sync(ctx) }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun StoragePage(vm: AppViewModel, s: Store, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val cx = LocalContext.current
    Group(S(R.string.a_a1d8f99b)) {
        val saveFile = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")
        ) { uri ->
            if (uri != null) {
                val ok = runCatching { cx.contentResolver.openOutputStream(uri)?.use { it.write(s.exportBackup().toByteArray()) } != null }.getOrDefault(false)
                vm.say(if (ok) S(R.string.a_f4145a16) else S(R.string.a_e756a616))
            }
        }
        val openFile = androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
        ) { uri ->
            if (uri != null) {
                val txt = runCatching { cx.contentResolver.openInputStream(uri)?.use { String(it.readBytes()) }.orEmpty() }.getOrDefault("")
                if (s.importBackup(txt)) { vm.say(S(R.string.a_b5a34c2f)); vm.listsChanged(); upd {} } else vm.say(S(R.string.a_52b8074d))
            }
        }
        Row2(S(R.string.a_082388b1)) { saveFile.launch("trova-backup.json") }
        Row2(S(R.string.a_51998df2)) { openFile.launch(arrayOf("*/*")) }
    }
    Group(S(R.string.a_114dc15a)) {
        Row2(S(R.string.a_8e9f9ea5), "${vm.history.size}") { vm.clearHistory(); upd {} }
    }
}

private fun speedPage(name: String): String = when (name) {
    Screen.Detail.name -> S(R.string.speed_title_page)
    Screen.Settings.name -> S(R.string.a_90b6c869)
    else -> Tab.entries.firstOrNull { it.name == name }?.let { S(it.labelRes) } ?: name
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun AboutPage(vm: AppViewModel, upd: (() -> Unit) -> Unit) {
    if (LocalSettingsRev.current < 0) return   // re-read the Store after every edit (see LocalSettingsRev)
    val ctx = LocalContext.current
    Group(S(R.string.a_6d0ff9f6)) {
        Row2(S(R.string.a_3560b6e8), Updater.currentName(ctx))
        Row2(vm.update?.let { S(R.string.x_update_to, it.tag) } ?: S(R.string.a_967d497f)) {
            if (vm.update != null) vm.installUpdate() else vm.checkUpdate(true)
        }
    }
    Group(S(R.string.a_2c4cac88)) {
        val report = FrameMeter.report()
        Row2(S(R.string.speed_label), report.firstOrNull()?.let { S(R.string.speed_smooth, it.smooth) }.orEmpty()) {
            if (report.isEmpty()) vm.say(S(R.string.speed_none))
            else vm.menu = MenuRequest(S(R.string.speed_label), report.map { p ->
                "${speedPage(p.name)}: " + S(R.string.speed_line, p.smooth, p.worstMs) to {}
            } + (S(R.string.speed_reset) to { FrameMeter.clear(); upd {} }))
        }
        Toggle(S(R.string.usage_count_label), vm.store.usageCount) { upd { vm.store.usageCount = it } }
        Row2(S(R.string.a_6c0e7c55)) {
            val t = CrashLog.read(ctx)
            if (t.isBlank()) vm.say(S(R.string.a_737fd8ff)) else vm.menu = MenuRequest(S(R.string.a_27433d12), listOf(
                S(R.string.a_39669a1e) to {
                    ctx.startActivity(android.content.Intent.createChooser(
                        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, t), S(R.string.a_0196884e)
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                },
                S(R.string.a_3e85e97c) to { vm.say(t.takeLast(300)) },
                S(R.string.a_a5967ab8) to { CrashLog.clear(ctx) }
            ))
        }
    }
    Group(S(R.string.a_7d63544b)) {
        Note(S(R.string.a_1afc009b))
        Note(S(R.string.x_about_disclaimer))
        Note(S(R.string.x_about_privacy))
        Note(S(R.string.x_about_tmdb))
    }
}
