// SPDX-FileCopyrightText: 2026 David Ventura
// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Estimates the vehicle's horizontal velocity vector `(vx, vy)` (m/s) in the gyro-stabilized
 * world horizontal frame, so markers scroll in the true direction of travel regardless of how
 * the user is seated or holding the phone (forward, backward, sideways, or turned in hand).
 *
 * - Linear acceleration is integrated directly in the world horizontal frame for instant response.
 * - GPS fixes provide speed and travel bearing in true East-North coordinates.
 * - A single scalar yaw offset ([worldHeadingRad], clockwise from true north to world +Y) maps
 *   GPS bearings into the gyro frame. It initializes from the geomagnetic rotation vector
 *   (filtered gently to reject magnetic bumps) and is self-calibrated whenever the vehicle
 *   accelerates, brakes, or turns by matching Δv_GPS against integrated horizontal acceleration,
 *   which stays accurate even inside electrically noisy buses, trams, and trains.
 * - Without heading/bearing (e.g. slow reversing or devices without a magnetometer before the
 *   first maneuver), it falls back to inertial direction at low speeds and screen-forward above.
 */
internal class ForwardSpeedEstimator {
    /** Horizontal velocity along gyro-world +X (m/s). */
    var vx = 0f
        private set

    /** Horizontal velocity along gyro-world +Y (m/s); also the signed speed in 1D mode. */
    var vy = 0f
        private set

    /** Signed forward speed when driven through the 1D [integrate]/[onLocationSpeed] API. */
    val speed: Float
        get() = vy

    /** Estimated clockwise angle (rad) from true north to gyro-world +Y, or null if unknown. */
    internal var worldHeadingRad: Float? = null
        private set

    private var targetGx = 0f
    private var targetGy = 0f
    private var targetAtMs = 0L
    private var hasTarget = false
    private var targetFromBearing = false

    // Remembers recent inertial travel direction across the 1–2 s latency before GPS reports motion.
    private var lastInertialDirGx = 0f
    private var lastInertialDirGy = 1f
    private var lastInertialDirAtMs = Long.MIN_VALUE

    private var lastCompassAtMs = Long.MIN_VALUE
    private var lastInertialAlignMs = Long.MIN_VALUE

    // Inertial heading calibration window comparing Δv_GPS (East, North) with ∫a_G dt.
    private var hasCalAnchor = false
    private var calStartGpsE = 0f
    private var calStartGpsN = 0f
    private var calStartMs = 0L
    private var calAccelGx = 0f
    private var calAccelGy = 0f

    /** 1D convenience wrapper: integrates longitudinal [accel] (m/s², positive forward). */
    fun integrate(accel: Float, dt: Float, nowMs: Long) {
        integrate2d(0f, accel, dt, nowMs)
    }

    /** Integrates world-horizontal linear acceleration `(ax, ay)` (m/s²) over [dt] seconds. */
    fun integrate2d(ax: Float, ay: Float, dt: Float, nowMs: Long) {
        vx += ax * dt
        vy += ay * dt
        if (hasCalAnchor) {
            calAccelGx += ax * dt
            calAccelGy += ay * dt
        }
        if (hasTarget && nowMs - targetAtMs <= FIX_FRESH_MS) {
            val blend = dt / (FIX_BLEND_SEC + dt)
            vx += (targetGx - vx) * blend
            vy += (targetGy - vy) * blend
        } else {
            hasTarget = false
            targetFromBearing = false
            val decay = exp(-dt / LEAK_SEC)
            vx *= decay
            vy *= decay
        }
        val mag = hypot(vx, vy)
        if (mag > MAX_SPEED) {
            val scale = MAX_SPEED / mag
            vx *= scale
            vy *= scale
        }
        if (mag > REVERSE_EVIDENCE) {
            lastInertialDirGx = vx / mag
            lastInertialDirGy = vy / mag
            lastInertialDirAtMs = nowMs
        } else if (lastInertialDirAtMs != Long.MIN_VALUE) {
            // Clear memorized direction as soon as acceleration pushes velocity past zero the other way.
            val dotWithMem = vx * lastInertialDirGx + vy * lastInertialDirGy
            if (dotWithMem < -REVERSE_CLEAR) {
                lastInertialDirAtMs = Long.MIN_VALUE
            }
        }
    }

    /**
     * Compass-based estimate of the yaw angle (radians, clockwise from true north) of gyro-world
     * +Y. Ignored while recent inertial calibration is active so vehicle magnetic interference
     * cannot pull the heading off-target.
     */
    fun onWorldHeading(headingRad: Float, nowMs: Long, reliable: Boolean = true) {
        if (!headingRad.isFinite()) return
        val normalized = wrapAngle(headingRad)
        val current = worldHeadingRad
        if (current == null) {
            worldHeadingRad = normalized
            lastCompassAtMs = nowMs
            return
        }
        if (lastInertialAlignMs != Long.MIN_VALUE && nowMs - lastInertialAlignMs <= INERTIAL_OVERRIDE_MS) {
            lastCompassAtMs = nowMs
            return
        }
        val dt = if (lastCompassAtMs == Long.MIN_VALUE) {
            0.1f
        } else {
            ((nowMs - lastCompassAtMs) / 1000f).coerceIn(0.01f, 1f)
        }
        lastCompassAtMs = nowMs
        val blendSec = if (reliable) COMPASS_BLEND_SEC else COMPASS_UNRELIABLE_BLEND_SEC
        val alpha = dt / (blendSec + dt)
        worldHeadingRad = wrapAngle(current + alpha * wrapAngle(normalized - current))
    }

    /** 1D convenience wrapper: location fix with scalar speed only. */
    fun onLocationSpeed(metersPerSecond: Float?, nowMs: Long) {
        onLocationMotion(metersPerSecond, bearingRadians = null, forwardGx = 0f, forwardGy = 1f, nowMs = nowMs)
    }

    /**
     * Updates the velocity target from a location fix with [metersPerSecond] and optional true
     * [bearingRadians] (clockwise from north). `(forwardGx, forwardGy)` is the unit horizontal
     * direction the user faces through the screen in gyro-world coordinates, used as fallback
     * when neither bearing nor world heading is available.
     */
    fun onLocationMotion(
        metersPerSecond: Float?,
        bearingRadians: Float?,
        forwardGx: Float,
        forwardGy: Float,
        nowMs: Long,
    ) {
        val magnitude = metersPerSecond?.takeIf { it >= 0f && it.isFinite() } ?: return
        val usableBearing = bearingRadians?.takeIf { it.isFinite() }

        if (magnitude < STOP_SPEED) {
            updateInertialHeading(0f, 0f, nowMs)
            targetGx = 0f
            targetGy = 0f
            targetAtMs = nowMs
            hasTarget = true
            targetFromBearing = false
            return
        }

        if (usableBearing != null) {
            updateInertialHeading(magnitude * sin(usableBearing), magnitude * cos(usableBearing), nowMs)
            val heading = worldHeadingRad
            if (heading != null) {
                val rel = usableBearing - heading
                targetGx = magnitude * sin(rel)
                targetGy = magnitude * cos(rel)
                targetAtMs = nowMs
                hasTarget = true
                targetFromBearing = true
                return
            }
        }

        if (hasTarget && targetFromBearing && nowMs - targetAtMs <= FIX_FRESH_MS) {
            val prevMag = hypot(targetGx, targetGy)
            if (prevMag > DIR_EPS) {
                val scale = magnitude / prevMag
                targetGx *= scale
                targetGy *= scale
                targetAtMs = nowMs
                return
            }
        }

        val dirX: Float
        val dirY: Float
        val vMag = hypot(vx, vy)
        if (magnitude <= REVERSE_MAX_SPEED && vMag > REVERSE_EVIDENCE) {
            dirX = vx / vMag
            dirY = vy / vMag
        } else if (
            magnitude <= REVERSE_MAX_SPEED &&
            lastInertialDirAtMs != Long.MIN_VALUE &&
            nowMs - lastInertialDirAtMs <= REVERSE_MEMORY_MS
        ) {
            dirX = lastInertialDirGx
            dirY = lastInertialDirGy
        } else {
            val fMag = hypot(forwardGx, forwardGy)
            if (fMag > DIR_EPS) {
                dirX = forwardGx / fMag
                dirY = forwardGy / fMag
            } else {
                dirX = 0f
                dirY = 1f
            }
        }
        targetGx = magnitude * dirX
        targetGy = magnitude * dirY
        targetAtMs = nowMs
        hasTarget = true
        targetFromBearing = false
    }

    private fun updateInertialHeading(gpsE: Float, gpsN: Float, nowMs: Long) {
        if (!hasCalAnchor) {
            startCalWindow(gpsE, gpsN, nowMs)
            return
        }
        val elapsedMs = nowMs - calStartMs
        if (elapsedMs < 0L || elapsedMs > MAX_CAL_WINDOW_MS) {
            startCalWindow(gpsE, gpsN, nowMs)
            return
        }
        if (elapsedMs < MIN_CAL_WINDOW_MS) return

        val dvGpsE = gpsE - calStartGpsE
        val dvGpsN = gpsN - calStartGpsN
        val gpsDelta = hypot(dvGpsE, dvGpsN)
        if (gpsDelta < MIN_CAL_DELTA_SPEED) {
            // While cruising steadily, slide the anchor forward so the next brake or turn
            // starts with minimal accumulated acceleration drift.
            if (elapsedMs >= STEADY_CAL_REFRESH_MS && gpsDelta < STEADY_DELTA_SPEED) {
                startCalWindow(gpsE, gpsN, nowMs)
            }
            return
        }

        val accelDelta = hypot(calAccelGx, calAccelGy)
        if (accelDelta >= gpsDelta * MIN_CAL_RATIO && accelDelta <= gpsDelta * MAX_CAL_RATIO) {
            val gpsAngle = atan2(dvGpsE, dvGpsN)
            val accelAngle = atan2(calAccelGx, calAccelGy)
            val measured = wrapAngle(gpsAngle - accelAngle)
            val current = worldHeadingRad
            worldHeadingRad = if (current == null || lastInertialAlignMs == Long.MIN_VALUE) {
                measured
            } else {
                wrapAngle(current + INERTIAL_WEIGHT * wrapAngle(measured - current))
            }
            lastInertialAlignMs = nowMs
        }
        startCalWindow(gpsE, gpsN, nowMs)
    }

    private fun startCalWindow(gpsE: Float, gpsN: Float, nowMs: Long) {
        hasCalAnchor = true
        calStartGpsE = gpsE
        calStartGpsN = gpsN
        calStartMs = nowMs
        calAccelGx = 0f
        calAccelGy = 0f
    }

    fun reset() {
        vx = 0f
        vy = 0f
        targetGx = 0f
        targetGy = 0f
        targetAtMs = 0L
        hasTarget = false
        targetFromBearing = false
        lastInertialDirGx = 0f
        lastInertialDirGy = 1f
        lastInertialDirAtMs = Long.MIN_VALUE
        worldHeadingRad = null
        lastCompassAtMs = Long.MIN_VALUE
        lastInertialAlignMs = Long.MIN_VALUE
        hasCalAnchor = false
        calAccelGx = 0f
        calAccelGy = 0f
    }

    companion object {
        private const val FIX_FRESH_MS = 6_000L
        private const val FIX_BLEND_SEC = 0.6f
        // Without location fixes, a drive at constant speed is indistinguishable from standing
        // still, so the inertial estimate fades after a while instead of drifting forever.
        private const val LEAK_SEC = 12f
        private const val STOP_SPEED = 0.15f
        private const val REVERSE_EVIDENCE = 0.2f
        private const val REVERSE_CLEAR = 0.05f
        private const val REVERSE_MEMORY_MS = 2_000L
        // 18 km/h: without heading/bearing, faster speeds assume forward so drift cannot flip them.
        private const val REVERSE_MAX_SPEED = 5f
        private const val MAX_SPEED = 90f
        private const val DIR_EPS = 1e-4f

        private const val COMPASS_BLEND_SEC = 8f
        private const val COMPASS_UNRELIABLE_BLEND_SEC = 25f
        private const val INERTIAL_OVERRIDE_MS = 60_000L
        private const val MIN_CAL_WINDOW_MS = 1_500L
        private const val STEADY_CAL_REFRESH_MS = 3_000L
        private const val MAX_CAL_WINDOW_MS = 6_000L
        private const val MIN_CAL_DELTA_SPEED = 1.8f
        private const val STEADY_DELTA_SPEED = 0.5f
        private const val MIN_CAL_RATIO = 0.45f
        private const val MAX_CAL_RATIO = 2.2f
        private const val INERTIAL_WEIGHT = 0.4f

        // Travel flow: iso units per second approached at high speed, the speed (m/s) at which
        // half of it is reached, and the speed below which the field stands still.
        private const val FLOW_MAX = 3.6f
        private const val FLOW_HALF_SPEED = 7f
        private const val FLOW_DEADBAND = 0.25f

        /**
         * Scroll speed of the field in iso units per second for [forwardSpeed] (m/s) scaled by
         * [sensitivityPercent] (100 = default). Grows through low and city speeds and levels off
         * toward [FLOW_MAX] so highway and train speeds stay readable.
         */
        fun travelFlow(forwardSpeed: Float, sensitivityPercent: Int): Float {
            val speed = abs(forwardSpeed)
            if (speed < FLOW_DEADBAND) return 0f
            val moving = speed - FLOW_DEADBAND
            val flow = FLOW_MAX * moving / (moving + FLOW_HALF_SPEED) * sensitivityPercent / 100f
            return if (forwardSpeed > 0f) flow else -flow
        }

        internal fun wrapAngle(radians: Float): Float {
            val twoPi = (2.0 * PI).toFloat()
            var a = (radians + PI.toFloat()) % twoPi
            if (a < 0f) a += twoPi
            return a - PI.toFloat()
        }
    }
}
