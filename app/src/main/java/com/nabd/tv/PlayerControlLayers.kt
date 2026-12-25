@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.exoplayer.ExoPlayer
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text

/** Top bar, movie/series controls, live controls and the bottom bar over the video. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun BoxScope.PlayerControlLayers(
    ui: PlayerUiState,
    store: Store,
    vm: AppViewModel,
    actions: PlayerActions,
    player: ExoPlayer,
    chRef: State<Channel>,
    live: Boolean,
    vod: Boolean,
    dev: Device,
    seriesKey: String?,
    thumbnails: ThumbnailLoader?,
    timelineFocus: FocusRequester,
    playFocus: FocusRequester,
    popupState: MutableState<PopupKind?>,
    popupSubState: MutableState<String?>,
    openSheet: (PlayerTab) -> Unit,
) {
    val ch = chRef.value
    var popup by popupState
    var popupSub by popupSubState
    // One look for everything that is playing; nothing else may be open over the video.
    val shown = ui.overlay && !ui.locked && !vm.inPip && ui.sheet == null && ui.error == null && ui.resumeAt <= 0L
    fun togglePopup(k: PopupKind) { popupSub = null; popup = if (popup == k) null else k }

    // Movies, episodes, catch-up and recordings.
    if (shown && !live && !ui.showJump && ui.nextEp == null && !ui.ended) {
        val ep = if (seriesKey != null) vm.episodes.firstOrNull { it.url == ch.url } else null
        val epLine = ep?.let { S(R.string.player_season_ep, it.season, it.num) }
        val video = player.videoFormat?.let { "${it.width}×${it.height}" }
        VodOverlay(
            // TV: the series on top with the episode under it. Touch: only the season and episode number.
            title = if (epLine == null) ch.name else if (dev.tv) vm.detail?.name ?: ch.name else epLine,
            subtitle = if (!dev.tv) video else if (ep != null) listOfNotNull(epLine, ep.title.takeIf { it.isNotBlank() }).joinToString(" · ") else if (!vod) ch.group else null,
            ui = ui, thumbnails = thumbnails, seekInterval = ui.seekInterval,
            hasPrev = vm.hasPreviousEpisode(ch), hasNext = vm.hasNextEpisode(ch),
            hasEpisodes = vm.episodes.any { it.url == ch.url },
            timelineFocus = timelineFocus, playFocus = playFocus,
            onBack = { vm.stop() }, onToggle = { actions.togglePlay() },
            onSeekBy = actions.seekBy, onSeekTo = actions.seekTo,
            onPrev = { actions.prevEpisode() }, onNext = { actions.nextEpisode() },
            onSubs = { togglePopup(PopupKind.Subs) }, onEpisodes = { togglePopup(PopupKind.Episodes) }, onSettings = { togglePopup(PopupKind.Settings) },
            onPip = { actions.enterPip() }, onLock = { actions.toggleLock() },
            onInteract = actions.interact
        )
    }

    // Movies / series: time left (counting down) while the controls are hidden.
    if (vod && !ui.overlay && !vm.inPip && ui.sheet == null && ui.error == null && ui.resumeAt <= 0L &&
        !ui.showJump && ui.nextEp == null && !ui.ended && ui.duration > 0L
    ) {
        VodMiniBar(ui.position, ui.duration, dev.tv)
    }

    // Live TV: same icon-based controls as movies and series.
    if (shown && live) {
        val (now, next) = vm.nowNext(chRef.value)
        LiveOverlay(
            title = (if (chRef.value.url in vm.favs) "★ " else "") + chRef.value.name,
            group = chRef.value.group,
            logo = chRef.value.logo,
            nowTitle = now?.title,
            nowProgress = now?.let { ((System.currentTimeMillis() - it.start).toFloat() / (it.stop - it.start).coerceAtLeast(1)).coerceIn(0f, 1f) },
            timeLine = now?.let { "${hm(it.start)} - ${hm(it.stop)}" + (next?.let { n -> " · " + S(R.string.x_next_prog, n.title) } ?: "") },
            behindLive = player.isCurrentMediaItemLive && player.currentLiveOffset > 8_000L,
            ui = ui, thumbnails = thumbnails, seekInterval = ui.seekInterval,
            timelineFocus = timelineFocus, playFocus = playFocus,
            onBack = { vm.stop() }, onToggle = { actions.togglePlay() },
            onSeekBy = actions.seekBy, onSeekTo = actions.seekTo,
            onRewind = { rewindLive(vm, player, chRef.value.url, ui.seekInterval); ui.ping++ },
            onLiveEdge = { player.seekToDefaultPosition(); ui.ping++ },
            onChannels = { actions.openChannels() },
            onSubs = { if (dev.tv) togglePopup(PopupKind.Subs) else openSheet(PlayerTab.Subtitles) },
            onSettings = { if (dev.tv) togglePopup(PopupKind.Settings) else openSheet(PlayerTab.Playback) },
            onPip = { actions.enterPip() }, onLock = { actions.toggleLock() },
            onInteract = actions.interact,
            number = chRef.value.number,
            startTime = now?.let { hm(it.start) }, endTime = now?.let { hm(it.stop) },
            nextLine = next?.let { n -> S(R.string.live_next_at, hm(n.start), n.title) },
            clock = hm(System.currentTimeMillis()),
            isFav = chRef.value.url in vm.favs,
            onFav = {
                vm.toggleFav(chRef.value)
                ui.hudText = if (chRef.value.url in vm.favs) "★ " + S(R.string.cap_fav_added) else "☆ " + S(R.string.cap_fav_removed)
                ui.ping++
            }
        )
    }

    // The small menus of both bars.
    if (shown && !ui.showJump && ui.nextEp == null && !ui.ended) popup?.let { k ->
        PlayerPopup(
            kind = k, sub = popupSub, onSub = { popupSub = it }, onClose = { popup = null; popupSub = null },
            onMore = { tab -> popup = null; popupSub = null; openSheet(tab) },
            hasEpisodes = vm.episodes.any { it.url == ch.url },
            ui = ui, store = store, vm = vm, actions = actions, player = player, live = live, ch = ch
        )
    }
}

/** Only the time left, counting down, in the bottom corner when the full controls are hidden (no bar, no label). */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun BoxScope.VodMiniBar(position: Long, duration: Long, tv: Boolean) {
    Text(
        fmtTime((duration - position).coerceAtLeast(0L)),
        color = Color(0xE6FFFFFF), fontSize = if (tv) 18.sp else 14.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.align(Alignment.BottomEnd).padding(end = if (tv) 48.dp else 14.dp, bottom = if (tv) 18.dp else 10.dp)
            .clip(RoundedCornerShape(8.dp)).background(Color(0x73000000)).padding(horizontal = 12.dp, vertical = 4.dp)
    )
}
