package ru.vidikon.lk.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Пауза PIN держится на elapsedRealtime и переживает ребут по стенным часам. */
class PinLockoutClockTest {

    @Test
    fun sameBootUsesElapsedRealtimeEvenIfWallClockMoves() {
        val remaining = pinLockoutRemainingMs(
            nowElapsed = 10_000L,
            nowWall = 1_000L,
            blockedUntilElapsed = 40_000L,
            blockedUntilWall = 9_000_000L,
            elapsedMark = 10_000L,
            delayMs = 30_000L,
        )
        assertEquals(30_000L, remaining)
    }

    @Test
    fun rebootFallsBackToWallClockAndCapsAtOriginalDelay() {
        val remaining = pinLockoutRemainingMs(
            nowElapsed = 500L,
            nowWall = 1_000_000L,
            blockedUntilElapsed = 40_000L,
            blockedUntilWall = 1_020_000L,
            elapsedMark = 10_000L,
            delayMs = 30_000L,
        )
        assertEquals(20_000L, remaining)

        val clockRolledBack = pinLockoutRemainingMs(
            nowElapsed = 500L,
            nowWall = 100L,
            blockedUntilElapsed = 40_000L,
            blockedUntilWall = 1_020_000L,
            elapsedMark = 10_000L,
            delayMs = 30_000L,
        )
        assertEquals(30_000L, clockRolledBack)
    }

    @Test
    fun expiredPauseIsZero() {
        assertEquals(
            0L,
            pinLockoutRemainingMs(
                nowElapsed = 50_000L,
                nowWall = 2_000_000L,
                blockedUntilElapsed = 40_000L,
                blockedUntilWall = 1_020_000L,
                elapsedMark = 10_000L,
                delayMs = 30_000L,
            ),
        )
    }
}
