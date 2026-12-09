package com.soniq.music

import android.app.Application
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.widget.Toast
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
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
import androidx.media3.common.C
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
    val durationMs: Long = 0,
    val genre: String = "",
    val releasedAt: Long = 0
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
                j.optString("url"), j.optString("source"), j.optString("artwork"), j.optLong("duration"),
                j.optString("genre"), j.optLong("releasedAt"))
        }
    }.getOrDefault(emptyList())

    private fun save(key: String, tracks: List<Track>) {
        val a = JSONArray()
        tracks.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title)
                .put("artist", it.artist).put("url", it.url).put("source", it.source)
                .put("artwork", it.artwork).put("duration", it.durationMs)
                .put("genre", it.genre).put("releasedAt", it.releasedAt))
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
                t.optString("url"), t.optString("source"), t.optString("artwork"), t.optLong("duration"),
                t.optString("genre"), t.optLong("releasedAt"))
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

    suspend fun audius(query: String, lowData: Boolean = false): List<Track> = withContext(Dispatchers.IO) {
        val json = JSONObject(fetch("https://discoveryprovider.audius.co/v1/tracks/search?query=${enc(query)}&app_name=SONIQ"))
        val data = json.optJSONArray("data") ?: JSONArray()
        (0 until data.length()).mapNotNull { i ->
            val t = data.optJSONObject(i) ?: return@mapNotNull null
            val id = t.optString("id")
            if (id.isBlank()) return@mapNotNull null
            Track("audius:$id", t.optString("title", "Unknown track"),
                t.optJSONObject("user")?.optString("name", "Unknown artist") ?: "Unknown artist",
                "https://discoveryprovider.audius.co/v1/tracks/$id/stream?app_name=SONIQ",
                "Audius", t.optJSONObject("artwork")?.optString(if (lowData) "150x150" else "480x480", "") ?: "",
                t.optLong("duration") * 1000,
                genre = t.optString("genre"),
                releasedAt = runCatching { java.time.Instant.parse(
                    t.optString("created_at")).toEpochMilli() }.getOrDefault(0L))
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
                stream, "Radio", t.optString("favicon"), genre = t.optString("tags").substringBefore(","))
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

@OptIn(coil.annotation.ExperimentalCoilApi::class)
class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var current by mutableStateOf<Track?>(null)
    private var playing by mutableStateOf(false)
    private var currentPosition by mutableLongStateOf(0)
    private var duration by mutableLongStateOf(0)
    private lateinit var store: MusicStore
    private lateinit var playlists: PlaylistStore
    private lateinit var analytics: ListeningEngine
    private lateinit var offline: OfflineLibrary
    private lateinit var settings: SoniqSettings
    private lateinit var sound: AudioFxSettings
    private var listenedMs = 0L
    private var lastPlaybackMark = 0L
    private var completedLogged = false

    private fun recordPrevious(action: String) {
        current?.let { song ->
            if (listenedMs > 1000L && !completedLogged) {
                analytics.log(song, listenedMs, song.durationMs.takeIf { it > 0 } ?: duration, action)
            }
        }
        listenedMs = 0L
        lastPlaybackMark = 0L
        completedLogged = false
    }

    private fun wifiPermitsOnline(): Boolean {
        if (!settings.limitMobileData) return true
        val manager = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val caps = manager.getNetworkCapabilities(manager.activeNetwork)
        return caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
    }
    private var playlistQueue by mutableStateOf<List<Track>>(emptyList())
    private var playbackError by mutableStateOf<String?>(null)
    private var audioQuality by mutableStateOf("Actual stream format unavailable")
    private var pendingPlay: Pair<List<Track>, Track>? = null
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = MusicStore(this)
        playlists = PlaylistStore(this)
        analytics = ListeningEngine(this)
        offline = OfflineLibrary(this)
        settings = SoniqSettings(this)
        sound = AudioFxSettings(this)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            runCatching {
                val c = controllerFuture?.get() ?: return@addListener
                controller = c
                pendingPlay?.let { request ->
                    pendingPlay = null
                    playSelection(request.first, request.second)
                }
                playing = c.isPlaying
                c.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        val next = playlistQueue.find { it.id == mediaItem?.mediaId }
                        if (next?.id != current?.id) {
                            recordPrevious("skip")
                        }
                        duration = c.duration.coerceAtLeast(0)
                        if (next != null) {
                            current = next
                            store.rememberPlay(next)
                        }
                    }
                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        playbackError = error.message ?: "Playback source failed"
                    }
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        duration = c.duration.coerceAtLeast(0)
                        if (playbackState == Player.STATE_ENDED && !completedLogged) {
                            current?.let { analytics.log(it, listenedMs,
                                it.durationMs.takeIf { length -> length > 0 } ?: duration, "finish") }
                            completedLogged = true
                        }
                    }
                })
            }
        }, ContextCompat.getMainExecutor(this))
        setContent { SoniqScreen() }
    }

    private fun start(track: Track) = playSelection(listOf(track), track)

    private fun playSelection(tracks: List<Track>, chosen: Track) {
        if (tracks.isEmpty()) return
        if (current?.id != chosen.id) recordPrevious("skip")
        if (chosen.source != "On device" && chosen.source != "Offline file" && !wifiPermitsOnline()) {
            playbackError = "Wi-Fi-only mode is enabled. Connect to Wi-Fi or change Settings."
            return
        }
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
        if (controller == null) pendingPlay = tracks to chosen
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        super.onDestroy()
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    @Composable
    private fun SoniqScreen() {
        val scope = rememberCoroutineScope()
        var selected by remember { mutableIntStateOf(0) }
        var query by remember { mutableStateOf("") }
        var results by remember { mutableStateOf<List<Track>>(emptyList()) }
        var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var importedTracks by remember { mutableStateOf(offline.tracks()) }
        var importing by remember { mutableStateOf(false) }
        var storageSize by remember { mutableLongStateOf(offline.storageBytes()) }
        var libraryView by remember { mutableIntStateOf(0) }
        var libraryFilter by remember { mutableStateOf("") }
        var homeMode by remember { mutableIntStateOf(0) }
        var pendingDelete by remember { mutableStateOf<Track?>(null) }
        var loading by remember { mutableStateOf(false) }
        var error by remember { mutableStateOf<String?>(null) }
        var searchProvider by remember { mutableStateOf(settings.preferredProvider) }
        var requested by remember { mutableStateOf(false) }
        var suggested by remember { mutableStateOf<List<Track>>(emptyList()) }
        var recommending by remember { mutableStateOf(false) }
        var recommendationError by remember { mutableStateOf<String?>(null) }
        var expandedPlayer by remember { mutableStateOf(false) }
        var shuffle by remember { mutableStateOf(false) }
        var repeat by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
        var sleep by remember { mutableIntStateOf(0) }
        val audioImportLauncher = rememberLauncherForActivityResult(OpenMultipleDocuments()) { uris ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    importing = true
                    val result = withContext(Dispatchers.IO) { offline.importUris(uris) }
                    importedTracks = offline.tracks()
                    storageSize = offline.storageBytes()
                    importing = false
                    error = "Imported ${result.first} file(s)." +
                        if (result.second.isNotEmpty()) " Some files failed: ${result.second.first()}" else ""
                }
            }
        }
        val exportLauncher = rememberLauncherForActivityResult(CreateDocument("application/json")) { uri ->
            uri?.let { dest ->
                runCatching {
                    contentResolver.openOutputStream(dest)?.bufferedWriter()?.use {
                        val root = JSONObject(playlists.backup(store.favorites, store.history))
                        root.put("listeningEvents", analytics.backup())
                        it.write(root.toString(2))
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
                    runCatching {
                        val events = JSONObject(content).optJSONArray("listeningEvents")
                        if (events != null) analytics.restore(events)
                    }
                    error = null
                }
            }
        }
        LaunchedEffect(controller) {
            while (true) {
                controller?.let { player ->
                    currentPosition = player.currentPosition.coerceAtLeast(0)
                    duration = player.duration.coerceAtLeast(0)
                    val format = player.currentTracks.groups.asSequence()
                        .filter { it.type == C.TRACK_TYPE_AUDIO }
                        .flatMap { group -> (0 until group.length).asSequence()
                            .filter { group.isTrackSelected(it) }
                            .map { group.getTrackFormat(it) } }.firstOrNull()
                    audioQuality = if (format == null) "Actual stream format unavailable" else {
                        val codec = format.sampleMimeType?.substringAfterLast('/')?.uppercase()
                            ?: "UNKNOWN"
                        val bits = format.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }
                        val rate = format.sampleRate.takeIf { it > 0 }?.let {
                            "${it / 1000.0} kHz" }
                        listOfNotNull(codec, bits, rate).joinToString(" · ")
                    }
                    if (player.isPlaying) {
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (lastPlaybackMark != 0L) listenedMs += (now - lastPlaybackMark).coerceIn(0L, 1500L)
                        lastPlaybackMark = now
                    } else lastPlaybackMark = 0L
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
            if (!wifiPermitsOnline()) {
                error = "Wi-Fi-only mode: use Wi-Fi or disable this option in Settings."
                return
            }
            scope.launch {
                loading = true
                error = null
                val response = runCatching {
                    when (searchProvider) {
                        "Audius" -> Catalog.audius(query, settings.dataSaver)
                        "Archive" -> PublicDomainCatalog.search(query)
                        else -> Catalog.radio(query)
                    }
                }
                response.onSuccess { results = it }
                    .onFailure { error = it.message ?: "Couldn't reach the music source"; results = emptyList() }
                loading = false
            }
        }

        val navigation = listOf("Home", "Search", "Discover", "Library", "Settings")
        val destinations = listOf(0, 1, 2, 3, 6)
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
                                    selected = selected == destinations[i],
                                    onClick = { selected = destinations[i] },
                                    label = { Text(title) },
                                    icon = {
                                        Text(listOf("⌂", "⌕", "✦", "▤", "⚙")[i], fontSize = 22.sp)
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
                    pendingDelete?.let { item ->
                        AlertDialog(
                            onDismissRequest = { pendingDelete = null },
                            title = { Text("Remove offline audio?") },
                            text = { Text("Delete ${item.title} from SONIQ's private offline folder?") },
                            confirmButton = {
                                TextButton(onClick = {
                                    if (offline.remove(item)) {
                                        importedTracks = offline.tracks()
                                        storageSize = offline.storageBytes()
                                    }
                                    pendingDelete = null
                                }) { Text("Remove") }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                            }
                        )
                    }
                    playbackError?.let { Text(it, color = Color(0xFFFFAAAA)) }
                    if (expandedPlayer && current != null) {
                        TextButton(onClick = { expandedPlayer = false }) { Text("← Back") }
                        Text(current!!.title, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Text(current!!.artist, color = Muted)
                        Text(current!!.source, color = Mint)
                        if (current!!.genre.isNotBlank()) Text(
                            "Genre: ${current!!.genre}", color = Muted, fontSize = 12.sp)
                        Text(audioQuality, color = Muted, fontSize = 12.sp)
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
                                expandedPlayer = false
                                selected = 7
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
                                    val songs = TasteEngine(analytics, store.favorites, store.history, weights = settings.weights)
                                        .recommend((store.favorites + store.history + localTracks +
                                            importedTracks + results + suggested).distinctBy { it.id },
                                            settings.discovery)
                                    if (songs.isNotEmpty()) playSelection(songs, songs.first())
                                    else selected = 1
                                }) { Text("▶ Smart Mix") }
                                OutlinedButton(onClick = {
                                    val artist = (store.favorites + store.history).firstOrNull()?.artist
                                    if (artist == null) selected = 1
                                    else scope.launch {
                                        recommending = true
                                        recommendationError = null
                                        runCatching { Catalog.audius(artist, settings.dataSaver) }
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
                            SectionLabel("Personalized playlists")
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("Daily Mix", "On Repeat", "Release Radar").forEachIndexed { i, name ->
                                    if (i == homeMode) Button(onClick = { homeMode = i },
                                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text(name, fontSize = 11.sp)
                                    } else OutlinedButton(onClick = { homeMode = i },
                                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text(name, fontSize = 11.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            val allHome = (store.favorites + store.history + results +
                                suggested + localTracks + importedTracks).distinctBy { it.id }
                            val taste = TasteEngine(analytics, store.favorites, store.history, weights = settings.weights)
                            val rec = when(homeMode) {
                                1 -> allHome.sortedByDescending { song ->
                                    analytics.events.count { it.trackId == song.id }
                                }.take(40)
                                2 -> allHome.filter {
                                    it.releasedAt > System.currentTimeMillis() - 30L * 24 * 3600 * 1000
                                }.sortedByDescending { it.releasedAt }
                                else -> taste.recommend(allHome, settings.discovery)
                            }
                            if (rec.isEmpty()) {
                                Text(if (homeMode == 2)
                                    "No recently released tracks in the current catalog. Search artists to discover new releases."
                                    else "Play tracks or add favorites to improve your mixes.",
                                    color = Muted, modifier = Modifier.padding(vertical = 15.dp))
                            } else {
                                LazyColumn(Modifier.weight(1f)) {
                                    items(rec, key = { it.id }) { track ->
                                        TrackRow(track, store.isFavorite(track),
                                            onPlay = { playSelection(rec, track) },
                                            onFavorite = { store.toggleFavorite(track) })
                                    }
                                }
                            }
                            if (rec.isEmpty()) {
                                OutlinedButton(onClick = { selected = 2 }) { Text("Explore live radio") }
                                OutlinedButton(onClick = { selected = 1 }) { Text("Search free music") }
                            }
                        }
                        1 -> {
                            Text("Search music & live radio",
                                fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            run {
                                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                                    listOf("Audius", "Radio", "Archive").forEachIndexed { i, p ->
                                        SegmentedButton(
                                            selected = searchProvider == p,
                                            onClick = { searchProvider = p; settings.setProvider(p); results = emptyList() },
                                            shape = SegmentedButtonDefaults.itemShape(i, 3)
                                        ) { Text(p) }
                                    }
                                }
                            }
                            OutlinedTextField(
                                value = query, onValueChange = { query = it },
                                label = { Text(if (searchProvider == "Radio")
                                    "Station name or genre" else if (searchProvider == "Archive")
                                    "Public-domain music or artist" else "Track, artist or genre") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = {
                                    find()
                                })
                            )
                            Spacer(Modifier.height(8.dp))
                            Button(onClick = {
                                find()
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("Search")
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
                                        onPlay = { playSelection(results, track) },
                                        onFavorite = { store.toggleFavorite(track) },
                                        onDownload = if (track.source == "Public domain archive") ({
                                            scope.launch {
                                                error = "Downloading authorized public-domain audio..."
                                                val attempt = withContext(Dispatchers.IO) {
                                                    runCatching { offline.savePublicDomain(track) }
                                                }
                                                attempt.onSuccess {
                                                    importedTracks = offline.tracks()
                                                    storageSize = offline.storageBytes()
                                                    error = "Saved offline: ${it.title}"
                                                }.onFailure {
                                                    error = "Download failed: ${it.message}"
                                                }
                                            }
                                        }) else null)
                                }
                            }
                        }
                        2 -> DiscoverScreen(
                            source = suggested + results + store.favorites + store.history +
                                localTracks + importedTracks,
                            favorites = store.favorites,
                            history = store.history,
                            listening = analytics,
                            discovery = settings.discovery,
                            weights = settings.weights,
                            updateDiscovery = { settings.updateDiscoveryPreference(it) },
                            onPlay = { all, track -> playSelection(all, track) },
                            onFavorite = { store.toggleFavorite(it) },
                            onFetchArtists = {
                                if (!wifiPermitsOnline()) {
                                    recommendationError = "Connect to Wi-Fi or turn off Wi-Fi-only mode"
                                } else scope.launch {
                                    recommending = true
                                    recommendationError = null
                                    val seeds = TasteEngine(analytics, store.favorites, store.history, weights = settings.weights)
                                        .topArtistSeeds().take(3)
                                    val discovered = mutableListOf<Track>()
                                    for (seed in seeds) {
                                        runCatching { Catalog.audius(seed, settings.dataSaver) }
                                            .onSuccess { discovered.addAll(it) }
                                    }
                                    suggested = discovered.distinctBy { it.id }
                                    if (seeds.isEmpty()) recommendationError =
                                        "Like or listen to some music to personalize discovery."
                                    else if (suggested.isEmpty()) recommendationError =
                                        "Provider did not return available tracks."
                                    recommending = false
                                }
                            },
                            working = recommending,
                            error = recommendationError,
                            onMood = { mood ->
                                scope.launch {
                                    recommending = true
                                    recommendationError = null
                                    val phrase = when(mood) {
                                        "Gym" -> "workout electronic"
                                        "Drive" -> "driving indie"
                                        "Focus" -> "ambient instrumental"
                                        "Chill" -> "chill lofi"
                                        "Party" -> "dance party"
                                        else -> "night jazz"
                                    }
                                    val candidates = if (wifiPermitsOnline())
                                        runCatching { Catalog.audius(phrase, settings.dataSaver) }.getOrDefault(emptyList())
                                    else emptyList()
                                    val all = (candidates + results + store.favorites + store.history +
                                        localTracks + importedTracks).distinctBy { it.id }
                                    val dj = TasteEngine(analytics, store.favorites, store.history, weights = settings.weights)
                                        .recommend(all, settings.discovery, 60)
                                    suggested = dj
                                    if (dj.isNotEmpty()) playSelection(dj, dj.first())
                                    else recommendationError = "No tracks available for $mood."
                                    recommending = false
                                }
                            },
                            onSongRadio = { seed ->
                                scope.launch {
                                    recommending = true
                                    val candidates = if (wifiPermitsOnline())
                                        runCatching { Catalog.audius(seed.artist, settings.dataSaver) }.getOrDefault(emptyList())
                                    else emptyList()
                                    val radio = TasteEngine(analytics, store.favorites, store.history, weights = settings.weights)
                                        .recommend((candidates + store.favorites + store.history +
                                            localTracks + importedTracks).distinctBy { it.id },
                                            settings.discovery, 60)
                                    if (radio.isNotEmpty()) {
                                        suggested = radio
                                        playSelection(radio, radio.first())
                                    } else recommendationError = "No song radio tracks available."
                                    recommending = false
                                }
                            }
                        )
                        3 -> {
                            Text("Your library", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("Liked", "Phone", "Offline").forEachIndexed { index, name ->
                                    if (libraryView == index) {
                                        Button(onClick = { libraryView = index },
                                            contentPadding = PaddingValues(horizontal = 12.dp)) { Text(name) }
                                    } else {
                                        OutlinedButton(onClick = { libraryView = index },
                                            contentPadding = PaddingValues(horizontal = 12.dp)) { Text(name) }
                                    }
                                }
                            }
                            Row {
                                OutlinedButton(onClick = { selected = 4 }) { Text("Playlists") }
                                Spacer(Modifier.width(8.dp))
                                OutlinedButton(onClick = { selected = 5 }) { Text("My stats") }
                            }
                            if (libraryView == 2) {
                                Button(onClick = { audioImportLauncher.launch(arrayOf("audio/*", "application/ogg")) }) {
                                    Text("Import owned audio files for offline use")
                                }
                                Text("${storageSize / (1024 * 1024)} MB of private offline audio",
                                    color = Muted, fontSize = 12.sp)
                                if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                            if (libraryView == 1 &&
                                ContextCompat.checkSelfPermission(this@MainActivity, permission) != PackageManager.PERMISSION_GRANTED) {
                                Button(onClick = { permissionLauncher.launch(permission) }) {
                                    Text("Allow Android audio access")
                                }
                            }
                            OutlinedTextField(
                                value = libraryFilter, onValueChange = { libraryFilter = it },
                                label = { Text("Filter your library") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val all = when (libraryView) {
                                1 -> localTracks
                                2 -> importedTracks
                                else -> store.favorites
                            }
                            val visible = all.filter {
                                it.title.contains(libraryFilter, true) ||
                                    it.artist.contains(libraryFilter, true)
                            }
                            SectionLabel("${visible.size} tracks")
                            if (visible.isEmpty()) Text("No matching music yet.", color = Muted)
                            LazyColumn(Modifier.weight(1f)) {
                                items(visible, key = { it.id }) { track ->
                                    TrackRow(track, store.isFavorite(track),
                                        onPlay = { playSelection(visible, track) },
                                        onFavorite = { store.toggleFavorite(track) },
                                        onDelete = if (libraryView == 2) ({
                                            pendingDelete = track
                                        }) else null)
                                }
                            }
                        }
                        4 -> PlaylistsScreen(
                            playlists, store.favorites + store.history + localTracks +
                                importedTracks + results + suggested,
                            play = { songs, song -> playSelection(songs, song) },
                            backup = { exportLauncher.launch("SONIQ-backup.json") },
                            restore = { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                        )
                        5 -> {
                            TextButton(onClick = { selected = 6 }) { Text("← Settings") }
                            ListeningDashboard(analytics, store.favorites, store.history)
                        }
                        6 -> SettingsScreen(
                            settings = settings,
                            listening = analytics,
                            cacheSizeBytes = storageSize,
                            onClearCache = {
                                runCatching { coil.Coil.imageLoader(this@MainActivity).diskCache?.clear() }
                                error = "Album image cache cleared."
                            },
                            onClearHistory = { analytics.clear() },
                            onBackup = { exportLauncher.launch("SONIQ-full-backup.json") },
                            onRestore = { importLauncher.launch(arrayOf("application/json")) },
                            onAudioFx = { selected = 7 }
                        )
                        7 -> {
                            TextButton(onClick = { selected = 6 }) { Text("← Settings") }
                            AudioFxScreen(sound)
                        }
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
private fun TrackRow(track: Track, favorite: Boolean, onPlay: () -> Unit, onFavorite: () -> Unit, onDownload: (() -> Unit)? = null, onDelete: (() -> Unit)? = null) {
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
        if (onDownload != null) TextButton(onClick = onDownload) { Text("↓", fontSize = 21.sp) }
        if (onDelete != null) TextButton(onClick = onDelete) { Text("✕", fontSize = 17.sp) }
        TextButton(onClick = onFavorite) { Text(if (favorite) "♥" else "♡", fontSize = 23.sp) }
        TextButton(onClick = onPlay) { Text("▶", fontSize = 19.sp) }
    }
}
