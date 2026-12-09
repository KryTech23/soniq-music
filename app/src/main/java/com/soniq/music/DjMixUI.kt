package com.soniq.music

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class DjModeStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("soniq_dj_mode", Context.MODE_PRIVATE)
    val tempoStore = DjTempoStore(context)

    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var targetBpm by mutableDoubleStateOf(
        java.lang.Double.longBitsToDouble(prefs.getLong("targetBpm",
            java.lang.Double.doubleToRawLongBits(120.0))))
        private set
    var loopBeats by mutableIntStateOf(prefs.getInt("loopBeats", 0))
        private set
    var loopTrackId by mutableStateOf(prefs.getString("loopTrackId", "") ?: "")
        private set
    var loopingStartMs by mutableLongStateOf(prefs.getLong("loopStartMs", 0L))
        private set

    fun toggle(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
        notifyService()
    }

    fun saveCurrentBpm(track: Track) {
        tempoStore.setManual(track.id, targetBpm)
        notifyService()
    }

    fun setBpm(bpm: Double) {
        targetBpm = bpm.coerceIn(65.0, 190.0)
        prefs.edit().putLong("targetBpm", java.lang.Double.doubleToRawLongBits(targetBpm)).apply()
        notifyService()
    }

    fun setLoop(track: Track?, position: Long, beats: Int) {
        val tempo = track?.let { tempoStore.get(it.id) }?.bpm ?: targetBpm
        val window = DjMath.loopLengthMs(tempo, beats)
        val start = if (window > 0) position.coerceAtLeast(0L) else 0L
        val safe = if (window > 0 && track != null) beats else 0
        loopBeats = safe
        loopTrackId = if (safe == 0) "" else track!!.id
        loopingStartMs = start
        prefs.edit().putInt("loopBeats", safe).putString("loopTrackId", loopTrackId)
            .putLong("loopStartMs", start).apply()
        notifyService()
    }

    fun endLoop() = setLoop(null, 0L, 0)

    private fun notifyService() {
        runCatching {
            val intent = Intent(context, PlaybackService::class.java).apply {
                action = PlaybackService.ACTION_DJ_UPDATE
            }
            context.startService(intent)
        }
    }
}

/** Music stays in SONIQ; no external DJ service or account is used. */
@Composable
fun DjMixScreen(
    mode: DjModeStore,
    current: Track?,
    currentMs: Long,
    queues: List<Pair<String, List<Track>>>,
    onMixQueue: (List<Track>, Track) -> Unit,
    onClose: () -> Unit
) {
    var selectedIndex by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var scanned by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var progressMessage by remember { mutableStateOf<String?>(null) }
    var detected by remember { mutableStateOf<Map<String, DjTempo>>(emptyMap()) }
    var tapped by remember { mutableStateOf<List<Long>>(emptyList()) }
    val selected = queues.getOrNull(selectedIndex)
    val tracks = selected?.second.orEmpty().distinctBy { it.id }
    val currentTempo = current?.let { detected[it.id] ?: mode.tempoStore.get(it.id) }
    val bpm = currentTempo?.bpm ?: mode.targetBpm

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.Default.ArrowBack, "Back", tint = Color.White) }
            Text("DJ Mix Studio", color = Color.White, fontSize = 25.sp,
                fontWeight = FontWeight.ExtraBold)
        }
        Text("Keep the beat. Blend your playlist.", color = SonicSubtle, fontSize = 13.sp)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("BEAT SYNC", fontSize = 12.sp, color = SonicCyan,
                    fontWeight = FontWeight.Bold)
                Text(if (mode.enabled) "Active · matching track tempos" else "Off · original track tempo",
                    color = SonicSubtle, fontSize = 12.sp)
            }
            Switch(checked = mode.enabled, onCheckedChange = { mode.toggle(it) })
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${mode.targetBpm.roundToInt()} BPM", color = Color.White,
                    fontWeight = FontWeight.Black, fontSize = 29.sp)
                Text(if (currentTempo?.reliable == true)
                    "Current track: ${currentTempo.bpm.roundToInt()} BPM (estimated)"
                    else "Manual master tempo · no verified track BPM",
                    color = SonicSubtle, fontSize = 12.sp)
            }
            Button(onClick = {
                val now = SystemClock.elapsedRealtime()
                val recent = (tapped + now).takeLast(8)
                    .filter { now - it <= 5500L }
                tapped = recent
                if (recent.size >= 3) {
                    val intervals = recent.zipWithNext { a, b -> b - a }
                        .filter { it in 260L..1000L }
                    if (intervals.size >= 2) {
                        val interval = intervals.sorted()[intervals.size / 2]
                        mode.setBpm(60_000.0 / interval)
                    }
                }
            }) { Text("TAP BPM") }
        }
        Slider(
            value = mode.targetBpm.toFloat(),
            onValueChange = { mode.setBpm(it.toDouble()) },
            valueRange = 65f..190f
        )
        Text("Tempo sync adjusts playback speed by at most 8%, to avoid unnatural changes.",
            color = SonicSubtle, fontSize = 11.sp)
        if (current != null) {
            TextButton(onClick = {
                mode.saveCurrentBpm(current)
                detected = detected + (current.id to DjTempo(mode.targetBpm, 1.0))
                progressMessage = "Saved ${mode.targetBpm.roundToInt()} BPM for ${current.title}"
            }) {
                Icon(Icons.Default.BookmarkAdd, null, Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Assign this BPM to current track")
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("Beat loop", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            listOf(4, 8, 16, 32).forEach { beats ->
                val active = mode.loopBeats == beats && current?.id == mode.loopTrackId
                if (active) Button(onClick = { mode.endLoop() },
                    contentPadding = PaddingValues(horizontal = 11.dp),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                    Text("${beats} beats", fontSize = 11.sp)
                } else OutlinedButton(onClick = {
                    if (current != null) mode.setLoop(current, currentMs, beats)
                    else progressMessage = "Play a song before setting a loop."
                }, contentPadding = PaddingValues(horizontal = 11.dp),
                    shape = RoundedCornerShape(14.dp), modifier = Modifier.weight(1f)) {
                    Text("${beats} beats", fontSize = 11.sp)
                }
            }
        }
        if (mode.loopBeats > 0) {
            Text("Loop active · ${mode.loopBeats} beats from ${mode.loopingStartMs / 1000}s",
                fontSize = 12.sp, color = SonicCyan)
            TextButton(onClick = { mode.endLoop() }) { Text("End loop") }
        }
        Spacer(Modifier.height(10.dp))
        Text("Mix a playlist", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        var expanded by remember { mutableStateOf(false) }
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp)) {
                Text(selected?.first ?: "No playlist", modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Default.ArrowDropDown, null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                queues.forEachIndexed { index, entry ->
                    DropdownMenuItem(
                        text = { Text("${entry.first} · ${entry.second.size} songs") },
                        onClick = { selectedIndex = index; expanded = false }
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (tracks.isEmpty()) {
                    progressMessage = "Choose a playlist containing songs."
                } else {
                    scanning = true
                    scanned = 0
                    total = tracks.size.coerceAtMost(50)
                    progressMessage = null
                }
            }, enabled = !scanning && tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Icon(Icons.Default.GraphicEq, null, Modifier.size(19.dp))
                Spacer(Modifier.width(5.dp))
                Text("Detect BPM", fontSize = 12.sp)
            }
            OutlinedButton(onClick = {
                if (tracks.isEmpty()) {
                    progressMessage = "No tracks to mix."
                } else {
                    val known = tracks.mapNotNull { track ->
                        mode.tempoStore.get(track.id)?.let { track.id to it }
                    }.toMap()
                    val seed = current?.takeIf { played -> tracks.any { it.id == played.id } }
                        ?: tracks.first()
                    val sorted = DjMath.sortForMix(tracks, known, seed)
                    val firstTempo = known[seed.id]
                    if (firstTempo?.reliable == true) mode.setBpm(firstTempo.bpm)
                    mode.endLoop()
                    mode.toggle(true)
                    onMixQueue(sorted, seed)
                    progressMessage = "DJ Mix enabled. ${known.size} known tempos · unmatched songs play normally."
                }
            }, enabled = tracks.isNotEmpty(), modifier = Modifier.weight(1f)) {
                Text("Mix playlist", fontSize = 12.sp)
            }
        }
        if (scanning) {
            LaunchedEffect(scanning, selectedIndex) {
                val found = mutableMapOf<String, DjTempo>()
                val currentSet = tracks.take(50)
                for ((i, track) in currentSet.withIndex()) {
                    if (!scanning) break
                    val known = mode.tempoStore.get(track.id)
                    val result = known ?: withContext(Dispatchers.IO) {
                        mode.tempoStore.analyze(track)
                    }
                    if (result != null) found[track.id] = result
                    scanned = i + 1
                }
                detected = found
                scanning = false
                progressMessage = "Analyzed ${scanned} tracks · ${found.size} tempos available. " +
                    "Online-only streams need manual BPM."
            }
            LinearProgressIndicator(progress = { scanned.toFloat() / total.coerceAtLeast(1) },
                modifier = Modifier.fillMaxWidth())
            Text("Analyzing $scanned / $total songs on-device", color = SonicSubtle,
                fontSize = 12.sp)
        }
        progressMessage?.let {
            Text(it, color = SonicCyan, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text("BPM scan & mix preview", color = Color.White, fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold)
        LazyColumn(Modifier.fillMaxWidth().heightIn(min = 80.dp, max = 260.dp),
            contentPadding = PaddingValues(bottom = 25.dp)) {
            items(tracks.take(75), key = { it.id }) { track ->
                val tempo = detected[track.id] ?: mode.tempoStore.get(track.id)
                Row(Modifier.fillMaxWidth().padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(track.title, color = Color.White, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                        Text(track.artist, color = SonicSubtle, maxLines = 1,
                            fontSize = 11.sp)
                    }
                    Text(if (tempo == null) "—" else "${tempo.bpm.roundToInt()} BPM",
                        color = if (tempo?.reliable == true) SonicCyan else SonicSubtle,
                        fontSize = 12.sp)
                }
            }
        }
        Text("Automatic detection supports owned local files. Beat grid is approximate; " +
            "this mode does not claim perfect phase matching or a two-deck overlapping crossfade.",
            color = SonicSubtle, fontSize = 10.sp)
    }
}
