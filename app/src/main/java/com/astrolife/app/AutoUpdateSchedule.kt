package com.astrolife.app

/** Foreground-only throttling. Uses monotonic elapsed time, not the wall clock. */
internal class AutoUpdateSchedule {
    private var nextAt = 0L
    fun due(now: Long, ready: Boolean, foreground: Boolean, enabled: Boolean, online: Boolean, busy: Boolean): Boolean =
        now >= 0L && now >= nextAt && ready && foreground && enabled && online && !busy
    fun record(now: Long, success: Boolean) {
        val delay = if (success) 6L * 60 * 60 * 1000 else 15L * 60 * 1000
        nextAt = now.coerceAtLeast(0L).coerceAtMost(Long.MAX_VALUE - delay) + delay
    }
    fun reset() { nextAt = 0L }
}
