@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.nabd.tv

import android.media.AudioManager
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.input.key.*

/** TV remote / hardware keys while the player is on screen. Returns true when the key was consumed. */
internal fun PlayerCore.handleRemoteKey(ev: KeyEvent): Boolean {
        // Back is sent to the back handlers from the key itself. Left alone, Compose uses the first press to move the focus
        // from the focused button out to the player and swallows it: the controls stayed up and no arrow reached them.
        if (ev.key == Key.Back) {
            val dispatcher = (act as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher ?: return false
            if (ev.type == KeyEventType.KeyDown && ev.nativeKeyEvent.repeatCount == 0) dispatcher.onBackPressed()
            return true
        }
        if (ev.key == Key.Escape) return ev.type == KeyEventType.KeyDown   // the activity turns its release into Back
        if (ev.type != KeyEventType.KeyDown) return false
        if (ui.panel || ui.resumeAt > 0 || ui.error != null || ui.ended || ui.nextEp != null) return false

        when (ev.key) {
            Key.MediaPlayPause -> { actions.togglePlay(); return true }
            Key.MediaPlay -> { actions.play(); return true }
            Key.MediaPause -> { actions.pause(); return true }
            Key.MediaFastForward -> { actions.seekBy(30_000L); showSeekHud(30_000L); return true }
            Key.MediaRewind -> { actions.seekBy(-30_000L); showSeekHud(-30_000L); return true }
            Key.MediaNext -> { actions.nextVideo(); return true }
            Key.MediaPrevious -> { actions.prevVideo(); return true }
        }

        val digit = when (ev.key) {
            Key.Zero, Key.NumPad0 -> '0'; Key.One, Key.NumPad1 -> '1'; Key.Two, Key.NumPad2 -> '2'
            Key.Three, Key.NumPad3 -> '3'; Key.Four, Key.NumPad4 -> '4'; Key.Five, Key.NumPad5 -> '5'
            Key.Six, Key.NumPad6 -> '6'; Key.Seven, Key.NumPad7 -> '7'; Key.Eight, Key.NumPad8 -> '8'
            Key.Nine, Key.NumPad9 -> '9'; else -> null
        }
        if (ui.digits.isNotEmpty() && (ev.key == Key.DirectionCenter || ev.key == Key.Enter)) {
            ui.digits.toIntOrNull()?.let { vm.zapToNumber(it) }
            ui.digits = ""
            return true
        }
        if (digit != null && live && vm.zapEnabled) {
            if (ui.digits.length < 4) ui.digits += digit
            ui.overlay = true; ui.ping++
            return true
        }

        if (ui.locked) {
            if (ev.key in setOf(Key.DirectionCenter, Key.Enter, Key.DirectionLeft, Key.DirectionRight,
                    Key.DirectionUp, Key.DirectionDown, Key.Menu, Key.Info)
            ) {
                ui.lockHint = true; ui.ping++
                return true
            }
            return false
        }

        // Up / Down: channels in live TV, volume otherwise.
        fun upDown(dir: Int) {
            if (live) { if (vm.hasNeighbor(dir)) vm.playNeighbor(dir) } else {
                am.stepVolume(dir > 0)
                ui.volume = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                hud("🔊 ${ui.volume}/${ui.volumeMax}")
            }
            ui.ping++
        }

        // A small menu is open: the arrows move inside it (in live TV they would otherwise change the channel).
        if (popup != null) { ui.ping++; return false }

        // Live TV: one fixed layout whatever the stream type (TS or HLS), so a key never does something unexpected:
        // Up / Down change the channel even while the controls are on screen; with the controls hidden
        // OK shows them (it never pauses live TV), Left opens the channel list and Right the player menu.
        if (live) {
            when (ev.key) {
                Key.DirectionUp -> { upDown(1); return true }
                Key.DirectionDown -> { upDown(-1); return true }
                else -> {}
            }
            if (!ui.overlay) when (ev.key) {
                Key.DirectionCenter, Key.Enter -> { if (showSkip) doSkip() else ui.overlay = true; ui.ping++; return true }
                Key.DirectionLeft -> { ui.panel = true; ui.ping++; return true }
                Key.DirectionRight -> { openMenu(); return true }
                else -> {}
            }
        }

        // Controls on screen but none of them focused: the first press puts the focus back on them.
        if (ui.overlay && dev.tv && rt.rootFocused && ev.key in setOf(
                Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.DirectionCenter, Key.Enter)
        ) {
            runCatching { if (!live && ui.duration > 0) timelineFocus.requestFocus() else playFocus.requestFocus() }
            ui.ping++
            return true
        }

        // With controls visible, arrows move focus between focusable buttons / the timeline.
        if (ui.overlay && (dev.tv || vod)) { if (vod) ui.ping++; return false }

        fun scrub(direction: Int) {
            val base = ui.seekInterval.coerceAtLeast(1) * 1_000L
            val multiplier = when {
                ev.nativeKeyEvent.repeatCount < 4 -> 1
                ev.nativeKeyEvent.repeatCount < 12 -> 3
                ev.nativeKeyEvent.repeatCount < 30 -> 6
                else -> 12
            }
            val delta = direction * base * multiplier
            actions.seekBy(delta)
            showSeekHud(delta)
        }

        if (vod) {
            // Controls hidden: ANY arrow brings up the timeline (Left/Right also move through the film).
            when (ev.key) {
                // Left/Right only seek and show the seconds beside the video; the controls stay hidden.
                Key.DirectionLeft -> { scrub(-1); ui.ping++; return true }
                Key.DirectionRight -> { scrub(1); ui.ping++; return true }
                Key.DirectionUp, Key.DirectionDown -> { ui.overlay = true; ui.ping++; return true }
                // OK only toggles play/pause (or skips intro); the controls stay hidden.
                Key.DirectionCenter, Key.Enter -> {
                    if (showSkip) { doSkip() } else actions.togglePlay()
                    ui.ping++; return true
                }
                else -> {}
            }
        }

        return when (ev.key) {
            // Catch-up / recordings (live is handled above): Left / Right move through the programme.
            Key.DirectionLeft -> { scrub(-1); ui.ping++; true }
            Key.DirectionRight -> { scrub(1); ui.ping++; true }
            Key.DirectionUp, Key.DirectionDown -> { upDown(if (ev.key == Key.DirectionUp) 1 else -1); true }
            Key.DirectionCenter, Key.Enter -> {
                if (showSkip) { doSkip() }
                else actions.togglePlay()
                true
            }
            Key.Menu, Key.Info, Key.M -> { openMenu(); true }
            Key.ChannelUp -> { if (vm.zapEnabled) { vm.zap(1); true } else false }
            Key.ChannelDown -> { if (vm.zapEnabled) { vm.zap(-1); true } else false }
            else -> false
        }
}
