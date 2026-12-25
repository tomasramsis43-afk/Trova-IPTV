package com.nabd.tv

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

private val SplashBg = Color(0xFF06121F)        // same as the window background, so the start has no flash
private val SplashMark = Color(0xFF2FD3C5)
private val SplashTile = Color(0xFF10263A)
private val SplashText = Color(0xFFB4C4D4)

/**
 * Start-up screen: the logo, the name and a thin progress line beside a slanted wall of posters that drifts slowly while the
 * cached lists load; then the app fades into the home screen. It waits for real data, but never for less than ~1.5 s
 * (so the animation is seen, not flashed) nor for more than 9 s (so a slow server cannot trap you here).
 */
@Composable
fun SplashScreen(vm: AppViewModel) {
    val d = LocalDevice.current
    LaunchedEffect(Unit) {
        var t0 = System.currentTimeMillis()
        var okSince = 0L
        while (true) {
            delay(100)
            val now = System.currentTimeMillis()
            if (vm.error != null && vm.all.isEmpty()) { okSince = 0L; t0 = now; continue }   // failed: stay here, with Retry / Settings
            if (vm.startupReady()) { if (okSince == 0L) okSince = now } else okSince = 0L
            val stable = okSince != 0L && now - okSince >= 400
            if ((stable && now - t0 >= 1500) || now - t0 >= 9000) break
        }
        vm.splashDone = true
    }

    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }

    val failed = vm.error != null && vm.all.isEmpty()
    val channels = vm.loading || vm.all.isEmpty()
    val prog = animateFloatAsState(if (channels) 0.25f else if (vm.vodLoading) 0.7f else 1f, tween(700, easing = FastOutSlowInEasing), label = "prog")
    val status = tr(if (channels) R.string.splash_status_live else if (vm.vodLoading) R.string.splash_status_vod else R.string.splash_status_ready)
    val upright = d.portrait
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val edge = edgePad(d)

    Box(Modifier.fillMaxSize().background(SplashBg).clipToBounds()) {
        PosterWall(vm.splashPosters, d, rtl, Modifier.align(if (upright) Alignment.TopCenter else Alignment.TopEnd)) { enter.value }
        // Solid behind the text, clear over the posters.
        val shade = arrayOf(0f to SplashBg, 0.34f to SplashBg, 0.52f to SplashBg.copy(alpha = 0.8f), 0.85f to SplashBg.copy(alpha = 0.13f), 1f to SplashBg.copy(alpha = 0.13f))
        val flipped = shade.map { (1f - it.first) to it.second }.reversed().toTypedArray()
        Box(
            Modifier.fillMaxSize().background(
                if (upright) Brush.verticalGradient(*flipped) else if (rtl) Brush.horizontalGradient(*flipped) else Brush.horizontalGradient(*shade)
            )
        )
        Column(
            Modifier.align(if (upright) Alignment.BottomStart else Alignment.CenterStart)
                .padding(start = edge.start + if (d.tv) 40.dp else 10.dp, end = edge.end, bottom = if (upright) 72.dp else 0.dp)
                .graphicsLayer { alpha = enter.value; translationY = (1f - enter.value) * 24.dp.toPx() }
        ) {
            Image(painterResource(R.drawable.logo_leaves), contentDescription = null, modifier = Modifier.size(if (d.tv) 76.dp else 60.dp))
            Spacer(Modifier.height(20.dp))
            if (!failed) {
                Text(tr(R.string.app_name), color = Color.White, fontSize = if (d.tv) 46.sp else 36.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(6.dp))
                Text(status, color = SplashText, fontSize = if (d.tv) 18.sp else 15.sp)
                Spacer(Modifier.height(24.dp))
                Box(
                    Modifier.size(if (d.tv) 300.dp else 220.dp, 6.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.15f))
                        .drawBehind {
                            val w = size.width * prog.value
                            drawRoundRect(SplashMark, Offset(if (rtl) size.width - w else 0f, 0f), Size(w, size.height), CornerRadius(size.height / 2))
                        }
                )
            } else {
                Text(tr(R.string.splash_failed_title), color = Color.White, fontSize = if (d.tv) 28.sp else 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(tr(R.string.splash_failed_hint), color = SplashText, fontSize = 15.sp, modifier = Modifier.widthIn(max = 340.dp))
                Spacer(Modifier.height(22.dp))
                val retryFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(300); runCatching { retryFocus.requestFocus() } }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SplashBtn(tr(R.string.splash_retry), primary = true, focus = retryFocus) { vm.load(true) }
                    SplashBtn(tr(R.string.splash_settings), primary = false) { vm.splashDone = true; vm.openSettings() }
                }
            }
        }
    }
}

/** Slanted columns of posters; neighbours drift in opposite directions. Tiles stay plain until (or unless) there is a poster. */
@Composable
private fun PosterWall(posters: List<String>, d: Device, rtl: Boolean, modifier: Modifier, shown: () -> Float) {
    val w = (if (d.portrait) d.widthDp * 0.3f else d.heightDp * 0.245f).coerceIn(84f, 230f).dp
    val drift = rememberInfiniteTransition(label = "wall")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(14_000, easing = LinearEasing), RepeatMode.Reverse), label = "drift")
    Row(
        modifier.wrapContentSize(if (d.portrait) Alignment.TopCenter else Alignment.TopEnd, unbounded = true)
            .offset(x = if (d.portrait) 0.dp else w * 0.53f, y = -w * 1.29f)
            .graphicsLayer { rotationZ = if (rtl) -12f else 12f; alpha = shown() },
        horizontalArrangement = Arrangement.spacedBy(w * 0.12f)
    ) {
        repeat(4) { c ->
            Column(
                Modifier.graphicsLayer { translationY = -w.toPx() * 0.68f * (if (c % 2 == 0) drift.value else 1f - drift.value) },
                verticalArrangement = Arrangement.spacedBy(w * 0.12f)
            ) {
                repeat(5) { r ->
                    Box(Modifier.size(w, w * 1.5f).clip(RoundedCornerShape(14.dp)).background(SplashTile)) {
                        posters.getOrNull(r * 4 + c)?.let { u ->
                            AsyncImage(model = cardSized(u), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SplashBtn(label: String, primary: Boolean, focus: FocusRequester? = null, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Box(
        Modifier
            .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(if (focused) Color.White else if (primary) SplashMark else Color(0x22FFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (focused || primary) Color(0xFF0B0F14) else Color.White)
    }
}
