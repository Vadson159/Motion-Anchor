// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

/**
 * Tells a steady run of events from isolated ones: events at most [maxGap] apart belong to one
 * run, which counts as steady once it has lasted [minLength]. Both use the unit of the
 * timestamps passed to [extend].
 */
internal class Streak(private val maxGap: Long, private val minLength: Long) {
    private var running = false
    private var startedAt = 0L
    private var lastAt = 0L

    /** Adds an event and returns true while the run is steady. */
    fun extend(now: Long): Boolean {
        if (!running || now - lastAt > maxGap) startedAt = now
        running = true
        lastAt = now
        return now - startedAt >= minLength
    }

    fun reset() {
        running = false
    }
}
