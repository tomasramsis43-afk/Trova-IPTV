package com.nabd.tv

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** When the remote has been left alone long enough for the screen saver. */
internal object IdleRules {
    private const val AFTER_MS = 5 * 60_000L

    /** The box puts its own screen saver on, or sleeps, after [systemMs] (0 or less = never): ours comes a little earlier. */
    fun after(systemMs: Long): Long = if (systemMs <= 0) AFTER_MS else (systemMs - 20_000L).coerceIn(60_000L, AFTER_MS)

    /** Clock at the start (true) or the end of the screen, and at the bottom (true) or the top: a new place for every picture. */
    fun place(n: Int): Pair<Boolean, Boolean> = (n % 2 == 0) to (n / 2 % 2 == 0)
}

private const val SLIDE_MS = 14_000L
private const val AWAKE_MS = 30 * 60_000L

/**
 * Screen saver of the TV app: pictures from the viewer's own library with the time. Only on the browsing pages, never over the
 * player, the profile chooser or an open dialog. The keys are handled in [MainActivity], so the page underneath keeps its focus.
 */
@Composable
internal fun IdleGuard(vm: AppViewModel) {
    if (!LocalDevice.current.tv) return
    val ctx = LocalContext.current
    val allowed = vm.idleOn && !vm.inPip && LocalWindowInfo.current.isWindowFocused &&
        (vm.screen == Screen.Main || vm.screen == Screen.Detail || vm.screen == Screen.Settings)
    LaunchedEffect(allowed) {
        if (!allowed) { vm.idle = false; return@LaunchedEffect }
        vm.lastInputAt = SystemClock.uptimeMillis()          // coming back from the player starts the wait again
        while (true) {
            val system = runCatching { Settings.System.getLong(ctx.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT) }.getOrDefault(0L)
            val left = vm.lastInputAt + IdleRules.after(system) - SystemClock.uptimeMillis()
            if (left <= 0 && !vm.idle) { vm.idleTitle = null; vm.idle = true }
            delay(left.coerceIn(1000L, 10_000L))
        }
    }
    if (vm.idle) IdleScreen(vm)
}

private class Slide(val title: Channel, val picture: ImageBitmap, val n: Int)

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IdleScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val view: View = LocalView.current
    var slide by remember { mutableStateOf<Slide?>(null) }
    // The box may go to sleep as usual, only later.
    LaunchedEffect(Unit) { view.keepScreenOn = true; try { delay(AWAKE_MS) } finally { view.keepScreenOn = false } }
    LaunchedEffect(Unit) {
        val shelves = vm.shelves
        val rule = vm.openTitles()
        val pool = withContext(Dispatchers.Default) {
            shelves.flatMap { it.items }.distinctBy { it.url }.filter { kindOf(it) != Kind.Live && rule(it) && !Classifier.isAdult(it) }.shuffled()
        }
        var i = 0; var n = 0; var missed = 0
        while (pool.isNotEmpty()) {
            val c = pool[i++ % pool.size]
            withTimeoutOrNull(4000) {
                ArtStore.resolve(vm, c)
                if (vm.store.tmdbKey.isNotBlank()) snapshotFlow { ArtStore.get(c).settled }.first { it }
            }
            val picture = ArtStore.get(c).backdrop?.let { load(ctx, it) }      // only real wide pictures, and only once loaded
            if (picture == null) { if (++missed >= pool.size) { missed = 0; delay(60_000) }; continue }
            missed = 0
            slide = Slide(c, picture, n++)
            vm.idleTitle = c
            delay(SLIDE_MS)
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { vm.endIdle(open = false) }
    ) {
        Crossfade(slide, animationSpec = tween(1400), label = "idle") { s ->
            Box(Modifier.fillMaxSize()) {
                val atStart = IdleRules.place(s?.n ?: 0).first
                val atBottom = IdleRules.place(s?.n ?: 0).second
                if (s != null) {
                    val zoom = remember { Animatable(1f) }
                    LaunchedEffect(Unit) { zoom.animateTo(1.08f, tween((SLIDE_MS + 3000).toInt(), easing = LinearEasing)) }
                    Image(s.picture, null, Modifier.fillMaxSize().graphicsLayer { scaleX = zoom.value; scaleY = zoom.value }, contentScale = ContentScale.Crop)
                    val shade = Color.Black.copy(alpha = 0.78f)
                    Box(Modifier.fillMaxSize().background(if (atBottom) Brush.verticalGradient(0.45f to Color.Transparent, 1f to shade) else Brush.verticalGradient(0f to shade, 0.55f to Color.Transparent)))
                }
                Row(
                    Modifier.fillMaxWidth().align(if (atBottom) Alignment.BottomCenter else Alignment.TopCenter).padding(horizontal = 48.dp, vertical = 40.dp),
                    horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom
                ) {
                    if (atStart) IdleClock(Alignment.Start) else IdleTitle(vm, s?.title, Alignment.Start)
                    if (atStart) IdleTitle(vm, s?.title, Alignment.End) else IdleClock(Alignment.End)
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IdleClock(side: Alignment.Horizontal) {
    val ctx = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000 - System.currentTimeMillis() % 60_000); now = System.currentTimeMillis() } }
    val time = android.text.format.DateFormat.getTimeFormat(ctx).format(Date(now))
    val day = SimpleDateFormat("EEEE, d MMMM", Locale(Lang.code)).format(Date(now))
    Column(horizontalAlignment = side) {
        Text(time, fontSize = 64.sp, lineHeight = 76.sp, color = Color.White, maxLines = 1)
        Text(day, fontSize = 18.sp, lineHeight = 26.sp, color = OverlayText, maxLines = 1)
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun IdleTitle(vm: AppViewModel, c: Channel?, side: Alignment.Horizontal) {
    Column(Modifier.widthIn(max = 420.dp), horizontalAlignment = side) {
        if (c == null) return@Column
        val kind = kindOf(c)
        val year = remember(c.url) { vm.repo.cachedInfo(c, kind)?.year?.takeIf { it.isNotBlank() } }
        val rating = if (vm.store.tmdbKey.isNotBlank()) TmdbRatings.get(c.url) else ratingBadge(c)
        Text(c.shownName, fontSize = 26.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(tr(if (kind == Kind.Series) R.string.detail_type_series else R.string.detail_type_movie), fontSize = 15.sp, lineHeight = 23.sp, color = OverlayText, maxLines = 1)
            year?.let { Text(it, fontSize = 15.sp, lineHeight = 23.sp, color = OverlayText, maxLines = 1) }
            rating?.let { Text("\u2605 $it", fontSize = 15.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, color = StarOnArt, maxLines = 1) }
        }
        Text(tr(R.string.idle_hint), fontSize = 14.sp, lineHeight = 22.sp, color = OverlayText, maxLines = 1)
    }
}

private suspend fun load(ctx: Context, url: String): ImageBitmap? {
    val m = ctx.resources.displayMetrics
    val res = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(url).size(m.widthPixels, m.heightPixels).build())
    return ((res as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap?.asImageBitmap()
}

/** Leaves the screen saver: back to the page as it was, or into the title that was showing. */
internal fun AppViewModel.endIdle(open: Boolean) {
    val c = idleTitle
    idle = false; idleTitle = null
    lastInputAt = SystemClock.uptimeMillis()
    if (open && c != null) open(c)
}
