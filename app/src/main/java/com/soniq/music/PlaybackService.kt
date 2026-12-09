package com.soniq.music

import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlin.math.min
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Foreground-capable media session. Audio effects are attached to the player's own
 * audio-session ID, never the deprecated global output session 0.
 */
class PlaybackService : MediaSessionService() {
    companion object {
        const val ACTION_UPDATE_EFFECTS = "com.soniq.music.UPDATE_EFFECTS"
        const val ACTION_DJ_UPDATE = "com.soniq.music.DJ_UPDATE"
    }

    private var session: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var currentSession = 0
    private var djPlayer: ExoPlayer? = null
    private val djHandler = Handler(Looper.getMainLooper())
    private val djPrefs by lazy { getSharedPreferences("soniq_dj_mode", MODE_PRIVATE) }
    private val tempos by lazy { DjTempoStore(this) }
    private var djItemId = ""
    private var djRetuneRequested = false
    private var lastTransitionIndex = -1
    private var fadeOutStarted = false
    private var fadeInStart = 0L
    private var fadeLengthMs = 2500L
    private var skipToNextAt = 0L
    private val djLoop = object : Runnable {
        override fun run() {
            runCatching { updateDj() }.onFailure { Log.w("SONIQ", "DJ mix tick failed", it) }
            djHandler.postDelayed(this, if (djPrefs.getBoolean("enabled", false) &&
                djPlayer?.isPlaying == true) 80L else 480L)
        }
    }

    private fun updateDj() {
        val player = djPlayer ?: return
        val enabled = djPrefs.getBoolean("enabled", false)
        if (!enabled) {
            if (player.volume != 1f) player.volume = 1f
            return
        }
        val item = player.currentMediaItem ?: return
        if (djItemId != item.mediaId || djRetuneRequested) {
            val isNewTrack = djItemId != item.mediaId
            djItemId = item.mediaId
            djRetuneRequested = false
            if (isNewTrack) {
                lastTransitionIndex = -1
                fadeOutStarted = false
                fadeInStart = SystemClock.elapsedRealtime()
            }
            val target = java.lang.Double.longBitsToDouble(
                djPrefs.getLong("targetBpm", java.lang.Double.doubleToRawLongBits(0.0)))
            val detected = tempos.get(item.mediaId)
            player.setPlaybackSpeed(
                if (detected != null && detected.reliable)
                    DjMath.speedFor(target, detected.bpm) else 1f)
        }
        if (!player.isPlaying) return
        val now = SystemClock.elapsedRealtime()
        val sinceTransition = now - fadeInStart
        if (sinceTransition in 0..1199 && !fadeOutStarted) {
            player.volume = (sinceTransition / 1200f).coerceIn(.12f, 1f)
        } else if (!fadeOutStarted) player.volume = 1f

        val bpm = tempos.get(item.mediaId)?.bpm
            ?: java.lang.Double.longBitsToDouble(
                djPrefs.getLong("targetBpm", java.lang.Double.doubleToRawLongBits(0.0)))
        val beat = DjMath.beatMs(bpm)
        val loopBeats = djPrefs.getInt("loopBeats", 0)
        val loopTrackId = djPrefs.getString("loopTrackId", "")
        if (loopBeats > 0 && loopTrackId == item.mediaId && beat > 0) {
            val startMs = djPrefs.getLong("loopStartMs", 0L)
            val endMs = startMs + DjMath.loopLengthMs(bpm, loopBeats)
            if (player.currentPosition >= endMs - 25L && endMs > startMs) {
                player.seekTo(startMs)
            }
            return
        }
        if (player.duration <= 0 || !player.hasNextMediaItem() || beat <= 0L) return
        val remaining = player.duration - player.currentPosition
        val bar = beat * 4L
        fadeLengthMs = (bar * 2).coerceIn(1500L, 5000L)
        if (remaining <= fadeLengthMs && remaining > 0L &&
            lastTransitionIndex != player.currentMediaItemIndex) {
            fadeOutStarted = true
            lastTransitionIndex = player.currentMediaItemIndex
            skipToNextAt = now + remaining
        }
        if (fadeOutStarted) {
            val remainingFade = skipToNextAt - now
            if (remainingFade <= 100L) {
                fadeOutStarted = false
                player.volume = 0f
                player.seekToNextMediaItem()
                player.play()
                // Media item transition listener retunes the new track.
                fadeInStart = SystemClock.elapsedRealtime()
            } else {
                player.volume = (remainingFade.toFloat() / fadeLengthMs)
                    .coerceIn(0.0f, 1.0f)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true)
            setHandleAudioBecomingNoisy(true)
            addListener(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                    djItemId = ""
                    fadeOutStarted = false
                    fadeInStart = SystemClock.elapsedRealtime()
                    if (!djPrefs.getBoolean("enabled", false)) {
                        setPlaybackSpeed(1f)
                        volume = 1f
                    }
                }
                @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    currentSession = audioSessionId
                    applyEffects()
                }
            })
        }
        djPlayer = player
        session = MediaSession.Builder(this, player).build()
        djHandler.post(djLoop)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_UPDATE_EFFECTS) applyEffects()
        if (intent?.action == ACTION_DJ_UPDATE) {
            djRetuneRequested = true
            if (!djPrefs.getBoolean("enabled", false)) {
                fadeOutStarted = false
                djPlayer?.let { it.volume = 1f; it.setPlaybackSpeed(1f) }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    private fun applyEffects() {
        val sessionId = currentSession
        if (sessionId <= 0) return
        val prefs = getSharedPreferences("soniq_audiofx", MODE_PRIVATE)
        val enabled = prefs.getBoolean("enabled", false)
        try {
            if (equalizer == null) equalizer = Equalizer(0, sessionId)
            val effect = equalizer ?: return
            effect.enabled = enabled
            if (enabled) {
                val range = effect.bandLevelRange
                val min = range[0].toInt()
                val max = range[1].toInt()
                val count = effect.numberOfBands.toInt()
                for (band in 0 until count) {
                    val slider = (band * 5 / count).coerceIn(0, 4)
                    val db = prefs.getInt("band$slider", 0).coerceIn(-12, 12)
                    val normalized = ((db + 12) / 24.0)
                    val level = (min + (max - min) * normalized)
                        .toInt().coerceIn(min, max).toShort()
                    effect.setBandLevel(band.toShort(), level)
                }
            }
        } catch (e: Exception) {
            Log.w("SONIQ", "Equalizer not available on this device", e)
            runCatching { equalizer?.release() }
            equalizer = null
        }
        try {
            if (bassBoost == null) bassBoost = BassBoost(0, sessionId)
            bassBoost?.let {
                it.enabled = enabled
                if (enabled && it.strengthSupported) {
                    it.setStrength(prefs.getInt("bass", 0).coerceIn(0, 1000).toShort())
                }
            }
        } catch (e: Exception) {
            Log.w("SONIQ", "BassBoost not available on this device", e)
            runCatching { bassBoost?.release() }
            bassBoost = null
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        djHandler.removeCallbacks(djLoop)
        djPlayer?.volume = 1f
        djPlayer = null
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        equalizer = null
        bassBoost = null
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
