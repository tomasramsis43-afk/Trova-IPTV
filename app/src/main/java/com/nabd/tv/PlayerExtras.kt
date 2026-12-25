@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.Text
import coil.compose.AsyncImage

fun Context.findActivity(): Activity? {
    var c: Context = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

/** Pending "go back N seconds" request that is applied once an HLS (seekable) stream is ready. */
object LiveRewind { @Volatile var pending = 0 }

/**
 * Live rewind (time-shift). HLS streams expose a DVR window we can seek in; plain .ts streams cannot,
 * so for those we reopen the same channel as .m3u8 and apply the rewind when it is ready.
 */
fun rewindLive(vm: AppViewModel, player: ExoPlayer, url: String, sec: Int) {
    if (player.isCurrentMediaItemSeekable) {
        player.seekTo(maxOf(0L, player.currentPosition - sec * 1000L))
        vm.say(S(R.string.x_player_back, sec))
    } else if (url.endsWith(".ts")) {
        LiveRewind.pending = sec
        player.setMediaItem(MediaItem.fromUri(url.removeSuffix(".ts") + ".m3u8"))
        player.prepare(); player.playWhenReady = true
        vm.say(S(R.string.a_2bbc14f2))
    } else vm.say(S(R.string.a_32fe8f74))
}

/** Channel list that slides over the video, so you can switch channels without leaving the stream. */
@Composable
fun ChannelPanel(vm: AppViewModel, current: Channel, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val list = vm.zapList
    val idx = list.indexOfFirst { it.url == current.url }.coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, idx - 2))
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { fr.focusWhenReady() }
    val dev = LocalDevice.current
    Column(
        modifier.fillMaxWidth(0.5f).widthIn(max = if (dev.tv) 380.dp else 320.dp).fillMaxHeight().background(OverlayPanel)
            .padding(horizontal = if (dev.tv) 36.dp else 12.dp, vertical = if (dev.tv) 27.dp else 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(S(R.string.x_channels_title, list.size), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.weight(1f))
            if (!dev.tv) Text("✕", color = TextSecondary, fontSize = 18.sp, modifier = Modifier.clickable { onClose() }.padding(8.dp))
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(list.size) { i ->
                val c = list[i]
                val sel = c.url == current.url
                Focusable(
                    selected = sel, onClick = { vm.switchTo(c); onClose() }, zoom = 1f,
                    modifier = Modifier.fillMaxWidth().then(if (sel) Modifier.focusRequester(fr) else Modifier)
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (c.number > 0) Text("${c.number}", fontSize = 12.sp, color = TextSecondary, modifier = Modifier.widthIn(min = 26.dp))
                        AsyncImage(model = c.logo, contentDescription = null, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                (if (c.url in vm.favs) "★ " else "") + c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                                color = if (sel) Accent else Color.White,
                                fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                            )
                            vm.nowNext(c).first?.let {
                                Text(it.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}
