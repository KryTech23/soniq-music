package com.soniq.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class LyricLine(val atMs: Long, val text: String)
data class LyricsResult(val lines: List<LyricLine>, val plain: String, val instrumental: Boolean)

object LyricLookup {
    private val cache = object : LinkedHashMap<String, LyricsResult>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, LyricsResult>?): Boolean =
            size > 32
    }

    suspend fun search(track: Track): LyricsResult? = withContext(Dispatchers.IO) {
        val key = "${track.title.lowercase()}|${track.artist.lowercase()}"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val args = "track_name=${encode(track.title)}&artist_name=${encode(track.artist)}"
        val connection = URL("https://lrclib.net/api/search?$args").openConnection() as HttpURLConnection
        val json = try {
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("User-Agent",
                "SONIQ/1.2 (https://github.com/KryTech23/soniq-music)")
            connection.setRequestProperty("Accept", "application/json")
            if (connection.responseCode !in 200..299) return@withContext null
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
        val arr = JSONArray(json)
        val target = track.title.lowercase().trim()
        val artist = track.artist.lowercase().trim()
        val matches = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        val record = matches.filter {
            it.optString("trackName").lowercase().trim() == target &&
                it.optString("artistName").lowercase().contains(artist)
        }.minByOrNull {
            if (track.durationMs > 0L) kotlin.math.abs(
                it.optLong("duration", track.durationMs / 1000L) - track.durationMs / 1000L
            ) else 0L
        } ?: matches.firstOrNull { it.optString("trackName").lowercase().trim() == target }
            ?: return@withContext null
        val synced = record.optString("syncedLyrics").take(250_000)
        val plain = record.optString("plainLyrics").take(250_000)
        val value = LyricsResult(parseLrc(synced), plain,
            record.optBoolean("instrumental"))
        synchronized(cache) { cache[key] = value }
        value
    }

    private fun encode(value: String) = URLEncoder.encode(value.take(150), "UTF-8")

    /** Parses LRC time-stamps, gracefully skipping malformed metadata and lines. */
    fun parseLrc(source: String): List<LyricLine> {
        val stamp = Regex("""\\[(\\d{1,3}):(\\d{2})(?:\\.(\\d{1,3}))?]""")
        return source.lineSequence().flatMap { line ->
            val matches = stamp.findAll(line).toList()
            val label = stamp.replace(line, "").trim()
            if (label.isBlank()) emptySequence() else matches.asSequence().mapNotNull { m ->
                val minutes = m.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val seconds = m.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                if (seconds >= 60L) return@mapNotNull null
                val fraction = m.groupValues[3].padEnd(3, '0').take(3)
                    .toLongOrNull() ?: 0L
                LyricLine(minutes * 60000L + seconds * 1000L + fraction, label)
            }
        }.sortedBy { it.atMs }.take(1500).toList()
    }
}

@Composable
fun SoniqLyricsView(result: LyricsResult?, positionMs: Long, loading: Boolean,
                    onSeek: (Long) -> Unit) {
    val active = result?.lines?.indexOfLast { it.atMs <= positionMs } ?: -1
    val state = rememberLazyListState()
    LaunchedEffect(active, result) {
        if (active >= 0 && result != null && result.lines.isNotEmpty()) {
            state.animateScrollToItem((active - 2).coerceAtLeast(0))
        }
    }
    Column(Modifier.fillMaxWidth().height(330.dp)
        .padding(vertical = 10.dp)) {
        if (loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth(), color = SonicCyan)
            Spacer(Modifier.height(20.dp))
        }
        if (result == null) {
            Text(if (loading) "Finding synchronized lyrics…" else "Lyrics not available for this recording.",
                color = SonicSubtle, fontSize = 15.sp, modifier = Modifier.padding(16.dp))
        } else if (result.instrumental) {
            Text("Instrumental track", color = SonicCyan, fontSize = 18.sp)
        } else if (result.lines.isNotEmpty()) {
            LazyColumn(state = state, verticalArrangement = Arrangement.spacedBy(15.dp)) {
                itemsIndexed(result.lines) { index, line ->
                    Text(line.text,
                        fontWeight = if (index == active) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (index == active) 22.sp else 18.sp,
                        lineHeight = 27.sp,
                        color = if (index == active) Color.White else SonicSubtle,
                        modifier = Modifier.fillMaxWidth().clickable { onSeek(line.atMs) })
                }
            }
        } else {
            Text(result.plain.ifBlank { "No lyrics found" },
                color = Color.White, fontSize = 16.sp, lineHeight = 24.sp)
        }
    }
}
