package com.nabd.tv

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen { Setup, Profiles, Main, Player, Detail, MultiView, Settings }
enum class Tab(@androidx.annotation.StringRes val labelRes: Int) {
    Home(R.string.tab_home), Live(R.string.tab_live), Movies(R.string.tab_movies), Series(R.string.tab_series), Guide(R.string.tab_guide), Recordings(R.string.tab_recordings), Downloads(R.string.tab_downloads)
}
enum class PlayMode { Live, Vod, Catchup, Recording }

const val GROUP_ALL = "الكل"
/** The rows page of Movies / Series on TV, as an entry of the categories panel. */
const val GROUP_HOME = "⌂"
const val GROUP_FAV = "★ المفضلة"
const val GROUP_RECENT = "◷ شاهدت مؤخراً"
const val GROUP_NEW = "🆕 المضاف حديثاً"
const val GROUP_CONT = "▶ متابعة المشاهدة"
private const val NEW_LIMIT = 300
/** Titles in one category row; the card at its end opens them all. */
private const val ROW_LIMIT = 40
const val GROUP_CUSTOM = "◆ "

class PinRequest(val title: String, val onOk: () -> Unit)
class MenuRequest(val title: String, val items: List<Pair<String, () -> Unit>>)
/** A one-line text question. [hint] is an optional explanation shown under the title. */
class PromptRequest(val title: String, val initial: String, val secret: Boolean = false, val hint: String? = null, val onOk: (String) -> Unit)

fun kindOf(c: Channel): Kind = when {
    c.url.startsWith("series:") || c.url.contains("/series/") -> Kind.Series
    c.url.contains("/movie/") -> Kind.Movie
    else -> Kind.Live
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    internal val ctx: Application = app

    /** Localised string for non-composable code. */
    fun tx(@androidx.annotation.StringRes id: Int, vararg a: Any): String = Lang.str(ctx, id, *a)
    val store = Store(app)
    val repo = Repo(app, store)
    val parental = Parental(store)
    val health = HealthChecker(repo, store)

    /* ───────── navigation ───────── */
    private var screenState by mutableStateOf(when {
        repo.playlistUrl.isBlank() -> Screen.Setup
        store.profiles().size > 1 -> Screen.Profiles
        else -> Screen.Main
    })
    var screen: Screen
        get() = screenState
        internal set(v) { screenState = v; syncTheme() }

    /** User's light/dark choice. Video screens are always dark so controls and overlays stay readable. */
    var darkPref by mutableStateOf(store.darkMode); internal set
    private fun syncTheme() { Ui.dark = darkPref || screenState == Screen.Player || screenState == Screen.MultiView || screenState == Screen.Detail }
    fun setDark(on: Boolean) { store.darkMode = on; darkPref = on; syncTheme() }
    init { Ui.accent = store.accentIdx; Ui.black = store.amoled }
    fun setAccent(i: Int) { store.accentIdx = i; Ui.accent = i }
    fun setAmoled(on: Boolean) { store.amoled = on; Ui.black = on }

    /* Remembered UI position, so coming back from the player / details lands exactly where you were. */
    @JvmField var restoreFocus = false
    @JvmField var lastFocusKey: String? = null
    /** Focus requesters of the cards currently on screen, by card key; and the key of the first card of the current page. */
    val cardFocus = HashMap<String, androidx.compose.ui.focus.FocusRequester>()
    @JvmField var firstKey: String? = null
    var focusContentTick by mutableIntStateOf(0)
    /** Cards beside the one last used: where the remote lands when that card is removed (e.g. from Continue watching). */
    @JvmField internal var besideFocus: List<String> = emptyList()
    /** The card the remote is on right now, null when it is elsewhere. */
    @JvmField internal var focusedCard: String? = null
    private var leftCard: String? = null
    private var leftCardAt = 0L
    /** Bumped when the card under the remote disappeared, so the page takes the focus back. */
    var focusLostTick by mutableIntStateOf(0)
        private set
    fun cardFocused(key: String, beside: List<String> = emptyList()) { lastFocusKey = key; besideFocus = beside; focusedCard = key }
    fun cardLeft(key: String) {
        if (focusedCard != key) return
        focusedCard = null; leftCard = key; leftCardAt = android.os.SystemClock.uptimeMillis()
    }
    /** A card left the screen. Compose may report the lost focus just before the removal, hence the short memory. */
    fun cardGone(key: String) {
        val had = focusedCard == key || (leftCard == key && android.os.SystemClock.uptimeMillis() - leftCardAt < 80)
        if (!had) return
        if (focusedCard == key) focusedCard = null
        leftCard = null
        focusLostTick++
    }
    /** Last remote key pressed on the page itself (keys pressed inside dialogs are not seen here). */
    @JvmField internal var lastKey = 0
    @JvmField internal var lastKeyAt = 0L
    /** Any key, touch or mouse move, wherever it happened. */
    @JvmField internal var lastInputAt = android.os.SystemClock.uptimeMillis()
    /** Episodes started by themselves since then. */
    @JvmField internal var autoRun = 0
    /** The screen saver is on, with this title. */
    var idle by mutableStateOf(false); internal set
    @JvmField internal var idleTitle: Channel? = null
    /** Where the remote should land when entering the page: the card you left, else the first card. */
    fun contentEntry(): androidx.compose.ui.focus.FocusRequester? =
        FocusRules.entry(lastFocusKey, besideFocus, firstKey) { it in cardFocus }?.let { cardFocus[it] }
    /** From the search field: the first result, or the usual card of the page when that one is not on screen. */
    fun enterResults(): Boolean {
        // Forget the card used before the search, or the page would send the remote back to it.
        if (firstKey?.let { it in cardFocus } == true) { lastFocusKey = null; besideFocus = emptyList() }
        return enterContent()
    }
    fun enterContent(): Boolean = contentEntry()?.let { runCatching { it.requestFocus(); true }.getOrDefault(false) } ?: false
    internal val gridStates = HashMap<String, androidx.compose.foundation.lazy.grid.LazyGridState>()
    internal val listStates = HashMap<String, androidx.compose.foundation.lazy.LazyListState>()
    fun gridState(key: String) = gridStates.getOrPut(key) { androidx.compose.foundation.lazy.grid.LazyGridState() }
    fun listState(key: String) = listStates.getOrPut(key) { androidx.compose.foundation.lazy.LazyListState() }
    var tab by mutableStateOf(runCatching { Tab.valueOf(store.startSection) }.getOrDefault(Tab.Home))
        internal set
    internal var back = Screen.Main

    /** Bumped whenever something that affects visibility changes (unlock, hide, health…). */
    var rev by mutableIntStateOf(0)
        internal set
    internal fun bump() { rev++ }

    private var shelfRev by mutableIntStateOf(0)
    internal var appliedFilters: List<Any>? = null
    /** Refreshes Home rows and Continue watching only. Unlike [bump] it leaves the library lists as they are. */
    internal fun bumpShelves() { shelfRev++ }

    private var healthRev by mutableIntStateOf(0)
    /** Re-filters the live list off the main thread after playback changed channel health. Movies and series do not depend on it. */
    internal fun refreshLiveHealth() {
        viewModelScope.launch {
            val a = all; val r = rev; val next = healthRev + 1
            val list = withContext(Dispatchers.Default) { runCatching { computeLive(a) }.getOrNull() } ?: return@launch
            preLive = Pre(a, r, list, next)
            healthRev = next
        }
    }

    /** Re-derives the lists after a setting that changes what they show. */
    fun listsChanged() = bump()

    var inPip by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var pin by mutableStateOf<PinRequest?>(null)
    var menu by mutableStateOf<MenuRequest?>(null)
    var titleMenu by mutableStateOf<Channel?>(null)   // long press on a movie / series card
    var prompt by mutableStateOf<PromptRequest?>(null)
    /** An account sync is running (Settings shows it on the "Sync now" row). */
    var syncBusy by mutableStateOf(false)
    var account by mutableStateOf(GoogleAuth.user()?.uid)
    /** Area the settings open on (see openSettings). */
    internal var settingsStart: SettingsPage? = null

    /* ───────── content ───────── */
    var all by mutableStateOf<List<Channel>>(emptyList()); internal set
    var movies by mutableStateOf<List<Channel>>(emptyList()); internal set
    var series by mutableStateOf<List<Channel>>(emptyList()); internal set
    var epg by mutableStateOf<Map<String, List<Prog>>>(emptyMap()); internal set
    var loading by mutableStateOf(false); internal set
    var vodLoading by mutableStateOf(false); internal set
    var error by mutableStateOf<String?>(null); internal set

    var favs by mutableStateOf(store.favorites); internal set
    var liked by mutableStateOf(store.liked); internal set
    var disliked by mutableStateOf(store.disliked); internal set
    var history by mutableStateOf(store.history()); internal set
    /** url → history entry, rebuilt only when history changes (cards look progress up here instead of scanning the list). */
    val historyByUrl: Map<String, HistoryEntry> by derivedStateOf { history.associateBy { it.url } }
    internal val recCtl = RecordingsController(app, store)
    val recordings: List<Recording> get() = recCtl.items
    var recs by mutableStateOf<List<Channel>>(emptyList()); internal set
    var because by mutableStateOf<Pair<String, List<Channel>>?>(null); internal set

    var group by mutableStateOf(GROUP_ALL)
    var query by mutableStateOf("")

    val savedUrl: String get() = repo.playlistUrl
    val hasXtream: Boolean get() = repo.hasXtream

    /** The start-up splash is shown once per process; it ends when [startupReady] holds (or after its time cap). */
    var splashDone by mutableStateOf(false)
    var splashPosters by mutableStateOf(store.splashPosters()); internal set

    /** Observable copy of the "hide names under posters" option, so every poster updates the moment it is switched. */
    var hidePosterTitles by mutableStateOf(store.hidePosterTitles); internal set
    fun applyHidePosterTitles(v: Boolean) { hidePosterTitles = v; store.hidePosterTitles = v }
    var sideNavOn by mutableStateOf(store.sideNav); internal set
    fun applySideNav(v: Boolean) { sideNavOn = v; store.sideNav = v }
    var idleOn by mutableStateOf(store.idleScreen); internal set
    fun applyIdle(v: Boolean) { idleOn = v; store.idleScreen = v }
    var previewOn by mutableStateOf(store.filmPreview); internal set
    fun applyPreview(v: Boolean) { previewOn = v; store.filmPreview = v }
    fun applyArtLight(v: Boolean) { Ui.artLight = v; store.artLight = v }
    init { Ui.artLight = store.artLight }

    /** The first screen has something real to show: cached lists loaded, or an error / the setup screen is needed. */
    fun startupReady(): Boolean = screen == Screen.Setup || error != null || (!loading && all.isNotEmpty() && !vodLoading)

    internal fun ok(c: Channel, live: Boolean, hidden: Set<String>): Boolean =
        parental.visible(c) && c.url !in hidden && !(live && store.hideDead && health.isDead(c.url))

    /**
     * The filtered lists can be prepared on a background thread: [warmLists] computes them from plain values (the raw list,
     * `rev`, the stores) and keeps the result tagged with the exact inputs it was built from. The derived lists below use it
     * when the tag still matches, and otherwise compute as before, so a stale result can never be shown.
     */
    private class Pre(val src: List<Channel>, val rev: Int, val list: List<Channel>, val health: Int = 0)
    @Volatile private var preLive: Pre? = null
    @Volatile private var preMovie: Pre? = null
    @Volatile private var preSeries: Pre? = null

    private fun computeLive(src: List<Channel>): List<Channel> {
        val h = store.hiddenChannels
        val l = src.filter { ok(it, true, h) }
        return if (store.mergeDuplicates) dedupeSources(l) else l
    }
    /** Copies per kept movie / series card (only entries with more than one), filled when the lists are built. */
    internal val versionCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private fun computeVod(src: List<Channel>): List<Channel> {
        val h = store.hiddenChannels
        val l = src.filter { ok(it, false, h) }
        return if (store.mergeVodDuplicates) VmLogic.dedupeVod(l, versionCounts) else l
    }

    suspend fun warmLists() {
        val r = rev; val a = all; val m = movies; val sr = series
        withContext(Dispatchers.Default) {
            runCatching {
                if (a.isNotEmpty()) preLive = Pre(a, r, computeLive(a), healthRev)
                if (m.isNotEmpty()) preMovie = Pre(m, r, computeVod(m))
                if (sr.isNotEmpty()) preSeries = Pre(sr, r, computeVod(sr))
            }
        }
    }

    val liveList by derivedStateOf { val r = rev; val h = healthRev; val a = all; preLive?.takeIf { it.src === a && it.rev == r && it.health == h }?.list ?: computeLive(a) }

    /** Keeps one entry per channel name (quality tags ignored), preferring the healthiest source. Others stay available as alternatives. */
    private fun dedupeSources(l: List<Channel>): List<Channel> {
        fun rank(c: Channel) = when (health.state(c.url)) { Health.Ok -> 0; Health.Unknown -> 1; Health.Slow -> 2; Health.Dead -> 3 }
        return VmLogic.dedupeSources(l, ::rank)
    }
    val movieList by derivedStateOf { val r = rev; val m = movies; preMovie?.takeIf { it.src === m && it.rev == r }?.list ?: computeVod(m) }
    val seriesList by derivedStateOf { val r = rev; val sr = series; preSeries?.takeIf { it.src === sr && it.rev == r }?.list ?: computeVod(sr) }

    private val base: List<Channel>
        get() = when (tab) { Tab.Movies -> movieList; Tab.Series -> seriesList; else -> liveList }

    // Booleans only: the category list is not rebuilt every time the continue-watching list changes.
    private val hasContMovies by derivedStateOf { continueItems.any { it.kind == Kind.Movie } }
    private val hasContSeries by derivedStateOf { continueItems.any { it.kind == Kind.Series } }

    /** Titles per provider category, in the order the categories first appear in the list. */
    val groupCounts: Map<String, Int> by derivedStateOf {
        rev
        LinkedHashMap<String, Int>().also { m -> for (c in base) m[c.group] = (m[c.group] ?: 0) + 1 }
    }

    val groups by derivedStateOf {
        rev
        val pinned = store.pinnedGroups
        val order = repo.groupOrder(when (tab) { Tab.Movies -> "movie"; Tab.Series -> "series"; else -> "live" })
        val pos = HashMap<String, Int>().also { m -> order.forEachIndexed { i, n -> m[n] = i } }
        val seen = groupCounts.keys.toList()
        // Provider order; before the first refresh (no saved order yet) use the order the list arrived in.
        val names = if (order.isEmpty()) seen else seen.sortedWith(compareBy({ pos[it] ?: Int.MAX_VALUE }, { it }))
        val ordered = names.filter { it in pinned } + names.filter { it !in pinned }
        val special = mutableListOf(GROUP_ALL, GROUP_FAV)
        if (base.any { it.added > 0 }) special += GROUP_NEW
        // Continue watching lives in its own category under "recently added" (movies in Movies, episodes in Series).
        if ((tab == Tab.Movies && hasContMovies) || (tab == Tab.Series && hasContSeries)) special += GROUP_CONT
        if (tab == Tab.Live) {
            special += GROUP_RECENT
            special += store.customGroups().keys.map { GROUP_CUSTOM + it }
        }
        special + ordered
    }

    fun groupLabel(g: String): String =
        if (g == GROUP_HOME) tx(Tab.Home.labelRes) else if (g == GROUP_ALL) tx(R.string.group_all) else if (g == GROUP_FAV) tx(R.string.group_fav)
        else if (g == GROUP_RECENT) tx(R.string.group_recent) else if (g == GROUP_NEW) tx(R.string.group_new)
        else if (g == GROUP_CONT) tx(R.string.group_continue)
        else if (g.startsWith("★") || g.startsWith("◷") || g.startsWith("◆") || g.startsWith("🆕")) g
        else (if (g in store.pinnedGroups) "📌 " else "") + Classifier.cleanGroup(g) +
            (if (g in store.lockedGroups) " 🔒" else "")

    val visible by derivedStateOf {
        rev
        val custom = if (group.startsWith(GROUP_CUSTOM)) store.customGroups()[group.removePrefix(GROUP_CUSTOM)]?.toSet() ?: emptySet() else emptySet()
        val recent = if (group == GROUP_RECENT) history.filter { it.kind == Kind.Live }.map { it.url }.toSet() else emptySet()
        val src = if (group == GROUP_NEW) base.filter { it.added > 0 }.sortedByDescending { it.added }.take(NEW_LIMIT) else base
        if (group == GROUP_ALL && query.isBlank()) return@derivedStateOf src   // nothing to filter: skip copying the whole list on the UI thread
        src.filter {
            val g = when {
                group == GROUP_ALL || group == GROUP_NEW -> true
                group == GROUP_FAV -> it.url in favs
                group == GROUP_RECENT -> it.url in recent
                group.startsWith(GROUP_CUSTOM) -> it.url in custom
                else -> it.group == group
            }
            g && (query.isBlank() || it.name.contains(query, ignoreCase = true))
        }
    }

    /** Global search across live, movies and series, answered by the database. */
    var searchResults by mutableStateOf<List<Channel>>(emptyList()); internal set
    /** Programs (now or upcoming) whose title matches the search, taken from the EPG. */
    var progResults by mutableStateOf<List<Pair<Channel, Prog>>>(emptyList()); internal set
    private var searchJob: kotlinx.coroutines.Job? = null

    fun runSearch() {
        searchJob?.cancel()
        val q = query
        if (q.isBlank()) { searchResults = emptyList(); progResults = emptyList(); return }
        searchJob = viewModelScope.launch {
            kotlinx.coroutines.delay(250)   // debounce typing
            val h = store.hiddenChannels
            val rows = withContext(Dispatchers.IO) { repo.dao.search(q, slot = repo.slotId()) }
            searchResults = rows.map { it.toChannel() }.filter { ok(it, kindOf(it) == Kind.Live, h) }
            val now = System.currentTimeMillis()
            val epgNow = epg
            val live = liveList
            progResults = if (q.trim().length < 2 || epgNow.isEmpty()) emptyList() else withContext(Dispatchers.Default) {
                val byUrl = live.associateBy { it.url }
                epgNow.entries.flatMap { (url, list) ->
                    val c = byUrl[url] ?: return@flatMap emptyList<Pair<Channel, Prog>>()
                    list.filter { it.stop > now && it.title.contains(q, ignoreCase = true) }.take(2).map { c to it }
                }.sortedBy { it.second.start }.take(40)
            }
        }
    }

    /** TMDB daily trending + top-rated charts (null until loaded / without a TMDB key). */
    var tmdbCharts by mutableStateOf<TmdbCharts.Charts?>(null); internal set
    internal var chartsAt = 0L
    // Title indexes used to match the TMDB charts. Built ONCE per loaded list on a background thread. (They used to be rebuilt
    // on the UI thread after every state bump, normalising every title of a 50k-item library each time: it froze TV boxes.)
    internal var movieTitleIdx by mutableStateOf<Map<String, List<Pair<Channel, Int?>>>>(emptyMap())
    internal var seriesTitleIdx by mutableStateOf<Map<String, List<Pair<Channel, Int?>>>>(emptyMap())

    // Library-wide rows are cached on their own: watch history changes after every playback and must not rescan the whole library.
    private fun shelfFilter(): (Channel) -> Boolean {
        val hid = store.hiddenChannels
        return { c -> parental.visible(c) && c.url !in hid }
    }
    private val favShelf by derivedStateOf { rev; all.filter { it.url in favs && parental.visible(it) }.take(40) }
    private val trendingMoviesFallback by derivedStateOf { rev; VmLogic.trending(movieList.filter(shelfFilter()), 10) }
    private val trendingSeriesFallback by derivedStateOf { rev; VmLogic.trending(seriesList.filter(shelfFilter()), 10) }
    private val newMovieShelf by derivedStateOf { movieList.filter { it.added > 0 }.sortedByDescending { it.added }.take(30).ifEmpty { movieList.take(30) } }
    private val newSeriesShelf by derivedStateOf { seriesList.filter { it.added > 0 }.sortedByDescending { it.added }.take(30).ifEmpty { seriesList.take(30) } }

    /**
     * Daily trending row. Source: TMDB's own charts when the TMDB key is set and enough of those titles exist in the library
     * (wide TMDB artwork + TMDB rating); otherwise the provider's own data.
     */
    private fun trendingShelf(movie: Boolean): Shelf? {
        val title = tx(if (movie) R.string.x_shelf_trending_movies else R.string.x_shelf_trending_series)
        val entries = if (movie) tmdbCharts?.trendMovies else tmdbCharts?.trendSeries
        if (entries != null) {
            val (items, art) = TmdbCharts.pick(if (movie) movieTitleIdx else seriesTitleIdx, entries, 10, shelfFilter())
            if (items.size >= 3) return Shelf(title, items, ranked = true, art = art)
        }
        return (if (movie) trendingMoviesFallback else trendingSeriesFallback).takeIf { it.isNotEmpty() }?.let { Shelf(title, it, ranked = true) }
    }

    /** The first titles of each provider category of the open tab: one pass over the library, so going through the rows costs nothing. */
    private val categoryHeads: Map<String, List<Channel>> by derivedStateOf {
        rev
        HashMap<String, ArrayList<Channel>>().also { m ->
            for (c in base) { val l = m.getOrPut(c.group) { ArrayList() }; if (l.size < ROW_LIMIT) l += c }
        }
    }

    /** Rows of the Movies / Series page on TV: trending, recently watched, latest, favourites, then the provider's categories in their order. */
    internal val vodShelves: List<Shelf> by derivedStateOf {
        rev
        shelfRev
        val movie = tab == Tab.Movies
        if ((!movie && tab != Tab.Series) || base.isEmpty()) return@derivedStateOf emptyList()
        val scope = tab.name + "|"
        val out = ArrayList<Shelf>()
        trendingShelf(movie)?.let { out += it.copy(scope = scope) }
        val (done, badges) = recentlyWatched()
        val doneHere = done.filter { kindOf(it) == if (movie) Kind.Movie else Kind.Series }
        if (doneHere.isNotEmpty()) out += Shelf(tx(R.string.x_shelf_recent), doneHere, badges = badges, scope = scope)
        val names = groups
        if (GROUP_NEW in names) out += Shelf(
            tx(if (movie) R.string.shelf_new_movies else R.string.shelf_new_series), if (movie) newMovieShelf else newSeriesShelf, group = GROUP_NEW, scope = scope
        )
        val fav = base.filter { it.url in favs }.take(ROW_LIMIT)
        if (fav.isNotEmpty()) out += Shelf(tx(R.string.x_shelf_fav), fav, group = GROUP_FAV, scope = scope)
        for (g in names) categoryHeads[g]?.let { out += Shelf(groupLabel(g), it, group = g, total = groupCounts[g] ?: 0, scope = scope) }
        out
    }
    /** Movies / Series on TV: a whole category is open as a grid instead of the rows (see [openVodGrid]). */
    var vodGrid by mutableStateOf(false); internal set
    /** Card the remote was on when the grid was opened. */
    @JvmField internal var gridFrom: String? = null

    val shelves by derivedStateOf {
        rev
        shelfRev
        val out = ArrayList<Shelf>()
        // "Continue watching" is its own landscape row (see continueItems / ContinueUi.kt), no longer a poster shelf.
        // Favourites: only what the user actually starred (any kind), already filtered by parental rules.
        val favItems = favShelf
        val ok = shelfFilter()
        // New episodes of the series the user follows (found by the background check): first row, newest first, badge = latest episode.
        val newEps = store.newEpisodeEntries()
        if (newEps.isNotEmpty()) {
            val want = newEps.map { it.url }.toHashSet()
            val found = seriesList.filter { it.url in want && ok(it) }.associateBy { it.url }
            val newItems = newEps.mapNotNull { found[it.url] }
            if (newItems.isNotEmpty()) {
                val newBadges = newEps.filter { it.url in found }.associate {
                    it.url to (tx(R.string.ep_label, it.season, it.num) + if (it.added > 1) " +${it.added}" else "")
                }
                out += Shelf(tx(R.string.shelf_new_episodes), newItems, badges = newBadges)
            }
        }
        trendingShelf(movie = true)?.let { out += it }
        trendingShelf(movie = false)?.let { out += it }
        val newMovies = newMovieShelf
        if (newMovies.isNotEmpty()) out += Shelf(tx(R.string.shelf_new_movies), newMovies)
        val newSeries = newSeriesShelf
        if (newSeries.isNotEmpty()) out += Shelf(tx(R.string.shelf_new_series), newSeries)
        // Order: daily trending (movies, series) → new movies → new series → favourites → recently watched.
        if (laterUrls.isNotEmpty()) {
            val want = laterUrls.toHashSet(); val found = HashMap<String, Channel>()
            movieList.forEach { if (it.url in want) found[it.url] = it }
            seriesList.forEach { if (it.url in want) found[it.url] = it }
            val laterItems = laterUrls.mapNotNull { found[it] }
            if (laterItems.isNotEmpty()) out += Shelf(tx(R.string.x_shelf_later), laterItems)
        }
        if (favItems.isNotEmpty()) out += Shelf(tx(R.string.x_shelf_fav), favItems)
        // Finished movies, and per series ONE card once a whole season (or the whole series) is finished: never one card per episode.
        val (doneItems, doneBadges) = recentlyWatched()
        if (doneItems.isNotEmpty()) out += Shelf(tx(R.string.x_shelf_recent), doneItems, badges = doneBadges)
        out
    }

    /** Fixtures found in the guide (see [Matches]); refreshed when the guide changes and every few minutes. */
    var matches by mutableStateOf<List<Matches.Match>>(emptyList()); internal set

    /** Upcoming (not yet released) titles from TMDB; the rows below hide whatever the library already has. */
    var upcomingRaw by mutableStateOf<List<UpcomingItem>>(emptyList()); internal set
    internal var upcomingAt = 0L
    /** false = most popular first (default), true = soonest release first. Switchable on phone / tablet only. */
    var upcomingByDate by mutableStateOf(false)

    private fun upcomingRow(movie: Boolean): List<UpcomingItem> {
        rev
        val idx = if (movie) movieTitleIdx else seriesTitleIdx
        // A title the library already has has moved from "coming soon" to "available": it is removed from the row, with no badge or marker.
        val kept = upcomingRaw.filter { u ->
            u.movie == movie && TmdbCharts.pick(idx, listOf(TmdbCharts.Entry(u.names, u.year, null, null)), 1) { true }.first.isEmpty()
        }
        return (if (upcomingByDate) kept.sortedBy { it.date } else kept.sortedByDescending { it.popularity }).take(20)
    }
    val upcomingMovies by derivedStateOf { upcomingRow(true) }
    val upcomingSeries by derivedStateOf { upcomingRow(false) }

    /** Where the viewer is on Home, Movies and Series: the row on screen and the title under the remote. Survives opening a title. */
    internal val pages = HashMap<Tab, PageRows>()
    internal fun page(t: Tab): PageRows = pages.getOrPut(t) { PageRows() }
    var homeInfo by mutableStateOf<VodInfo?>(null); internal set
    var homeInfoUrl: String? = null; internal set

    internal val recsFile get() = java.io.File(ctx.filesDir, "home_recs_${store.currentProfile.id}.json")

    /* ───────── guide ───────── */
    fun nowNext(c: Channel): Pair<Prog?, Prog?> {
        return VmLogic.nowNext(epg[c.url], System.currentTimeMillis())
    }

    var guideChannel by mutableStateOf<Channel?>(null)
    val guideChannels by derivedStateOf { rev; liveList.filter { epg.containsKey(it.url) }.take(600) }

    /* ───────── loading ───────── */
    init {
        store.onDataChanged = { CloudData.pushLater(repo) }
        appliedFilters = listFilters()
        CloudData.onChanged = { key -> viewModelScope.launch { if (store.syncKey() == key) refreshSyncedState() } }
        syncDataLater()
        syncTheme()
        RefreshWorker.schedule(app, store.refreshHours)
        NewEpisodesWorker.schedule(app)
        if (repo.playlistUrl.isNotBlank()) { load(false); refreshRecs() }
        checkUpdate(false)
        if (store.tmdbKey.isNotBlank()) TmdbCharts.loadCached(ctx)?.let { (c, at) -> tmdbCharts = c; chartsAt = at }   // instant rows, refreshed below when older than 6 h
        if (store.tmdbKey.isNotBlank()) Upcoming.loadCached(ctx)?.let { (l, at) -> upcomingRaw = l; upcomingAt = at }
        refreshTmdbCharts()
        refreshUpcoming()
        viewModelScope.launch { androidx.compose.runtime.snapshotFlow { movies }.collect { l -> movieTitleIdx = withContext(Dispatchers.Default) { TmdbCharts.indexOf(l) } } }
        viewModelScope.launch { androidx.compose.runtime.snapshotFlow { series }.collect { l -> seriesTitleIdx = withContext(Dispatchers.Default) { TmdbCharts.indexOf(l) } } }
        keepListsFresh()
        viewModelScope.launch { while (true) { kotlinx.coroutines.delay(20 * 60_000L); checkUpdate(false); checkWaitingSeries() } }
        viewModelScope.launch { kotlinx.coroutines.delay(8_000L); checkWaitingSeries() }
    }

    /** Tabs whose VOD list is being fetched right now (prevents duplicate / parallel loads of the same list). */
    internal val vodActive = HashSet<Tab>()
    internal var vodBusy = 0
    internal var clearJob: kotlinx.coroutines.Job? = null

    var diag by mutableStateOf<String?>(null); internal set
    var diagBusy by mutableStateOf(false); internal set

    /* ───────── sleep timer / daily limit / suggestions ───────── */
    var sleepAt by mutableStateOf(0L)

    /* ───────── in-app update ───────── */
    var update by mutableStateOf<Updater.Release?>(null); internal set
    var updateProgress by mutableStateOf<Int?>(null); internal set
    internal var pendingApk: java.io.File? = null

    /* ───────── pairing from phone ───────── */
    var pairingUrl by mutableStateOf<String?>(null); internal set
    internal var pairing: PairingServer? = null

    override fun onCleared() { stopPairing(); super.onCleared() }

    /* ───────── profiles ───────── */
    var profile by mutableStateOf(store.currentProfile); internal set
    var profileList by mutableStateOf(store.profiles()); internal set

    /* ───────── favourites / custom groups / hiding ───────── */
    /** Movies and series saved for later (newest first). Observable so shelves and menus update at once. */
    var laterUrls by mutableStateOf(store.watchLater); internal set

    /* ───────── details (movies / series) ───────── */
    var detail by mutableStateOf<Channel?>(null); internal set
    var info by mutableStateOf<VodInfo?>(null); internal set
    var episodes by mutableStateOf<List<Episode>>(emptyList()); internal set
    var epLoading by mutableStateOf(false); internal set
    var season by mutableStateOf(1); internal set
    /** Other titles from the library featuring the lead actors of the open title (needs TMDB). */
    var castWorks by mutableStateOf<List<Channel>>(emptyList()); internal set
    var similarWorks by mutableStateOf<List<Channel>>(emptyList()); internal set
    /** The other films of the same franchise (TMDB collection) that are in the library, in release order; empty when there are fewer than two. */
    var franchiseWorks by mutableStateOf<List<Channel>>(emptyList()); internal set
    var franchiseName by mutableStateOf(""); internal set
    var franchiseTotal by mutableIntStateOf(0); internal set
    /** Next episode of the open series (air date / time), null when unknown or the series has ended. */
    var nextAir by mutableStateOf<NextAir?>(null); internal set
    /** Episode last focused / started in the gallery, so returning from playback lands on the same card. */
    var epFocusUrl: String? = null

    /** Titles opened before the current one, so Back from a suggested title returns to the page you came from. */
    internal val detailStack = ArrayList<Channel>()
    /** The list the open title came from (shelf, tab list, search...): left / right on the detail page moves along it. */
    internal var neighborList: List<Channel> = emptyList()

    internal val stillsRequested = HashSet<String>()

    /* ───────── playback ───────── */
    var current by mutableStateOf<Channel?>(null); internal set
    var playMode by mutableStateOf(PlayMode.Live); internal set
    var resumeAt by mutableStateOf(0L); internal set
    var zapList by mutableStateOf<List<Channel>>(emptyList()); internal set
    internal var tried = HashSet<String>()

    val zapEnabled: Boolean get() = playMode == PlayMode.Live && zapList.isNotEmpty()

    /* ---------- Continue watching (movies + series episodes) ---------- */
    /** Episode lists already fetched, newest used last; capped so a long session cannot keep every series in memory. Safe to call from any thread. */
    /** Series whose episode list was already requested for "Recently watched" (a failed request is removed again so it can be retried). */
    internal val doneListsTried = HashSet<String>()

    internal val epListCache: MutableMap<String, List<Episode>> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, List<Episode>>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Episode>>?) = size > 60
        }
    )

    /** Newest first: unfinished movies, and one card per series showing its current episode with that episode's own image. */
    /** Series of the library by normalised name; only names that identify ONE series are usable. */
    internal val uniqueSeriesByName: Map<String, Channel> by derivedStateOf {
        series.groupBy { LogoMatch.norm(it.name) }.filterValues { it.size == 1 }.mapValues { it.value[0] }   // raw list: rebuilt only when it is (re)loaded
    }

    val continueItems: List<ContinueItem> by derivedStateOf {
        rev
        shelfRev
        val out = ArrayList<ContinueItem>()
        val seen = HashSet<String>()
        val waiting = store.contWaiting()
        for (h in history) {
            if (h.kind == Kind.Live) continue
            val meta = store.epMeta(h.url) ?: legacyMeta(h)
            if (meta == null) {
                if (h.kind == Kind.Movie && (h.progress > 0.02f || h.position > 15_000L) && parental.visible(histChannel(h)))
                    out += ContinueItem("m:" + h.url, Kind.Movie, h.name, "", "", null, h.progress, histChannel(h), null, h.url, 0, 0, h.group, h.last, h.logo)
                continue
            }
            if (!seen.add(meta.seriesUrl)) continue
            val cur = store.contCursor(meta.seriesUrl)
            val epUrl = cur?.first ?: h.url
            val m = store.epMeta(epUrl) ?: (if (epUrl == h.url) meta else null) ?: continue
            val th = historyByUrl[epUrl]
            val picked = cur != null && cur.first != h.url
            val inProgress = th != null && !th.finished && (th.progress > 0.02f || th.position > 15_000L)
            // The last known episode was finished: the series leaves the list until a newer episode appears (checkWaitingSeries).
            if (ContinueRules.hideFinished(th?.finished == true, picked, waiting[meta.seriesUrl], epUrl)) continue
            if (!inProgress && !picked && th?.finished != true) continue
            if (!parental.visible(Channel(-1, m.seriesName, m.seriesUrl, h.logo, h.group))) continue
            out += ContinueItem(
                "s:" + m.seriesUrl, Kind.Series, m.seriesName, m.title, tx(R.string.ep_label, m.season, m.num), m.image?.takeIf { img -> img != h.logo },
                if (inProgress) th?.progress ?: 0f else 0f,
                Channel(-1, "${m.seriesName} · ${tx(R.string.ep_label, m.season, m.num)}", epUrl, h.logo, h.group),
                m.seriesUrl, epUrl, m.season, m.num, h.group, maxOf(th?.last ?: 0L, cur?.second ?: 0L, h.last), h.logo
            )
        }
        out.sortedByDescending { it.last }.take(30)
    }

    /* ───────── resume from the Android TV home screen ───────── */
    internal var pendingResume: String? = null
    /** A home-screen movie / series tile tapped before the movie and series lists were loaded. */
    internal var pendingVodResume: String? = null

    /** Called when the user taps a "Watch Next" tile; waits for the channel list when the app is still starting. */
    /** The system killed the process while the app was in the background: put the viewer back on the same tab / title once the lists are loaded. */
    internal var pendingRestore: (() -> Unit)? = null

    /* ───────── multi-view ───────── */
    var multi by mutableStateOf<List<Channel>>(emptyList()); internal set

}
