package com.easydev.companion

import java.util.concurrent.ConcurrentHashMap

/**
 * Sliding-window rate limiter with bounded memory: stale keys are evicted
 * opportunistically and the key map is capped, so an attacker spraying unique
 * keys (e.g. spoofed IPs behind a trusted proxy) cannot grow it without bound.
 */
class RateLimiter(
    private val maxKeys: Int = 50_000,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    data class Decision(val allowed: Boolean, val retryAfterMs: Long, val remaining: Int)

    private val hits = ConcurrentHashMap<String, ArrayDeque<Long>>()

    @Volatile private var lastSweepMs: Long = 0

    /**
     * Records a hit for [key] if under [limit] within [windowMs].
     * Rejected hits are not recorded, so retry-after reflects the oldest
     * accepted hit leaving the window.
     */
    fun tryAcquire(key: String, limit: Int, windowMs: Long = 60_000): Decision {
        if (limit <= 0) return Decision(true, 0, Int.MAX_VALUE)
        val now = clock()
        maybeSweep(now, windowMs)
        val deque = hits.computeIfAbsent(key) { ArrayDeque() }
        synchronized(deque) {
            while (deque.isNotEmpty() && deque.first() <= now - windowMs) deque.removeFirst()
            return if (deque.size >= limit) {
                val retryAfter = (deque.first() + windowMs - now).coerceAtLeast(1)
                Decision(false, retryAfter, 0)
            } else {
                deque.addLast(now)
                Decision(true, 0, limit - deque.size)
            }
        }
    }

    /** Number of tracked keys (tests / metrics). */
    fun trackedKeys(): Int = hits.size

    private fun maybeSweep(now: Long, windowMs: Long) {
        if (now - lastSweepMs < 30_000 && hits.size <= maxKeys) return
        lastSweepMs = now
        val cutoff = now - windowMs
        val it = hits.entries.iterator()
        while (it.hasNext()) {
            val entry = it.next()
            val deque = entry.value
            val empty = synchronized(deque) {
                while (deque.isNotEmpty() && deque.first() <= cutoff) deque.removeFirst()
                deque.isEmpty()
            }
            if (empty) it.remove()
        }
        // Still oversized (active flood): drop arbitrary keys rather than OOM.
        if (hits.size > maxKeys) {
            val excess = hits.size - maxKeys
            var removed = 0
            val iter = hits.keys.iterator()
            while (iter.hasNext() && removed < excess) {
                iter.next(); iter.remove(); removed++
            }
        }
    }
}
