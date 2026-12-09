package com.soniq.music

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Internet Archive lookup for public-domain/CC0 audio only. Individual item metadata is
 * checked for qualifying licenses, not inferred from a search keyword.
 */
object PublicDomainCatalog {
    private fun get(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8500
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "SONIQ personal Android audio catalog/0.5")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                error("Archive responded with HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun permittedLicense(value: String): Boolean {
        val normalized = value.lowercase()
        return normalized.contains("creativecommons.org/publicdomain/zero/") ||
            normalized.contains("creativecommons.org/publicdomain/mark/")
    }

    suspend fun search(text: String): List<Track> = withContext(Dispatchers.IO) {
        val clean = text.trim().take(70)
        if (clean.isBlank()) return@withContext emptyList()
        val safe = clean.replace(Regex("[^a-zA-Z0-9\\s-]"), " ").trim()
        if (safe.isBlank()) return@withContext emptyList()
        val query = "mediatype:audio AND (licenseurl:*publicdomain* OR licenseurl:*zero*) AND ($safe)"
        val url = "https://archive.org/advancedsearch.php?q=${enc(query)}&fl%5B%5D=identifier" +
            "&rows=12&page=1&output=json"
        val root = JSONObject(get(url))
        val docs = root.optJSONObject("response")?.optJSONArray("docs") ?: JSONArray()
        val ids = (0 until docs.length()).mapNotNull {
            docs.optJSONObject(it)?.optString("identifier")?.takeIf { v -> v.isNotBlank() }
        }.take(12)
        coroutineScope {
            ids.map { id ->
                async(Dispatchers.IO) {
                    runCatching { itemTracks(id) }.getOrDefault(emptyList())
                }
            }.awaitAll().flatten().distinctBy { it.url }.take(60)
        }
    }

    private fun itemTracks(identifier: String): List<Track> {
        if (!identifier.matches(Regex("[A-Za-z0-9_.-]{1,100}"))) return emptyList()
        val root = JSONObject(get("https://archive.org/metadata/${enc(identifier)}"))
        val metadata = root.optJSONObject("metadata") ?: return emptyList()
        val license = metadata.optString("licenseurl")
        if (!permittedLicense(license)) return emptyList()
        if (root.optBoolean("is_dark") || metadata.optBoolean("is_dark")) return emptyList()
        val files = root.optJSONArray("files") ?: return emptyList()
        val title = metadata.optString("title", identifier).take(120)
        val creator = metadata.optString("creator", "Public domain").take(100)
        val list = mutableListOf<Track>()
        for (i in 0 until minOf(files.length(), 300)) {
            val item = files.optJSONObject(i) ?: continue
            val name = item.optString("name")
            if (name.isBlank() || item.optString("private") == "true") continue
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext !in setOf("mp3", "ogg", "flac", "wav", "opus", "m4a")) continue
            val fileSize = item.optString("size").toLongOrNull() ?: 0L
            if (fileSize !in 1L..(250L * 1024 * 1024)) continue
            // Each playable file is an individual track; prefer stable titles from file metadata.
            val trackTitle = item.optString("title").ifBlank { name.substringBeforeLast('.') }
            val file = name.split("/").joinToString("/") { enc(it).replace("+", "%20") }
            val stream = "https://archive.org/download/${enc(identifier)}/$file"
            list += Track("archive:${identifier}:${name.hashCode()}",
                trackTitle.take(130).ifBlank { title }, creator, stream,
                "Public domain archive", artwork = "https://archive.org/services/img/${enc(identifier)}",
                genre = metadata.optString("subject").substringBefore(","))
            if (list.size >= 8) break
        }
        return list
    }
}
