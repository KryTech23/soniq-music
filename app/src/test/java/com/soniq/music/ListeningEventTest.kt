package com.soniq.music

import org.junit.Assert.*
import org.junit.Test

class ListeningEventTest {
    @Test
    fun completedMeansAtLeastEightyPercent() {
        assertTrue(ListenEvent("t", "a", "title", "local", 0, 80_000, 100_000, "finish").completed)
        assertFalse(ListenEvent("t", "a", "title", "local", 0, 79_000, 100_000, "skip").completed)
    }

    @Test
    fun earlySkipRequiresShortListen() {
        assertTrue(ListenEvent("t", "a", "title", "local", 0, 3_000, 100_000, "skip").earlySkip)
        assertFalse(ListenEvent("t", "a", "title", "local", 0, 50_000, 100_000, "skip").earlySkip)
        assertFalse(ListenEvent("t", "a", "title", "local", 0, 3_000, 100_000, "finish").earlySkip)
    }

    @Test
    fun unknownDurationCanStillCountShortSkip() {
        assertTrue(ListenEvent("r", "a", "radio", "Radio", 0, 2_000, -1, "skip").earlySkip)
        assertFalse(ListenEvent("r", "a", "radio", "Radio", 0, 2_000, -1, "skip").completed)
    }
}
