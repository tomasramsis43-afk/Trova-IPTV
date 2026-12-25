package com.nabd.tv

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.BaseColumns
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's rows on the Android TV home screen (Android 8+):
 * - Favourites: favourite live channels (or recently watched ones) with what is on now; a tile plays the channel.
 * - New movies / New series: the latest additions from the provider; a tile starts playing at once
 *   (a movie from its saved position, a series at its current episode or the first one).
 * Locked (PIN), hidden and over-age items never appear: the home screen is outside the app's PIN.
 * The favourites row is the app's default channel (added to the home screen without asking); the launcher asks the viewer
 * before showing the others (see [askToShowIntent]). Every call is best effort and silent on phones.
 */
@SuppressLint("RestrictedApi")   // the TV provider builders are the documented home-screen API but annotated RestrictTo internally
object HomeChannel {
    const val MAX = 20

    /** The rows, in the order they are created. */
    enum class Row(val key: String, @androidx.annotation.StringRes val nameRes: Int, val isDefault: Boolean) {
        Favourites("fav", R.string.home_channel_name, true),
        Movies("movies", R.string.home_row_movies, false),
        Series("series", R.string.home_row_series, false)
    }

    /** One tile: what the launcher shows and the url it opens. */
    data class Tile(val url: String, val name: String, val logo: String?, val now: Prog? = null, val kind: Kind = Kind.Live, val added: Long = 0L)

    /**
     * Pure selection (unit tested): favourites first, ordered by most recently watched, then by list order; without favourites,
     * the recently watched live channels. Only live channels that [allowed] accepts; at most [max].
     */
    fun pick(
        live: List<Channel>,
        favourites: Set<String>,
        recentLive: List<String>,
        allowed: (Channel) -> Boolean,
        max: Int = MAX
    ): List<Channel> {
        val byUrl = live.associateBy { it.url }
        val rank = recentLive.withIndex().associate { (i, u) -> u to i }
        val base = if (favourites.isNotEmpty()) {
            live.filter { it.url in favourites }.sortedBy { rank[it.url] ?: Int.MAX_VALUE }
        } else {
            recentLive.mapNotNull { byUrl[it] }
        }
        return base.asSequence().filter(allowed).distinctBy { it.url }.take(max).toList()
    }

    /**
     * Pure selection (unit tested): the newest titles by the provider's "added" date; when the provider gives no dates,
     * the list order (providers list the newest first). Only titles that [allowed] accepts, one per name; at most [max].
     */
    fun pickNew(titles: List<Channel>, allowed: (Channel) -> Boolean, max: Int = MAX): List<Channel> {
        val dated = titles.filter { it.added > 0 }
        val base = if (dated.isNotEmpty()) dated.sortedByDescending { it.added } else titles
        return base.asSequence().filter(allowed).distinctBy { it.name.trim().lowercase() }.take(max).toList()
    }

    /* ───────── status shown in Settings ───────── */

    /** Per-row result of the last sync, stored as "key=code[:detail];…" (codes: ok, hidden, empty, off, noprovider, old, err). */
    private fun statusMap(raw: String): LinkedHashMap<String, String> {
        val m = LinkedHashMap<String, String>()
        raw.split(';').forEach { part ->
            val k = part.substringBefore('=', "")
            if (k.isNotBlank()) m[k] = part.substringAfter('=')
        }
        return m
    }

    private fun setStatus(store: Store, row: Row, value: String) {
        val m = statusMap(store.homeChannelStatus)
        m[row.key] = value.replace(";", ",").replace("=", ":")
        store.homeChannelStatus = m.entries.joinToString(";") { "${it.key}=${it.value}" }
    }

    /** The first row that exists but is switched off on the launcher (null when none). */
    private fun firstHidden(store: Store): Row? {
        val m = statusMap(store.homeChannelStatus)
        return Row.entries.firstOrNull { m[it.key]?.startsWith("hidden") == true && store.homeRowId(it.key) >= 0 }
    }

    /** The system dialog "Add this row to the home screen?" for the first hidden row; null when there is none. */
    fun askToShowIntent(store: Store): Intent? {
        if (Build.VERSION.SDK_INT < 26) return null
        val row = firstHidden(store) ?: return null
        return Intent(TvContractCompat.ACTION_REQUEST_CHANNEL_BROWSABLE).putExtra(TvContractCompat.EXTRA_CHANNEL_ID, store.homeRowId(row.key))
    }

    /* ───────── sync ───────── */

    /**
     * Rebuilds the rows from the current lists. Call off the main thread. [movies] / [series] null = not loaded here
     * (for example in the background worker): those rows are left as they are.
     */
    fun sync(
        ctx: Context,
        store: Store,
        channels: List<Channel>,
        epg: Map<String, List<Prog>>,
        movies: List<Channel>? = null,
        series: List<Channel>? = null
    ) {
        if (Build.VERSION.SDK_INT < 26) { store.homeChannelStatus = "old"; return }
        if (!isTelevision(ctx)) return
        if (!store.homeChannel) {
            Row.entries.forEach { remove(ctx, store, it); setStatus(store, it, "off") }
            return
        }
        if (!hasTvProvider(ctx)) { store.homeChannelStatus = "noprovider"; return }
        val parental = Parental(store)   // a fresh, locked instance: an unlocked session never leaks to the home screen
        val hidden = store.hiddenChannels
        val allowed = { c: Channel -> c.url !in hidden && parental.visible(c) && !(store.hasPin && c.group in store.lockedGroups) }

        syncRow(ctx, store, Row.Favourites) {
            val live = channels.filter { kindOf(it) == Kind.Live }
            val recent = store.history().filter { it.kind == Kind.Live }.map { it.url }
            val now = System.currentTimeMillis()
            pick(live, store.favorites, recent, allowed).map { c -> Tile(c.url, c.name, c.logo, VmLogic.nowNext(epg[c.url], now).first) }
        }
        if (movies != null) syncRow(ctx, store, Row.Movies) {
            pickNew(movies, allowed).map { Tile(it.url, it.name, it.logo, kind = Kind.Movie, added = it.added) }
        }
        if (series != null) syncRow(ctx, store, Row.Series) {
            pickNew(series, allowed).map { Tile(it.url, it.name, it.logo, kind = Kind.Series, added = it.added) }
        }
    }

    private fun syncRow(ctx: Context, store: Store, row: Row, tiles: () -> List<Tile>) {
        runCatching {
            val list = tiles()
            publish(ctx, store, row, list)
            setStatus(store, row, when {
                list.isEmpty() -> "empty"
                isBrowsable(ctx, store.homeRowId(row.key)) -> "ok:${list.size}"
                else -> "hidden:${list.size}"
            })
        }.onFailure {
            Diag.note("homeChannel/${row.key}", it)
            setStatus(store, row, "err:" + (it.message ?: it.javaClass.simpleName).take(120))
        }
    }

    fun remove(ctx: Context, store: Store, row: Row = Row.Favourites) {
        if (Build.VERSION.SDK_INT < 26) return
        val id = store.homeRowId(row.key)
        if (id < 0) return
        runCatching { PreviewChannelHelper(ctx).deletePreviewChannel(id) }
        store.setHomeRowId(row.key, -1L)
    }

    private fun hasTvProvider(ctx: Context): Boolean =
        ctx.contentResolver.acquireContentProviderClient(TvContractCompat.AUTHORITY)?.let { it.close(); true } ?: false

    /** Whether the launcher shows the channel (the viewer can switch app rows off in "Customize channels"). */
    private fun isBrowsable(ctx: Context, id: Long): Boolean {
        if (id < 0) return false
        return runCatching {
            ctx.contentResolver.query(TvContractCompat.buildChannelUri(id), arrayOf(TvContractCompat.Channels.COLUMN_BROWSABLE), null, null, null)
                ?.use { c -> c.moveToFirst() && c.getInt(0) == 1 }
        }.getOrNull() ?: true   // unreadable: do not claim it is hidden
    }

    private fun publish(ctx: Context, store: Store, row: Row, tiles: List<Tile>) {
        val helper = PreviewChannelHelper(ctx)
        var id = store.homeRowId(row.key)
        if (id >= 0 && helper.getPreviewChannel(id) == null) id = -1L   // app data restored / launcher reset
        if (tiles.isEmpty()) { if (id >= 0) remove(ctx, store, row); return }
        val channel = PreviewChannel.Builder()
            .setDisplayName(Lang.str(ctx, row.nameRes))
            .setAppLinkIntent(appIntent(ctx))
            .setInternalProviderId("trova_" + row.key)
            .apply { appIcon(ctx)?.let { setLogo(it) } }
            .build()
        if (id < 0) {
            // The default (first) channel is added to the home screen without asking; the others wait for the viewer's yes.
            id = if (row.isDefault) helper.publishDefaultChannel(channel) else helper.publishChannel(channel)
            store.setHomeRowId(row.key, id)
        } else {
            helper.updatePreviewChannel(id, channel)
        }

        // Diff by our own id, so unchanged tiles keep their place and focus on the launcher.
        val existing = HashMap<String, Long>()
        ctx.contentResolver.query(
            TvContractCompat.buildPreviewProgramsUriForChannel(id),
            arrayOf(BaseColumns._ID, TvContractCompat.PreviewPrograms.COLUMN_INTERNAL_PROVIDER_ID),
            null, null, null
        )?.use { c -> while (c.moveToNext()) c.getString(1)?.let { existing[it] = c.getLong(0) } }

        val keep = HashSet<String>()
        tiles.forEachIndexed { i, t ->
            val key = WatchNext.keyOf(t.url)
            keep += key
            val p = program(ctx, id, t, key, weight = tiles.size - i)
            val pid = existing[key]
            if (pid != null) helper.updatePreviewProgram(pid, p) else helper.publishPreviewProgram(p)
        }
        existing.filterKeys { it !in keep }.values.forEach { runCatching { helper.deletePreviewProgram(it) } }
    }

    private fun program(ctx: Context, channelId: Long, t: Tile, key: String, weight: Int): PreviewProgram {
        val b = PreviewProgram.Builder()
            .setChannelId(channelId)
            .setTitle(t.name)
            .setInternalProviderId(key)
            .setWeight(weight)
            .setIntent(WatchNext.resumeIntent(ctx, t.url))
        val art = t.logo?.takeIf { it.startsWith("http") }?.let { Uri.parse(it) }
        if (t.kind == Kind.Live) {
            b.setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL).setLive(true)
            t.now?.let { p ->
                val until = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(p.stop))
                b.setDescription(Lang.str(ctx, R.string.home_channel_until, p.title, until))
                b.setStartTimeUtcMillis(p.start).setEndTimeUtcMillis(p.stop)
            }
            art?.let { b.setPosterArtUri(it).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_1_1).setLogoUri(it) }
        } else {
            b.setType(if (t.kind == Kind.Series) TvContractCompat.PreviewPrograms.TYPE_TV_SERIES else TvContractCompat.PreviewPrograms.TYPE_MOVIE)
            if (t.added > 0) {
                val day = SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(t.added * 1000L))
                b.setDescription(Lang.str(ctx, R.string.home_row_added, day))
            }
            art?.let { b.setPosterArtUri(it).setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_MOVIE_POSTER) }
        }
        return b.build()
    }

    private fun appIntent(ctx: Context): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("${WatchNext.SCHEME}://resume")).setPackage(ctx.packageName)

    private fun appIcon(ctx: Context) = runCatching {
        ContextCompat.getDrawable(ctx, R.mipmap.ic_launcher)?.toBitmap(160, 160)
    }.getOrNull()
}
