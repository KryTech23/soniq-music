package com.soniq.music

import android.app.Application
import android.content.Intent
import android.media.audiofx.AudioEffect
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import kotlinx.coroutines.delay
import coil.compose.AsyncImage
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.Manifest
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URLEncoder
import java.net.URL

private val Background = Color(0xFF080D12)
private val Surface = Color(0xFF15202B)
private val Mint = Color(0xFF83EEB6)
private val Muted = Color(0xFF9CACB7)

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val url: String,
    val source: String,
    val artwork: String = "",
    val durationMs: Long = 0
)

class MusicStore(context: Context) {
    private val prefs = context.getSharedPreferences("soniq_store", Context.MODE_PRIVATE)
    var favorites by mutableStateOf(load("favorites"))
        private set
    var history by mutableStateOf(load("history"))
        private set

    private fun load(key: String): List<Track> = runCatching {
        val array = JSONArray(prefs.getString(key, "[]"))
        List(array.length()) { i ->
            val j = array.getJSONObject(i)
            Track(j.optString("id"), j.optString("title"), j.optString("artist"),
                j.optString("url"), j.optString("source"), j.optString("artwork"), j.optLong("duration"))
        }
    }.getOrDefault(emptyList())

    private fun save(key: String, tracks: List<Track>) {
        val a = JSONArray()
        tracks.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("artist", it.artist).put("url", it.url).put("source", it.source)
                .put("artwork", it.artwork).put("duration", it.durationMs))
        }
        prefs.edit().putString(key, a.toString()).apply()
    }

    fun isFavorite(track: Track): Boolean = favorites.any { it.id == track.id }
    fun toggleFavorite(track: Track) {
        favorites = if (isFavorite(track)) favorites.filterNot { it.id == track.id }
                    else listOf(track) + favorites
        save("favorites", favorites)
    }

    fun rememberPlay(track: Track) {
        history = (listOf(track) + history.filterNot { it.id == track.id }).take(150)
        save("history", history)
    }

    /** Restores favorite and recent tracks from a SONIQ JSON backup. */
    fun restoreBackup(content: String): Boolean = runCatching {
        val root = JSONObject(content)
        require(root.optInt("version") == 1)
        fun readTracks(arr: JSONArray): List<Track> = (0 until arr.length()).map { i ->
            val t = arr.getJSONObject(i)
            Track(t.optString("id"), t.optString("title"), t.optString("artist"),
                t.optString("url"), t.optString("source"), t.optString("artwork"), t.optLong("duration"))
        }
        val newFavorites = readTracks(root.getJSONArray("favorites"))
        val newHistory = readTracks(root.getJSONArray("history"))
        favorites = newFavorites.distinctBy { it.id }
        history = newHistory.distinctBy { it.id }
        save("favorites", favorites)
        save("history", history)
        true
    }.getOrDefault(false)

    fun recommendations(): List<Track> {
        // Local-first behavioral recommendation baseline:
        // recent plays establish artist affinity, favorites receive greater weight.
        val interest = (favorites + favorites + history).groupingBy { it.artist }.eachCount()
        return (favorites + history).distinctBy { it.id }
            .sortedWith(compareByDescending<Track> { interest[it.artist] ?: 0 }
                .thenByDescending { history.indexOfFirst { h -> h.id == it.id }.let { i -> if (i < 0) -1000 else -i } })
    }
}

object Catalog {
    private fun fetch(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 12000
            setRequestProperty("User-Agent", "SONIQ-Android/0.1")
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) {
                throw IllegalStateException("Provider responded with HTTP ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    suspend fun audius(query: String): List<Track> = withContext(Dispatchers.IO) {
        val json = JSONObject(fetch("https://discoveryprovider.audius.co/v1/tracks/search?query=${enc(query)}&app_name=SONIQ"))
        val data = json.optJSONArray("data") ?: JSONArray()
        (0 until data.length()).mapNotNull { i ->
            val t = data.optJSONObject(i) ?: return@mapNotNull null
            val id = t.optString("id")
            if (id.isBlank()) return@mapNotNull null
            Track("audius:$id", t.optString("title", "Unknown track"),
                t.optJSONObject("user")?.optString("name", "Unknown artist") ?: "Unknown artist",
                "https://discoveryprovider.audius.co/v1/tracks/$id/stream?app_name=SONIQ",
                "Audius", t.optJSONObject("artwork")?.optString("480x480", "") ?: "",
                t.optLong("duration") * 1000)
        }
    }

    suspend fun radio(query: String): List<Track> = withContext(Dispatchers.IO) {
        val base = "https://de1.api.radio-browser.info/json/stations/"
        val endpoint = if (query.isBlank()) "topvote/50" else "byname/${enc(query)}?limit=60"
        val data = JSONArray(fetch(base + endpoint))
        (0 until data.length()).mapNotNull { i ->
            val t = data.optJSONObject(i) ?: return@mapNotNull null
            val stream = t.optString("url_resolved").ifBlank { t.optString("url") }
            if (!stream.startsWith("http")) return@mapNotNull null
            Track("radio:${t.optString("stationuuid", i.toString())}",
                t.optString("name", "Radio").trim(),
                listOf(t.optString("country"), t.optString("tags").split(",").firstOrNull().orEmpty())
                    .filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Live radio" },
                stream, "Radio", t.optString("favicon"))
        }
    }

    suspend fun local(context: Context): List<Track> = withContext(Dispatchers.IO) {
        val result = mutableListOf<Track>()
        val uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        context.contentResolver.query(uri, projection, selection, null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC")?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                result.add(Track("local:$id", cursor.getString(titleCol) ?: "Untitled",
                    cursor.getString(artistCol) ?: "Unknown artist",
                    Uri.withAppendedPath(uri, id.toString()).toString(),
                    "On device", durationMs = cursor.getLong(durCol)))
            }
        }
        result
    }
}

class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var current by mutableStateOf<Track?>(null)
    private var playing by mutableStateOf(false)
    private var currentPosition by mutableLongStateOf(0)
    private var duration by mutableLongStateOf(0)
    private lateinit var store: MusicStore
    private lateinit var playlists: PlaylistStore
    private var playlistQueue by mutableStateOf<List<Track>>(emptyList())
    private var playbackError by mutableStateOf<String?>(null)
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = MusicStore(this)
        playlists = PlaylistStore(this)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            runCatching {
                val c = controllerFuture?.get() ?: return@addListener
                controller = c
                playing = c.isPlaying
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        duration = c.duration.coerceAtLeast(0)
                        current = playlistQueue.find { it.id == mediaItem?.mediaId } ?: current
                        current?.let { store.rememberPlay(it) }
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        playbackError = error.message ?: "Playback source failed"
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        duration = c.duration.coerceAtLeast(0)
                    }
                })
            }
        }, ContextCompat.getMainExecutor(this))
        setContent { SoniqScreen() }
    }

    private fun start(track: Track) = playSelection(listOf(track), track)

    private fun playSelection(tracks: List<Track>, chosen: Track) {
        if (tracks.isEmpty()) return
        playlistQueue = tracks
        current = chosen
        playbackError = null
        store.rememberPlay(chosen)
        controller?.apply {
            setMediaItems(tracks.map { track ->
                MediaItem.Builder().setMediaId(track.id).setUri(track.url)
                    .setMediaMetadata(MediaMetadata.Builder()
                        .setTitle(track.title).setArtist(track.artist).build()).build()
            }, tracks.indexOfFirst { it.id == chosen.id }.coerceAtLeast(0), 0L)
            prepare()
            play()
        }
        if (controller == null) playbackError = "Audio engine connecting. Try again."
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    @Composable
    private fun SoniqScreen() {
        val scope = rememberCoroutineScope()
        var selected by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var results by remember { mutableStateOf<List<Track>>(emptyList()) }
        var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var searchProvider by remember { mutableStateOf("Audius") }
        var requested by remember { mutableStateOf(false) }
        var suggested by remember { mutableStateOf<List<Track>>(emptyList()) }
        var recommending by remember { mutableStateOf(false) }
        var recommendationError by remember { mutableStateOf<String?>(null) }
        var expandedPlayer by remember { mutableStateOf(false) }
        var shuffle by remember { mutableStateOf(false) }
        var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
        var sleep by remember { mutableIntStateOf(0) }
        val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
            uri?.let { dest ->
                runCatching {
                    contentResolver.openOutputStream(dest)?.bufferedWriter()?.use {
                        it.write(playlists.backup(store.favorites, store.history))
                    }
                }.onFailure { error = it.message }
            }
        }
        val importLauncher = rememberLauncherForActivityResult(OpenDocument()) { uri ->
            uri?.let { file ->
                val content = runCatching {
                    contentResolver.openInputStream(file)?.bufferedReader()?.use { it.readText() }
                }.getOrNull()
                if (content == null || !playlists.restorePlaylists(content)) {
                    error = "Invalid SONIQ backup file"
                } else {
                    store.restoreBackup(content)
                    error = null
                }
            }
        }
        LaunchedEffect(controller) {
            while (true) {
                controller?.let { player ->
                    currentPosition = player.currentPosition.coerceAtLeast(0)
                    duration = player.duration.coerceAtLeast(0)
                }
                delay(500)
            }
        }
        LaunchedEffect(sleep) {
            if (sleep > 0) {
                delay(sleep * 60000L)
                controller?.pause()
                sleep = 0
            }
        }
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
                         else Manifest.permission.READ_EXTERNAL_STORAGE
        val permissionLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (granted) {
                scope.launch { localTracks = runCatching { Catalog.local(this@MainActivity) }.getOrDefault(emptyList()) }
            } else { error = "Allow audio access in Android Settings to show your local music." }
        }
        LaunchedEffect(Unit) {
            if (ContextCompat.checkSelfPermission(this@MainActivity, permission) == PackageManager.PERMISSION_GRANTED) {
                localTracks = runCatching { Catalog.local(this@MainActivity) }.getOrDefault(emptyList())
            }
            results = runCatching { Catalog.radio("") }.getOrDefault(emptyList())
        }

        fun find() {
            scope.launch {
                loading = true
                error = null
                val response = runCatching {
                    if (searchProvider == "Audius") Catalog.audius(query)
                    else Catalog.radio(query)
                }
                response.onSuccess { results = it }
                    .onFailure { error = it.message ?: "Couldn't reach the music source"; results = emptyList() }
                loading = false
            }
        }

        val navigation = listOf("Home", "Search", "Radio", "Library", "Playlists", "Insights")
        MaterialTheme(colorScheme = darkColorScheme(
            primary = Mint, background = Background, surface = Surface,
            onBackground = Color.White, onSurface = Color.White
        )) {
            Scaffold(
                containerColor = Background,
                bottomBar = {
                    Column {
                        current?.let { track ->
                            Row(
                                modifier = Modifier.fillMaxWidth().background(Surface)
                                    .clickable { expandedPlayer = true }
                                    .padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("♫", fontSize = 27.sp, color = Mint)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.Bold)
                                    Text(track.artist, color = Muted, maxLines = 1,
                                        fontSize = 12.sp, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { store.toggleFavorite(track) }) {
                                    Text(if (store.isFavorite(track)) "♥" else "♡", fontSize = 26.sp)
                                }
                                TextButton(onClick = {
                                    if (playing) controller?.pause() else controller?.play()
                                }) { Text(if (playing) "Ⅱ" else "▶", fontSize = 24.sp) }
                            }
                        }
                        NavigationBar(containerColor = Surface) {
                            navigation.forEachIndexed { i, title ->
                                NavigationBarItem(
                                    selected = selected == i,
                                    onClick = { selected = i },
                                    label = { Text(title) },
                                    icon = {
                                        Text(listOf("⌂", "⌕", "♫", "▤", "≡", "◷")[i], fontSize = 22.sp)
                                    }
                                )
                            }
                        }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
                    Spacer(Modifier.height(18.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("SONIQ", fontWeight = FontWeight.Black, fontSize = 30.sp, color = Mint)
                        Spacer(Modifier.weight(1f))
                        Text("YOUR MUSIC, YOUR WAY", color = Muted, fontSize = 10.sp)
                    }
                    Spacer(Modifier.height(15.dp))
                    playbackError?.let { Text(it, color = Color(0xFFFFAAAA)) }
                    if (expandedPlayer && current != null) {
                        TextButton(onClick = { expandedPlayer = false }) { Text("← Back") }
                        Text(current!!.title, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(current!!.artist, color = Muted)
                        Text(current!!.source, color = Mint)
                        Spacer(Modifier.height(25.dp))
                        if (current!!.artwork.isNotBlank()) {
                            AsyncImage(model = current!!.artwork, contentDescription = "Album artwork",
                                modifier = Modifier.fillMaxWidth().height(240.dp))
                        } else {
                            Text("♫", fontSize = 90.sp, color = Mint,
                                modifier = Modifier.fillMaxWidth(),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                        if (duration > 0) {
                            Slider(value = currentPosition.coerceAtMost(duration).toFloat(),
                                onValueChange = { currentPosition = it.toLong() },
                                onValueChangeFinished = { controller?.seekTo(currentPosition) },
                                valueRange = 0f..duration.toFloat())
                            Text("${currentPosition / 60000}:${(currentPosition / 1000 % 60).toString().padStart(2, '0')} / ${duration / 60000}:${(duration / 1000 % 60).toString().padStart(2, '0')}",
                                color = Muted)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                            TextButton(onClick = { shuffle = !shuffle; controller?.shuffleModeEnabled = shuffle }) {
                                Text("⇄", color = if (shuffle) Mint else Muted)
                            }
                            TextButton(onClick = { controller?.seekToPreviousMediaItem() }) { Text("⏮") }
                            Button(onClick = { if (playing) controller?.pause() else controller?.play() }) {
                                Text(if (playing) "Pause" else "Play")
                            }
                            TextButton(onClick = { controller?.seekToNextMediaItem() }) { Text("⏭") }
                            TextButton(onClick = {
                                repeat = when (repeat) {
                                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                    else -> Player.REPEAT_MODE_OFF
                                }
                                controller?.repeatMode = repeat
                            }) {
                                Text(if (repeat == Player.REPEAT_MODE_ONE) "↻¹" else "↻",
                                    color = if (repeat == Player.REPEAT_MODE_OFF) Muted else Mint)
                            }
                        }
                        Row {
                            OutlinedButton(onClick = {
                                sleep = when (sleep) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
                            }) { Text(if (sleep == 0) "Sleep timer" else "Sleep ${sleep}m") }
                            Spacer(Modifier.width(10.dp))
                            OutlinedButton(onClick = {
                                val intent = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
                                intent.putExtra(AudioEffect.EXTRA_PACKAGE_NAME, packageName)
                                if (intent.resolveActivity(packageManager) != null) startActivity(intent)
                                else playbackError = "No system equalizer found."
                            }) { Text("Equalizer") }
                        }
                        Spacer(Modifier.height(20.dp))
                        Text("Up next · ${playlistQueue.size}", color = Mint)
                        LazyColumn {
                            items(playlistQueue, key = { it.id }) { track ->
                                Text("${track.title} — ${track.artist}",
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { playSelection(playlistQueue, track) }
                                        .padding(vertical = 9.dp),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else when (selected) {
                        0 -> {
                            Text("Good to have you here.", fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold)
                            Text("Your soundtrack starts here", color = Muted)
                            Spacer(Modifier.height(14.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                Button(onClick = {
                                    val songs = (store.favorites + store.history + localTracks)
                                        .distinctBy { it.id }.shuffled()
                                    if (songs.isNotEmpty()) playSelection(songs, songs.first())
                                    else selected = 1
                                }) { Text("▶ Smart Mix") }
                                OutlinedButton(onClick = {
                                    val artist = (store.favorites + store.history).firstOrNull()?.artist
                                    if (artist == null) selected = 1
                                    else scope.launch {
                                        recommending = true
                                        recommendationError = null
                                        runCatching { Catalog.audius(artist) }
                                            .onSuccess { suggested = it.filterNot { song ->
                                                store.favorites.any { saved -> saved.id == song.id } } }
                                            .onFailure { recommendationError = it.message }
                                        recommending = false
                                    }
                                }) { Text("Discover") }
                            }
                            if (recommending) LinearProgressIndicator(Modifier.fillMaxWidth())
                            recommendationError?.let { Text("Discovery unavailable: $it", color = Color(0xFFFFAAAA)) }
                            if (suggested.isNotEmpty()) {
                                SectionLabel("Discover from your artists")
                                LazyColumn(Modifier.heightIn(max = 190.dp)) {
                                    items(suggested.take(8), key = { it.id }) { song ->
                                        TrackRow(song, store.isFavorite(song),
                                            onPlay = { playSelection(suggested, song) },
                                            onFavorite = { store.toggleFavorite(song) })
                                    }
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            SectionLabel("Made for you")
                            val rec = store.recommendations()
                            if (rec.isEmpty()) {
                                Text("Play some tracks or save favorites to personalize this space.",
                                    color = Muted, modifier = Modifier.padding(vertical = 15.dp))
                            } else {
                                LazyColumn(Modifier.weight(1f)) {
                                    items(rec, key = { it.id }) { track ->
                                        TrackRow(track, store.isFavorite(track),
                                            onPlay = { start(track) },
                                            onFavorite = { store.toggleFavorite(track) })
                                    }
                                }
                            }
                            if (rec.isEmpty()) {
                                OutlinedButton(onClick = { selected = 2 }) { Text("Explore live radio") }
                                OutlinedButton(onClick = { selected = 1 }) { Text("Search free music") }
                            }
                        }
                        1, 2 -> {
                            Text(if (selected == 1) "Search music" else "Live radio",
                                fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            if (selected == 1) {
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    listOf("Audius", "Radio").forEachIndexed { i, p ->
                                        SegmentedButton(
                                            selected = searchProvider == p,
                                            onClick = { searchProvider = p; results = emptyList() },
                                            shape = SegmentedButtonDefaults.itemShape(i, 2)
                                        ) { Text(p) }
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = query, onValueChange = { query = it },
                                label = { Text(if (selected == 2 || searchProvider == "Radio")
                                    "Station name or genre" else "Track, artist or genre") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    if (selected == 2) searchProvider = "Radio"
                                    find()
                                })
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = {
                                if (selected == 2) searchProvider = "Radio"
                                find()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (selected == 2) "Find stations" else "Search")
                            }
                            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                            error?.let { Text(it, color = Color(0xFFFFA8A8), fontSize = 13.sp) }
                            Spacer(Modifier.height(10.dp))
                            SectionLabel("Results · ${results.size}")
                            if (results.isEmpty() && !loading && error == null) {
                                Text("Search for something you love.", color = Muted)
                            }
                            LazyColumn(Modifier.weight(1f)) {
                                items(results, key = { it.id }) { track ->
                                    TrackRow(track, store.isFavorite(track),
                                        onPlay = { start(track) },
                                        onFavorite = { store.toggleFavorite(track) })
                                }
                            }
                        }
                        3 -> {
                            Text("Your library", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { requested = !requested }) {
                                    Text(if (requested) "Your tracks" else "Browse device")
                                }
                                OutlinedButton(onClick = { requested = false }) {
                                    Text("Favorites")
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            val shown = if (requested) localTracks else store.favorites
                            SectionLabel(if (requested) "Device audio · ${shown.size}"
                                else "Liked songs · ${shown.size}")
                            if (requested &&
                                ContextCompat.checkSelfPermission(
                                    this@MainActivity, permission) != PackageManager.PERMISSION_GRANTED) {
                                Button(onClick = { permissionLauncher.launch(permission) }) {
                                    Text("Allow access to local music")
                                }
                            }
                            if (shown.isEmpty()) {
                                Text(if (requested) "No audio files discovered yet."
                                     else "Tap ♡ on a track to save it here.", color = Muted)
                            }
                            LazyColumn(Modifier.weight(1f)) {
                                items(shown, key = { it.id }) { track ->
                                    TrackRow(track, store.isFavorite(track),
                                        onPlay = { start(track) },
                                        onFavorite = { store.toggleFavorite(track) })
                                }
                            }
                        }
                        4 -> PlaylistsScreen(
                            playlists, store.favorites + store.history + localTracks + results,
                            play = { songs, song -> playSelection(songs, song) },
                            backup = { exportLauncher.launch("SONIQ-backup.json") },
                            restore = { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                        )
                        5 -> InsightsScreen(store.favorites, store.history)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(title: String) {
    Text(title, color = Mint, fontWeight = FontWeight.Bold, fontSize = 16.sp,
        modifier = Modifier.padding(bottom = 12.dp))
}

@Composable
private fun TrackRow(track: Track, favorite: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .background(Surface, RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(46.dp).background(Color(0xFF223D3D), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center) {
            if (track.artwork.isNotBlank()) {
                AsyncImage(model = track.artwork, contentDescription = null,
                    modifier = Modifier.size(46.dp))
            } else {
                Text(if (track.source == "Radio") "◉" else "♫", fontSize = 24.sp, color = Mint)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clickable(onClick = onPlay)) {
            Text(track.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist} · ${track.source}", fontSize = 11.sp, color = Muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        TextButton(onClick = onFavorite) { Text(if (favorite) "♥" else "♡", fontSize = 23.sp) }
        TextButton(onClick = onPlay) { Text("▶", fontSize = 19.sp) }
    }
}
