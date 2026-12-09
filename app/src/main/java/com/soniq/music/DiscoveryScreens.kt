package com.soniq.music

import android.content.Context
import androidx.compose.foundation.layout.*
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
    source: List<Track>,
    favorites: List<Track>,
    history: List<Track>,
    listening: ListeningEngine,
    discovery: Int,
    weights: List<Int>,
    updateDiscovery: (Int) -> Unit,
    onPlay: (List<Track>, Track) -> Unit,
    onFavorite: (Track) -> Unit,
    onFetchArtists: () -> Unit,
    working: Boolean,
    error: String?,
    onMood: (String) -> Unit,
    onSongRadio: (Track) -> Unit
) {
    val taste = remember(source, favorites, history, listening.events.size, discovery, weights) {
        TasteEngine(listening, favorites, history, weights = weights)
    }
    val ranked = remember(source, favorites, history, listening.events.size, discovery, weights) {
        taste.recommend(source, discovery)
    }
    Column(Modifier.fillMaxSize()) {
        Text("Discover", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(8.dp))
        Text("On-device recommendations from your artists, favorites and listening habits.",
            style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(14.dp))
        Text("Discovery level: $discovery%")
        Slider(value = discovery.toFloat(), onValueChange = { updateDiscovery(it.toInt()) },
            valueRange = 0f..100f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Familiar", style = MaterialTheme.typography.labelSmall)
            Text("New discoveries", style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(8.dp))
        Button(onClick = onFetchArtists, enabled = !working) {
            Text(if (working) "Finding tracks…" else "Find music like my favorites")
        }
        if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Spacer(Modifier.height(14.dp))
        Text("Smart DJ", style = MaterialTheme.typography.titleMedium)
        Text("Start a continuous mood-based queue. Matching uses available text metadata.",
            style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Gym", "Drive", "Focus").forEach { mood ->
                OutlinedButton(onClick = { onMood(mood) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    enabled = !working) { Text(mood) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Chill", "Party", "Night").forEach { mood ->
                OutlinedButton(onClick = { onMood(mood) },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    enabled = !working) { Text(mood) }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text("Recommended for you · ${ranked.size}", style = MaterialTheme.typography.titleMedium)
        LazyColumn {
            items(ranked, key = { it.id }) { track ->
                ListItem(
                    headlineContent = { Text(track.title, maxLines = 1) },
                    supportingContent = { Text("${track.artist} · ${track.source}", maxLines = 1) },
                    trailingContent = {
                        Row {
                            TextButton(onClick = { onSongRadio(track) }) { Text("♫ Radio") }
                            TextButton(onClick = { onFavorite(track) }) { Text("♥") }
                            TextButton(onClick = { onPlay(ranked, track) }) { Text("▶") }
                        }
                    })
                HorizontalDivider()
            }
        }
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
    onAudioFx: () -> Unit
) {
    var confirmClear by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text("Private by default: your music profile remains on your phone.")
        Spacer(Modifier.height(16.dp))
        Text("Discover new music: ${settings.discovery}%")
        Slider(value = settings.discovery.toFloat(), onValueChange = { settings.updateDiscoveryPreference(it.toInt()) },
            valueRange = 0f..100f)
        Row {
            Column(Modifier.weight(1f)) {
                Text("Wi-Fi only for online search")
                Text("Reduces cellular data usage", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = settings.limitMobileData, onCheckedChange = { settings.setWifiOnly(it) })
        }
        Spacer(Modifier.height(12.dp))
        Text("Private offline music: ${cacheSizeBytes / (1024 * 1024)} MB")
        OutlinedButton(onClick = onClearCache) { Text("Clear image cache") }
        Row {
            Column(Modifier.weight(1f)) {
                Text("Use smaller album artwork")
                Text("Reduces image data usage", style = MaterialTheme.typography.bodySmall)
            }
            Switch(checked = settings.dataSaver,
                onCheckedChange = { settings.updateDataSaverPreference(it) })
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(onClick = onBackup) { Text("Export full library backup") }
        OutlinedButton(onClick = onRestore) { Text("Restore full library backup") }
        OutlinedButton(onClick = onAudioFx) { Text("Open sound studio equalizer") }
        Spacer(Modifier.height(10.dp))
        Text("Recommendation priorities", style = MaterialTheme.typography.titleMedium)
        Text("Weights are normalized automatically. Higher values matter more.",
            style = MaterialTheme.typography.bodySmall)
        listOf("Listening taste","Song similarity","Artists","Genre & mood",
            "Discovery","Time & context").forEachIndexed { index, label ->
            Text("$label · ${settings.weights[index]}")
            Slider(value = settings.weights[index].toFloat(), valueRange = 0f..100f,
                onValueChange = { settings.setWeight(index, it.toInt()) })
        }
        OutlinedButton(onClick = { settings.resetWeights() }) { Text("Reset recommendations") }
        OutlinedButton(onClick = { confirmClear = true }) { Text("Clear listening analytics") }
        Spacer(Modifier.height(8.dp))
        Text("Audio quality follows the selected provider and its available stream. " +
            "Gapless support depends on source format; universal lossless conversion, " +
            "custom crossfade, and Spotify/YouTube subscriptions are not provided.",
            style = MaterialTheme.typography.bodySmall)
        if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false },
            title = { Text("Clear listening analytics?") },
            text = { Text("This deletes recorded listening statistics on your phone.") },
            confirmButton = {
                TextButton(onClick = { onClearHistory(); confirmClear = false }) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            })
    }
}
