package com.nabd.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Movie / series page on TV. Everything needed to start watching is on the first screen: name, facts, story, one main
 * button (already focused) and, for a series, the seasons and episodes right under it. Cast and related titles follow below.
 * Channel +/- on the remote steps to the next / previous title.
 */
@android.annotation.SuppressLint("ProduceStateDoesNotAssignValue") // Compose lint does not recognize the explicitly qualified receiver.
@OptIn(ExperimentalTvMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun TvDetailScreen(vm: AppViewModel, c: Channel) {
    val isSeries = kindOf(c) == Kind.Series
    val info = vm.info
    val d = LocalDevice.current
    val edge = edgePad(d)
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val playFocus = remember { FocusRequester() }
    val storyFocus = remember { FocusRequester() }
    val fullFocus = remember { FocusRequester() }
    var showFull by remember { mutableStateOf(false) }
    var fullWasOpen by remember { mutableStateOf(false) }
    BackHandler { vm.closeDetail() }
    BackHandler(enabled = showFull) { showFull = false }
    LaunchedEffect(showFull) {
        if (showFull) { fullWasOpen = true; runCatching { fullFocus.requestFocus() } }
        else if (fullWasOpen) { fullWasOpen = false; runCatching { storyFocus.requestFocus() } }
    }
    LaunchedEffect(c.url, info?.backdrop, info?.poster) { ArtStore.put(c, info?.poster, info?.backdrop) }
    LaunchedEffect(c.url) {
        scroll.scrollTo(0)
        withFrameNanos { }
        runCatching { playFocus.requestFocus() }   // coming back from an episode, the episode row takes the focus a moment later
        vm.neighbors().filterNotNull().forEach { n -> launch { runCatching { ArtStore.resolve(vm, n); Logos.get(n.name, kindOf(n), null) } } }
    }

    Box(
        Modifier.fillMaxSize().background(Bg).onPreviewKeyEvent { e ->
            val step = when (e.nativeKeyEvent.keyCode) { KeyEvent.KEYCODE_CHANNEL_UP -> 1; KeyEvent.KEYCODE_CHANNEL_DOWN -> -1; else -> 0 }
            if (step == 0 || showFull) return@onPreviewKeyEvent false
            if (e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN && e.nativeKeyEvent.repeatCount == 0) vm.stepDetail(step)
            true
        }
    ) {
        TvBackdrop(vm, c)
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 48.dp, bottom = 32.dp)) {
            // The text side and the buttons always show together: focus coming back up here returns the page to its top.
            Column(
                Modifier.padding(start = edge.start, end = edge.end)
                    .onFocusChanged { if (it.hasFocus && scroll.value > 0) scope.launch { scroll.animateScrollTo(0) } }
            ) {
                TvTitleBlock(vm, c, info, plotLines = 3) { plot ->
                    // OK on the story opens the full details. The fill reaches past the text, so the text itself stays aligned.
                    var on by remember { mutableStateOf(false) }
                    Box(
                        Modifier.offset(x = (-10).dp).focusRequester(storyFocus).onFocusChanged { on = it.isFocused }
                            .clip(RoundedCornerShape(10.dp)).background(if (on) Ink.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { showFull = true }.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) { TvStory(plot, 3) }
                }
                if (isSeries) vm.nextAir?.let { Spacer(Modifier.height(8.dp)); NextAirChips(it) }
                Spacer(Modifier.height(12.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvPlayButton(vm, c, isSeries, Modifier.focusRequester(playFocus))
                    PageBtn(tr(if (c.url in vm.favs) R.string.detail_fav_on else R.string.detail_fav_off)) { vm.toggleFav(c) }
                    PageBtn("", icon = Ic.ThumbUp, selected = c.url in vm.liked, description = tr(R.string.pc_like)) { vm.rate(c, true) }
                    PageBtn("", icon = Ic.ThumbDown, selected = c.url in vm.disliked, description = tr(R.string.pc_dislike)) { vm.rate(c, false) }
                    TvTrailerButton(vm, c, info?.trailer.orEmpty())
                    if (!isSeries && DownloadRules.isDownloadable(c.url)) DownloadButton(vm, c.name, c.url, info?.poster ?: c.logo, Accent)
                }
            }
            Spacer(Modifier.height(14.dp))
            if (isSeries) {
                if (vm.episodes.map { it.season }.distinct().size == 1) Text(
                    tr(R.string.detail_episodes), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.padding(start = edge.start)
                )
                Episodes(vm, c, d, edge)
            }
            val versions by produceState(emptyList<Channel>(), c.url) { this.value = withContext(Dispatchers.Default) { vm.versionsOf(c) } }
            if (versions.isNotEmpty()) Box(Modifier.padding(start = edge.start, end = edge.end, top = 12.dp)) { VersionChips(vm, c, versions) }
            if (vm.franchiseWorks.isNotEmpty()) WorksRow(
                vm, edge, vm.franchiseWorks, R.string.detail_cast_works, "fr|",
                tr(R.string.detail_franchise, vm.franchiseName, vm.franchiseWorks.size, vm.franchiseTotal)
            )
            CastRow(info, edge)
            WorksRow(vm, edge)
            WorksRow(vm, edge, vm.similarWorks, R.string.detail_similar, "sim|")
        }
        if (showFull && info != null) FullDetails(
            c.name, tr(if (isSeries) R.string.detail_type_series else R.string.detail_type_movie), info, fullFocus, edge, narrow = false
        ) { showFull = false }
    }
}

/** The main button. A movie plays or resumes; a series goes on from its current episode, or starts the first one not watched yet. */
@Composable
private fun TvPlayButton(vm: AppViewModel, c: Channel, isSeries: Boolean, modifier: Modifier) {
    if (!isSeries) {
        val h = vm.historyByUrl[c.url]
        PageBtn(tr(if (h != null && !h.finished && h.position > 10_000) R.string.act_resume else R.string.play), primary = true, icon = Ic.Play, modifier = modifier) { vm.play(c) }
        return
    }
    val eps = vm.episodes
    val ci = vm.continueItems.firstOrNull { it.seriesUrl == c.url }?.takeIf { ci ->
        !(vm.historyByUrl[ci.episodeUrl]?.finished == true && eps.isNotEmpty() && VmLogic.nextEpisode(eps, ci.episodeUrl) == null)
    }
    val ep = if (ci != null) eps.firstOrNull { it.url == ci.episodeUrl }
        else eps.firstOrNull { vm.historyByUrl[it.url]?.finished != true } ?: eps.firstOrNull()
    val label = when {
        ci != null -> tr(R.string.act_continue_ep, tr(R.string.ep_label, ci.season, ci.num))
        ep != null -> tr(R.string.act_play_ep, tr(R.string.ep_label, ep.season, ep.num))
        else -> tr(R.string.play)
    }
    PageBtn(label, primary = true, icon = Ic.Play, modifier = modifier) {
        when {
            ep != null -> { vm.epFocusUrl = ep.url; vm.selectSeason(ep.season); vm.playEpisode(c, ep) }
            ci != null -> vm.playContinue(ci)
            else -> vm.playSeriesNow(c)
        }
    }
}

@Composable
private fun TvTrailerButton(vm: AppViewModel, c: Channel, id: String) {
    val ctx = LocalContext.current
    PageBtn(tr(if (id.isNotBlank()) R.string.detail_trailer else R.string.detail_trailer_search)) {
        val url = if (id.isNotBlank()) "https://www.youtube.com/watch?v=" + android.net.Uri.encode(id)
        else "https://www.youtube.com/results?search_query=" + android.net.Uri.encode(c.name + " trailer")
        try {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) { vm.say(S(R.string.detail_no_viewer)) }
    }
}
