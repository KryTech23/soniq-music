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
    private val excludedIds: Set<String> = emptySet(),
    private val weights: List<Int> = listOf(35, 25, 15, 10, 10, 5)
) {
    private val now = System.currentTimeMillis()
    private val events = listening.events.toList()
    private val favoriteIds = favorites.map { it.id }.toSet()
    private val recentIds = events.map { it.trackId }.toSet()
    private val favoriteArtists = favorites.groupingBy { it.artist.lowercase() }.eachCount()
    private val favoriteGenres = favorites.map { it.genre.lowercase() }
        .filter { it.isNotBlank() }.groupingBy { it }.eachCount()
    private val likedTitles = favorites.map { it.title.lowercase().split(Regex("\\W+")).toSet() }

    private val artistWeights = events.groupBy { it.artist.lowercase() }.mapValues { (_, plays) ->
        plays.sumOf { e ->
            val ageDays = (now - e.timestamp).coerceAtLeast(0) / 86_400_000.0
            val freshness = exp(-ageDays / 28.0)
            (if (e.earlySkip) -2.0 else if (e.completed) 3.0 else 1.0) * freshness
        }
    }

    private fun titleSimilarity(title: String): Double {
        val tokens = title.lowercase().split(Regex("\\W+")).filter {
            it.length >= 4 && it !in setOf("remix", "live", "official", "music", "audio")
        }.toSet()
        if (tokens.isEmpty()) return 0.0
        return (likedTitles.maxOfOrNull { known ->
            val intersection = known.intersect(tokens).size
            intersection.toDouble() / tokens.size.coerceAtLeast(1)
        } ?: 0.0).coerceIn(0.0, 1.0)
    }

    fun score(track: Track, discovery: Int): Double {
        val artist = track.artist.lowercase()
        val exploring = discovery.coerceIn(0, 100) / 100.0
        val listened = recentIds.contains(track.id)
        val liked = favoriteIds.contains(track.id)
        val playEvents = events.filter { it.trackId == track.id }
        val completed = playEvents.count { it.completed }
        val skips = playEvents.count { it.earlySkip }
        val familiarity = (if (liked) 6.0 else 0.0) + completed * 1.5 - skips * 4
        val artistAffinity = (favoriteArtists[artist] ?: 0) * 2.5 +
            (artistWeights[artist] ?: 0.0)
        val genreAffinity = if (track.genre.isNotBlank())
            (favoriteGenres[track.genre.lowercase()] ?: 0) * 2.0 else 0.0
        val novelty = if (!listened && !liked) 7.0 else 0.0
        val title = titleSimilarity(track.title) * 3.0
        val recency = history.indexOfFirst { it.id == track.id }
            .let { if (it >= 0) 2.0 / (1 + it) else 0.0 }
        val currentHour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        val context = events.filter { e ->
            e.artist.equals(track.artist, true) && run {
                val cal = java.util.Calendar.getInstance()
                cal.timeInMillis = e.timestamp
                kotlin.math.abs(cal.get(java.util.Calendar.HOUR_OF_DAY) - currentHour) < 3
            }
        }.size.coerceAtMost(4).toDouble()
        // Relative rank weights: personal 35%, similarity 25%, artist 15%, genre 10%,
        // discovery 10%, context 5%. Inputs are limited to observed metadata and events.
        val factors = listOf(
            familiarity + recency, title, artistAffinity, genreAffinity,
            novelty * exploring + familiarity * (1 - exploring), context
        )
        val valid = (0 until 6).map { weights.getOrElse(it) { 0 }.coerceAtLeast(0) }
        val sum = valid.sum().coerceAtLeast(1)
        return factors.indices.sumOf { factors[it] * valid[it] / sum }
    }

    fun recommend(candidates: List<Track>, discovery: Int = 30, limit: Int = 50): List<Track> {
        val unique = candidates.distinctBy { candidate ->
            val a = candidate.artist.lowercase().replace(Regex("[^a-z0-9]"), "")
            val t = candidate.title.lowercase()
                .replace(Regex("\\([^)]*\\)"), "")
                .replace(Regex("[^a-z0-9]"), "")
            if (a.isBlank() || t.isBlank()) candidate.id else "$a:$t"
        }.filterNot { it.id in excludedIds }
        val ranked = unique.sortedByDescending {
            score(it, discovery) + (it.id.hashCode() and 255) / 10000.0
        }
        val selected = mutableListOf<Track>()
        val artistCount = mutableMapOf<String, Int>()
        ranked.forEach { track ->
            val artist = track.artist.lowercase()
            if ((artistCount[artist] ?: 0) < 3 || selected.size >= 15) {
                selected.add(track)
                artistCount[artist] = (artistCount[artist] ?: 0) + 1
            }
        }
        return selected.take(limit)
    }

    fun topArtistSeeds(): List<String> =
        (favorites.map { it.artist } + listening.topArtists().map { it.first } +
            history.map { it.artist })
            .filter { it.isNotBlank() && it != "Unknown artist" && it != "Imported" }
            .distinct().take(8)
}
