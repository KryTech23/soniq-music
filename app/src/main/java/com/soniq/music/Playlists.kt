package com.soniq.music

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Device-local, persistent playlists. No account or cloud service. */
class PlaylistStore(context: Context) {
    data class ListEntry(val id: String, val name: String, val tracks: List<Track>)
    private val prefs = context.getSharedPreferences("soniq_lists", Context.MODE_PRIVATE)
    var lists by mutableStateOf(read())
        private set

    private fun encode(t: Track) = JSONObject().put("id", t.id).put("title", t.title)
        .put("artist", t.artist).put("url", t.url).put("source", t.source)
        .put("artwork", t.artwork).put("duration", t.durationMs)
        .put("genre", t.genre).put("releasedAt", t.releasedAt)

    private fun decode(j: JSONObject) = Track(j.optString("id"), j.optString("title"),
        j.optString("artist"), j.optString("url"), j.optString("source"),
        j.optString("artwork"), j.optLong("duration"), j.optString("genre"), j.optLong("releasedAt"))

    private fun read(): List<ListEntry> = runCatching {
        val array = JSONArray(prefs.getString("playlists", "[]"))
        (0 until array.length()).map { i ->
            val j = array.getJSONObject(i)
            val tracks = j.optJSONArray("tracks") ?: JSONArray()
            ListEntry(j.getString("id"), j.getString("name"),
                (0 until tracks.length()).map { decode(tracks.getJSONObject(it)) })
        }
    }.getOrDefault(emptyList())

    private fun save() {
        val array = JSONArray()
        lists.forEach { entry ->
            val tracks = JSONArray()
            entry.tracks.forEach { tracks.put(encode(it)) }
            array.put(JSONObject().put("id", entry.id)
                .put("name", entry.name).put("tracks", tracks))
        }
        prefs.edit().putString("playlists", array.toString()).apply()
    }

    fun create(name: String) {
        if (name.isBlank()) return
        lists = lists + ListEntry(UUID.randomUUID().toString(), name.trim(), emptyList())
        save()
    }
    fun delete(id: String) { lists = lists.filterNot { it.id == id }; save() }
    fun rename(id: String, name: String) {
        if (name.isBlank()) return
        lists = lists.map { if (it.id == id) it.copy(name = name.trim()) else it }; save()
    }
    fun add(id: String, track: Track) {
        lists = lists.map {
            if (it.id == id && it.tracks.none { x -> x.id == track.id })
                it.copy(tracks = it.tracks + track) else it
        }
        save()
    }
    fun move(id: String, track: Track, direction: Int) {
        lists = lists.map { playlist ->
            if (playlist.id != id) playlist else {
                val songs = playlist.tracks.toMutableList()
                val from = songs.indexOfFirst { it.id == track.id }
                val to = from + direction
                if (from >= 0 && to in songs.indices) {
                    val selected = songs.removeAt(from)
                    songs.add(to, selected)
                }
                playlist.copy(tracks = songs)
            }
        }
        save()
    }
    fun remove(id: String, track: Track) {
        lists = lists.map {
            if (it.id == id) it.copy(tracks = it.tracks.filterNot { x -> x.id == track.id }) else it
        }
        save()
    }
    fun backup(favorites: List<Track>, history: List<Track>): String {
        val fav = JSONArray()
        favorites.forEach { fav.put(encode(it)) }
        val hist = JSONArray()
        history.forEach { hist.put(encode(it)) }
        val all = JSONArray()
        lists.forEach { item ->
            val tracks = JSONArray()
            item.tracks.forEach { tracks.put(encode(it)) }
            all.put(JSONObject().put("id", item.id).put("name", item.name).put("tracks", tracks))
        }
        return JSONObject().put("version", 1).put("playlists", all)
            .put("favorites", fav).put("history", hist).toString(2)
    }
    fun restorePlaylists(content: String): Boolean = runCatching {
        val root = JSONObject(content)
        require(root.getInt("version") == 1)
        val array = root.getJSONArray("playlists")
        val restored = (0 until array.length()).map { i ->
            val item = array.getJSONObject(i)
            val tracks = item.getJSONArray("tracks")
            ListEntry(item.getString("id"), item.getString("name"),
                (0 until tracks.length()).map { decode(tracks.getJSONObject(it)) })
        }
        lists = restored; save(); true
    }.getOrDefault(false)
}

@Composable
fun PlaylistsScreen(
    repo: PlaylistStore,
    candidates: List<Track>,
    play: (List<Track>, Track) -> Unit,
    backup: () -> Unit,
    restore: () -> Unit
) {
    var newName by remember { mutableStateOf("") }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    val selected = repo.lists.find { it.id == selectedId }
    Column(Modifier.fillMaxSize()) {
        Text("My playlists", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        if (selected == null) {
            Row {
                OutlinedTextField(newName, { newName = it }, singleLine = true,
                    label = { Text("Playlist name") }, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Button(onClick = { repo.create(newName); newName = "" },
                    enabled = newName.isNotBlank()) { Text("Create") }
            }
            Row {
                TextButton(onClick = backup) { Text("Export backup") }
                TextButton(onClick = restore) { Text("Import playlists") }
            }
            LazyColumn {
                items(repo.lists, key = { it.id }) { item ->
                    ListItem(headlineContent = { Text(item.name) },
                        supportingContent = { Text("${item.tracks.size} tracks") },
                        leadingContent = { Text("♫") },
                        modifier = Modifier.clickable { selectedId = item.id })
                    HorizontalDivider()
                }
            }
        } else {
            TextButton(onClick = { selectedId = null; picking = false }) { Text("← All playlists") }
            Text(selected.name, style = MaterialTheme.typography.titleLarge)
            Row {
                Button(onClick = { if (selected.tracks.isNotEmpty()) play(selected.tracks, selected.tracks.first()) },
                    enabled = selected.tracks.isNotEmpty()) { Text("Play all") }
                Spacer(Modifier.width(6.dp))
                OutlinedButton(onClick = { picking = !picking }) {
                    Text(if (picking) "Done" else "Add songs")
                }
                Spacer(Modifier.width(6.dp))
                TextButton(onClick = { newName = selected.name; edit = true }) { Text("Edit") }
            }
            val tracks = if (picking) candidates.distinctBy { it.id } else selected.tracks
            LazyColumn(Modifier.weight(1f)) {
                items(tracks, key = { it.id }) { track ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Column(Modifier.weight(1f).clickable {
                            if (picking) repo.add(selected.id, track) else play(selected.tracks, track)
                        }) {
                            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!picking) {
                            TextButton(onClick = { repo.move(selected.id, track, -1) }) { Text("↑") }
                            TextButton(onClick = { repo.move(selected.id, track, 1) }) { Text("↓") }
                        }
                        TextButton(onClick = {
                            if (picking) repo.add(selected.id, track)
                            else repo.remove(selected.id, track)
                        }) { Text(if (picking) "+ Add" else "×") }
                    }
                    HorizontalDivider()
                }
            }
            if (!picking) TextButton(onClick = {
                repo.delete(selected.id); selectedId = null
            }) { Text("Delete playlist") }
            if (edit) AlertDialog(onDismissRequest = { edit = false },
                title = { Text("Rename playlist") },
                text = { OutlinedTextField(newName, { newName = it }) },
                confirmButton = {
                    TextButton(onClick = { repo.rename(selected.id, newName); edit = false }) {
                        Text("Save")
                    }
                })
        }
    }
}

@Composable
fun InsightsScreen(favorites: List<Track>, history: List<Track>) {
    Column(Modifier.fillMaxSize()) {
        Text("Your music insights", style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Text("Favorite tracks: ${favorites.size}")
        Text("Recently played tracks: ${history.size}")
        Spacer(Modifier.height(20.dp))
        Text("Artists in your listening history", fontWeight = FontWeight.Bold)
        val artists = history.groupingBy { it.artist }.eachCount()
            .entries.sortedByDescending { it.value }.take(15)
        if (artists.isEmpty()) Text("Play music to begin building your profile.")
        artists.forEachIndexed { idx, entry ->
            Text("${idx + 1}. ${entry.key} · ${entry.value} tracks",
                modifier = Modifier.padding(vertical = 8.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text("Statistics are calculated locally. They track recent unique songs, not every play.",
            style = MaterialTheme.typography.bodySmall)
    }
}
