package com.musicapp.ui.components

import android.content.ContentUris
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.ImageRequest
import coil.request.Options
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okio.Buffer
import java.util.concurrent.ConcurrentHashMap

class AlbumArtData(val albumId: Long, val songUri: Uri) {
    // Per song, not per album: a shared album id often points at one tiny MediaStore thumb.
    val cacheKey: String = "song:$songUri"

    override fun equals(other: Any?): Boolean = other is AlbumArtData && cacheKey == other.cacheKey
    override fun hashCode(): Int = cacheKey.hashCode()
    override fun toString(): String = cacheKey
}

fun songUri(songId: Long): Uri =
    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId)

private val albumArtBase: Uri = Uri.parse("content://media/external/audio/albumart")

private object AlbumArtCache {
    val misses = ConcurrentHashMap.newKeySet<String>()
    val inflight = ConcurrentHashMap<String, CompletableDeferred<ByteArray?>>()
}

class AlbumArtFetcher(
    private val context: Context,
    private val data: AlbumArtData,
    private val settingsStore: com.musicapp.data.prefs.SettingsStore,
) : Fetcher {
    override suspend fun fetch(): FetchResult? {
        val bytes = loadShared() ?: return null
        return SourceResult(
            source = ImageSource(Buffer().write(bytes), context.cacheDir),
            mimeType = null,
            dataSource = DataSource.DISK,
        )
    }

    private suspend fun loadShared(): ByteArray? {
        val key = data.cacheKey
        if (key in AlbumArtCache.misses) return null
        val created = CompletableDeferred<ByteArray?>()
        val existing = AlbumArtCache.inflight.putIfAbsent(key, created)
        if (existing != null) return existing.await()
        return try {
            val bytes = readBytes()
            if (bytes == null) AlbumArtCache.misses.add(key)
            created.complete(bytes)
            bytes
        } catch (t: Throwable) {
            created.completeExceptionally(t)
            throw t
        } finally {
            AlbumArtCache.inflight.remove(key, created)
        }
    }

    private suspend fun readBytes(): ByteArray? = withContext(Dispatchers.IO) {
        val embedded = embeddedPicture()
        val side = sidecarCover()
        val local = sharper(embedded, side)
        // MediaStore album art is a downscaled thumb. Use it only when the file has nothing sharper.
        if (local != null && minEdge(local) >= 480) return@withContext local
        sharper(local, albumArtBytes())
    }

    private fun sharper(a: ByteArray?, b: ByteArray?): ByteArray? {
        if (a == null) return b
        if (b == null) return a
        return if (minEdge(b) > minEdge(a)) b else a
    }

    private fun minEdge(bytes: ByteArray): Int {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth <= 0 || opts.outHeight <= 0) return 0
        return minOf(opts.outWidth, opts.outHeight)
    }

    private fun albumArtBytes(): ByteArray? {
        if (data.albumId < 0) return null
        val uri = ContentUris.withAppendedId(albumArtBase, data.albumId)
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun embeddedPicture(): ByteArray? = runCatching {
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(context, data.songUri)
            mmr.embeddedPicture
        } finally {
            mmr.release()
        }
    }.getOrNull()

    private suspend fun sidecarCover(): ByteArray? {
        val path = runCatching {
            context.contentResolver.query(
                data.songUri,
                arrayOf(MediaStore.Audio.Media.DATA),
                null,
                null,
                null,
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: return null
        val audioFile = java.io.File(path)
        val audioDir = audioFile.parentFile ?: return null
        val base = audioFile.nameWithoutExtension
        val dir = settingsStore.settings.first().sidecarDir
        val candidates = mutableListOf<java.io.File>()
        for (ext in listOf("jpg", "jpeg", "png", "webp")) {
            candidates += java.io.File(audioDir, "$base.$ext")
            if (dir.isNotBlank()) candidates += java.io.File(dir, "$base.$ext")
        }
        for (name in listOf("folder.jpg", "cover.jpg", "folder.png", "cover.png")) {
            candidates += java.io.File(audioDir, name)
        }
        for (f in candidates) {
            if (f.exists() && f.canRead()) {
                runCatching { f.readBytes() }.getOrNull()?.let { return it }
            }
        }
        return null
    }

    class Factory(
        private val context: Context,
        private val settingsStore: com.musicapp.data.prefs.SettingsStore,
    ) : Fetcher.Factory<AlbumArtData> {
        override fun create(data: AlbumArtData, options: Options, imageLoader: coil.ImageLoader): Fetcher =
            AlbumArtFetcher(context, data, settingsStore)
    }
}

@Composable
fun TrackArt(
    track: com.musicapp.ui.player.Track?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    decodeMaxPx: Int = 0,
) {
    if (track?.songId != null) {
        AlbumArt(track.albumId ?: -1L, track.songId, modifier, shape, decodeMaxPx)
        return
    }
    Box(
        modifier = modifier.clip(shape).background(placeholderBrush((track?.mediaId?.hashCode() ?: 0).toLong())),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.fillMaxSize(0.4f),
        )
        if (track?.artworkUri != null) {
            AsyncImage(
                model = track.artworkUri,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
fun AlbumArt(
    albumId: Long,
    songId: Long?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp),
    decodeMaxPx: Int = 0,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier.clip(shape).background(placeholderBrush(if (albumId >= 0) albumId else songId ?: 0L)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.75f),
            modifier = Modifier.fillMaxSize(0.4f),
        )
        if (songId != null) {
            val data = AlbumArtData(albumId, songUri(songId))
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(data)
                    .memoryCacheKey(data.cacheKey)
                    .diskCacheKey(data.cacheKey)
                    .crossfade(decodeMaxPx >= 720)
                    .apply { if (decodeMaxPx > 0) size(decodeMaxPx) }
                    .build(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
