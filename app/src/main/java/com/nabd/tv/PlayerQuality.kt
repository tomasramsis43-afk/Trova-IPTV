package com.nabd.tv

import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer

/** One choice in the player's Quality menu: a picture height and the video track that gives it. */
data class VideoQuality(val height: Int, val bitrate: Int, val group: Tracks.Group, val index: Int) {
    val label: String get() = qualityLabel(height)
}

/** A video track as read from the player, kept free of ExoPlayer types so the ladder can be unit tested. */
internal data class QualityCandidate(val height: Int, val bitrate: Int, val supported: Boolean, val key: Int)

/**
 * The Quality menu built from a stream's video tracks: one entry per height, tallest first. When a ladder lists the
 * same height more than once the highest bitrate wins. Tracks the device cannot decode, or that report no height, are
 * left out. A stream with one entry (most live IPTV channels) offers no choice.
 */
internal fun qualityLadder(cands: List<QualityCandidate>): List<QualityCandidate> =
    cands.filter { it.supported && it.height > 0 }
        .groupBy { it.height }
        .map { (_, same) -> same.maxBy { it.bitrate } }
        .sortedByDescending { it.height }

internal fun qualityLabel(height: Int): String = "${height}p"

/** Short badge drawn at the start of the Quality row. */
internal fun qualityBadge(height: Int): String = when {
    height >= 2160 -> "4K"
    height >= 1080 -> "FHD"
    height >= 720 -> "HD"
    else -> "SD"
}

/** The qualities the current stream offers (see [qualityLadder]). Empty before the tracks are known. */
fun ExoPlayer.videoQualities(): List<VideoQuality> {
    val all = ArrayList<VideoQuality>()
    val cands = ArrayList<QualityCandidate>()
    currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO && it.length > 0 }.forEach { g ->
        for (i in 0 until g.length) runCatching {
            val f = g.getTrackFormat(i)
            cands += QualityCandidate(f.height, f.bitrate, g.isTrackSupported(i), all.size)
            all += VideoQuality(f.height, f.bitrate, g, i)
        }
    }
    return qualityLadder(cands).map { all[it.key] }
}

/** Height of the quality picked by hand for the stream that is playing, or null while the player chooses by itself. */
fun ExoPlayer.manualVideoHeight(): Int? = runCatching {
    val groups = currentTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.map { it.mediaTrackGroup }
    trackSelectionParameters.overrides.values
        .firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.mediaTrackGroup in groups && it.trackIndices.isNotEmpty() }
        ?.let { it.mediaTrackGroup.getFormat(it.trackIndices.first()).height }
}.getOrNull()

/**
 * Fixes the video to [q], or with null goes back to automatic (adaptive) quality. Only the video override changes:
 * whether video is enabled (it is switched off while the app is in the background) is left as it is.
 */
fun ExoPlayer.setVideoQuality(q: VideoQuality?) {
    runCatching {
        trackSelectionParameters = trackSelectionParameters.buildUpon().apply {
            if (q == null) clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            else setOverrideForType(TrackSelectionOverride(q.group.mediaTrackGroup, q.index))
        }.build()
    }
}
