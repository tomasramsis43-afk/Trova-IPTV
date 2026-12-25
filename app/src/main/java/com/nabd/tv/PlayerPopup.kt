@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Which small menu is open above the control bar. */
enum class PopupKind { Settings, Subs, Episodes }

private class PopItem(
    val label: String,
    val value: String = "",
    val selected: Boolean = false,
    val enabled: Boolean = true,
    val header: Boolean = false,     // a small title inside the list, never focused
    val opensSub: Boolean = false,   // true: stays open and shows a sub-list; false: applies and closes
    val action: () -> Unit = {}
)

/** What the sleep timer is set to, in words. */
internal fun sleepLabel(ui: PlayerUiState, vm: AppViewModel): String = when {
    ui.sleepEnd -> S(R.string.a_db02b041)
    vm.sleepAt > 0 -> S(R.string.x_min_left, ((vm.sleepAt - System.currentTimeMillis()).coerceAtLeast(0) / 60000L) + 1)
    else -> S(R.string.a_bafc4458)
}

/**
 * Small menu that pops up right above the button that opened it (⋮ settings, CC subtitles, ☰ episodes):
 * a handful of rows, each with its own short list. It is the player's only menu; lasting preferences live in Settings.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
fun BoxScope.PlayerPopup(
    kind: PopupKind,
    sub: String?,
    onSub: (String?) -> Unit,
    onClose: () -> Unit,
    hasEpisodes: Boolean,
    ui: PlayerUiState,
    store: Store,
    vm: AppViewModel,
    actions: PlayerActions,
    player: ExoPlayer,
    live: Boolean,
    ch: Channel
) {
    val dev = LocalDevice.current
    val pad = if (dev.tv) 48.dp else 14.dp
    val btn = (if (dev.tv) 48.dp else 42.dp) + 4.dp
    val slot = when (kind) { PopupKind.Settings -> 0; PopupKind.Episodes -> 1; PopupKind.Subs -> if (hasEpisodes) 2 else 1 }

    val s = S(R.string.tab_subs_audio)
    val subLabel = S(R.string.a_5eae4421)
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var found by remember(ch.url) { mutableStateOf<List<OsResult>>(emptyList()) }
    var sources by remember(ch.url) { mutableStateOf<List<Channel>>(emptyList()) }
    val episode = vm.episodes.firstOrNull { it.url == ch.url }
    val osTitle = OpenSubtitles.cleanQuery(if (episode != null) vm.detail?.name ?: ch.name else ch.name)

    /** Online subtitle search (OpenSubtitles): the menu stays open and turns into the list of results. */
    fun searchOnline() {
        if (store.osKey.isBlank() || store.osUser.isBlank() || store.osPass.isBlank()) { vm.say(S(R.string.a_380a5c56)); return }
        if (osTitle.isBlank()) { vm.say(S(R.string.a_5c745736)); return }
        vm.say(S(R.string.a_fd4fff03))
        scope.launch {
            try {
                val res = OpenSubtitles.search(vm.repo.http, store.osKey, osTitle, episode?.season, episode?.num)
                if (res.isEmpty()) vm.say(S(R.string.a_993db7fa)) else { found = res; onSub("online") }
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { vm.say(e.message ?: S(R.string.a_bf1b9e82)) }
        }
    }
    fun download(r: OsResult) {
        vm.say(S(R.string.a_961f1e6d))
        scope.launch {
            try {
                actions.useSubtitle(OpenSubtitles.download(vm.repo.http, ctx, store.osKey, store.osUser, store.osPass, r.fileId, ch.url, osTitle))
                onClose()
            } catch (e: CancellationException) { throw e
            } catch (e: Exception) { vm.say(e.message ?: S(R.string.a_c1eb83be)) }
        }
    }
    val offLabel = S(R.string.a_43de6b2e)

    fun speedItems() = PLAYER_SPEEDS.map { v ->
        PopItem(if (v == 1f) S(R.string.a_ebca19a0) else "${v}x", selected = v == ui.speed) { actions.setSpeed(v) }
    }
    fun subItems() = listOf(PopItem(offLabel, selected = !ui.subOn) { actions.setSubtitlesEnabled(false) }) +
        ui.textTracks.mapIndexed { i, t ->
            PopItem(t.label, selected = t.selected && ui.subOn) { if (ui.extSub != null) actions.removeSubtitle(); actions.selectSubtitle(i) }
        } + buildList {
            add(PopItem(S(R.string.a_61151639), opensSub = true) { actions.loadSubtitle(); onClose() })
            if (!live) add(PopItem(S(R.string.a_29531391), opensSub = true) { searchOnline() })
            if (ui.extSub != null) add(PopItem(S(R.string.a_80dd0013), "${store.subDelayMs} ms", opensSub = true) { onSub("delay") })
        }
    fun delayItems() = listOf(-1000, -500, -250, -100, -50, 0, 50, 100, 250, 500, 1000).map { v ->
        PopItem(
            if (v == 0) S(R.string.a_5d9f1039) else if (v > 0) S(R.string.x_delay, v) else S(R.string.x_adv, -v), selected = v == store.subDelayMs
        ) { actions.setSubtitleDelay(v) }
    }
    fun audioItems() = listOf(PopItem(S(R.string.a_4cdfdadb)) { actions.clearAudioOverride() }) +
        ui.audioTracks.map { t -> PopItem(t.label, selected = t.selected) { actions.setAudioTrack(t) } } +
        listOf(
            PopItem(S(R.string.a_ba704975), selected = store.audioBoost) { actions.toggleAudioBoost() },
            PopItem(S(R.string.night_audio), selected = store.nightAudio) { actions.toggleNightAudio() }
        )
    fun pictureItems() = AspectMode.entries.map { a -> PopItem(a.label, selected = a == ui.aspect) { actions.setAspect(a) } }

    val qualities = remember(ui.tracksRev, ch.url) { player.videoQualities() }
    val manualH = remember(ui.tracksRev, ch.url) { player.manualVideoHeight() }
    fun qualityItems() = listOf(PopItem(S(R.string.quality_auto), selected = manualH == null) { player.setVideoQuality(null); ui.tracksRev++ }) +
        qualities.map { q -> PopItem(q.label, selected = manualH == q.height) { player.setVideoQuality(q); ui.tracksRev++ } }
    fun sleepItems() = listOf(PopItem(S(R.string.a_bafc4458), selected = vm.sleepAt <= 0L && !ui.sleepEnd) { actions.cancelSleep() }) +
        listOf(15, 30, 45, 60, 90, 120).map { m -> PopItem(S(R.string.x_minutes, m)) { actions.setSleep(m) } } +
        (if (live) emptyList() else listOf(PopItem(S(R.string.a_db02b041), selected = ui.sleepEnd) { actions.setSleepEnd() }))

    val eps = vm.episodes
    val seasons = eps.map { it.season }.distinct().sorted()
    var season by remember(ch.url) { mutableStateOf(eps.firstOrNull { it.url == ch.url }?.season ?: seasons.firstOrNull() ?: 1) }

    // title + items for what is showing now
    val title: String?
    val items: List<PopItem>
    when {
        sub == "delay" -> { title = S(R.string.a_80dd0013); items = delayItems() }
        sub == "online" -> {
            title = S(R.string.a_c2e69bf5)
            items = found.map { r -> PopItem("[${r.lang}] ${r.label}", "⬇ ${r.downloads}", opensSub = true) { download(r) } }
        }
        sub == "sources" -> {
            title = S(R.string.a_e33cb38d)
            items = sources.map { a -> PopItem(a.name, vm.health.state(a.url).name) { vm.useAlternative(a) } }
        }
        kind == PopupKind.Subs -> {
            title = null
            items = listOf(PopItem(subLabel, header = true)) + subItems() + PopItem(s, header = true) + audioItems()
        }
        kind == PopupKind.Episodes && sub == "seasons" -> {
            title = S(R.string.a_68474436)
            items = seasons.map { n -> PopItem(S(R.string.detail_season, n), selected = n == season) { season = n; onSub(null) } }
        }
        kind == PopupKind.Episodes -> {
            title = null
            val head = if (seasons.size > 1) listOf(PopItem(S(R.string.detail_season, season), "▾", opensSub = true) { onSub("seasons") }) else emptyList()
            items = head + eps.filter { it.season == season }.map { e ->
                val h = store.historyOf(e.url)
                val now = e.url == ch.url
                val v = when {
                    now -> "▶"
                    h?.finished == true -> "✓"
                    h != null && h.progress > 0.02f -> "${(h.progress * 100).toInt()}%"
                    else -> ""
                }
                PopItem(S(R.string.ep_default_title, e.num), v, selected = now) {
                    val d = vm.detail
                    if (!now && d != null) vm.playEpisode(d, e)
                }
            }
        }
        sub == "speed" -> { title = S(R.string.a_1bcf7e91); items = speedItems() }
        sub == "quality" -> { title = S(R.string.player_quality); items = qualityItems() }
        sub == "sleep" -> { title = S(R.string.a_9fa87337); items = sleepItems() }
        sub == "picture" -> { title = S(R.string.a_80e8bb66); items = pictureItems() }
        // Subtitles and sound have their own button, so this list holds only the rest.
        else -> {
            title = null
            val nowH = ui.videoH
            val qVal = when {
                manualH != null -> qualityLabel(manualH)
                nowH > 0 -> qualityLabel(nowH)
                else -> S(R.string.quality_auto)
            }
            items = buildList {
                add(PopItem(S(R.string.player_quality), qVal, opensSub = true) {
                    if (qualities.size > 1) onSub("quality")
                    else {
                        val h = qualities.firstOrNull()?.height ?: nowH
                        vm.say(if (h > 0) S(R.string.quality_single, qualityLabel(h)) else S(R.string.quality_unknown))
                    }
                })
                if (!live) add(PopItem(S(R.string.a_1bcf7e91), if (ui.speed == 1f) "1x" else "${ui.speed}x", opensSub = true) { onSub("speed") })
                add(PopItem(S(R.string.a_80e8bb66), ui.aspect.label.substringBefore(' '), opensSub = true) { onSub("picture") })
                add(PopItem(S(R.string.a_9fa87337), sleepLabel(ui, vm), opensSub = true) { onSub("sleep") })
                if (!live && vm.hasPreviousEpisode(ch)) add(PopItem(S(R.string.pc_prev)) { actions.prevEpisode() })
                if (!live) add(PopItem(S(R.string.a_59fd59df)) { actions.restart() })
                if (live) add(PopItem(S(R.string.a_e33cb38d), opensSub = true) {
                    sources = vm.alternativesOf(ch)
                    if (sources.isEmpty()) vm.say(S(R.string.a_174d0794)) else onSub("sources")
                })
            }
        }
    }

    // Tapping outside closes the menu.
    Box(Modifier.matchParentSize().pointerInput(Unit) { detectTapGestures { onClose() } })

    val first = remember(kind, sub) { FocusRequester() }
    LaunchedEffect(kind, sub) { first.focusWhenReady() }
    LaunchedEffect(kind, sub) { actions.interact() }

    val shape = RoundedCornerShape(14.dp)
    Column(
        // TV: over the button that opened it (menu and sound on the physical left, episodes on the right, in every language).
        (if (!dev.tv) Modifier.align(Alignment.BottomEnd).padding(end = pad + btn * slot, bottom = 112.dp)
        else if (kind == PopupKind.Episodes) Modifier.align(AbsoluteAlignment.BottomRight).absolutePadding(right = pad, bottom = 112.dp)
        else Modifier.align(AbsoluteAlignment.BottomLeft).absolutePadding(left = pad + (if (kind == PopupKind.Subs) 80.dp else 0.dp), bottom = 112.dp))
            .width(if (sub == "online") 420.dp else if (dev.tv) 260.dp else 230.dp)
            .heightIn(max = (dev.heightDp - 190).coerceAtLeast(140).dp)
            .clip(shape).background(OverlayPanel)
            .pointerInput(Unit) { detectTapGestures { } }
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .verticalScroll(rememberScrollState())
            .padding(6.dp)
    ) {
        if (title != null) {
            PopRow("‹  $title", "", false, true, null) { onSub(null) }
        }
        val target = items.indexOfFirst { it.selected }.takeIf { it >= 0 } ?: items.indexOfFirst { !it.header }.coerceAtLeast(0)
        items.forEachIndexed { i, it ->
            if (it.header) Text(
                it.label, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = OverlayText, maxLines = 1,
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = if (i == 0) 6.dp else 14.dp, bottom = 4.dp)
            )
            else PopRow(it.label, it.value, it.selected, it.enabled, if (i == target && title == null || (title != null && i == target)) first else null) {
                it.action()
                actions.interact()
                if (!it.opensSub) onClose()
            }
        }
    }
}

@OptIn(androidx.tv.material3.ExperimentalTvMaterial3Api::class)
@Composable
private fun PopRow(label: String, value: String, selected: Boolean, enabled: Boolean, focus: FocusRequester?, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 42.dp)
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) OverlayFocus else if (selected) Color(0x24FFFFFF) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            color = if (focused) OverlayOnFocus else if (!enabled) Color(0x66FFFFFF) else Color.White
        )
        val v = if (selected && value.isEmpty()) "✓" else value
        if (v.isNotEmpty()) {
            Spacer(Modifier.width(8.dp))
            Text(v, fontSize = 12.sp, maxLines = 1, color = if (focused) Color(0xFF0F766E) else OverlayText)
        }
    }
}
