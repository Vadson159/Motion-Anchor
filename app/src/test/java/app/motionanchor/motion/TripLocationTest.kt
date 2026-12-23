// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import app.motionanchor.motion.TripSearch.Companion.PROBE_MS
import app.motionanchor.motion.TripSearch.Companion.PROBE_PERIOD_MS
import app.motionanchor.motion.TripSearch.Companion.SEARCH_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripLocationTest {
    private fun choose(
        moving: Boolean,
        searching: Boolean = false,
        screenOn: Boolean = true,
        followsTravel: Boolean = false,
        gpsFresh: Boolean = true,
    ) = TripLocation.choose(moving, searching, screenOn, followsTravel, gpsFresh)

    @Test
    fun waitingUsesGpsOnlyForASearchWithTheScreenOn() {
        assertEquals(TripLocation.Full, choose(moving = false, searching = true))
        assertEquals(TripLocation.Off, choose(moving = false, searching = false))
        assertEquals(TripLocation.Off, choose(moving = false, searching = true, screenOn = false))
    }

    @Test
    fun visibleTripRunsAtFullRateOnlyWhenNeeded() {
        assertEquals(TripLocation.Relaxed, choose(moving = true))
        assertEquals(TripLocation.Full, choose(moving = true, followsTravel = true))
        assertEquals(TripLocation.Full, choose(moving = true, gpsFresh = false))
    }

    @Test
    fun darkScreenNeverRunsAtFullRate() {
        assertEquals(TripLocation.Pocket, choose(moving = true, screenOn = false, followsTravel = true))
        assertEquals(
            TripLocation.PocketWithBackup,
            choose(moving = true, screenOn = false, followsTravel = true, gpsFresh = false),
        )
    }

    @Test
    fun pocketRateKeepsATripAliveDespiteMissedFixes() {
        val detector = TravelDetector()
        detector.update(0L, 15f)
        assertTrue(detector.update(6_000L, 15f))
        var now = 6_000L
        repeat(10) {
            now += 3 * TripLocation.Pocket.gpsMs
            assertTrue(detector.update(now, 15f))
        }
        assertTrue(TripLocation.Pocket.gpsMs < TripLocation.GPS_FRESH_MS)
    }
}

class TripSearchTest {
    // Any time since boot; the first search must not depend on it.
    private val start = 50_000L

    @Test
    fun newSessionSearchesOnceAndThenWaits() {
        val search = TripSearch()
        assertTrue(search.update(start))
        assertEquals(SEARCH_MS, search.delayToChange(start))
        assertTrue(search.update(start + SEARCH_MS - 1))
        assertFalse(search.update(start + SEARCH_MS))
        assertEquals(PROBE_PERIOD_MS, search.delayToChange(start + SEARCH_MS))
    }

    @Test
    fun movementExtendsASearchAndReopensAClosedOne() {
        val search = TripSearch()
        search.update(start)
        search.onMovement(start + 100_000L, screenOn = true)
        assertTrue(search.update(start + 100_000L + SEARCH_MS - 1))
        val closed = start + 100_000L + SEARCH_MS
        assertFalse(search.update(closed))
        search.onMovement(closed + 5_000L, screenOn = true)
        assertTrue(search.update(closed + 5_000L))
    }

    @Test
    fun movementInTheDarkWaitsForTheScreen() {
        val search = TripSearch()
        search.update(start)
        assertFalse(search.movementPending)
        val dark = start + SEARCH_MS + 1_000L
        search.onMovement(dark, screenOn = false)
        assertTrue(search.movementPending)
        assertTrue(search.update(dark + 60_000L))
        assertFalse(search.movementPending)
        assertEquals(SEARCH_MS, search.delayToChange(dark + 60_000L))
    }

    @Test
    fun shortProbeCoversAMissedTrigger() {
        val search = TripSearch()
        search.update(start)
        val probe = start + SEARCH_MS + PROBE_PERIOD_MS
        assertFalse(search.update(probe - 1))
        assertTrue(search.update(probe))
        assertEquals(PROBE_MS, search.delayToChange(probe))
        assertFalse(search.update(probe + PROBE_MS))
        // Screen on again much later: one probe, not one for every missed period.
        val later = probe + 10 * PROBE_PERIOD_MS
        assertTrue(search.update(later))
        assertFalse(search.update(later + PROBE_MS))
    }
}
