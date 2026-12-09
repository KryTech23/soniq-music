package com.soniq.music

import android.content.Intent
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
    }

    private var session: MediaSession? = null
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var currentSession = 0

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
                @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
                override fun onAudioSessionIdChanged(audioSessionId: Int) {
                    currentSession = audioSessionId
                    applyEffects()
                }
            })
        }
        session = MediaSession.Builder(this, player).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_UPDATE_EFFECTS) applyEffects()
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
