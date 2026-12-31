package io.github.hypercar.wired

internal object WiredScreenKeepAlivePolicy {

    const val HOME_POKE_THRESHOLD_MS: Long = 1_200L
    const val MAP_REDRAW_THRESHOLD_MS: Long = 1_500L
    const val MAP_CARD_STALE_MS: Long = 2_000L

    fun shouldPokeHomeFrame(
        interactive: Boolean,
        mapActive: Boolean,
        lastPulseDrawMs: Long,
        nowMs: Long,
        thresholdMs: Long = HOME_POKE_THRESHOLD_MS,
    ): Boolean {
        if (interactive || mapActive) return false
        return lastPulseDrawMs <= 0L ||
            nowMs < lastPulseDrawMs ||
            nowMs - lastPulseDrawMs >= thresholdMs
    }

    fun shouldRedrawIdleMap(
        interactive: Boolean,
        mapActive: Boolean,
        lastFullscreenFrameAtMs: Long?,
        nowMs: Long,
        thresholdMs: Long = MAP_REDRAW_THRESHOLD_MS,
    ): Boolean {
        if (interactive || !mapActive) return false
        return lastFullscreenFrameAtMs == null ||
            lastFullscreenFrameAtMs <= 0L ||
            nowMs < lastFullscreenFrameAtMs ||
            nowMs - lastFullscreenFrameAtMs >= thresholdMs
    }

    fun shouldResumeMapCardOnUnlock(
        wasLocked: Boolean,
        nowUnlocked: Boolean,
        mapActive: Boolean,
        lastCardFrameAtMs: Long?,
        nowMs: Long,
        staleMs: Long = MAP_CARD_STALE_MS,
    ): Boolean {
        if (!wasLocked || !nowUnlocked || mapActive) return false
        return lastCardFrameAtMs == null ||
            lastCardFrameAtMs <= 0L ||
            nowMs < lastCardFrameAtMs ||
            nowMs - lastCardFrameAtMs >= staleMs
    }
}
