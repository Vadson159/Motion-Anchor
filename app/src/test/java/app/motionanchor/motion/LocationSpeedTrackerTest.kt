// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class LocationSpeedTrackerTest {
    private val tracker = LocationSpeedTracker<Float>(distanceMeters = { from, to -> abs(to - from) })

    @Test
    fun derivesSpeedAcrossOneHertzFixesWithoutDopplerSpeed() {
        // 10 m/s with 8 m horizontal accuracy (16 m combined error): first fix anchors,
        // 1 s is below window, 2 s moves 20 m > 16 m and yields 10 m/s.
        assertNull(tracker.onFix(0L, true, 0f, 0.0, null, null, 8f)?.speed)
        assertNull(tracker.onFix(1_000L, true, 10f, 1.0, null, null, 8f)?.speed)
        val speedAt2s = tracker.onFix(2_000L, true, 20f, 2.0, null, null, 8f)?.speed
        assertNotNull(speedAt2s)
        assertEquals(10f, speedAt2s!!, 0.1f)
        assertNull(tracker.onFix(3_000L, true, 30f, 3.0, null, null, 8f)?.speed)
        val speedAt4s = tracker.onFix(4_000L, true, 40f, 4.0, null, null, 8f)?.speed
        assertNotNull(speedAt4s)
        assertEquals(10f, speedAt4s!!, 0.1f)
    }

    @Test
    fun stationaryJitterDoesNotProduceDerivedSpeed() {
        val jitter = floatArrayOf(0f, 3f, -2f, 4f, -1f, 2f, 0f, -3f, 5f, 1f)
        for (sec in jitter.indices) {
            val result = tracker.onFix(sec * 1_000L, true, jitter[sec], sec.toDouble(), null, null, 10f)
            assertNull("Unexpected speed at ${sec}s", result?.speed)
        }
    }

    @Test
    fun acceptsDegradedTransitSpeedWhenAboveNoiseAndRejectsStationaryNoise() {
        val transit = tracker.onFix(0L, true, 0f, 0.0, speed = 14f, speedAccuracy = 4.5f, accuracyMeters = 20f)
        assertEquals(14f, transit?.speed)

        val indoors = tracker.onFix(1_000L, true, 1f, 1.0, speed = 1.5f, speedAccuracy = 4.5f, accuracyMeters = 20f)
        assertNull(indoors?.speed)

        val stoppedClean = tracker.onFix(2_000L, true, 1f, 2.0, speed = 0f, speedAccuracy = 0.8f, accuracyMeters = 8f)
        assertEquals(0f, stoppedClean?.speed)
    }

    @Test
    fun backupProviderIsIgnoredWhileGpsIsFreshAndTakesOverAfterDropout() {
        assertEquals(12f, tracker.onFix(10_000L, true, 0f, 10.0, 12f, 0.5f, 6f)?.speed)
        // Within GPS priority window (4 s): backup fix is ignored (returns null wrapper).
        assertNull(tracker.onFix(12_000L, false, 20f, 12.0, 11f, 1.0f, 15f))
        // After 4 s gap: backup fix fills in seamlessly.
        val fallback = tracker.onFix(14_500L, false, 50f, 14.5, 11.5f, 1.0f, 15f)
        assertNotNull(fallback)
        assertEquals(11.5f, fallback!!.speed!!, 0.01f)
    }

    @Test
    fun filtersMeasuredBearingBySpeedAndAccuracy() {
        // Too slow for trustworthy bearing (0.8 m/s < 1.5 m/s).
        val slow = tracker.onFix(0L, true, 0f, 0.0, 0.8f, 0.5f, 6f, bearing = 90f, bearingAccuracy = 5f)
        assertEquals(0.8f, slow?.speed)
        assertNull(slow?.bearingDegrees)

        // Too inaccurate (> 45°).
        val noisy = tracker.onFix(1_000L, true, 10f, 1.0, 10f, 0.5f, 6f, bearing = 90f, bearingAccuracy = 60f)
        assertEquals(10f, noisy?.speed)
        assertNull(noisy?.bearingDegrees)

        // Valid speed and bearing accuracy.
        val good = tracker.onFix(2_000L, true, 20f, 2.0, 10f, 0.5f, 6f, bearing = 135f, bearingAccuracy = 12f)
        assertEquals(10f, good?.speed)
        assertEquals(135f, good?.bearingDegrees)
    }

    @Test
    fun derivesBearingFromAnchorWhenMovedWellBeyondErrorRadius() {
        val bearingTracker = LocationSpeedTracker<Float>(
            distanceMeters = { from, to -> abs(to - from) },
            bearingDegreesBetween = { from, to -> if (to >= from) 90f else 270f },
        )
        assertNull(bearingTracker.onFix(0L, true, 0f, 0.0, null, null, 8f)?.bearingDegrees)
        // 40 m > 2 * (8 + 8) = 32 m over 2 s -> 20 m/s east (90°).
        val derived = bearingTracker.onFix(2_000L, true, 40f, 2.0, null, null, 8f)
        assertEquals(20f, derived?.speed!!, 0.1f)
        assertEquals(90f, derived.bearingDegrees!!, 0.1f)
    }
}
