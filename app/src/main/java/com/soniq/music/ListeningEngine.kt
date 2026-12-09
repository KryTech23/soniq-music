package com.soniq.music

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.ln
import kotlin.random.Random

/**
 * Locally stored listening events for a personal profile, including incomplete listens.
 * Neither data nor user identifiers leave the device.
 */
data class ListenEvent(
    val trackId: String, val artist: String, val title: String,
    val source: String, val timestamp: Long, val listenedMs: Long,
    val durationMs: Long, val action: String
) {
    val completed: Boolean get() = durationMs > 0 && listenedMs.toDouble() / durationMs >= 0.8
    val earlySkip: Boolean get() = action == "skip" && listenedMs < 30_000L &&
        (durationMs <= 0 || listenedMs.toDouble() / durationMs < 0.3)
}

class ListeningEngine(context: Context) {
    private val prefs = context.getSharedPreferences("soniq_listen_events", Context.MODE_PRIVATE)
    val events: MutableList<ListenEvent> = mutableListOf<ListenEvent>().apply {
        runCatching {
            val array = JSONArray(prefs.getString("events", "[]"))
            for (i in 0 until array.length()) {
                val j = array.getJSONObject(i)
                add(ListenEvent(j.optString("id"), j.optString("artist"),
                    j.optString("title"), j.optString("source"),
                    j.optLong("time"), j.optLong("listened"), j.optLong("duration"),
                    j.optString("action")))
            }
        }
    }

    fun log(track: Track, listenedMs: Long, durationMs: Long, action: String) {
        if (listenedMs < 1000L && action != "dislike") return
        events.add(ListenEvent(track.id, track.artist, track.title, track.source,
            System.currentTimeMillis(), listenedMs, durationMs, action))
        if (events.size > 4000) events.subList(0, events.size - 4000).clear()
        save()
    }

    private fun save() {
        val array = JSONArray()
        events.forEach {
            array.put(JSONObject().put("id", it.trackId).put("artist", it.artist)
                .put("title", it.title).put("source", it.source)
                .put("time", it.timestamp).put("listened", it.listenedMs)
                .put("duration", it.durationMs).put("action", it.action))
        }
        prefs.edit().putString("events", array.toString()).apply()
    }

    fun clear() { events.clear(); prefs.edit().remove("events").apply() }
    fun backup(): JSONArray {
        val array = JSONArray()
        events.forEach {
            array.put(JSONObject().put("id", it.trackId).put("artist", it.artist)
                .put("title", it.title).put("source", it.source)
                .put("time", it.timestamp).put("listened", it.listenedMs)
                .put("duration", it.durationMs).put("action", it.action))
        }
        return array
    }
    fun restore(array: JSONArray) {
        events.clear()
        for (i in 0 until array.length()) {
            val j = array.getJSONObject(i)
            events.add(ListenEvent(j.optString("id"), j.optString("artist"),
                j.optString("title"), j.optString("source"),
                j.optLong("time"), j.optLong("listened"), j.optLong("duration"),
                j.optString("action")))
        }
        if (events.size > 4000) events.subList(0, events.size - 4000).clear()
        save()
    }

    fun totalMinutes(): Long = events.sumOf { it.listenedMs } / 60_000L
    fun thisWeekMinutes(): Long {
        val cutoff = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        return events.filter { it.timestamp >= cutoff }.sumOf { it.listenedMs } / 60_000L
    }
    fun completed(): Int = events.count { it.completed }
    fun skips(): Int = events.count { it.earlySkip }
    fun topArtists(): List<Pair<String, Long>> = events
        .groupBy { it.artist }.mapValues { entry -> entry.value.sumOf { it.listenedMs } }
        .toList().sortedByDescending { it.second }
    fun topSongs(): List<Pair<String, Long>> = events
        .groupBy { it.trackId }.mapValues { entry -> entry.value.sumOf { it.listenedMs } }
        .toList().sortedByDescending { it.second }
    fun listeningHours(): List<Int> {
        val counts = IntArray(24)
        events.forEach {
            val cal = Calendar.getInstance().apply { timeInMillis = it.timestamp }
            counts[cal.get(Calendar.HOUR_OF_DAY)]++
        }
        return counts.toList()
    }
}

/**
 * On-device content ranking. Song metadata from providers is currently limited,
 * so this does not claim to offer acoustic-feature or collaborative filtering.
 */
class TasteEngine(
    private val listening: ListeningEngine,
    private val favorites: List<Track>,
    private val history: List<Track>,
    private val excludedIds: Set<String> = emptySet()
) {
    private val now = System.currentTimeMillis()
    private val likedArtists = favorites.groupingBy { it.artist.lowercase() }.eachCount()
    private val recentArtists = listening.events.groupBy { it.artist.lowercase() }.mapValues { (_, values) ->
        values.sumOf { e ->
            val ageDays = (now - e.timestamp).coerceAtLeast(0) / 86_400_000.0
            val freshness = exp(-ageDays / 28.0)
            val positive = if (e.earlySkip) -2.0 else if (e.completed) 3.0 else 1.0
            positive * freshness
        }
    }
    private val listened = listening.events.map { it.trackId }.toSet()

    fun score(track: Track, discovery: Int): Double {
        val artist = track.artist.lowercase()
        val affinity = (likedArtists[artist] ?: 0) * 4.0 + (recentArtists[artist] ?: 0.0)
        val liked = favorites.any { it.id == track.id }
        val seen = listened.contains(track.id)
        val familiarity = if (liked) 8.0 else if (seen) 2.0 else 0.0
        val exploring = discovery.coerceIn(0, 100) / 100.0
        val novelty = if (!seen && !liked) 6.0 * exploring else familiarity * (1 - exploring)
        val skipPenalty = listening.events.filter { it.trackId == track.id && it.earlySkip }.size * 3.0
        val recency = history.indexOfFirst { it.id == track.id }
            .let { if (it >= 0) 2.0 / (1 + it) else 0.0 }
        val radioPenalty = if (track.source == "Radio") 0.5 else 0.0
        return affinity * 0.65 + novelty + recency - skipPenalty - radioPenalty
    }

    fun recommend(candidates: List<Track>, discovery: Int = 30, limit: Int = 50): List<Track> {
        val ranked = candidates.distinctBy { it.id }.filterNot { it.id in excludedIds }
            .sortedByDescending { score(it, discovery) +
                (it.id.hashCode() and 0xFF) / 10000.0 }
        val picked = mutableListOf<Track>()
        val artistCounts = mutableMapOf<String, Int>()
        for (t in ranked) {
            val key = t.artist.lowercase()
            if ((artistCounts[key] ?: 0) >= 3 && picked.size < 15) continue
            picked.add(t)
            artistCounts[key] = (artistCounts[key] ?: 0) + 1
            if (picked.size >= limit) break
        }
        return picked
    }

    fun topArtistSeeds(): List<String> =
        (favorites.map { it.artist } + listening.topArtists().map { it.first } +
            history.map { it.artist }).filter { it.isNotBlank() && it != "Unknown artist" }
            .distinct().take(8)
}
