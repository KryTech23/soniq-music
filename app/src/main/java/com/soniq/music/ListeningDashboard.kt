package com.soniq.music

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
fun ListeningDashboard(engine: ListeningEngine, favorites: List<Track>, history: List<Track>) {
    var selected by remember { mutableIntStateOf(0) }
    val events = engine.events.toList()
    Column(Modifier.fillMaxSize()) {
        Text("Your listening wrapped", style = MaterialTheme.typography.headlineSmall)
        Text("All events and statistics are stored on your phone.",
            style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(14.dp))
        ScrollableTabRow(selectedTabIndex = selected, edgePadding = 0.dp) {
            listOf("All time", "Week", "Month", "Year", "Artists", "Hours")
                .forEachIndexed { index, label ->
                    Tab(selected = selected == index,
                        onClick = { selected = index }, text = { Text(label) })
                }
        }
        Spacer(Modifier.height(12.dp))
        when (selected) {
            0 -> {
                Text("Listening minutes: ${engine.totalMinutes()}")
                Text("Completed tracks: ${engine.completed()}")
                Text("Early skips: ${engine.skips()}")
                Text("Favorite tracks: ${favorites.size}")
                Text("Unique recent tracks: ${history.size}")
                Spacer(Modifier.height(14.dp))
                Text("Top played songs", style = MaterialTheme.typography.titleMedium)
                val byId = (favorites + history).associateBy { it.id }
                LazyColumn {
                    items(engine.topSongs().take(25)) { entry ->
                        val track = byId[entry.first]
                        ListItem(headlineContent = { Text(track?.title ?: entry.first) },
                            supportingContent = { Text("${entry.second / 60000} minutes") })
                    }
                }
            }
            1 -> {
                Text("Last 7 days: ${engine.thisWeekMinutes()} listening minutes")
                val start = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
                val recent = events.filter { it.timestamp >= start }
                Text("Listening sessions: ${recent.size}")
                Text("Completion rate: ${if (recent.isEmpty()) 0 else recent.count { it.completed } * 100 / recent.size}%")
            }
            2, 3 -> {
                val calendar = java.util.Calendar.getInstance()
                if (selected == 2) {
                    calendar.set(java.util.Calendar.DAY_OF_MONTH, 1)
                    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
                    calendar.set(java.util.Calendar.MINUTE, 0)
                    calendar.set(java.util.Calendar.SECOND, 0)
                    calendar.set(java.util.Calendar.MILLISECOND, 0)
                } else {
                    calendar.set(java.util.Calendar.MONTH, 0)
                    calendar.set(java.util.Calendar.DAY_OF_MONTH, 1)
                    calendar.set(java.util.Calendar.HOUR_OF_DAY, 0)
                    calendar.set(java.util.Calendar.MINUTE, 0)
                    calendar.set(java.util.Calendar.SECOND, 0)
                    calendar.set(java.util.Calendar.MILLISECOND, 0)
                }
                val scoped = events.filter { it.timestamp >= calendar.timeInMillis }
                val minutes = scoped.sumOf { it.listenedMs } / 60000L
                Text(if (selected == 2) "This month" else "This year",
                    style = MaterialTheme.typography.titleMedium)
                Text("$minutes listening minutes")
                Text("${scoped.count { it.completed }} completed songs")
                Text("${scoped.map { it.artist }.distinct().size} different artists")
                Spacer(Modifier.height(12.dp))
                Text("Your most-listened artists", style = MaterialTheme.typography.titleSmall)
                val ranked = scoped.groupBy { it.artist }.toList()
                    .sortedByDescending { (_, records) -> records.sumOf { it.listenedMs } }
                    .take(15)
                LazyColumn {
                    items(ranked) { item ->
                        ListItem(
                            headlineContent = { Text(item.first) },
                            supportingContent = {
                                Text("${item.second.sumOf { it.listenedMs } / 60000} minutes")
                            })
                    }
                }
            }
            4 -> LazyColumn {
                items(engine.topArtists().take(30)) { entry ->
                    ListItem(headlineContent = { Text(entry.first) },
                        supportingContent = { Text("${entry.second / 60000} listening minutes") })
                }
            }
            5 -> {
                Text("Listening events by local hour", style = MaterialTheme.typography.titleMedium)
                val hours = engine.listeningHours()
                LazyColumn {
                    items((0..23).toList()) { h ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text("${h.toString().padStart(2,'0')}:00", modifier = Modifier.width(64.dp))
                            LinearProgressIndicator(progress = { (hours[h].toFloat() / (hours.maxOrNull() ?: 1).coerceAtLeast(1)) },
                                modifier = Modifier.weight(1f).padding(top = 8.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(hours[h].toString())
                        }
                    }
                }
            }
        }
    }
}
