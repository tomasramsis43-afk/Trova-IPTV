package com.nabd.tv

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import kotlinx.coroutines.delay

/** When a silent piece of the film may play behind its name. It is a second stream for the provider, so it gives way to every other one. */
internal object PreviewRules {
    const val REST_MS = 3_000L      // the remote stays on the title this long first
    const val CLIP_MS = 40_000L
    const val START_MS = 5 * 60_000L        // past the opening titles

    fun allowed(on: Boolean, film: Boolean, locked: Boolean, onPicture: Boolean, streamBusy: Boolean): Boolean =
        on && film && !locked && onPicture && !streamBusy
}

/** The silent piece of [c] over its picture while [onPicture]; anything that goes wrong just leaves the picture. */
@Composable
internal fun FilmPreview(vm: AppViewModel, c: Channel, onPicture: Boolean) {
    val state by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val downloads by Downloads.items.collectAsState()
    val busy = downloads.any { it.status == DlStatus.Downloading } || vm.recordings.any { it.status == RecStatus.Recording }
    val here = onPicture && vm.screen == Screen.Detail && vm.menu == null && !vm.idle && state.isAtLeast(Lifecycle.State.STARTED)
    val may = PreviewRules.allowed(vm.previewOn, kindOf(c) == Kind.Movie, vm.parental.needsPin(c), here, busy)
    var run by remember(c.url) { mutableStateOf(false) }
    LaunchedEffect(c.url, may) {
        run = false
        if (!may) return@LaunchedEffect
        delay(PreviewRules.REST_MS)
        run = true
    }
    if (may && run) key(c.url) { PreviewClip(vm, c) { run = false } }
}

@OptIn(UnstableApi::class)
@Composable
private fun PreviewClip(vm: AppViewModel, c: Channel, onEnd: () -> Unit) {
    val ctx = LocalContext.current
    val end by rememberUpdatedState(onEnd)
    var seen by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    var ratio by remember { mutableFloatStateOf(16f / 9f) }
    val player = remember {
        buildPlayer(ctx, vm.store, live = false).apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
            volume = 0f
            setPlaybackSpeed(1f)
            trackSelectionParameters = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, true).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { seen = true }
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) ratio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
            override fun onPlayerError(error: PlaybackException) { end() }
            override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) end() }
        }
        player.addListener(l)
        player.setMediaItem(mediaItemFor(c.url), PreviewRules.START_MS)
        player.prepare()
        player.playWhenReady = true
        onDispose { player.removeListener(l); player.release() }
    }
    LaunchedEffect(seen) {
        delay(if (seen) PreviewRules.CLIP_MS else 20_000L)     // no picture by then: give the connection back
        if (seen) { closing = true; delay(700) }
        end()
    }
    val shown = animateFloatAsState(if (seen && !closing) 1f else 0f, tween(600), label = "preview")
    AndroidView(
        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown.value },
        factory = { x ->
            AspectRatioFrameLayout(x).apply {
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                addView(TextureView(x).also { player.setVideoTextureView(it) }, android.widget.FrameLayout.LayoutParams(-1, -1, android.view.Gravity.CENTER))
            }
        },
        update = { it.setAspectRatio(ratio) }
    )
}
