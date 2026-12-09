package com.soniq.music

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun MusicSearchScreen(
    query: String, onQuery: (String) -> Unit,
    provider: String, onProvider: (String) -> Unit,
    results: List<Track>, featuredRadio: List<Track>,
    busy: Boolean, message: String?,
    search: () -> Unit, quickSearch: (String) -> Unit,
    play: (List<Track>, Track) -> Unit, onPlayNext: (Track) -> Unit, isLiked: (Track) -> Boolean,
    toggleLike: (Track) -> Unit, download: (Track) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Text("Search", fontSize = 31.sp, fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.8).sp, color = Color.White)
        Spacer(Modifier.height(13.dp))
        OutlinedTextField(
            value = query, onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("Artists, songs, stations…") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotBlank()) IconButton(onClick = { onQuery("") }) {
                    Icon(Icons.Default.Close, "Clear search")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SonicCyan,
                unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = SonicSurface,
                unfocusedContainerColor = SonicSurface
            )
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SEARCH IN", color = SonicSubtle, fontSize = 10.sp,
                fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                modifier = Modifier.weight(1f))
            TextButton(onClick = search, enabled = query.isNotBlank()) {
                Text("Search now")
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Default.ArrowForward, null, Modifier.size(17.dp))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("Audius","Radio","Archive")) { name ->
                FilterChip(selected = provider == name, onClick = { onProvider(name) },
                    label = { Text(when(name) {
                        "Audius" -> "Music"
                        "Radio" -> "Live radio"
                        else -> "Public domain"
                    }, fontSize = 12.sp) },
                    leadingIcon = if (provider == name) ({
                        Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                    }) else null,
                    shape = RoundedCornerShape(22.dp))
            }
        }
        if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = SonicCyan)
        if (message != null) {
            Text(message, color = SonicPink, modifier = Modifier.padding(vertical = 8.dp),
                fontSize = 12.sp, lineHeight = 18.sp)
        }
        val actualResults = if (query.isBlank() && provider == "Radio") featuredRadio else results
        if (query.isBlank() && provider != "Radio" && results.isEmpty()) {
            Spacer(Modifier.height(23.dp))
            SonicSectionTitle("Explore by vibe")
            Spacer(Modifier.height(12.dp))
            val moods = listOf(
                Triple("Chill", Color(0xFF625BCE), "chill"),
                Triple("Electronic", Color(0xFF176F75), "electronic"),
                Triple("Hip-hop", Color(0xFF9B456F), "hip hop"),
                Triple("Jazz", Color(0xFF755A9A), "jazz"),
                Triple("Ambient", Color(0xFF386A83), "ambient"),
                Triple("Rock", Color(0xFF9B6043), "rock")
            )
            moods.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { mood ->
                        Box(Modifier.weight(1f).height(86.dp)
                            .clip(RoundedCornerShape(17.dp)).background(mood.second)
                            .clickable { quickSearch(mood.third) }
                            .padding(14.dp), contentAlignment = Alignment.BottomStart) {
                            Text(mood.first, color = Color.White, fontSize = 17.sp,
                                fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(6.dp))
            SonicFeatureCard("Live radio", "Stations from around the world", SonicCyan,
                Icons.Default.Radio, onClick = { onProvider("Radio") })
        } else {
            Spacer(Modifier.height(12.dp))
            SonicSectionTitle(
                if (query.isBlank()) "Popular stations" else "Results",
                "${actualResults.size} found", {})
            Spacer(Modifier.height(7.dp))
            if (actualResults.isEmpty() && !busy) {
                SonicEmptyState(
                    "Nothing found yet",
                    "Try a different artist, genre or music source.",
                    "Search again", search, Icons.Default.Search
                )
            }
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 100.dp)
            ) {
                items(actualResults, key = { it.id }) { track ->
                    SonicTrackRow(track, isLiked(track),
                        onPlay = { play(actualResults, track) },
                        onFavorite = { toggleLike(track) },
                        onPlayNext = { onPlayNext(track) },
                        onDownload = if (track.source == "Public domain archive")
                            ({ download(track) }) else null)
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}

@Composable
fun MusicLibraryScreen(
    selected: Int, onSelected: (Int) -> Unit,
    favorites: List<Track>, phone: List<Track>, offline: List<Track>,
    query: String, onQuery: (String) -> Unit,
    hasPermission: Boolean, onPermission: () -> Unit,
    importing: Boolean, storedBytes: Long,
    onImport: () -> Unit, onPlaylists: () -> Unit, onStats: () -> Unit,
    onPlay: (List<Track>, Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    isLiked: (Track) -> Boolean, toggleLiked: (Track) -> Unit,
    onDelete: (Track) -> Unit
) {
    var sortBy by remember { mutableStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Text("Your library", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
            color = Color.White, letterSpacing = (-0.7).sp)
        Spacer(Modifier.height(4.dp))
        Text("All your music, in one place.", fontSize = 13.sp, color = SonicSubtle)
        Spacer(Modifier.height(13.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf("On device", "Liked", "Offline")) { name ->
                val i = when(name) {"On device" -> 1; "Liked" -> 0; else -> 2}
                FilterChip(selected = selected == i, onClick = { onSelected(i) },
                    label = { Text(name, fontSize = 12.sp) },
                    shape = RoundedCornerShape(24.dp))
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp))
                .background(SonicSurface).clickable(onClick = onPlaylists)
                .padding(13.dp)) {
                Icon(Icons.Default.QueueMusic, "Playlists", tint = SonicViolet,
                    modifier = Modifier.size(23.dp))
                Spacer(Modifier.height(9.dp))
                Text("Playlists", color = Color.White,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Your collections", color = SonicSubtle, fontSize = 11.sp)
            }
            Column(Modifier.weight(1f).clip(RoundedCornerShape(17.dp))
                .background(SonicSurface).clickable(onClick = onStats)
                .padding(13.dp)) {
                Icon(Icons.Default.BarChart, "Music insights", tint = SonicPink,
                    modifier = Modifier.size(23.dp))
                Spacer(Modifier.height(9.dp))
                Text("Your stats", color = Color.White,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Listening insights", color = SonicSubtle, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (selected == 2) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${storedBytes / (1024 * 1024)} MB stored", color = SonicSubtle,
                    fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = onImport) {
                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                    Text("Import files")
                }
            }
            if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        OutlinedTextField(value = query, onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("Find in your library") }, singleLine = true,
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SonicCyan, unfocusedBorderColor = Color.Transparent,
                focusedContainerColor = SonicSurface, unfocusedContainerColor = SonicSurface))
        Spacer(Modifier.height(12.dp))
        val all = when(selected) { 0 -> favorites; 2 -> offline; else -> phone }
        val showing = remember(all, query, sortBy) {
            val filtered = all.filter {
                it.title.contains(query, true) || it.artist.contains(query, true)
            }
            when (sortBy) {
                1 -> filtered.sortedBy { it.title.lowercase() }
                2 -> filtered.sortedBy { it.artist.lowercase() }
                else -> filtered
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(when(selected) { 0 -> "Liked songs"; 2 -> "Offline music"; else -> "Songs on phone" },
                color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp,
                modifier = Modifier.weight(1f))
            Text("${showing.size} songs", color = SonicSubtle, fontSize = 12.sp)
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("Recently added", "Title A–Z", "Artist A–Z").forEachIndexed { index, name ->
                FilterChip(selected = sortBy == index, onClick = { sortBy = index },
                    label = { Text(name, fontSize = 11.sp) },
                    shape = RoundedCornerShape(22.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        Text("Hold a track to add it to Play Next", color = SonicSubtle, fontSize = 11.sp)
        Spacer(Modifier.height(5.dp))
        if (selected == 1 && !hasPermission) {
            SonicEmptyState("Find music on your Pixel",
                "Allow SONIQ to see music files stored on this phone.",
                "Allow music access", onPermission, Icons.Default.LibraryMusic)
        } else if (showing.isEmpty()) {
            SonicEmptyState(
                when(selected) { 0 -> "Your liked songs live here"; 2 -> "Take music offline";
                    else -> "No local audio found" },
                when(selected) {
                    0 -> "Tap the heart beside any song to save it here."
                    2 -> "Import music you own and listen without an internet connection."
                    else -> "Try importing music files or search for songs online."
                },
                if (selected == 2) "Import audio files" else if (selected == 0) "See device music" else "Import audio files",
                if (selected == 0) ({ onSelected(1) }) else onImport,
                Icons.Default.LibraryMusic)
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 100.dp)
            ) {
                items(showing, key = { it.id }) { song ->
                    SonicTrackRow(song, isLiked(song), onPlay = { onPlay(showing, song) },
                        onFavorite = { toggleLiked(song) },
                        onPlayNext = { onPlayNext(song) },
                        onDelete = if (selected == 2) ({ onDelete(song) }) else null)
                }
                item { Spacer(Modifier.height(20.dp)) }
            }
        }
    }
}
