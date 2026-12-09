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
        // Read only image dimensions first; avoid allocating full-size embedded
        // 4000px+ covers when rendering a 52dp song row.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val longest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
        while (longest / (sample * 2) >= 400) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.RGB_565
            }) ?: return null
        val size = maxOf(decoded.width, decoded.height)
        if (size <= 400) decoded else {
            val scale = 400f / size
            val reduced = Bitmap.createScaledBitmap(decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1), true)
            if (reduced !== decoded) decoded.recycle()
            reduced
        }
    } else if (Build.VERSION.SDK_INT >= 29 && uri.scheme == "content") {
        context.contentResolver.loadThumbnail(uri, Size(320, 320), null)
    } else null
}.getOrNull()
