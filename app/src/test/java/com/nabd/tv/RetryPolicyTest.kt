package com.nabd.tv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPolicyTest {
    @Test fun moviesAndEpisodesGetFiveRetries() {
        assertEquals(5, RetryPolicy.maxRetries(live = false, stalled = false, hasAlt = false))
        assertEquals(5, RetryPolicy.maxRetries(live = false, stalled = false, hasAlt = true))
    }

    @Test fun aStalledMovieGetsFewerRetries() {
        assertEquals(3, RetryPolicy.maxRetries(live = false, stalled = true, hasAlt = false))
        assertEquals(1, RetryPolicy.maxRetries(live = false, stalled = true, hasAlt = true))
    }

    @Test fun liveKeepsItsShortPolicy() {
        assertEquals(2, RetryPolicy.maxRetries(live = true, stalled = false, hasAlt = false))
        assertEquals(1, RetryPolicy.maxRetries(live = true, stalled = false, hasAlt = true))
    }

    @Test fun refusedLinksAreNotRetried() {
        for (code in listOf(401, 403, 404, 410)) assertFalse(RetryPolicy.retryable(false, false, code))
        for (code in listOf(null, 408, 429, 500, 503)) assertTrue(RetryPolicy.retryable(false, false, code))
    }

    private fun renew(code: Int?, cause: PlaybackErrors.Cause = PlaybackErrors.Cause.Unknown, live: Boolean = false, provider: Boolean = true, done: Boolean = false) =
        RetryPolicy.shouldRenewLogin(live, provider, done, code, cause)

    @Test fun aRefusedMovieRenewsTheLoginOnce() {
        for (code in listOf(401, 403, 404, 456, 458)) assertTrue(renew(code))
        assertTrue(renew(null, PlaybackErrors.Cause.Format))          // an error page instead of video
        assertFalse(renew(403, done = true))
        assertFalse(renew(403, live = true))
        assertFalse(renew(403, provider = false))
    }

    @Test fun busyServerNetworkAndDecoderErrorsDoNotRenewTheLogin() {
        for (code in listOf(408, 429, 500, 503)) assertFalse(renew(code))
        for (cause in listOf(PlaybackErrors.Cause.Network, PlaybackErrors.Cause.Decoder)) assertFalse(renew(null, cause))
    }

    @Test fun aStalledLiveChannelIsNotRetriedButAStalledMovieIs() {
        assertFalse(RetryPolicy.retryable(live = true, stalled = true, code = null))
        assertTrue(RetryPolicy.retryable(live = false, stalled = true, code = null))
    }

    @Test fun waitsGrowAndStopGrowingAfterTheFifth() {
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 6_000L, 8_000L), (1..5).map { RetryPolicy.vodWaitMs(it) })
        assertEquals(8_000L, RetryPolicy.vodWaitMs(9))
        assertEquals(1_000L, RetryPolicy.vodWaitMs(0))
    }

    @Test fun finishedLastEpisodeLeavesContinueWatchingOnlyWhileWaiting() {
        assertTrue(ContinueRules.hideFinished(true, false, "ep10", "ep10"))
        assertFalse(ContinueRules.hideFinished(true, false, null, "ep10"))          // not waiting: stays as before
        assertFalse(ContinueRules.hideFinished(true, true, "ep10", "ep10"))         // a newer episode was picked
        assertFalse(ContinueRules.hideFinished(false, false, "ep10", "ep10"))       // watched again, not finished
        assertFalse(ContinueRules.hideFinished(true, false, "ep9", "ep10"))         // waiting for a different episode
    }
}
