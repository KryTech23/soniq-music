package com.soniq.music

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Persist five adjustable EQ regions and a bass boost. Actual bands depend on the phone. */
class AudioFxSettings(private val context: Context) {
    private val prefs = context.getSharedPreferences("soniq_audiofx", Context.MODE_PRIVATE)
    var enabled by mutableStateOf(prefs.getBoolean("enabled", false))
        private set
    var bands by mutableStateOf((0..4).map { prefs.getInt("band$it", 0) })
        private set
    var bass by mutableIntStateOf(prefs.getInt("bass", 0))
        private set

    private fun notifyPlayer() {
        runCatching {
            val intent = Intent(context, PlaybackService::class.java)
            intent.action = PlaybackService.ACTION_UPDATE_EFFECTS
            context.startService(intent)
        }
    }
    fun updateEnabled(value: Boolean) {
        enabled = value
        prefs.edit().putBoolean("enabled", value).apply()
        notifyPlayer()
    }
    fun setBand(i: Int, value: Int) {
        bands = bands.mapIndexed { index, old -> if (i == index) value.coerceIn(-12, 12) else old }
        prefs.edit().putInt("band$i", value.coerceIn(-12, 12)).apply()
        notifyPlayer()
    }
    fun updateBass(value: Int) {
        bass = value.coerceIn(0, 1000)
        prefs.edit().putInt("bass", bass).apply()
        notifyPlayer()
    }
    fun preset(name: String) {
        val values = when(name) {
            "Bass" -> listOf(8, 4, 0, -1, 1)
            "Vocal" -> listOf(-2, 0, 4, 4, 1)
            "Bright" -> listOf(0, -1, 0, 4, 7)
            "Warm" -> listOf(4, 2, 0, -1, -2)
            else -> listOf(0, 0, 0, 0, 0)
        }
        bands = values
        val editor = prefs.edit()
        values.forEachIndexed { i, value -> editor.putInt("band$i", value) }
        editor.apply()
        notifyPlayer()
    }
}

@Composable
fun AudioFxScreen(settings: AudioFxSettings) {
    val names = listOf("Low bass", "Bass", "Midrange", "Presence", "Treble")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text("Sound studio", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(10.dp))
        Row {
            Text("Enable on-device equalizer", modifier = Modifier.weight(1f))
            Switch(checked = settings.enabled, onCheckedChange = { settings.updateEnabled(it) })
        }
        Text("Effects depend on the phone's audio chipset and supported Android audio effects.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Flat", "Bass", "Vocal", "Bright", "Warm").forEach { preset ->
                OutlinedButton(onClick = { settings.preset(preset) },
                    contentPadding = PaddingValues(horizontal = 7.dp)) {
                    Text(preset, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        names.forEachIndexed { index, label ->
            Text("$label · ${settings.bands[index]} dB")
            Slider(value = settings.bands[index].toFloat(),
                valueRange = -12f..12f, steps = 23,
                onValueChange = { settings.setBand(index, it.toInt()) })
        }
        Spacer(Modifier.height(10.dp))
        Text("Bass boost · ${settings.bass / 10}%")
        Slider(value = settings.bass.toFloat(), valueRange = 0f..1000f,
            onValueChange = { settings.updateBass(it.toInt()) })
        Spacer(Modifier.height(20.dp))
        Text("For the best quality, use original lossless FLAC audio files. " +
            "A lower-quality source cannot be converted into genuine lossless audio.",
            style = MaterialTheme.typography.bodySmall)
    }
}
