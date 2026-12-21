package com.easydev.app

import com.easydev.app.domain.Backoff
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackoffTest {
    @Test
    fun `grows exponentially then caps`() {
        // random = 0.5 -> jitter factor exactly 1.0
        assertEquals(1_000L, Backoff.delayMs(1, random = 0.5))
        assertEquals(2_000L, Backoff.delayMs(2, random = 0.5))
        assertEquals(4_000L, Backoff.delayMs(3, random = 0.5))
        assertEquals(16_000L, Backoff.delayMs(5, random = 0.5))
        assertEquals(30_000L, Backoff.delayMs(6, random = 0.5))
        assertEquals(30_000L, Backoff.delayMs(50, random = 0.5))
    }

    @Test
    fun `jitter stays within bounds and attempt is clamped`() {
        assertEquals(750L, Backoff.delayMs(1, random = 0.0))
        assertEquals(1_250L, Backoff.delayMs(1, random = 1.0))
        assertTrue(Backoff.delayMs(0, random = 0.5) == 1_000L)
        assertTrue(Backoff.delayMs(-3, random = 0.5) >= 100L)
    }
}
