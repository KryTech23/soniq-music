package com.soniq.music
import org.junit.Assert.*
import org.junit.Test

class LyricsParserTest {
    @Test fun parsesMillisecondTimestampsAndSkipsMetadata() {
        val input = "[ar:Example]\\n[00:01.50]first\\n[00:03.123]second"
        val lines = LyricLookup.parseLrc(input)
        assertEquals(2, lines.size)
        assertEquals(1500L, lines[0].atMs)
        assertEquals(3123L, lines[1].atMs)
    }
    @Test fun rejectsInvalidSeconds() {
        assertTrue(LyricLookup.parseLrc("[01:99.00]invalid").isEmpty())
    }
}
