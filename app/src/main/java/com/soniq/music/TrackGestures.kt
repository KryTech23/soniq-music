package com.soniq.music

/**
 * Transport gesture direction, independent of Android UI:
 * leftward drag goes to next song, rightward drag goes to previous song.
 */
enum class TrackSwipe { NEXT, PREVIOUS, NONE }

fun classifyTrackSwipe(horizontalPx: Float, thresholdPx: Float): TrackSwipe {
    if (!horizontalPx.isFinite() || !thresholdPx.isFinite() || thresholdPx <= 0f)
        return TrackSwipe.NONE
    return when {
        horizontalPx <= -thresholdPx -> TrackSwipe.NEXT
        horizontalPx >= thresholdPx -> TrackSwipe.PREVIOUS
        else -> TrackSwipe.NONE
    }
}
