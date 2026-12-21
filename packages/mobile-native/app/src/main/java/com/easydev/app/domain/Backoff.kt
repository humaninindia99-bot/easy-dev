package com.easydev.app.domain

import kotlin.math.min

/**
 * Exponential backoff with jitter for SSE / polling reconnects.
 * Pure (randomness injected) so it is unit-testable on the JVM.
 */
object Backoff {
    const val BASE_MS = 1_000L
    const val CAP_MS = 30_000L

    /**
     * Delay before reconnect attempt [attempt] (1-based):
     * 1s, 2s, 4s, 8s, 16s, then capped at [capMs], each ±[jitterFraction].
     * [random] must be in [0, 1).
     */
    fun delayMs(
        attempt: Int,
        baseMs: Long = BASE_MS,
        capMs: Long = CAP_MS,
        jitterFraction: Double = 0.25,
        random: Double = 0.5,
    ): Long {
        val shift = (attempt.coerceAtLeast(1) - 1).coerceAtMost(20)
        val exponential = min(capMs, baseMs shl shift)
        val jitter = jitterFraction.coerceIn(0.0, 0.9)
        val factor = 1.0 - jitter + 2.0 * jitter * random.coerceIn(0.0, 1.0)
        return (exponential * factor).toLong().coerceAtLeast(100L)
    }
}
