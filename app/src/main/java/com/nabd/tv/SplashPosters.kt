package com.nabd.tv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Posters behind the start-up screen: kept from the last visit, because the lists are still loading while it is shown. */
object SplashPosters {
    const val COUNT = 20

    /** The newest titles with a picture that [allowed] accepts, movies and series in turn. */
    fun pick(movies: List<Channel>, series: List<Channel>, allowed: (Channel) -> Boolean): List<String> {
        fun newest(l: List<Channel>) = l.asSequence().filter { it.logo?.startsWith("http") == true && allowed(it) }
            .sortedByDescending { it.added }.mapNotNull { it.logo }.distinct().take(COUNT).toList()
        val m = newest(movies); val s = newest(series)
        return (0 until COUNT).flatMap { listOfNotNull(m.getOrNull(it), s.getOrNull(it)) }.distinct().take(COUNT)
    }
}

/** What may show by itself on the TV. Stricter than the lists: locked categories never do, even while they are unlocked. */
internal fun AppViewModel.openTitles(): (Channel) -> Boolean {
    val hidden = store.hiddenChannels; val off = store.hiddenGroups + store.lockedGroups; val level = store.parentalLevel
    return { it.url !in hidden && it.group !in off && Classifier.maturity(it) <= level }
}

/** Remembers posters for the next start; also shows them now when there were none (first start). */
internal suspend fun AppViewModel.updateSplashPosters() {
    val rules = store.splashRules()
    val m = movies; val s = series
    val list = withContext(Dispatchers.Default) {
        SplashPosters.pick(m, s, openTitles())
    }
    if (list.isEmpty() || rules != store.splashRules()) return     // another profile, provider or lock was set meanwhile
    store.saveSplashPosters(list, rules)
    if (splashPosters.isEmpty()) splashPosters = list
}
