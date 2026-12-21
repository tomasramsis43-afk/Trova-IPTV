package com.nabd.tv

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

private var lastWaitCheck = 0L

/**
 * A series whose last known episode was finished left Continue watching (see [Store.contWaiting]). When the provider adds a
 * newer episode, the series comes back in Continue watching, pointing at that new episode. Checked at start, when the app
 * comes to the foreground and every 20 minutes, at most once every 10 minutes.
 */
internal fun AppViewModel.checkWaitingSeries() {
    if (!hasXtream) return
    val now = System.currentTimeMillis()
    if (now - lastWaitCheck < 10 * 60_000L) return
    val waiting = store.contWaiting().entries.toList().takeLast(30)
    if (waiting.isEmpty()) return
    lastWaitCheck = now
    viewModelScope.launch {
        var changed = false
        for ((seriesUrl, lastEp) in waiting) {
            val sid = seriesUrl.removePrefix("series:").toIntOrNull() ?: continue
            val eps = try { repo.loadEpisodes(sid) } catch (e: Exception) { Diag.note("ContinueWait", e); continue }
            if (eps.isEmpty()) continue
            epListCache[seriesUrl] = eps
            val next = VmLogic.nextEpisode(eps, lastEp) ?: continue
            val m = store.epMeta(lastEp) ?: continue
            val still = try { repo.episodeStills(m.seriesName, next.season)[next.num] } catch (_: Exception) { null }
            store.saveEpMeta(next.url, EpMeta(seriesUrl, m.seriesName, next.season, next.num, next.title, still ?: VmLogic.episodeImage(next, eps, m.image)))
            store.setContCursor(seriesUrl, next.url)
            store.clearContWait(seriesUrl)
            changed = true
        }
        if (changed) {
            history = store.history(); bumpShelves()
            for ((seriesUrl, _) in waiting) {
                val ci = continueItems.firstOrNull { it.seriesUrl == seriesUrl } ?: continue
                if (ci.progress <= 0f) WatchNext.publishNext(ctx, ci)    // Android TV home screen: "next episode" tile
            }
        }
    }
}
