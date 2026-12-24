package com.nabd.tv

/** When and how often a link that stopped is retried before the player switches source or shows an error. */
object RetryPolicy {
    /** Pause before each retry of a movie / episode link (1st to 5th). */
    val VOD_WAITS_MS = longArrayOf(1_000L, 2_000L, 4_000L, 6_000L, 8_000L)

    /** [stalled] = no data for 20-30 s (already waited long); [hasAlt] = another source can take over. */
    fun maxRetries(live: Boolean, stalled: Boolean, hasAlt: Boolean): Int =
        if (live) (if (hasAlt) 1 else 2) else if (stalled) (if (hasAlt) 1 else 3) else 5

    /** HTTP [code] of the failed request, or null for a network error. 401 / 403 / 404 mean the link itself is refused or gone. */
    fun retryable(live: Boolean, stalled: Boolean, code: Int?): Boolean =
        if (live) !stalled && (code == null || code >= 500)
        else code == null || code >= 500 || code == 408 || code == 429

    /**
     * True when a provider movie / episode that failed for good deserves one fresh login before giving up. After the box was off,
     * many providers refuse stream links (401 / 403 / 404..., or an error page instead of video) until the account logs in again.
     * Busy answers, server faults, network cuts and decoder errors are not cured by a login.
     */
    fun shouldRenewLogin(live: Boolean, providerLink: Boolean, alreadyRenewed: Boolean, code: Int?, cause: PlaybackErrors.Cause): Boolean =
        !live && providerLink && !alreadyRenewed &&
            (if (code != null) code in 400..499 && code != 408 && code != 429 else cause == PlaybackErrors.Cause.Format)

    /** Pause before the [retry]-th retry (1-based) of a movie / episode. */
    fun vodWaitMs(retry: Int): Long = VOD_WAITS_MS[(retry - 1).coerceIn(0, VOD_WAITS_MS.size - 1)]
}

/** Continue watching: the rule that hides a series whose last known episode was finished (until a newer episode is added). */
object ContinueRules {
    fun hideFinished(currentFinished: Boolean, pickedByUser: Boolean, waitingEpisode: String?, episodeUrl: String): Boolean =
        currentFinished && !pickedByUser && waitingEpisode == episodeUrl
}
