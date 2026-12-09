package com.soniq.music

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.sin
import kotlin.math.PI

class DjMathTest {
    @Test fun fourBeatBarsAt120() {
        assertEquals(500L, DjMath.beatMs(120.0))
        assertEquals(2_000L, DjMath.loopLengthMs(120.0, 4))
        assertEquals(8_000L, DjMath.loopLengthMs(120.0, 16))
    }
    @Test fun speedCorrectionIsLimitedToEightPercent() {
        assertEquals(1.08f, DjMath.speedFor(150.0, 100.0), 0.0001f)
        assertEquals(.92f, DjMath.speedFor(100.0, 150.0), 0.0001f)
        assertEquals(1.0f, DjMath.speedFor(120.0, 120.0), 0.0001f)
    }
    @Test fun tempoDetectionFinds120BpmClickEnvelope() {
        val frames = DoubleArray(1500) { i ->
            if (i % 50 < 3) 1.0 else .008
        }
        val found = DjMath.detectFromEnergy(frames)
        assertNotNull(found)
        assertEquals(120.0, found!!.bpm, 6.0)
    }
    @Test fun avoidsGuessingTempoFromSilence() {
        assertNull(DjMath.detectFromEnergy(DoubleArray(2000)))
    }
}
