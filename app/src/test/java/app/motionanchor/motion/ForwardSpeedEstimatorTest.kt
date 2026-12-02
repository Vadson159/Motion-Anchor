// SPDX-FileCopyrightText: 2026 David Ventura
// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ForwardSpeedEstimatorTest {
    private val estimator = ForwardSpeedEstimator()
    private var now = 0L

    /** Feeds [seconds] of 100 Hz acceleration, with a location fix every second if given. */
    private fun drive(seconds: Float, accel: Float, fix: Float? = null) {
        val steps = (seconds * 100).toInt()
        for (i in 0 until steps) {
            if (fix != null && now % 1_000L == 0L) estimator.onLocationSpeed(fix, now)
            estimator.integrate(accel, 0.01f, now)
            now += 10L
        }
    }

    @Test
    fun acceleratingForwardGivesPositiveSpeed() {
        drive(3f, 2f)
        assertTrue(estimator.speed > 4f)
    }

    @Test
    fun cruisingWithFixesKeepsForwardSpeed() {
        drive(5f, 2f, fix = 0f)
        drive(30f, 0f, fix = 15f)
        assertEquals(15f, estimator.speed, 0.5f)
    }

    @Test
    fun brakingWhileMovingForwardStaysForward() {
        drive(10f, 0f, fix = 15f)
        drive(3f, -4f, fix = 8f)
        assertTrue(estimator.speed > 0f)
    }

    @Test
    fun reversingFromAStopGivesNegativeSpeed() {
        drive(3f, 0f, fix = 0f)
        drive(1.5f, -1f, fix = 0f)
        drive(5f, 0f, fix = 1.5f)
        assertEquals(-1.5f, estimator.speed, 0.3f)
    }

    @Test
    fun driftCannotFlipAFastDriveIntoReverse() {
        drive(10f, 0f, fix = 15f)
        drive(5f, -3f, fix = 15f)
        drive(5f, 0f, fix = 15f)
        assertEquals(15f, estimator.speed, 0.5f)
    }

    @Test
    fun withoutFixesTheSpeedFadesAway() {
        drive(3f, 2f)
        drive(60f, 0f)
        assertEquals(0f, estimator.speed, 0.2f)
    }

    @Test
    fun startingMidDriveAssumesForward() {
        drive(5f, 0f, fix = 20f)
        assertTrue(estimator.speed > 15f)
    }

    @Test
    fun gpsSpeedChangesRespondQuickly() {
        drive(1f, 0f, fix = 10f)
        assertTrue("Expected fast GPS ramp-up, got ${estimator.speed}", estimator.speed > 7.5f)
    }

    @Test
    fun gentleReversingFromAStopIsDetected() {
        drive(2f, 0f, fix = 0f)
        drive(1.2f, -0.5f, fix = 0f)
        drive(3f, 0f, fix = 1.5f)
        assertEquals(-1.5f, estimator.speed, 0.25f)
    }

    @Test
    fun acceleratingForwardAfterReversingClearsReverseDirection() {
        drive(2f, 0f, fix = 0f)
        drive(1.2f, -0.5f, fix = 0f)
        drive(3f, 0f, fix = 1.5f)
        assertEquals(-1.5f, estimator.speed, 0.25f)
        drive(1.5f, 1.0f, fix = 0f)
        drive(3f, 0f, fix = 2f)
        assertEquals(2f, estimator.speed, 0.25f)
    }

    @Test
    fun briefGpsDropoutHoldsSpeed() {
        drive(4f, 0f, fix = 12f)
        drive(5f, 0f, fix = null)
        assertEquals(12f, estimator.speed, 0.5f)
    }

    @Test
    fun travelFlowRespectsDeadbandDirectionAndSeparateSensitivity() {
        assertEquals(0f, ForwardSpeedEstimator.travelFlow(0.2f, 100), 1e-4f)
        assertEquals(0f, ForwardSpeedEstimator.travelFlow(-0.2f, 300), 1e-4f)

        val slowForward = ForwardSpeedEstimator.travelFlow(1.5f, 100)
        val slowReverse = ForwardSpeedEstimator.travelFlow(-1.5f, 100)
        assertTrue("Expected noticeable flow at 5.4 km/h, got $slowForward", slowForward > 0.5f)
        assertEquals(-slowForward, slowReverse, 1e-4f)

        val city100 = ForwardSpeedEstimator.travelFlow(10f, 100)
        val city50 = ForwardSpeedEstimator.travelFlow(10f, 50)
        val city250 = ForwardSpeedEstimator.travelFlow(10f, 250)
        assertTrue("Expected responsive city flow, got $city100", city100 > 2.0f)
        assertEquals(city100 * 0.5f, city50, 1e-4f)
        assertEquals(city100 * 2.5f, city250, 1e-4f)
    }

    @Test
    fun sittingBackwardsAtHighwaySpeedScrollsOppositeToPhoneForward() {
        // World +Y aligned with true north (heading = 0), phone faces north, train moves south (π).
        estimator.onWorldHeading(0f, now)
        val bearingSouth = Math.PI.toFloat()
        for (i in 0 until 500) {
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(25f, bearingSouth, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        assertEquals(0f, estimator.vx, 0.3f)
        assertEquals(-25f, estimator.vy, 0.5f)
    }

    @Test
    fun sittingSidewaysProjectsVelocityAcrossScreenAxis() {
        // World +Y points east (heading = +π/2), so phone facing +Y looks out the right window
        // while a bus drives north (bearing = 0): bus moves to the user's left (-X in gyro frame).
        val halfPi = (Math.PI / 2.0).toFloat()
        estimator.onWorldHeading(halfPi, now)
        for (i in 0 until 500) {
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(12f, bearingRadians = 0f, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        assertEquals(-12f, estimator.vx, 0.5f)
        assertEquals(0f, estimator.vy, 0.3f)
    }

    @Test
    fun inertialCalibrationOverridesDistortedCompassInsideTransit() {
        // True world +Y points east (+π/2), but a tram's magnetic interference lies and says -π/2.
        val halfPi = (Math.PI / 2.0).toFloat()
        estimator.onWorldHeading(-halfPi, now)
        // Stopped at station.
        for (i in 0 until 100) {
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(0f, null, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        // Tram accelerates north (bearing = 0) at 1.5 m/s² for 3 s. Because world +Y is east,
        // north is -X in the gyro frame, so physical accel in gyro frame is (-1.5, 0).
        for (i in 0 until 300) {
            val elapsedSec = i * 0.01f
            if (now % 1_000L == 0L) {
                val spd = 1.5f * elapsedSec
                val brg = if (spd >= 1.5f) 0f else null
                estimator.onLocationMotion(spd, brg, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(-1.5f, 0f, 0.01f, now)
            now += 10L
        }
        // Even if the distorted compass keeps shouting -π/2 while cruising north at 10 m/s,
        // inertial calibration holds the true heading (~ +π/2) and keeps velocity along -X.
        for (i in 0 until 400) {
            if (now % 100L == 0L) estimator.onWorldHeading(-halfPi, now)
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(10f, bearingRadians = 0f, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        assertTrue("Expected vx strongly negative (leftward), got ${estimator.vx}", estimator.vx < -8f)
        assertEquals(0f, estimator.vy, 2.5f)
    }

    @Test
    fun worksWithoutCompassAfterFirstAcceleration() {
        // No compass at all; true world +Y points south (π), bus accelerates north (bearing = 0),
        // so north is -Y in the gyro frame (sitting facing backwards with no magnetometer).
        for (i in 0 until 100) {
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(0f, null, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        for (i in 0 until 300) {
            val spd = 2f * (i * 0.01f)
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(spd, if (spd >= 1.5f) 0f else null, 0f, 1f, now)
            }
            estimator.integrate2d(0f, -2f, 0.01f, now)
            now += 10L
        }
        for (i in 0 until 400) {
            if (now % 1_000L == 0L) {
                estimator.onLocationMotion(15f, bearingRadians = 0f, forwardGx = 0f, forwardGy = 1f, nowMs = now)
            }
            estimator.integrate2d(0f, 0f, 0.01f, now)
            now += 10L
        }
        assertEquals(0f, estimator.vx, 0.5f)
        assertEquals(-15f, estimator.vy, 0.5f)
    }
}
