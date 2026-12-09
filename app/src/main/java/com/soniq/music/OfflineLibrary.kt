package com.soniq.music

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Import audio chosen by the owner. Files are copied into private app storage for true offline use. */
class OfflineLibrary(private val context: Context) {
    private val prefs = context.getSharedPreferences("soniq_offline", Context.MODE_PRIVATE)
    private val folder get() = File(context.filesDir, "music").apply { mkdirs() }

    fun tracks(): List<Track> = runCatching {
        val array = JSONArray(prefs.getString("tracks", "[]"))
        (0 until array.length()).map { i ->
            val j = array.getJSONObject(i)
            val file = File(folder, j.optString("filename"))
            Track(j.optString("id"), j.optString("title"), j.optString("artist"),
                Uri.fromFile(file).toString(), "Offline file")
        }.filter { File(Uri.parse(it.url).path ?: "").exists() }
    }.getOrDefault(emptyList())

    private fun persist(tracks: List<Track>) {
        val array = JSONArray()
        tracks.forEach {
            val uri = Uri.parse(it.url)
            array.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("artist", it.artist).put("filename", File(uri.path ?: "").name))
        }
        prefs.edit().putString("tracks", array.toString()).apply()
    }

    fun importUris(uris: List<Uri>): Pair<Int, List<String>> {
        var done = 0
        val errors = mutableListOf<String>()
        val all = tracks().toMutableList()
        for (uri in uris.take(250)) {
            try {
                val type = context.contentResolver.getType(uri).orEmpty()
                val allowed = type.startsWith("audio/") || type == "application/ogg" ||
                    type == "application/octet-stream"
                if (!allowed) {
                    errors += "Not a supported audio file"
                    continue
                }
                val display = context.contentResolver.query(uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                } ?: "Imported track"
                val ext = display.substringAfterLast('.', "mp3")
                    .lowercase().filter { it.isLetterOrDigit() }.take(8)
                if (ext !in setOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac", "mp4")) {
                    errors += "Unsupported format: $display"
                    continue
                }
                val id = UUID.randomUUID().toString()
                val file = File(folder, "$id.$ext")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output -> input.copyTo(output, 65536) }
                    } ?: throw IllegalStateException("Cannot open file")
                    if (file.length() == 0L) throw IllegalStateException("Empty file")
                    all += Track("import:$id", display.substringBeforeLast('.'),
                        "Imported", Uri.fromFile(file).toString(), "Offline file")
                    done++
                } catch (ex: Exception) {
                    file.delete()
                    throw ex
                }
            } catch (ex: Exception) {
                errors += ex.message ?: "Import failed"
            }
        }
        persist(all)
        return done to errors
    }

    fun remove(track: Track): Boolean {
        if (!track.id.startsWith("import:")) return false
        val old = tracks()
        if (old.none { it.id == track.id }) return false
        val path = Uri.parse(track.url).path ?: return false
        File(path).delete()
        persist(old.filterNot { it.id == track.id })
        return true
    }

    fun storageBytes(): Long = folder.listFiles()?.sumOf { it.length() } ?: 0L
}
