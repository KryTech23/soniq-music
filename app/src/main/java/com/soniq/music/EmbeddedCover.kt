package com.soniq.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Lazy cover art extraction for audio imported on the device. */
private val coverCache = object : LruCache<String, Bitmap>(24) {}

@Composable
fun CachedLocalCover(uri: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var bitmap by remember(uri) { mutableStateOf(coverCache.get(uri)) }
    LaunchedEffect(uri) {
        bitmap = coverCache.get(uri) ?: withContext(Dispatchers.IO) {
            val image = getEmbeddedCover(context, uri)
            if (image != null) coverCache.put(uri, image)
            image
        }
    }
    bitmap?.let {
        Image(bitmap = it.asImageBitmap(), contentDescription = "Album cover",
            modifier = modifier, contentScale = ContentScale.Crop)
    }
}

private fun getEmbeddedCover(context: Context, link: String): Bitmap? = runCatching {
    val uri = Uri.parse(link)
    if (uri.scheme != "content" && uri.scheme != "file") return null
    val retriever = MediaMetadataRetriever()
    val bytes: ByteArray? = try {
        retriever.setDataSource(context, uri)
        retriever.embeddedPicture
    } finally { retriever.release() }
    if (bytes != null) {
        val original = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = 2 }) ?: return null
        val longest = maxOf(original.width, original.height).coerceAtLeast(1)
        if (longest <= 360) original else {
            val ratio = 360f / longest
            Bitmap.createScaledBitmap(original,
                (original.width * ratio).toInt().coerceAtLeast(1),
                (original.height * ratio).toInt().coerceAtLeast(1), true)
        }
    } else if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
        context.contentResolver.loadThumbnail(uri, Size(320, 320), null)
    } else null
}.getOrNull()
