package com.nabd.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/**
 * TV home, movies and series: the artwork of the title under the remote fills the whole screen, its facts and buttons sit on the start side,
 * and [row] (one row of cards) takes the rest. [inset] keeps the content clear of the side menu; [shift] moves it
 * aside, in pixels, while something else is open at the start (read only while drawing).
 */
@Composable
internal fun TvHome(vm: AppViewModel, d: Device, c: Channel, inset: Dp, shift: () -> Float = { 0f }, row: @Composable (Modifier) -> Unit) {
    val edge = edgePad(d)
    val intro = remember { Animatable(0f) }
    LaunchedEffect(Unit) { intro.animateTo(1f, tween(320)) }
    Box(Modifier.fillMaxSize()) {
        TvBackdrop(vm, c)
        Column(Modifier.fillMaxSize().padding(start = inset).graphicsLayer { translationX = shift(); alpha = intro.value }) {
            // Only the buttons take the focus here, so Up from the first row always lands on something visible.
            Box(Modifier.fillMaxWidth().height(d.oneRowHeroHeight).padding(start = edge.start, end = edge.end, bottom = 14.dp)) {
                Column(Modifier.align(Alignment.BottomStart)) {
                    TvTitleBlock(vm, c, vm.homeInfo?.takeIf { vm.homeInfoUrl == c.url }, plotLines = 2, steady = true)
                    Spacer(Modifier.height(12.dp))
                    TvHomeActions(vm, c)
                }
            }
            row(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun TvHomeActions(vm: AppViewModel, c: Channel) {
    val kind = kindOf(c)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        when (kind) {
            Kind.Live -> PageBtn(tr(R.string.play), primary = true, icon = Ic.Play) { vm.play(c) }
            Kind.Movie -> {
                val h = vm.historyByUrl[c.url]
                PageBtn(tr(if (h != null && !h.finished && h.position > 10_000) R.string.act_resume else R.string.play), primary = true, icon = Ic.Play) { vm.play(c) }
                PageBtn(tr(R.string.details)) { vm.openDetail(c) }
            }
            Kind.Series -> {
                val ci = vm.continueItems.firstOrNull { it.seriesUrl == c.url }
                if (ci != null) PageBtn(tr(R.string.act_continue_ep, tr(R.string.ep_label, ci.season, ci.num)), primary = true, icon = Ic.Play) { vm.playContinue(ci) }
                PageBtn(tr(R.string.detail_episodes), primary = ci == null) { vm.openDetail(c) }
            }
        }
        val fav = c.url in vm.favs
        PageBtn((if (fav) "\u2605 " else "+ ") + tr(if (fav) R.string.cap_fav_remove else R.string.cap_fav_add)) { vm.toggleFav(c) }
    }
}

/** Strength of the washes on screen now. */
private val lastWash = floatArrayOf(1f)

/**
 * Full-screen artwork with the washes that keep the text side and the lower rows readable. The picture follows the title
 * only once the remote rests on it and its artwork is known, so walking along a row does not load a full-screen image per
 * card or flash an empty frame between two pictures. It also lights the page (see [Ambient]). [wash] is how strong the washes are: 0 shows the bare picture;
 * a new page starts from the strength the last one ended with, so a title opens out of the same picture.
 */
@Composable
internal fun TvBackdrop(vm: AppViewModel, c: Channel, wash: () -> Float = { 1f }) {
    var shown by remember { mutableStateOf(c) }
    LaunchedEffect(c.url) {
        if (shown.url == c.url) return@LaunchedEffect
        delay(220)
        withTimeoutOrNull(2500) {
            ArtStore.resolve(vm, c)
            // The card's own lookup may already be running (then the call above returns at once): wait for its result.
            if (kindOf(c) != Kind.Live && vm.store.tmdbKey.isNotBlank()) snapshotFlow { ArtStore.get(c).settled }.first { it }
        }
        shown = c
    }
    val ctx = LocalContext.current
    val owner = remember { Any() }
    val art = if (kindOf(shown) == Kind.Live || !Ui.artLight) null else ArtStore.get(shown).pick(true)
    DisposableEffect(owner) { onDispose { Ambient.clear(owner) } }
    LaunchedEffect(shown.url, art) { Ambient.show(owner, ArtworkPaletteCache.peek(art) ?: ArtworkPaletteCache.load(ctx, art)) }
    val from = remember { lastWash[0] }
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(520)) }
    val strength = { (from + (wash() - from) * enter.value).also { lastWash[0] = it } }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Ambient.page.value) }) {
        if (kindOf(shown) == Kind.Live) AsyncImage(
            model = shown.logo, contentDescription = null, contentScale = ContentScale.Fit, alignment = Alignment.Center,
            modifier = Modifier.fillMaxSize().padding(start = 320.dp, top = 40.dp, end = 40.dp, bottom = 260.dp).alpha(0.5f)
        ) else AdaptiveArtImage(vm, shown, landscape = true, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = strength() }.drawWithCache {
            val bg = Ambient.page.value
            val side = listOf(0f to bg.copy(alpha = 0.94f), 0.08f to bg.copy(alpha = 0.94f), 0.36f to bg.copy(alpha = 0.72f), 0.68f to bg.copy(alpha = 0f), 1f to bg.copy(alpha = 0f))
            val stops = if (rtl) side.map { (1f - it.first) to it.second }.reversed() else side
            val across = Brush.horizontalGradient(*stops.toTypedArray())
            val down = Brush.verticalGradient(0.38f to bg.copy(alpha = 0f), 0.66f to bg.copy(alpha = 0.9f), 0.86f to bg)
            onDrawBehind { drawRect(across); drawRect(down) }
        })
    }
}

/**
 * Name (logo when there is one), facts in one quiet line and the start of the story. Shared by the home and the title page.
 * [steady]: every line keeps its place while the details load, for a page that goes from title to title.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvTitleBlock(vm: AppViewModel, c: Channel, info: VodInfo?, plotLines: Int, steady: Boolean = false) {
    val kind = kindOf(c)
    Column(Modifier.widthIn(max = 480.dp)) {
        Box(if (steady) Modifier.height(64.dp) else Modifier, contentAlignment = Alignment.CenterStart) { TitleLogo(c.name, kind, null, height = 64.dp, onLight = !Ui.dark) {
            Text(c.shownName, fontSize = 36.sp, lineHeight = 46.sp, fontWeight = FontWeight.ExtraBold, color = Ink, maxLines = if (plotLines > 2) 2 else 1, overflow = TextOverflow.Ellipsis)
        } }
        val rating = (if (vm.store.tmdbKey.isNotBlank()) info?.rating else info?.rating?.takeIf { it.isNotBlank() } ?: ratingBadge(c))
            ?.takeIf { it.isNotBlank() && it != "0" && it != "0.0" }
        val facts = buildList {
            if (kind == Kind.Live) add(tr(R.string.live_now_badge))
            else add(tr(if (kind == Kind.Series) R.string.detail_type_series else R.string.detail_type_movie))
            info?.year?.takeIf { it.isNotBlank() }?.let { add(it) }
            info?.duration?.takeIf { it.isNotBlank() }?.let { add(it) }
            info?.genre?.split(',', '\u060C', '/')?.map { it.trim() }?.filter { it.isNotEmpty() }?.take(2)?.let { addAll(it) }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            val star: @Composable () -> Unit = { rating?.let { Text("\u2605 $it", fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold, color = Accent2, maxLines = 1) } }
            if (!steady) star()
            facts.forEach { Text(it, fontSize = 15.sp, lineHeight = 21.sp, color = TextSecondary, maxLines = 1) }
            if (steady) star()          // it arrives with the details: last, so it does not push the others
        }
        val plot = info?.plot?.trim().orEmpty()
        if (steady || plot.isNotEmpty()) { Spacer(Modifier.height(8.dp)); TvStory(plot, plotLines, if (steady) plotLines else 1) }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun TvStory(text: String, lines: Int, minLines: Int = 1) =
    Text(text, fontSize = 14.sp, lineHeight = 22.sp, color = if (Ui.dark) Color(0xFFD3E0EC) else Ink, minLines = minLines, maxLines = lines, overflow = TextOverflow.Ellipsis)
