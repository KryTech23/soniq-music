package com.soniq.music

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackSwipeTest {
    @Test fun leftSwipeGoesNext() =
        assertEquals(TrackSwipe.NEXT, classifyTrackSwipe(-75f, 65f))

    @Test fun rightSwipeGoesPrevious() =
        assertEquals(TrackSwipe.PREVIOUS, classifyTrackSwipe(88f, 65f))

    @Test fun accidentalMovementDoesNotSkip() {
        assertEquals(TrackSwipe.NONE, classifyTrackSwipe(-40f, 65f))
        assertEquals(TrackSwipe.NONE, classifyTrackSwipe(20f, 65f))
        assertEquals(TrackSwipe.NONE, classifyTrackSwipe(0f, 65f))
    }

    @Test fun invalidThresholdCannotTriggerSkip() =
        assertEquals(TrackSwipe.NONE, classifyTrackSwipe(80f, 0f))
}
