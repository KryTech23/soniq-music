package com.soniq.music

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Fast device-local tempo estimation. Decodes up to 28 seconds from an owned or
 * accessible local file to PCM and measures frame-to-frame onset energy.
 * This is an estimate, not musical beat-grid/key detection.
 */
data class DjTempo(val bpm: Double, val confidence: Double) {
    val reliable get() = bpm in 65.0..190.0 && confidence >= 0.12
}

class DjTempoStore(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("soniq_dj_bpm", Context.MODE_PRIVATE)
    fun get(id: String): DjTempo? {
        val v = prefs.getString(id, null) ?: return null
        return runCatching {
            val j = JSONObject(v)
            DjTempo(j.getDouble("bpm"), j.getDouble("confidence"))
        }.getOrNull()
    }
    fun set(id: String, tempo: DjTempo) {
        if (tempo.bpm !in 55.0..220.0) return
        prefs.edit().putString(id, JSONObject()
            .put("bpm", tempo.bpm).put("confidence", tempo.confidence).toString()).apply()
    }
    fun setManual(id: String, bpm: Double) = set(id, DjTempo(bpm, 1.0))

    /**
     * Source must be local and user-accessible. No network, DRM, or protected stream
     * downloading is attempted. Some codecs may not be supported on all devices.
     */
    fun analyze(track: Track): DjTempo? {
        val uri = Uri.parse(track.url)
        if (uri.scheme != "content" && uri.scheme != "file") return null
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(app, uri, null)
            val index = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)
                    ?.startsWith("audio/") == true
            } ?: return null
            extractor.selectTrack(index)
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(format, null, null, 0)
            decoder.start()

            // Downsample onset energy to 100Hz. Bounded memory (28 * 100 entries).
            val envelope = ArrayList<Double>(3000)
            var channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var energy = 0.0
            var count = 0
            var samplesPerWindow = max(1, sampleRate / 100)
            var inputDone = false
            var outputDone = false
            val info = MediaCodec.BufferInfo()
            val deadline = android.os.SystemClock.elapsedRealtime() + 11_000L
            while (!outputDone && envelope.size < 2800 &&
                android.os.SystemClock.elapsedRealtime() < deadline) {
                if (!inputDone) {
                    val input = decoder.dequeueInputBuffer(8_000)
                    if (input >= 0) {
                        val buffer = decoder.getInputBuffer(input) ?: break
                        buffer.clear()
                        val size = extractor.readSampleData(buffer, 0)
                        if (size < 0) {
                            decoder.queueInputBuffer(input, 0, 0, 0,
                                MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(input, 0, size,
                                extractor.sampleTime.coerceAtLeast(0L), 0)
                            extractor.advance()
                        }
                    }
                }
                when (val out = decoder.dequeueOutputBuffer(info, 8_000)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val result = decoder.outputFormat
                        channelCount = result.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        sampleRate = result.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        pcmEncoding = if (result.containsKey(MediaFormat.KEY_PCM_ENCODING))
                            result.getInteger(MediaFormat.KEY_PCM_ENCODING) else AudioFormat.ENCODING_PCM_16BIT
                        samplesPerWindow = max(1, sampleRate / 100)
                    }
                    else -> if (out >= 0) {
                        val bytes = decoder.getOutputBuffer(out)
                        if (bytes != null && info.size > 0) {
                            bytes.position(info.offset)
                            bytes.limit(info.offset + info.size)
                            bytes.order(java.nio.ByteOrder.nativeOrder())
                            if (pcmEncoding == AudioFormat.ENCODING_PCM_16BIT) {
                                val n = bytes.remaining() / 2
                                var i = 0
                                while (i + channelCount <= n && envelope.size < 2800) {
                                    var peak = 0.0
                                    for (channel in 0 until channelCount) {
                                        peak += abs(bytes.short.toDouble() / 32768.0)
                                    }
                                    energy += peak / channelCount
                                    count++
                                    if (count >= samplesPerWindow) {
                                        envelope.add(energy / count)
                                        count = 0
                                        energy = 0.0
                                    }
                                    i += channelCount
                                }
                            } else if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                val n = bytes.remaining() / 4
                                var i = 0
                                while (i + channelCount <= n && envelope.size < 2800) {
                                    var peak = 0.0
                                    for (channel in 0 until channelCount) peak += abs(bytes.float.toDouble())
                                    energy += peak / channelCount
                                    count++
                                    if (count >= samplesPerWindow) {
                                        envelope.add(energy / count)
                                        count = 0
                                        energy = 0.0
                                    }
                                    i += channelCount
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(out, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0)
                            outputDone = true
                    }
                }
            }
            val result = DjMath.detectFromEnergy(envelope.toDoubleArray(), 100)
            if (result != null) set(track.id, result)
            return result
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

/** Supports conventional 4/4 beat-loop quantization with a 100ms resolution. */
object DjMath {
    fun beatMs(bpm: Double): Long = if (bpm in 55.0..220.0)
        (60_000.0 / bpm).toLong().coerceAtLeast(1L) else 0L

    fun loopLengthMs(bpm: Double, beats: Int): Long =
        if (beats in listOf(4, 8, 16, 32)) beatMs(bpm) * beats else 0L

    fun speedFor(targetBpm: Double, trackBpm: Double): Float =
        if (targetBpm in 55.0..220.0 && trackBpm in 55.0..220.0)
            (targetBpm / trackBpm).toFloat().coerceIn(.92f, 1.08f) else 1f

    fun sortForMix(list: List<Track>, tempos: Map<String, DjTempo>, start: Track): List<Track> {
        if (list.isEmpty()) return emptyList()
        val remaining = list.filterNot { it.id == start.id }.toMutableList()
        val sorted = mutableListOf(start)
        var last = tempos[start.id]?.bpm
        while (remaining.isNotEmpty()) {
            val next = remaining.minByOrNull { candidate ->
                val tempo = tempos[candidate.id]?.bpm
                when {
                    tempo == null -> 999.0
                    last == null -> 0.0
                    else -> abs(tempo - last!!)
                }
            } ?: break
            remaining.remove(next)
            sorted += next
            last = tempos[next.id]?.bpm ?: last
        }
        return sorted
    }

    /** Detects a beat interval by self-similarity of positive energy onsets. */
    fun detectFromEnergy(energy: DoubleArray, hz: Int = 100): DjTempo? {
        if (energy.size < hz * 6 || hz < 25) return null
        val onset = DoubleArray(energy.size)
        for (i in 1 until energy.size)
            onset[i] = max(0.0, energy[i] - energy[i - 1])
        val mean = onset.average()
        if (mean < .00005) return null
        val window = onset.size
        val lowLag = (60.0 / 190 * hz).toInt()
        val highLag = (60.0 / 65 * hz).toInt()
        var bestLag = 0
        var best = 0.0
        var secondBest = 0.0
        for (lag in lowLag..highLag) {
            var score = 0.0
            var e1 = 0.0
            var e2 = 0.0
            for (i in lag until window) {
                score += onset[i] * onset[i - lag]
                e1 += onset[i] * onset[i]
                e2 += onset[i - lag] * onset[i - lag]
            }
            val correlation = if (e1 * e2 > 0.0)
                score / sqrt(e1 * e2) else 0.0
            if (correlation > best) {
                if (bestLag != 0 && abs(lag - bestLag) > 2) secondBest = best
                best = correlation
                bestLag = lag
            } else if (correlation > secondBest && abs(lag - bestLag) > 2) {
                secondBest = correlation
            }
        }
        if (bestLag == 0 || best < 0.12) return null
        return DjTempo((60.0 * hz / bestLag).coerceIn(65.0, 190.0),
            best.coerceIn(0.0, 1.0))
    }
}
