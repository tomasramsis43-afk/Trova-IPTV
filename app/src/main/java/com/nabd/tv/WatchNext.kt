package com.nabd.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.BaseColumns
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Publishes the titles the user is in the middle of to the Android TV home screen ("Watch Next" row),
 * so a movie or episode can be resumed straight from the launcher. Every call is best effort: on devices
 * without a TV provider (phones, boxes with a stripped launcher) it silently does nothing.
 */
object WatchNext {
    const val SCHEME = "trova"
    /** Tiles and widgets made before the rename still carry this one. */
    private const val OLD_SCHEME = "jolo"
    private const val MAX = 10
    private val busy = Mutex()

    /** Intent that resumes [url] (used by the Watch Next tiles and the home-screen widget). */
    fun resumeIntent(ctx: Context, url: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("$SCHEME://resume?k=" + keyOf(url)))
            .setPackage(ctx.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    /** The media url a Watch Next tile asked us to resume, or null for any other intent. */
    fun urlFrom(intent: Intent?): String? =
        intent?.data?.takeIf { it.scheme == SCHEME || it.scheme == OLD_SCHEME }?.let { it.getQueryParameter("k") ?: it.getQueryParameter("u") }

    /** Opaque id for a media url, so the intent / launcher row never carries the stream url (it may embed credentials). */
    fun keyOf(url: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(url.toByteArray()).take(12)
            .joinToString("") { "%02x".format(it) }

    fun clearAll(ctx: Context) {
        runCatching { ctx.contentResolver.delete(TvContractCompat.WatchNextPrograms.CONTENT_URI, null, null) }
    }

    private class Row(val id: Long, val shown: Boolean, val last: Long)

    /** Tiles already in the row (the launcher only lets an app see its own). */
    // Android TV launcher provider columns are public integration points but annotated RestrictTo internally.
    @SuppressLint("RestrictedApi")
    private fun existing(ctx: Context): Map<String, Row> {
        val out = HashMap<String, Row>()
        ctx.contentResolver.query(
            TvContractCompat.WatchNextPrograms.CONTENT_URI,
            arrayOf(
                BaseColumns._ID, TvContractCompat.WatchNextPrograms.COLUMN_INTERNAL_PROVIDER_ID,
                TvContractCompat.WatchNextPrograms.COLUMN_BROWSABLE, TvContractCompat.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS
            ),
            null, null, null
        )?.use { c -> while (c.moveToNext()) out[c.getString(1) ?: "?${c.getLong(0)}"] = Row(c.getLong(0), c.getInt(2) == 1, c.getLong(3)) }
        return out
    }

    /**
     * Makes the row a copy of Continue watching: one tile per movie or series (its current episode), nothing locked or hidden, and
     * nothing that has left the list. A tile the viewer took off the home screen returns only after the title is watched again.
     */
    suspend fun sync(ctx: Context, store: Store, items: List<ContinueItem>) {
        if (!isTelevision(ctx)) return
        busy.withLock {
            runCatching {
                val allowed = HomeTitles.allowed(store)
                val list = items.filter { allowed(Channel(-1, it.title, it.seriesUrl ?: it.episodeUrl, it.poster, it.group)) }.take(MAX)
                val art = HomeArt.load(ctx, list.flatMap { listOfNotNull(it.image, it.poster) })
                val rows = existing(ctx)
                val cr = ctx.contentResolver
                val keep = HashSet<String>()
                for (item in list) {
                    val key = "cw:" + keyOf(item.key)
                    keep += key
                    val row = rows[key]
                    if (row != null && !row.shown && item.last <= row.last) continue
                    val values = program(ctx, store, item, key, art).toContentValues()
                    if (row != null && row.shown) cr.update(TvContractCompat.buildWatchNextProgramUri(row.id), values, null, null)
                    else {
                        if (row != null) cr.delete(TvContractCompat.buildWatchNextProgramUri(row.id), null, null)
                        cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, values)
                    }
                }
                rows.filterKeys { it !in keep }.values.forEach { cr.delete(TvContractCompat.buildWatchNextProgramUri(it.id), null, null) }
            }.onFailure { Diag.note("watchNext", it) }
        }
    }

    // WatchNextProgram.Builder is the documented Android TV Watch Next publishing API.
    @SuppressLint("RestrictedApi")
    private fun program(ctx: Context, store: Store, item: ContinueItem, key: String, art: Map<String, HomeArt.Art>): WatchNextProgram {
        val started = item.progress > 0f
        val b = WatchNextProgram.Builder()
            .setType(if (item.kind == Kind.Series) TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            .setWatchNextType(if (started) TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE else TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_NEXT)
            .setLastEngagementTimeUtcMillis(item.last)
            .setTitle(HomeTitles.clean(item.title))
            .setDescription(listOf(item.badge, item.subtitle).filter { it.isNotBlank() }.joinToString(" · "))
            .setInternalProviderId(key)
            .setIntent(resumeIntent(ctx, item.episodeUrl))
        if (started) store.historyOf(item.episodeUrl)?.let { h ->
            b.setLastPlaybackPositionMillis(h.position.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
                .setDurationMillis(h.duration.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())
        }
        val pics = listOfNotNull(item.image, item.poster)
        val pic = pics.firstNotNullOfOrNull { art[it] }
            ?: pics.firstOrNull { it.startsWith("http") }?.let { HomeArt.Art(Uri.parse(it), wide = it == item.image) }
        if (pic != null) b.setPosterArtUri(pic.uri).setPosterArtAspectRatio(
            if (pic.wide) TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9 else TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3
        )
        return b.build()
    }
}
