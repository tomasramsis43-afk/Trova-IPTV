package com.nabd.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Movie / series page on TV. It opens on the bare picture with only the name on it: left / right step to the previous / next
 * title, OK plays. Down brings in the page (name, facts, buttons with Play focused, story, episodes, cast, related titles);
 * Up from the buttons goes back to the picture. Channel +/- steps to the next / previous title from anywhere.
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
    val density = LocalDensity.current
    val heroFocus = remember { FocusRequester() }
    // Coming back from an episode opens the page itself, where the episode row takes the focus a moment later.
    var hero by remember { mutableStateOf(!(isSeries && vm.epFocusUrl != null)) }
    // The picture stays from the page before; its shade lifts and then the name comes up on it.
    val intro = remember { Animatable(if (hero) 0f else 1f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(450, delayMillis = 200)) }
    val page = animateFloatAsState(if (hero) 0f else 1f, tween(260), label = "detailPage")   // read only while drawing
    val playFocus = remember { FocusRequester() }
    val storyFocus = remember { FocusRequester() }
    val fullFocus = remember { FocusRequester() }
    var showFull by remember { mutableStateOf(false) }
    var fullWasOpen by remember { mutableStateOf(false) }
    // The episodes are read against a quiet, blurred copy of the picture; the title and the buttons keep the sharp one.
    var inEpisodes by remember(c.url) { mutableStateOf(false) }
    val episodesTop = remember { intArrayOf(0) }
    val low by remember(c.url) { derivedStateOf { isSeries && (inEpisodes || scroll.value > 0) } }
    val soft = animateFloatAsState(if (low) 1f else 0f, tween(300), label = "softBackdrop")
    LaunchedEffect(inEpisodes) {
        if (!inEpisodes) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }        // after the page's own scroll to the focused card, which this one replaces
        scroll.animateScrollTo((episodesTop[0] - with(density) { 28.dp.roundToPx() }).coerceAtLeast(0))
    }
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
        val target = if (isSeries && vm.epFocusUrl != null) playFocus else heroFocus
        runCatching { target.requestFocus() }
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
        TvBackdrop(vm, c, wash = { page.value })
        FilmPreview(vm, c, onPicture = hero && !showFull)
        if (isSeries) SoftBackdrop(ArtStore.get(c).pick(true)) { soft.value * page.value }
        HeroTitle(
            c, shown = { (1f - page.value) * intro.value }, onStep = { vm.stepDetail(it) }, onDown = { runCatching { playFocus.requestFocus() } }, onPlay = mainAction(vm, c, isSeries).second,
            // Above the page only while it is the active one, so an air mouse reaches whatever is visible.
            modifier = Modifier.zIndex(if (hero) 1f else 0f).focusRequester(heroFocus).onFocusChanged { if (it.isFocused) hero = true }
        )
        Column(
            Modifier.fillMaxSize().graphicsLayer { alpha = page.value; translationY = (1f - page.value) * 72.dp.toPx() }
                .onFocusChanged { if (it.hasFocus) hero = false }
                .verticalScroll(scroll).padding(bottom = 32.dp)
        ) {
            Spacer(Modifier.height(48.dp))
            // The text side and the buttons always show together: focus coming back up here returns the page to its top.
            Column(
                Modifier.padding(start = edge.start, end = edge.end)
                    .onFocusChanged { if (it.hasFocus && scroll.value > 0) scope.launch { scroll.animateScrollTo(0) } }
            ) {
                TvTitleBlock(vm, c, info?.copy(plot = ""), plotLines = 3)   // the story has its own place, under the buttons
                if (isSeries) vm.nextAir?.let { Spacer(Modifier.height(8.dp)); NextAirChips(it) }
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    Modifier.onPreviewKeyEvent { e ->
                        if (e.nativeKeyEvent.keyCode != KeyEvent.KEYCODE_DPAD_UP) return@onPreviewKeyEvent false
                        if (e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN) runCatching { heroFocus.requestFocus() }
                        true
                    },
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvPlayButton(vm, c, isSeries, Modifier.focusRequester(playFocus))
                    PageBtn(tr(if (c.url in vm.favs) R.string.detail_fav_on else R.string.detail_fav_off)) { vm.toggleFav(c) }
                    PageBtn("", icon = Ic.ThumbUp, selected = c.url in vm.liked, description = tr(R.string.pc_like)) { vm.rate(c, true) }
                    PageBtn("", icon = Ic.ThumbDown, selected = c.url in vm.disliked, description = tr(R.string.pc_dislike)) { vm.rate(c, false) }
                    TvTrailerButton(vm, c, info?.trailer.orEmpty())
                    if (!isSeries && DownloadRules.isDownloadable(c.url)) DownloadButton(vm, c.name, c.url, info?.poster ?: c.logo, Accent)
                }
                val plot = info?.plot?.trim().orEmpty()
                if (plot.isNotEmpty()) {
                    // OK on the story opens the full details. The fill reaches past the text, so the text itself stays aligned.
                    var on by remember { mutableStateOf(false) }
                    Spacer(Modifier.height(10.dp))
                    Box(
                        Modifier.widthIn(max = 620.dp).offset(x = (-10).dp).focusRequester(storyFocus).onFocusChanged { on = it.isFocused }
                            .clip(RoundedCornerShape(10.dp)).background(if (on) Ink.copy(alpha = 0.16f) else Color.Transparent)
                            .clickable { showFull = true }.padding(horizontal = 10.dp, vertical = 4.dp)
                    ) { TvStory(plot, 3) }
                }
            }
            Spacer(Modifier.height(14.dp))
            if (isSeries) Column(
                Modifier.onGloballyPositioned { episodesTop[0] = it.positionInParent().y.roundToInt() }.onFocusChanged { inEpisodes = it.hasFocus }
            ) {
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
            c.shownName, tr(if (isSeries) R.string.detail_type_series else R.string.detail_type_movie), info, fullFocus, edge, narrow = false
        ) { showFull = false }
    }
}

/** Blurred, dimmed copy of the title's picture, faded in by [shown] (read only while drawing). */
@Composable
private fun SoftBackdrop(url: String?, shown: () -> Float) {
    if (url.isNullOrBlank()) return
    val ctx = LocalContext.current
    val req = remember(url) { ImageRequest.Builder(ctx).data(url).size(256, 144).transformations(SoftBlur).build() }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown() }.drawBehind { drawRect(Ambient.page.value) }) {
        AsyncImage(model = req, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().alpha(0.5f))
    }
}

/** The picture as the page opens: only the name on it. It holds the focus itself, so every key of the remote is handled here. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun HeroTitle(c: Channel, shown: () -> Float, onStep: (Int) -> Unit, onDown: () -> Unit, onPlay: () -> Unit, modifier: Modifier) {
    // OK counts only when it was pressed here: the press that opened the page must not also start playback.
    val okDown = remember { BooleanArray(1) }
    Box(
        modifier.fillMaxSize()
            .onPreviewKeyEvent { e ->
                val down = e.nativeKeyEvent.action == KeyEvent.ACTION_DOWN
                when (e.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> { if (down) onStep(-1); true }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> { if (down) onStep(1); true }
                    KeyEvent.KEYCODE_DPAD_DOWN -> { if (down) onDown(); true }
                    KeyEvent.KEYCODE_DPAD_UP -> true
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (down) { if (e.nativeKeyEvent.repeatCount == 0) okDown[0] = true }
                        else if (okDown[0]) { okDown[0] = false; onPlay() }
                        true
                    }
                    else -> false
                }
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onPlay)
            .graphicsLayer { alpha = shown() }
            .background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Scrim.copy(alpha = 0.6f))),
        contentAlignment = Alignment.BottomCenter
    ) {
        Box(Modifier.padding(bottom = 96.dp), contentAlignment = Alignment.Center) {
            TitleLogo(c.name, kindOf(c), null, height = 88.dp, alignment = Alignment.Center) {
                Text(
                    c.shownName, modifier = Modifier.widthIn(max = 560.dp), textAlign = TextAlign.Center, color = Color.White,
                    style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 3f), 14f)),
                    fontSize = 36.sp, lineHeight = 46.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Label and action of the main button (OK on the picture does the same). A movie plays or resumes; a series goes on from its
 * current episode, or starts the first one not watched yet.
 */
@Composable
private fun mainAction(vm: AppViewModel, c: Channel, isSeries: Boolean): Pair<String, () -> Unit> {
    if (!isSeries) {
        val h = vm.historyByUrl[c.url]
        return tr(if (h != null && !h.finished && h.position > 10_000) R.string.act_resume else R.string.play) to { vm.play(c) }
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
    return label to {
        when {
            ep != null -> { vm.epFocusUrl = ep.url; vm.selectSeason(ep.season); vm.playEpisode(c, ep) }
            ci != null -> vm.playContinue(ci)
            else -> vm.playSeriesNow(c)
        }
    }
}

@Composable
private fun TvPlayButton(vm: AppViewModel, c: Channel, isSeries: Boolean, modifier: Modifier) {
    val (label, act) = mainAction(vm, c, isSeries)
    PageBtn(label, primary = true, icon = Ic.Play, modifier = modifier) { act() }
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
