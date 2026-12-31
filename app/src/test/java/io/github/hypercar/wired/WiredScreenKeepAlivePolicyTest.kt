package io.github.hypercar.wired

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WiredScreenKeepAlivePolicyTest {

    // ---------- shouldPokeHomeFrame ----------

    @Test
    fun pokeHome_returnsFalse_whenInteractive() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = true,
                mapActive = false,
                lastPulseDrawMs = 0L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsFalse_whenMapActive() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = true,
                lastPulseDrawMs = 0L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsTrue_whenLastPulseDrawIsZero() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 0L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsTrue_whenLastPulseDrawIsNegative() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = -1L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsTrue_whenClockRolledBack() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 9_999L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsFalse_whenBelowThreshold() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.HOME_POKE_THRESHOLD_MS - 1L,
            ),
        )
    }

    @Test
    fun pokeHome_returnsTrue_whenExactlyAtThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.HOME_POKE_THRESHOLD_MS,
            ),
        )
    }

    @Test
    fun pokeHome_returnsTrue_whenAboveThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.HOME_POKE_THRESHOLD_MS + 1L,
            ),
        )
    }

    @Test
    fun pokeHome_respectsCustomThreshold() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 10_500L,
                thresholdMs = 1_000L,
            ),
        )
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldPokeHomeFrame(
                interactive = false,
                mapActive = false,
                lastPulseDrawMs = 10_000L,
                nowMs = 11_000L,
                thresholdMs = 1_000L,
            ),
        )
    }

    // ---------- shouldRedrawIdleMap ----------

    @Test
    fun redrawIdleMap_returnsFalse_whenInteractive() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = true,
                mapActive = true,
                lastFullscreenFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsFalse_whenMapInactive() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = false,
                lastFullscreenFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenLastFrameIsNull() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenLastFrameIsZero() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 0L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenLastFrameIsNegative() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = -5L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenClockRolledBack() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 9_999L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsFalse_whenBelowThreshold() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_REDRAW_THRESHOLD_MS - 1L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenExactlyAtThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_REDRAW_THRESHOLD_MS,
            ),
        )
    }

    @Test
    fun redrawIdleMap_returnsTrue_whenAboveThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_REDRAW_THRESHOLD_MS + 1L,
            ),
        )
    }

    @Test
    fun redrawIdleMap_respectsCustomThreshold() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 10_500L,
                thresholdMs = 1_000L,
            ),
        )
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldRedrawIdleMap(
                interactive = false,
                mapActive = true,
                lastFullscreenFrameAtMs = 10_000L,
                nowMs = 11_000L,
                thresholdMs = 1_000L,
            ),
        )
    }

    // ---------- shouldResumeMapCardOnUnlock ----------

    @Test
    fun resumeMapCard_returnsFalse_whenNotPreviouslyLocked() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = false,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsFalse_whenStillLocked() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = false,
                mapActive = false,
                lastCardFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsFalse_whenNeitherLockedNorUnlocked() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = false,
                nowUnlocked = false,
                mapActive = false,
                lastCardFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsFalse_whenMapActive() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = true,
                lastCardFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenLastCardFrameIsNull() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = null,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenLastCardFrameIsZero() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 0L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenLastCardFrameIsNegative() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = -1L,
                nowMs = 10_000L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenClockRolledBack() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 9_999L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsFalse_whenBelowStaleThreshold() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_CARD_STALE_MS - 1L,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenExactlyAtStaleThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_CARD_STALE_MS,
            ),
        )
    }

    @Test
    fun resumeMapCard_returnsTrue_whenAboveStaleThreshold() {
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 10_000L + WiredScreenKeepAlivePolicy.MAP_CARD_STALE_MS + 1L,
            ),
        )
    }

    @Test
    fun resumeMapCard_respectsCustomStaleMs() {
        assertFalse(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 10_500L,
                staleMs = 1_000L,
            ),
        )
        assertTrue(
            WiredScreenKeepAlivePolicy.shouldResumeMapCardOnUnlock(
                wasLocked = true,
                nowUnlocked = true,
                mapActive = false,
                lastCardFrameAtMs = 10_000L,
                nowMs = 11_000L,
                staleMs = 1_000L,
            ),
        )
    }
}
