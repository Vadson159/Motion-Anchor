// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

/** Full GPS rate. 500 ms avoids dropping 1 Hz fixes whose timestamps jitter slightly under 1000 ms. */
internal const val GPS_INTERVAL_MS = 500L

/**
 * How much location a trip detection session requests. GPS is by far its largest battery cost,
 * and the session can last for days, so it only runs at full rate while that changes what the
 * user sees. [backupMs] is the interval of coarser positions, 0 when they are not needed.
 */
internal enum class TripLocation(val gpsMs: Long, val backupMs: Long) {
    /** No trip, and nothing suggests that one has started. */
    Off(0L, 0L),

    /** Looks for a trip or feeds the travel speed to the markers. */
    Full(GPS_INTERVAL_MS, 3_000L),

    /** Only keeps a visible trip alive. From 10 s on, Android lets the receiver sleep between fixes. */
    Relaxed(10_000L, 0L),

    /** Keeps a trip alive while the screen is off, so the markers are back as soon as it turns on. */
    Pocket(30_000L, 0L),
    PocketWithBackup(30_000L, 30_000L);

    companion object {
        /** GPS speed older than this has missed at least one [Pocket] fix. */
        const val GPS_FRESH_MS = 45_000L

        /**
         * [searching] matters only before a trip. [followsTravel] tells that the markers scroll
         * with GPS speed, and [gpsFresh] that GPS measured a speed within [GPS_FRESH_MS].
         */
        fun choose(
            moving: Boolean,
            searching: Boolean,
            screenOn: Boolean,
            followsTravel: Boolean,
            gpsFresh: Boolean,
        ): TripLocation = when {
            !moving -> if (screenOn && searching) Full else Off
            screenOn -> if (followsTravel || !gpsFresh) Full else Relaxed
            else -> if (gpsFresh) Pocket else PocketWithBackup
        }
    }
}

/**
 * Decides when a waiting session looks for a trip with GPS. Every sign of movement opens a search
 * for [SEARCH_MS]. Movement seen while the screen is off is remembered until it turns on, because
 * nobody would see the markers before that. Some phones miss smooth rides, so a short probe also
 * runs every [PROBE_PERIOD_MS] while the screen is on.
 */
internal class TripSearch {
    private var openUntil = 0L
    private var nextProbeAt = 0L

    /** Movement that no search has covered yet. A new session starts with a search. */
    var movementPending = true
        private set

    fun onMovement(now: Long, screenOn: Boolean) {
        if (screenOn) open(now, SEARCH_MS) else movementPending = true
    }

    /** Call only while the screen is on. Starts whatever is due and returns true during a search. */
    fun update(now: Long): Boolean {
        if (movementPending) {
            open(now, SEARCH_MS)
        } else if (now >= nextProbeAt) {
            open(now, PROBE_MS)
        }
        return now < openUntil
    }

    /** Time until [update] can return something else, provided that no movement comes in. */
    fun delayToChange(now: Long): Long = maxOf(0L, (if (now < openUntil) openUntil else nextProbeAt) - now)

    private fun open(now: Long, lengthMs: Long) {
        movementPending = false
        openUntil = maxOf(openUntil, now + lengthMs)
        nextProbeAt = openUntil + PROBE_PERIOD_MS
    }

    companion object {
        /** Long enough for a first fix without assistance data and for pulling out of a car park. */
        const val SEARCH_MS = 180_000L
        const val PROBE_MS = 60_000L
        const val PROBE_PERIOD_MS = 900_000L
    }
}
