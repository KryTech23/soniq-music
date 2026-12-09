package com.soniq.music

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Preferences are local. The disclosure explicitly names unimplemented DSP features. */
class SoniqSettings(context: Context) {
    private val prefs = context.getSharedPreferences("soniq_settings", Context.MODE_PRIVATE)
    var weights by mutableStateOf(listOf(35,25,15,10,10,5).mapIndexed { i, v -> prefs.getInt("weight$i", v) })
        private set
    var discovery by mutableIntStateOf(prefs.getInt("discovery", 30))
        private set
    var preferredProvider by mutableStateOf(prefs.getString("provider", "Audius") ?: "Audius")
        private set
    var dataSaver by mutableStateOf(prefs.getBoolean("dataSaver", false))
        private set
    var limitMobileData by mutableStateOf(prefs.getBoolean("wifiOnly", false))
        private set
    fun updateDiscoveryPreference(value: Int) { discovery = value; prefs.edit().putInt("discovery", value).apply() }
    fun setWeight(index: Int, value: Int) {
        if (index !in 0..5) return
        weights = weights.mapIndexed { i, current -> if (i == index) value.coerceIn(0, 100) else current }
        prefs.edit().putInt("weight$index", value.coerceIn(0, 100)).apply()
    }
    fun resetWeights() {
        weights = listOf(35,25,15,10,10,5)
        val edit = prefs.edit()
        weights.forEachIndexed { i, value -> edit.putInt("weight$i", value) }
        edit.apply()
    }
    fun setProvider(value: String) {
        preferredProvider = value
        prefs.edit().putString("provider", value).apply()
    }
    fun updateDataSaverPreference(value: Boolean) { dataSaver = value; prefs.edit().putBoolean("dataSaver", value).apply() }
    fun setWifiOnly(value: Boolean) { limitMobileData = value; prefs.edit().putBoolean("wifiOnly", value).apply() }
}

@Composable
fun DiscoverScreen(
    source: List<Track>, favorites: List<Track>, history: List<Track>,
    listening: ListeningEngine, discovery: Int, weights: List<Int>,
    updateDiscovery: (Int) -> Unit,
    onPlay: (List<Track>, Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onFetchArtists: () -> Unit,
    working: Boolean, error: String?,
    onMood: (String) -> Unit,
    onSongRadio: (Track) -> Unit
) {
    val taste = remember(source, favorites, history, listening.events.size, weights) {
        TasteEngine(listening, favorites, history, weights = weights)
    }
    val ranked = remember(source, favorites, history, listening.events.size, discovery, weights) {
        taste.recommend(source, discovery)
    }
    var showTuning by remember { mutableStateOf(false) }
    val vibes = listOf(
        Triple("Gym", "HIGH ENERGY", Color(0xFF96446E)),
        Triple("Drive", "ON THE ROAD", Color(0xFF42568D)),
        Triple("Focus", "STAY IN FLOW", Color(0xFF36777A)),
        Triple("Chill", "SLOW IT DOWN", Color(0xFF695394)),
        Triple("Party", "TURN IT UP", Color(0xFF93613E)),
        Triple("Night", "AFTER DARK", Color(0xFF355A67))
    )
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Discover", fontSize = 31.sp, color = Color.White,
                fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
            Text("Go beyond your usual rotation.", color = SonicSubtle, fontSize = 13.sp)
            Spacer(Modifier.height(17.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF2B2B59), Color(0xFF253F46))))
                .padding(17.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("✦  CURATED FOR YOU", color = SonicCyan, fontSize = 10.sp,
                        fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                    Spacer(Modifier.height(7.dp))
                    Text("Find something new.", color = Color.White, fontSize = 22.sp,
                        fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(5.dp))
                    Text("Music based on your favorite artists", color = SonicSubtle,
                        fontSize = 11.sp)
                    Spacer(Modifier.height(11.dp))
                    Button(onClick = onFetchArtists, enabled = !working,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                        Icon(Icons.Default.AutoAwesome, null, Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Find my sound", fontSize = 12.sp)
                    }
                }
                Icon(Icons.Default.GraphicEq, null, tint = SonicViolet.copy(alpha = .8f),
                    modifier = Modifier.size(77.dp))
            }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (error != null) Text(error, color = SonicPink,
                fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp))
            Spacer(Modifier.height(22.dp))
            SonicSectionTitle("Pick a vibe")
            Spacer(Modifier.height(11.dp))
        }
        items(vibes.chunked(2)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                pair.forEach { mood ->
                    Box(Modifier.weight(1f).height(112.dp)
                        .clip(RoundedCornerShape(19.dp))
                        .background(Brush.linearGradient(listOf(mood.third, mood.third.copy(alpha = .5f))))
                        .clickable(enabled = !working) { onMood(mood.first) }
                        .padding(15.dp)) {
                        Column(Modifier.align(Alignment.BottomStart)) {
                            Text(mood.second, color = Color.White.copy(alpha = .77f),
                                fontWeight = FontWeight.Bold, fontSize = 9.sp,
                                letterSpacing = 1.sp)
                            Spacer(Modifier.height(4.dp))
                            Text(mood.first, fontWeight = FontWeight.ExtraBold,
                                color = Color.White, fontSize = 21.sp)
                        }
                    }
                }
            }
        }
        item {
            Spacer(Modifier.height(15.dp))
            SonicSectionTitle("Just for you", "Tune", { showTuning = !showTuning })
            Spacer(Modifier.height(5.dp))
            Text("Recommended from your favorites and listening history",
                color = SonicSubtle, fontSize = 12.sp)
            if (showTuning) {
                Column(Modifier.padding(top = 12.dp)
                    .clip(RoundedCornerShape(18.dp)).background(SonicSurface)
                    .padding(15.dp)) {
                    Text("Discovery level · $discovery%",
                        fontWeight = FontWeight.Bold, color = Color.White)
                    Slider(value = discovery.toFloat(), valueRange = 0f..100f,
                        onValueChange = { updateDiscovery(it.toInt()) })
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Familiar", color = SonicSubtle, fontSize = 11.sp)
                        Text("Surprise me", color = SonicSubtle, fontSize = 11.sp)
                    }
                }
            }
        }
        if (ranked.isEmpty()) {
            item {
                SonicEmptyState("Your taste is taking shape",
                    "Start listening or heart a few tracks. SONIQ will learn what you enjoy.",
                    "Explore music", onFetchArtists, Icons.Default.AutoAwesome)
            }
        } else {
            items(ranked.take(80), key = { it.id }) { track ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SonicTrackRow(track, favorites.any { it.id == track.id },
                            onPlay = { onPlay(ranked, track) },
                            onFavorite = { onFavorite(track) })
                    }
                    IconButton(onClick = { onSongRadio(track) },
                        modifier = Modifier.size(37.dp)) {
                        Icon(Icons.Default.Radio, "Song radio", tint = SonicViolet,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(15.dp)) }
    }
}

@Composable
private fun SettingsItem(
    title: String, summary: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit, accent: Color = SonicViolet
) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(SonicSurface).clickable(onClick = onClick)
        .padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
            .background(accent.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            Text(summary, color = SonicSubtle, fontSize = 11.sp, maxLines = 2)
        }
        Icon(Icons.Default.ChevronRight, null, tint = SonicSubtle)
    }
}

@Composable
fun SettingsScreen(
    settings: SoniqSettings,
    listening: ListeningEngine,
    cacheSizeBytes: Long,
    onClearCache: () -> Unit,
    onClearHistory: () -> Unit,
    onBackup: () -> Unit,
    onRestore: () -> Unit,
    onAudioFx: () -> Unit,
    onDj: () -> Unit
) {
    var showPersonalize by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Settings", color = Color.White, fontWeight = FontWeight.ExtraBold,
            fontSize = 31.sp, letterSpacing = (-0.6).sp)
        Spacer(Modifier.height(5.dp))
        Text("Your music, your rules.", color = SonicSubtle, fontSize = 13.sp)
        Spacer(Modifier.height(22.dp))
        Text("YOUR EXPERIENCE", fontSize = 10.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp, color = SonicSubtle)
        Spacer(Modifier.height(10.dp))
        SettingsItem("Sound studio", "Equalizer, bass and sound presets",
            Icons.Default.Equalizer, onAudioFx, SonicCyan)
        Spacer(Modifier.height(8.dp))
        SettingsItem("DJ Mix Studio", "Beat sync, BPM scanning and 4–32 beat loops",
            Icons.Default.GraphicEq, onDj, SonicCyan)
        Spacer(Modifier.height(8.dp))
        SettingsItem("Personalization", "Fine-tune what SONIQ recommends",
            Icons.Default.AutoAwesome, { showPersonalize = !showPersonalize }, SonicPink)
        if (showPersonalize) {
            Column(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(17.dp))
                .background(SonicSurface).padding(15.dp)) {
                Text("Discover new music · ${settings.discovery}%", color = Color.White)
                Slider(value = settings.discovery.toFloat(), valueRange = 0f..100f,
                    onValueChange = { settings.updateDiscoveryPreference(it.toInt()) })
                listOf("Listening taste", "Song similarity", "Artists", "Genre & mood",
                    "Discovery", "Time & context").forEachIndexed { index, name ->
                    Text("$name · ${settings.weights[index]}",
                        color = SonicSubtle, fontSize = 12.sp)
                    Slider(value = settings.weights[index].toFloat(),
                        valueRange = 0f..100f, onValueChange = {
                            settings.setWeight(index, it.toInt())
                        })
                }
                OutlinedButton(onClick = { settings.resetWeights() }) {
                    Text("Restore recommended settings")
                }
            }
        }
        Spacer(Modifier.height(19.dp))
        Text("STORAGE & PRIVACY", fontSize = 10.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp, color = SonicSubtle)
        Spacer(Modifier.height(10.dp))
        SettingsItem("Back up your music", "Export playlists, favorites and listening history",
            Icons.Default.CloudDownload, onBackup, SonicCyan)
        Spacer(Modifier.height(8.dp))
        SettingsItem("Restore backup", "Import a previously exported SONIQ backup",
            Icons.Default.Restore, onRestore)
        Spacer(Modifier.height(8.dp))
        SettingsItem("Advanced preferences", "Network settings, data and maintenance",
            Icons.Default.Tune, { showAdvanced = !showAdvanced })
        if (showAdvanced) {
            Column(Modifier.padding(top = 8.dp).clip(RoundedCornerShape(17.dp))
                .background(SonicSurface).padding(15.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Wi-Fi only", color = Color.White)
                        Text("Don't use mobile data for online music search",
                            color = SonicSubtle, fontSize = 11.sp)
                    }
                    Switch(checked = settings.limitMobileData,
                        onCheckedChange = { settings.setWifiOnly(it) })
                }
                HorizontalDivider(color = Color.White.copy(alpha = .09f),
                    modifier = Modifier.padding(vertical = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Smaller cover art", color = Color.White)
                        Text("Reduce data use while searching", color = SonicSubtle,
                            fontSize = 11.sp)
                    }
                    Switch(checked = settings.dataSaver, onCheckedChange = {
                        settings.updateDataSaverPreference(it)
                    })
                }
                Text("Offline files: ${cacheSizeBytes / (1024 * 1024)} MB",
                    color = SonicSubtle, fontSize = 12.sp)
                TextButton(onClick = onClearCache) { Text("Clear cover-art cache") }
                TextButton(onClick = { confirmClear = true }) {
                    Text("Clear listening analytics", color = SonicPink)
                }
            }
        }
        Spacer(Modifier.height(25.dp))
        Text("SONIQ 1.1", fontSize = 12.sp, color = SonicSubtle,
            fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Private by default. Listening data stays on this device. Streaming quality " +
            "and availability depend on the music provider.", fontSize = 11.sp,
            color = SonicSubtle, lineHeight = 17.sp)
        Spacer(Modifier.height(18.dp))
        if (confirmClear) AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear listening analytics?") },
            text = { Text("This deletes locally saved listening statistics.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearHistory()
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            }
        )
    }
}
