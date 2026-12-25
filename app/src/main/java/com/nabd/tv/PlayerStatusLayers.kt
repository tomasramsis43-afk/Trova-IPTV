@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Text

/** Small layers over the video: lock, digit entry, skip button, gesture HUD, spinner. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun BoxScope.PlayerStatusLayers(
    ui: PlayerUiState,
    vm: AppViewModel,
    actions: PlayerActions,
    feedback: GestureFeedback,
    showSkip: Boolean,
    skipLabel: Int,
    doSkip: () -> Unit,
) {
    if (ui.locked && !vm.inPip) {
        Box(Modifier.fillMaxSize().clickable { ui.lockHint = true; ui.ping++ })
        Row(
            Modifier.align(Alignment.Center).background(OverlayScrimStrong, RoundedCornerShape(20.dp))
                .clickable { actions.toggleLock() }.padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("🔒 ${S(if (ui.lockHint) R.string.x_lock_hint else R.string.x_locked)}", color = Color.White, fontSize = 15.sp)
            PlayerRoundButton("", size = 34, icon = Ic.Unlock, description = S(R.string.pc_unlock)) { actions.toggleLock() }
        }
    }

    if (!vm.inPip && ui.digits.isNotEmpty()) {
        Column(Modifier.align(Alignment.TopEnd).padding(32.dp), horizontalAlignment = Alignment.End) {
            Text(ui.digits, fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Accent)
            vm.zapTarget(ui.digits.toIntOrNull() ?: 0)?.let {
                Text(it.name, fontSize = 16.sp, color = Color.White, maxLines = 1,
                    modifier = Modifier.background(OverlayScrimStrong, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 4.dp))
            }
        }
    }

    if (ui.zapBanner && !vm.inPip && !ui.overlay && !ui.locked && ui.error == null) {
        vm.current?.let { c ->
            val (now, next) = vm.nowNext(c)
            Row(
                Modifier.align(Alignment.BottomStart).padding(horizontal = 32.dp, vertical = 36.dp).widthIn(max = 520.dp)
                    .background(OverlayPanel, RoundedCornerShape(14.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (c.number > 0) Text("${c.number}", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = OverlayText)
                coil.compose.AsyncImage(model = c.logo, contentDescription = null, modifier = Modifier.size(44.dp))
                Column(Modifier.weight(1f, fill = false)) {
                    Text((if (c.url in vm.favs) "★ " else "") + c.name, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = Color.White, maxLines = 1)
                    if (now != null) {
                        Text(now.title, fontSize = 13.sp, color = Accent, maxLines = 1)
                        val pct = ((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                        Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(3.dp).background(Color(0x33FFFFFF))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(pct).background(Accent))
                        }
                        Text(
                            "${hm(now.start)} - ${hm(now.stop)}" + (next?.let { " · " + S(R.string.x_next_prog, it.title) } ?: ""),
                            fontSize = 12.sp, color = OverlayText, maxLines = 1
                        )
                    } else if (c.group.isNotBlank()) Text(c.group, fontSize = 13.sp, color = OverlayText, maxLines = 1)
                }
            }
        }
    }

    if (showSkip && !vm.inPip && !ui.locked) {
        Box(
            Modifier.align(Alignment.BottomEnd).padding(horizontal = 24.dp, vertical = 150.dp)
                // Solid like a focused button: with the controls hidden, OK on the remote presses it.
                .background(OverlayFocus, RoundedCornerShape(12.dp))
                .clickable { doSkip() }
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) { Text(S(skipLabel), color = OverlayOnFocus, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
    }

    GestureHud(feedback, Modifier.align(Alignment.Center))
    if (ui.seekHud.isNotEmpty() && !vm.inPip && !ui.locked) {
        // Forward = physical right, backward = physical left, in both LTR and RTL layouts.
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Text(
            ui.seekHud, fontSize = 40.sp, color = Color.White, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .align(if (ui.seekHudForward != rtl) Alignment.CenterEnd else Alignment.CenterStart)
                .padding(horizontal = 48.dp)
                .background(Color(0x99000000), RoundedCornerShape(14.dp))
                .padding(horizontal = 22.dp, vertical = 10.dp)
        )
    }
    if (ui.hudText.isNotEmpty() && !feedback.active && !vm.inPip) {
        Text(
            ui.hudText, fontSize = 20.sp, color = Color.White, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.Center).background(Color(0xBB000000), RoundedCornerShape(10.dp))
                .padding(horizontal = 18.dp, vertical = 10.dp)
        )
    }

    ExitHint(ui.exitHint && !vm.inPip, Modifier.align(Alignment.TopCenter))

    if (ui.status == STATUS_LOADING && !vm.inPip && ui.error == null) {
        androidx.compose.material3.CircularProgressIndicator(
            Modifier.align(Alignment.Center).size(46.dp), color = Accent, strokeWidth = 3.dp
        )
    } else if (ui.status.isNotEmpty() && !vm.inPip && ui.error == null) {
        Text(
            ui.status, color = Color.White, fontSize = 14.sp,
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 90.dp)
                .background(Color(0xAA000000), RoundedCornerShape(8.dp)).padding(12.dp)
        )
    }
}

/** "Press back again to leave": a small pill that slides in at the top, clear of the picture's middle and of the subtitles. */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun ExitHint(shown: Boolean, modifier: Modifier) {
    AnimatedVisibility(
        visible = shown,
        modifier = modifier.padding(top = if (LocalDevice.current.tv) 32.dp else 72.dp),
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { -it },
        exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { -it }
    ) {
        Row(
            Modifier.background(OverlayPanel, RoundedCornerShape(50)).border(1.dp, OverlayLine, RoundedCornerShape(50))
                .padding(start = 14.dp, end = 20.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            NIcon(Ic.Back, Accent, 18.dp)
            Text(S(R.string.player_back_again), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}
