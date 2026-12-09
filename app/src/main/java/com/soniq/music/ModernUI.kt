package com.soniq.music

import androidx.compose.foundation.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage


/**
 * Horizontal swipe-to-skip, with a meaningful 65dp threshold and a light haptic.
 * Left = next, right = previous. No network requests and no gesture handlers on
 * global navigation. Available for the mini player and full-size album cover.
 */
@Composable
fun Modifier.soniqTrackSwipe(onNext: () -> Unit, onPrevious: () -> Unit): Modifier {
    val haptic = LocalHapticFeedback.current
    val next by rememberUpdatedState(onNext)
    val previous by rememberUpdatedState(onPrevious)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val threshold = with(density) { 65.dp.toPx() }
    var dragged by remember { mutableFloatStateOf(0f) }
    return this.pointerInput(threshold) {
        detectHorizontalDragGestures(
            onDragStart = { dragged = 0f },
            onHorizontalDrag = { change, amount ->
                dragged += amount
                change.consume()
            },
            onDragEnd = {
                when (classifyTrackSwipe(dragged, threshold)) {
                    TrackSwipe.NEXT -> {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        next()
                    }
                    TrackSwipe.PREVIOUS -> {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        previous()
                    }
                    TrackSwipe.NONE -> Unit
                }
                dragged = 0f
            },
            onDragCancel = { dragged = 0f }
        )
    }
}

val SonicInk = Color(0xFF090A12)
val SonicSurface = Color(0xFF171926)
val SonicViolet = Color(0xFFAC8BFF)
val SonicPink = Color(0xFFFF77AB)
val SonicCyan = Color(0xFF77E5DB)
val SonicSubtle = Color(0xFFA9A8BB)
private val heroBrush = Brush.linearGradient(listOf(Color(0xFF38305E), Color(0xFF262241), Color(0xFF151D33)))

@Composable
fun CoverArt(url: String, modifier: Modifier = Modifier, radius: Int = 14, audioUri: String = "") {
    Box(modifier.clip(RoundedCornerShape(radius.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF5A3C89), Color(0xFF232D4D), Color(0xFF226564)))),
        contentAlignment = Alignment.Center) {
        if (url.isNotBlank()) {
            AsyncImage(model = url, contentDescription = "Cover artwork",
                contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color.White.copy(alpha = .85f),
                modifier = Modifier.fillMaxSize(.38f))
            if (audioUri.startsWith("content:") || audioUri.startsWith("file:")) {
                CachedLocalCover(audioUri, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
fun SonicHero(onMix: () -> Unit, onDiscover: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(174.dp)
        .clip(RoundedCornerShape(24.dp))
        .background(Brush.linearGradient(listOf(Color(0xFF423269), Color(0xFF222D52), Color(0xFF14282C))))
        .clickable(onClick = onMix).padding(18.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
            Text("YOUR DAILY MIX", color = SonicCyan, fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold, letterSpacing = 1.3.sp)
            Spacer(Modifier.height(8.dp))
            Text("Your sound.\nOn repeat.", color = Color.White, fontSize = 25.sp,
                lineHeight = 28.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.8).sp)
            Spacer(Modifier.height(13.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(SonicCyan)
                    .clickable(onClick = onMix), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.PlayArrow, null, tint = SonicInk)
                }
                Spacer(Modifier.width(10.dp))
                Text("PLAY YOUR MIX", color = Color.White,
                    fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 1.sp)
            }
        }
        Box(Modifier.width(130.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
            Box(Modifier.size(124.dp).clip(CircleShape)
                .background(Brush.sweepGradient(listOf(
                    Color(0xFFAA89FF), Color(0xFF4ADCCE), Color(0xFFFF83B9), Color(0xFFAA89FF)))),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(99.dp).clip(CircleShape).background(Color(0xFF1C1C30)),
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(24.dp).clip(CircleShape).background(SonicCyan))
                }
            }
        }
    }
}

@Composable
fun SonicFeatureCard(title: String, subtitle: String, color: Color,
                     icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(SonicSurface).clickable(onClick = onClick).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp))
            .background(color.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = color, modifier = Modifier.size(25.dp))
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text(subtitle, fontSize = 12.sp, color = SonicSubtle)
        }
        Icon(Icons.Default.ChevronRight, null, tint = SonicSubtle)
    }
}

@Composable
fun SonicSectionTitle(title: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()) {
        Text(title, color = Color.White, fontSize = 21.sp,
            fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.4).sp,
            modifier = Modifier.weight(1f))
        if (actionLabel != null && action != null) {
            TextButton(onClick = action) { Text(actionLabel, color = SonicCyan, fontSize = 12.sp) }
        }
    }
}

@Composable
fun SonicEmptyState(
    title: String, subtitle: String, actionText: String, onAction: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Default.LibraryMusic
) {
    Column(Modifier.fillMaxWidth().padding(vertical = 18.dp)
        .clip(RoundedCornerShape(22.dp)).background(SonicSurface).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(62.dp).clip(RoundedCornerShape(19.dp))
            .background(SonicViolet.copy(alpha = .18f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = SonicViolet, modifier = Modifier.size(29.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, color = Color.White, fontSize = 17.sp,
            fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(5.dp))
        Text(subtitle, color = SonicSubtle, fontSize = 12.sp,
            textAlign = TextAlign.Center, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        Button(onClick = onAction, shape = RoundedCornerShape(12.dp)) {
            Text(actionText, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun SonicQuickCollections(onLiked: () -> Unit, onOffline: () -> Unit, onPlaylists: () -> Unit) {
    Column {
        Text("Your space", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SonicCollection("Liked songs", "Your favorites", SonicPink, Icons.Default.Favorite,
                Modifier.weight(1f), onLiked)
            SonicCollection("Offline", "Play anywhere", SonicCyan, Icons.Default.Download,
                Modifier.weight(1f), onOffline)
            SonicCollection("Playlists", "Your mixes", SonicViolet, Icons.Default.LibraryMusic,
                Modifier.weight(1f), onPlaylists)
        }
    }
}

@Composable
private fun SonicCollection(title: String, subtitle: String, accent: Color,
                            icon: androidx.compose.ui.graphics.vector.ImageVector,
                            modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).background(SonicSurface)
        .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 14.dp)) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(13.dp))
            .background(accent.copy(alpha = .16f)), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.height(12.dp))
        Text(title, color = Color.White, fontSize = 12.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, color = SonicSubtle, fontSize = 10.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SonicMiniPlayer(track: Track, playing: Boolean, progress: Float,
                    liked: Boolean, onOpen: () -> Unit, onFavorite: () -> Unit,
                    onPlayPause: () -> Unit,
                    onNext: () -> Unit = {}, onPrevious: () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 5.dp)
        .clip(RoundedCornerShape(18.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFF383052), Color(0xFF242C40))))
        .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(18.dp))) {
        Row(Modifier.fillMaxWidth().soniqTrackSwipe(onNext, onPrevious)
            .clickable(onClick = onOpen)
            .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically) {
            CoverArt(track.artwork, Modifier.size(44.dp), radius = 11, audioUri = track.url)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, color = SonicSubtle, fontSize = 11.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onFavorite, modifier = Modifier.size(38.dp)) {
                Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = "Favorite", tint = if (liked) SonicPink else Color.White,
                    modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onPlayPause, modifier = Modifier.size(38.dp)) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = "Play or pause", tint = Color.White, modifier = Modifier.size(27.dp))
            }
        }
        LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(2.dp),
            color = SonicCyan, trackColor = Color.White.copy(alpha = .08f),
            gapSize = 0.dp, drawStopIndicator = {})
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun SonicTrackRow(track: Track, favorite: Boolean, onPlay: () -> Unit,
                  onFavorite: () -> Unit, onDownload: (() -> Unit)? = null,
                  onDelete: (() -> Unit)? = null,
                  onPlayNext: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)
        .clip(RoundedCornerShape(15.dp)).background(SonicSurface)
        .padding(start = 9.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.combinedClickable(onClick = onPlay, onLongClick = onPlayNext)) {
            CoverArt(track.artwork, Modifier.size(52.dp), radius = 11, audioUri = track.url)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).combinedClickable(onClick = onPlay, onLongClick = onPlayNext)) {
            Text(track.title, color = Color.White, fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${track.artist}  ·  ${track.source}", color = SonicSubtle,
                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onDownload != null) {
            IconButton(onClick = onDownload, modifier = Modifier.size(37.dp)) {
                Icon(Icons.Default.Download, "Save offline", tint = SonicCyan,
                    modifier = Modifier.size(19.dp))
            }
        }
        if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(37.dp)) {
                Icon(Icons.Default.DeleteOutline, "Delete downloaded file", tint = SonicSubtle,
                    modifier = Modifier.size(19.dp))
            }
        }
        IconButton(onClick = onFavorite, modifier = Modifier.size(38.dp)) {
            Icon(if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                "Favorite", tint = if (favorite) SonicPink else SonicSubtle,
                modifier = Modifier.size(19.dp))
        }
        IconButton(onClick = onPlay, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Default.PlayArrow, "Play", tint = Color.White,
                modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
fun SonicPlayerArt(track: Track, onNext: () -> Unit = {}, onPrevious: () -> Unit = {}) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f)
        .padding(horizontal = 18.dp)
        .soniqTrackSwipe(onNext, onPrevious)
        .shadow(24.dp, RoundedCornerShape(26.dp))) {
        Crossfade(targetState = track, animationSpec = tween(220),
            label = "track artwork") { current ->
            CoverArt(current.artwork, Modifier.fillMaxSize(), radius = 26,
                audioUri = current.url)
        }
    }
}
