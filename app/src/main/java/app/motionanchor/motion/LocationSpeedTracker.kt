// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

/**
 * Resolves a trustworthy ground speed (m/s) and travel bearing (degrees clockwise from true
 * north) from location fixes, preferring GPS Doppler measurements and falling back to
 * distance-over-time between anchor fixes when speed or bearing is absent or noisy.
 *
 * The anchor is kept across short 1 Hz intervals until enough time and distance accumulate to
 * separate real travel from position noise.
 */
internal class LocationSpeedTracker<T>(
    private val distanceMeters: (T, T) -> Float,
    private val bearingDegreesBetween: (T, T) -> Float = { _, _ -> Float.NaN },
) {
    private class Anchor<T>(
        val position: T,
        val fixTimeSec: Double,
        val accuracyMeters: Float,
    )

    class Result(val speed: Float?, val bearingDegrees: Float? = null)

    private var anchor: Anchor<T>? = null

    /** Time of the last fix whose measured GPS speed was accepted. */
    var lastGpsSpeedAtMs = Long.MIN_VALUE
        private set

    /**
     * Processes one location fix. Returns `null` when a coarser non-GPS fix should be ignored
     * because fresh GPS speed is active; otherwise returns a [Result] whose speed and bearing
     * may be `null` when the fix cannot distinguish travel from noise.
     */
    fun onFix(
        nowMs: Long,
        isGps: Boolean,
        position: T,
        fixTimeSec: Double,
        speed: Float?,
        speedAccuracy: Float?,
        accuracyMeters: Float?,
        bearing: Float? = null,
        bearingAccuracy: Float? = null,
    ): Result? {
        // Doppler speed from GPS is the reliable source; coarser fixes only fill its gaps.
        if (!isGps && lastGpsSpeedAtMs != Long.MIN_VALUE && nowMs - lastGpsSpeedAtMs < GPS_PRIORITY_MS) {
            return null
        }

        val resolvedMeasured = filterMeasuredSpeed(speed, speedAccuracy, accuracyMeters)
        val effectiveAccuracy = accuracyMeters ?: DEFAULT_ACCURACY_METERS

        if (resolvedMeasured != null) {
            if (isGps) lastGpsSpeedAtMs = nowMs
            val resolvedBearing = filterMeasuredBearing(bearing, bearingAccuracy, resolvedMeasured, accuracyMeters)
                ?: deriveBearingFromAnchor(position, fixTimeSec, effectiveAccuracy, resolvedMeasured)
            anchor = Anchor(position, fixTimeSec, effectiveAccuracy)
            return Result(resolvedMeasured, resolvedBearing)
        }

        return deriveMotion(position, fixTimeSec, effectiveAccuracy, bearing, bearingAccuracy)
    }

    fun reset() {
        anchor = null
        lastGpsSpeedAtMs = Long.MIN_VALUE
    }

    private fun deriveBearingFromAnchor(
        position: T,
        fixTimeSec: Double,
        accuracyMeters: Float,
        speed: Float,
    ): Float? {
        if (speed < MIN_BEARING_SPEED) return null
        val previous = anchor ?: return null
        val seconds = (fixTimeSec - previous.fixTimeSec).toFloat()
        if (seconds < MIN_DERIVED_WINDOW_SEC || seconds > MAX_DERIVED_WINDOW_SEC) return null
        val errors = accuracyMeters + previous.accuracyMeters
        if (errors > MAX_COMBINED_ACCURACY_METERS) return null
        val distance = distanceMeters(previous.position, position)
        if (distance <= errors * MIN_DERIVED_BEARING_RATIO) return null
        return bearingDegreesBetween(previous.position, position).takeIf { it.isFinite() }
    }

    private fun deriveMotion(
        position: T,
        fixTimeSec: Double,
        accuracyMeters: Float,
        bearing: Float?,
        bearingAccuracy: Float?,
    ): Result {
        val previous = anchor
        if (previous == null) {
            anchor = Anchor(position, fixTimeSec, accuracyMeters)
            return Result(null)
        }
        val seconds = (fixTimeSec - previous.fixTimeSec).toFloat()
        if (seconds < 0f || seconds > MAX_DERIVED_WINDOW_SEC) {
            anchor = Anchor(position, fixTimeSec, accuracyMeters)
            return Result(null)
        }
        if (seconds < MIN_DERIVED_WINDOW_SEC) {
            return Result(null)
        }
        val errors = accuracyMeters + previous.accuracyMeters
        if (errors > MAX_COMBINED_ACCURACY_METERS) {
            if (seconds >= MAX_ANCHOR_AGE_SEC || accuracyMeters < previous.accuracyMeters) {
                anchor = Anchor(position, fixTimeSec, accuracyMeters)
            }
            return Result(null)
        }
        val distance = distanceMeters(previous.position, position)
        if (distance > errors) {
            anchor = Anchor(position, fixTimeSec, accuracyMeters)
            val derived = (distance / seconds).takeIf { it.isFinite() && it <= MAX_PLAUSIBLE_SPEED }
                ?: return Result(null)
            val resolvedBearing = filterMeasuredBearing(bearing, bearingAccuracy, derived, accuracyMeters)
                ?: if (derived >= MIN_BEARING_SPEED && distance > errors * MIN_DERIVED_BEARING_RATIO) {
                    bearingDegreesBetween(previous.position, position).takeIf { it.isFinite() }
                } else {
                    null
                }
            return Result(derived, resolvedBearing)
        }
        if (seconds >= MAX_ANCHOR_AGE_SEC) {
            anchor = Anchor(position, fixTimeSec, accuracyMeters)
        }
        return Result(null)
    }

    companion object {
        private const val GPS_PRIORITY_MS = 4_000L
        private const val MAX_SPEED_ACCURACY = 3f
        private const val MAX_DEGRADED_SPEED_ACCURACY = 6f
        private const val MIN_SPEED_SNR = 1.5f
        private const val MAX_HORIZONTAL_ACCURACY = 100f
        private const val DEFAULT_ACCURACY_METERS = 100f
        private const val MIN_DERIVED_WINDOW_SEC = 1.5f
        private const val MAX_ANCHOR_AGE_SEC = 15f
        private const val MAX_DERIVED_WINDOW_SEC = 60f
        private const val MAX_COMBINED_ACCURACY_METERS = 300f
        private const val MAX_PLAUSIBLE_SPEED = 100f
        private const val MIN_BEARING_SPEED = 1.5f
        private const val MAX_BEARING_ACCURACY_DEG = 45f
        private const val MAX_BEARING_HORIZONTAL_ACCURACY = 50f
        // Distance > 2 * combined error keeps geometric bearing uncertainty below 30°.
        private const val MIN_DERIVED_BEARING_RATIO = 2f

        internal fun filterMeasuredSpeed(
            speed: Float?,
            speedAccuracy: Float?,
            horizontalAccuracy: Float?,
        ): Float? {
            if (speed == null || speed < 0f || !speed.isFinite()) return null
            if (speedAccuracy != null) {
                if (speedAccuracy <= MAX_SPEED_ACCURACY) return speed
                // Inside buses and trains GNSS speed accuracy often sits around 3–6 m/s while still
                // tracking vehicle speed well; accept it when speed stands clearly above noise.
                return speed.takeIf {
                    speedAccuracy <= MAX_DEGRADED_SPEED_ACCURACY && speed >= speedAccuracy * MIN_SPEED_SNR
                }
            }
            return speed.takeIf { horizontalAccuracy == null || horizontalAccuracy <= MAX_HORIZONTAL_ACCURACY }
        }

        internal fun filterMeasuredBearing(
            bearing: Float?,
            bearingAccuracy: Float?,
            speed: Float,
            horizontalAccuracy: Float?,
        ): Float? {
            if (speed < MIN_BEARING_SPEED || bearing == null || !bearing.isFinite()) return null
            if (bearingAccuracy != null) {
                return bearing.takeIf { bearingAccuracy <= MAX_BEARING_ACCURACY_DEG }
            }
            return bearing.takeIf {
                horizontalAccuracy == null || horizontalAccuracy <= MAX_BEARING_HORIZONTAL_ACCURACY
            }
        }
    }
}
