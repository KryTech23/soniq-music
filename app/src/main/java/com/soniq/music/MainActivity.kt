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
import androidx.compose.ui.draw.clipToBounds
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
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

private val Background = SonicInk
private val Surface = SonicSurface
private val Mint = SonicCyan
private val Muted = SonicSubtle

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
    private lateinit var djMode: DjModeStore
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
    private var playbackSpeed by mutableFloatStateOf(1.0f)
    private var controllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = MusicStore(this)
        playlists = PlaylistStore(this)
        analytics = ListeningEngine(this)
        offline = OfflineLibrary(this)
        settings = SoniqSettings(this)
        sound = AudioFxSettings(this)
        djMode = DjModeStore(this)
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

    private fun skipNext() {
        controller?.let { if (it.hasNextMediaItem()) it.seekToNextMediaItem() }
    }

    private fun skipPrevious() {
        controller?.let { player ->
            if (player.currentPosition > 3000L) player.seekTo(0L)
            else if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem()
            else player.seekTo(0L)
        }
    }

    /** Inserts a song directly after the currently playing item without resetting playback. */
    private fun queueNext(track: Track) {
        if (track.source != "On device" && track.source != "Offline file" &&
            !wifiPermitsOnline()) {
            Toast.makeText(this, "Connect to Wi-Fi to queue this stream", Toast.LENGTH_SHORT).show()
            return
        }
        val player = controller ?: run {
            playSelection(listOf(track), track)
            return
        }
        if (player.mediaItemCount == 0) {
            playSelection(listOf(track), track)
            return
        }
        val position = (player.currentMediaItemIndex + 1).coerceAtMost(player.mediaItemCount)
        val item = MediaItem.Builder().setMediaId(track.id).setUri(track.url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title)
                .setArtist(track.artist).build()).build()
        player.addMediaItem(position, item)
        val updated = playlistQueue.toMutableList()
        updated.add(position.coerceAtMost(updated.size), track)
        playlistQueue = updated
        Toast.makeText(this, "Up next: ${track.title}", Toast.LENGTH_SHORT).show()
    }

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
        var featuredRadio by remember { mutableStateOf<List<Track>>(emptyList()) }
        var localTracks by remember { mutableStateOf<List<Track>>(emptyList()) }
        var importedTracks by remember { mutableStateOf(offline.tracks()) }
        var importing by remember { mutableStateOf(false) }
        var storageSize by remember { mutableLongStateOf(offline.storageBytes()) }
        var libraryView by remember { mutableIntStateOf(1) }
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
        var lyricsOpen by remember { mutableStateOf(false) }
        var lyricsLoading by remember { mutableStateOf(false) }
        var lyricsResult by remember { mutableStateOf<LyricsResult?>(null) }
        var lyricsMessage by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(current?.id) {
            lyricsOpen = false
            lyricsResult = null
            lyricsLoading = false
            lyricsMessage = null
        }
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
        LaunchedEffect(selected) {
            if (selected == 3 &&
                ContextCompat.checkSelfPermission(this@MainActivity, permission) != PackageManager.PERMISSION_GRANTED) {
                permissionLauncher.launch(permission)
            } else if (selected == 3) {
                localTracks = runCatching { Catalog.local(this@MainActivity) }.getOrDefault(emptyList())
            }
        }
        LaunchedEffect(Unit) {
            if (ContextCompat.checkSelfPermission(this@MainActivity, permission) == PackageManager.PERMISSION_GRANTED) {
                localTracks = runCatching { Catalog.local(this@MainActivity) }.getOrDefault(emptyList())
            }
            featuredRadio = runCatching { Catalog.radio("") }.getOrDefault(emptyList())
        }

        fun find(term: String = query) {
            if (!wifiPermitsOnline()) {
                error = "Wi-Fi-only mode: use Wi-Fi or disable this option in Settings."
                return
            }
            scope.launch {
                loading = true
                error = null
                val response = runCatching {
                    when (searchProvider) {
                        "Audius" -> Catalog.audius(term, settings.dataSaver)
                        "Archive" -> PublicDomainCatalog.search(term)
                        else -> Catalog.radio(term)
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
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!expandedPlayer) {
                        Column(Modifier.fillMaxWidth().background(Background).navigationBarsPadding()) {
                            current?.let { track ->
                                SonicMiniPlayer(
                                    track = track,
                                    playing = playing,
                                    progress = if (duration > 0) currentPosition.toFloat() / duration else 0f,
                                    liked = store.isFavorite(track),
                                    onOpen = { expandedPlayer = true },
                                    onFavorite = { store.toggleFavorite(track) },
                                    onPlayPause = {
                                        if (playing) controller?.pause() else controller?.play()
                                    },
                                    onNext = { skipNext() },
                                    onPrevious = { skipPrevious() }
                                )
                            }
                            NavigationBar(containerColor = Background, tonalElevation = 0.dp,
                                windowInsets = WindowInsets(0, 0, 0, 0),
                                modifier = Modifier.fillMaxWidth().height(80.dp)) {
                                navigation.forEachIndexed { i, title ->
                                    val selectedTab = selected == destinations[i]
                                    NavigationBarItem(
                                        selected = selectedTab,
                                        onClick = { selected = destinations[i] },
                                        label = { Text(title, fontSize = 10.sp,
                                            fontWeight = if (selectedTab) FontWeight.Bold else FontWeight.Medium) },
                                        alwaysShowLabel = true,
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = SonicInk,
                                            selectedTextColor = SonicCyan,
                                            indicatorColor = SonicCyan,
                                            unselectedIconColor = SonicSubtle,
                                            unselectedTextColor = SonicSubtle
                                        ),
                                        icon = {
                                            val icon = when (i) {
                                                0 -> Icons.Default.Home
                                                1 -> Icons.Default.Search
                                                2 -> Icons.Default.AutoAwesome
                                                3 -> Icons.Default.LibraryMusic
                                                else -> Icons.Default.Settings
                                            }
                                            Icon(icon, title, modifier = Modifier.size(21.dp))
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                Column(Modifier.fillMaxSize().padding(padding).clipToBounds().padding(horizontal = 18.dp)) {
                    if (!expandedPlayer) {
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(38.dp).clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(SonicViolet, SonicPink))),
                                contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.GraphicEq, null, tint = SonicInk,
                                    modifier = Modifier.size(25.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Text("soniq", fontWeight = FontWeight.ExtraBold,
                                fontSize = 27.sp, letterSpacing = (-1).sp, color = Color.White)
                            Text(".", color = SonicPink, fontSize = 27.sp, fontWeight = FontWeight.Black)
                            Spacer(Modifier.weight(1f))
                            IconButton(onClick = { selected = 1 },
                                modifier = Modifier.size(38.dp)) {
                                Icon(Icons.Default.Search, "Search", tint = Color.White)
                            }
                            IconButton(onClick = { selected = 6 },
                                modifier = Modifier.size(38.dp)) {
                                Icon(Icons.Default.Tune, "Settings", tint = Color.White)
                            }
                        }
                        Spacer(Modifier.height(18.dp))
                    }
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
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { expandedPlayer = false }) {
                                    Icon(Icons.Default.KeyboardArrowDown, "Close player",
                                        tint = Color.White, modifier = Modifier.size(31.dp))
                                }
                                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("NOW PLAYING", color = SonicSubtle, fontSize = 10.sp,
                                        letterSpacing = 2.sp, fontWeight = FontWeight.Bold)
                                    Text(current!!.source.uppercase(), color = SonicCyan,
                                        fontSize = 10.sp, maxLines = 1)
                                }
                                IconButton(onClick = { store.toggleFavorite(current!!) }) {
                                    Icon(if (store.isFavorite(current!!)) Icons.Default.Favorite
                                        else Icons.Default.FavoriteBorder,
                                        "Favorite", tint = if (store.isFavorite(current!!)) SonicPink else Color.White)
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            if (lyricsOpen) {
                                SoniqLyricsView(lyricsResult, currentPosition, lyricsLoading,
                                    onSeek = { time -> controller?.seekTo(time) })
                                lyricsMessage?.let { Text(it, color = SonicSubtle, fontSize = 11.sp) }
                            } else {
                                SonicPlayerArt(current!!, onNext = { skipNext() },
                                    onPrevious = { skipPrevious() })
                            }
                            Spacer(Modifier.height(32.dp))
                            Text(current!!.title, fontSize = 25.sp, color = Color.White,
                                fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(5.dp))
                            Text(current!!.artist, fontSize = 15.sp, color = SonicSubtle,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(27.dp))
                            if (duration > 0) {
                                Slider(value = currentPosition.coerceAtMost(duration).toFloat(),
                                    onValueChange = { currentPosition = it.toLong() },
                                    onValueChangeFinished = { controller?.seekTo(currentPosition) },
                                    valueRange = 0f..duration.toFloat(),
                                    colors = SliderDefaults.colors(thumbColor = SonicCyan,
                                        activeTrackColor = SonicCyan, inactiveTrackColor = Color(0xFF353447)),
                                    modifier = Modifier.fillMaxWidth().height(30.dp))
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("${currentPosition / 60000}:${(currentPosition / 1000 % 60).toString().padStart(2, '0')}",
                                        color = SonicSubtle, fontSize = 11.sp)
                                    Text("${duration / 60000}:${(duration / 1000 % 60).toString().padStart(2, '0')}",
                                        color = SonicSubtle, fontSize = 11.sp)
                                }
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = {
                                    shuffle = !shuffle
                                    controller?.shuffleModeEnabled = shuffle
                                }) {
                                    Icon(Icons.Default.Shuffle, "Shuffle", modifier = Modifier.size(23.dp),
                                        tint = if (shuffle) SonicCyan else SonicSubtle)
                                }
                                IconButton(onClick = { skipPrevious() }) {
                                    Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White,
                                        modifier = Modifier.size(34.dp))
                                }
                                Box(Modifier.size(72.dp).clip(CircleShape).background(SonicCyan)
                                    .clickable {
                                        if (playing) controller?.pause() else controller?.play()
                                    }, contentAlignment = Alignment.Center) {
                                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        "Play or pause", tint = SonicInk, modifier = Modifier.size(38.dp))
                                }
                                IconButton(onClick = { skipNext() }) {
                                    Icon(Icons.Default.SkipNext, "Next", tint = Color.White,
                                        modifier = Modifier.size(34.dp))
                                }
                                IconButton(onClick = {
                                    repeat = when (repeat) {
                                        Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                                        Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                                        else -> Player.REPEAT_MODE_OFF
                                    }
                                    controller?.repeatMode = repeat
                                }) {
                                    Icon(if (repeat == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne
                                        else Icons.Default.Repeat, "Repeat", modifier = Modifier.size(23.dp),
                                        tint = if (repeat == Player.REPEAT_MODE_OFF) SonicSubtle else SonicCyan)
                                }
                            }
                            Spacer(Modifier.height(20.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                TextButton(onClick = {
                                    sleep = when (sleep) { 0 -> 15; 15 -> 30; 30 -> 60; else -> 0 }
                                }) {
                                    Icon(Icons.Default.Bedtime, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (sleep == 0) "Sleep timer" else "Sleep ${sleep}m")
                                }
                                TextButton(onClick = {
                                    lyricsOpen = !lyricsOpen
                                    val song = current
                                    if (lyricsOpen && lyricsResult == null && song != null) {
                                        scope.launch {
                                            lyricsLoading = true
                                            lyricsMessage = null
                                            try {
                                                lyricsResult = LyricLookup.search(song)
                                                if (lyricsResult == null) lyricsMessage =
                                                    "No matching lyrics were found."
                                            } catch (e: Exception) {
                                                lyricsMessage = "Lyrics lookup unavailable"
                                            } finally {
                                                lyricsLoading = false
                                            }
                                        }
                                    }
                                }) {
                                    Icon(Icons.Default.MusicNote, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(if (lyricsOpen) "Artwork" else "Lyrics")
                                }
                                TextButton(onClick = { expandedPlayer = false; selected = 8 }) {
                                    Icon(Icons.Default.GraphicEq, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("DJ Mix")
                                }
                                TextButton(onClick = { expandedPlayer = false; selected = 7 }) {
                                    Icon(Icons.Default.Equalizer, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text("Sound studio")
                                }
                            }
                            if (djMode.enabled) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.GraphicEq, null,
                                        tint = SonicCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(7.dp))
                                    Text("DJ BEAT SYNC · ${djMode.targetBpm.toInt()} BPM",
                                        color = SonicCyan, fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.weight(1f))
                                    TextButton(onClick = { expandedPlayer = false; selected = 8 }) {
                                        Text("Mix Studio", color = SonicCyan)
                                    }
                                }
                            }
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(audioQuality, color = SonicSubtle, fontSize = 11.sp,
                                    modifier = Modifier.weight(1f), maxLines = 1)
                                TextButton(onClick = {
                                    playbackSpeed = when(playbackSpeed) {
                                        0.75f -> 1f
                                        1f -> 1.25f
                                        1.25f -> 1.5f
                                        else -> 0.75f
                                    }
                                    controller?.setPlaybackSpeed(playbackSpeed)
                                }) {
                                    Text("${playbackSpeed}×", color = SonicCyan)
                                }
                            }
                            Text("Swipe album art left or right to change songs",
                                color = SonicSubtle, fontSize = 11.sp)
                            Spacer(Modifier.height(24.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Up next", color = Color.White, fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                Text("${playlistQueue.size} tracks", color = SonicSubtle, fontSize = 12.sp)
                            }
                            Spacer(Modifier.height(10.dp))
                            playlistQueue.take(30).forEach { track ->
                                SonicTrackRow(track, store.isFavorite(track),
                                    onPlay = { playSelection(playlistQueue, track) },
                                    onFavorite = { store.toggleFavorite(track) })
                            }
                            Spacer(Modifier.height(18.dp))
                        }
                    } else when (selected) {
                        0 -> {
                            val allHome = (store.favorites + store.history + results +
                                suggested + localTracks + importedTracks).distinctBy { it.id }
                            val taste = TasteEngine(analytics, store.favorites, store.history,
                                weights = settings.weights)
                            val rec = when(homeMode) {
                                1 -> allHome.sortedByDescending { song ->
                                    analytics.events.count { it.trackId == song.id }
                                }.take(40)
                                2 -> allHome.filter {
                                    it.releasedAt > System.currentTimeMillis() - 30L * 24 * 3600 * 1000
                                }.sortedByDescending { it.releasedAt }
                                else -> taste.recommend(allHome, settings.discovery)
                            }
                            LazyColumn(Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(7.dp)) {
                                item {
                                    SonicHero(
                                        onMix = {
                                            val songs = taste.recommend(allHome, settings.discovery)
                                            if (songs.isNotEmpty()) playSelection(songs, songs.first())
                                            else selected = 1
                                        },
                                        onDiscover = { selected = 2 }
                                    )
                                    Spacer(Modifier.height(18.dp))
                                    SonicQuickCollections(
                                        onLiked = { libraryView = 0; selected = 3 },
                                        onOffline = { libraryView = 2; selected = 3 },
                                        onPlaylists = { selected = 4 }
                                    )
                                    Spacer(Modifier.height(18.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("Made for you", color = Color.White, fontSize = 20.sp,
                                            fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.weight(1f))
                                        TextButton(onClick = { selected = 2 }) {
                                            Text("Discover more", color = SonicCyan, fontSize = 12.sp)
                                        }
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                        listOf("Daily Mix", "On Repeat", "New releases").forEachIndexed { i, name ->
                                            if (homeMode == i)
                                                Button(onClick = { homeMode = i },
                                                    contentPadding = PaddingValues(horizontal = 11.dp),
                                                    shape = RoundedCornerShape(24.dp)) {
                                                    Text(name, fontSize = 11.sp)
                                                }
                                            else OutlinedButton(onClick = { homeMode = i },
                                                shape = RoundedCornerShape(24.dp),
                                                contentPadding = PaddingValues(horizontal = 11.dp)) {
                                                Text(name, fontSize = 11.sp)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(9.dp))
                                }
                                if (rec.isNotEmpty()) {
                                    items(rec.take(40), key = { it.id }) { track ->
                                        SonicTrackRow(track, store.isFavorite(track),
                                            onPlay = { playSelection(rec, track) },
                                            onFavorite = { store.toggleFavorite(track) })
                                    }
                                } else {
                                    item {
                                        Column(Modifier.fillMaxWidth()
                                            .clip(RoundedCornerShape(19.dp))
                                            .background(SonicSurface)
                                            .padding(20.dp)) {
                                            Text(if (homeMode == 2)
                                                "No recent releases in your library"
                                                else "Your next favorite starts here",
                                                color = Color.White, fontWeight = FontWeight.Bold)
                                            Spacer(Modifier.height(6.dp))
                                            Text("Search for music or import your tracks to build a personalized mix.",
                                                color = SonicSubtle, fontSize = 12.sp)
                                            Spacer(Modifier.height(12.dp))
                                            OutlinedButton(onClick = { selected = 1 }) {
                                                Icon(Icons.Default.Search, null, Modifier.size(18.dp))
                                                Spacer(Modifier.width(5.dp))
                                                Text("Find music")
                                            }
                                        }
                                    }
                                }
                                if (store.history.isNotEmpty()) {
                                    item {
                                        Spacer(Modifier.height(16.dp))
                                        Text("Recently played", fontSize = 20.sp, color = Color.White,
                                            fontWeight = FontWeight.Bold)
                                    }
                                    items(store.history.take(8), key = { "recent:${it.id}" }) { track ->
                                        SonicTrackRow(track, store.isFavorite(track),
                                            onPlay = { playSelection(store.history, track) },
                                            onFavorite = { store.toggleFavorite(track) })
                                    }
                                }
                                item { Spacer(Modifier.height(12.dp)) }
                            }
                        }
                        1 -> MusicSearchScreen(
                            query = query,
                            onQuery = { query = it; if (it.isBlank()) results = emptyList() },
                            provider = searchProvider,
                            onProvider = {
                                searchProvider = it
                                settings.setProvider(it)
                                results = emptyList()
                                query = ""
                                error = null
                            },
                            results = results,
                            featuredRadio = featuredRadio,
                            busy = loading,
                            message = error,
                            search = { find() },
                            quickSearch = { term -> query = term; find(term) },
                            play = { songs, track -> playSelection(songs, track) },
                            onPlayNext = { queueNext(it) },
                            isLiked = { store.isFavorite(it) },
                            toggleLike = { store.toggleFavorite(it) },
                            download = { track ->
                                scope.launch {
                                    error = "Saving licensed audio…"
                                    val outcome = withContext(Dispatchers.IO) {
                                        runCatching { offline.savePublicDomain(track) }
                                    }
                                    outcome.onSuccess {
                                        importedTracks = offline.tracks()
                                        storageSize = offline.storageBytes()
                                        error = "Saved offline: ${it.title}"
                                    }.onFailure {
                                        error = "Couldn't save track: ${it.message}"
                                    }
                                }
                            }
                        )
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
                        3 -> MusicLibraryScreen(
                            selected = libraryView,
                            onSelected = { libraryView = it },
                            favorites = store.favorites,
                            phone = localTracks,
                            offline = importedTracks,
                            query = libraryFilter,
                            onQuery = { libraryFilter = it },
                            hasPermission = ContextCompat.checkSelfPermission(
                                this@MainActivity, permission) == PackageManager.PERMISSION_GRANTED,
                            onPermission = { permissionLauncher.launch(permission) },
                            importing = importing,
                            storedBytes = storageSize,
                            onImport = {
                                audioImportLauncher.launch(arrayOf("audio/*", "application/ogg"))
                            },
                            onPlaylists = { selected = 4 },
                            onStats = { selected = 5 },
                            onPlay = { songs, track -> playSelection(songs, track) },
                            onPlayNext = { queueNext(it) },
                            isLiked = { store.isFavorite(it) },
                            toggleLiked = { store.toggleFavorite(it) },
                            onDelete = { pendingDelete = it }
                        )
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
                            onAudioFx = { selected = 7 },
                            onDj = { selected = 8 }
                        )
                        7 -> {
                            TextButton(onClick = { selected = 6 }) { Text("← Settings") }
                            AudioFxScreen(sound)
                        }
                        8 -> {
                            DjMixScreen(
                                mode = djMode,
                                current = current,
                                currentMs = currentPosition,
                                queues = buildList {
                                    add("Current queue" to playlistQueue)
                                    add("Liked songs" to store.favorites)
                                    add("Phone music" to localTracks)
                                    add("Imported offline" to importedTracks)
                                    playlists.lists.forEach { add(it.name to it.tracks) }
                                },
                                onMixQueue = { tracks, song -> playSelection(tracks, song) },
                                onClose = { selected = 3 }
                            )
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
private fun TrackRow(track: Track, favorite: Boolean, onPlay: () -> Unit,
                     onFavorite: () -> Unit, onDownload: (() -> Unit)? = null,
                     onDelete: (() -> Unit)? = null) {
    SonicTrackRow(track, favorite, onPlay, onFavorite, onDownload, onDelete)
}
