// SPDX-License-Identifier: GPL-3.0-only

package app.motionanchor.motion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreakTest {
    private val streak = Streak(maxGap = 3_000L, minLength = 10_000L)

    @Test
    fun becomesSteadyAfterMinimumLength() {
        for (second in 0..9) assertFalse("steady at ${second}s", streak.extend(second * 1_000L))
        assertTrue(streak.extend(10_000L))
        assertTrue(streak.extend(11_000L))
    }

    @Test
    fun gapStartsNewRun() {
        for (second in 0..10) streak.extend(second * 1_000L)
        // Exactly the allowed gap continues the run; anything longer starts over.
        assertTrue(streak.extend(13_000L))
        assertFalse(streak.extend(16_001L))
        assertFalse(streak.extend(19_001L))
    }

    @Test
    fun sparseEventsNeverBecomeSteady() {
        for (i in 0..20) assertFalse(streak.extend(i * 5_000L))
    }

    @Test
    fun resetForgetsRun() {
        for (second in 0..10) streak.extend(second * 1_000L)
        streak.reset()
        assertFalse(streak.extend(11_000L))
    }
}
