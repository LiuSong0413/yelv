package com.musicapp.ui.player

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.musicapp.data.model.Song
import com.musicapp.data.repo.MusicLibrary
import com.musicapp.data.repo.PlaylistRepository
import com.musicapp.lyrics.LyricLine
import com.musicapp.lyrics.LyricsRepository
import com.musicapp.playback.PlaybackConnection
import com.musicapp.playback.PlaybackService
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

fun Song.toMediaItem(): MediaItem = MediaItem.Builder()
    .setMediaId(mediaId)
    .setUri(uri)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setTrackNumber(track)
            .build()
    )
    .build()

data class Track(
    val mediaId: String,
    val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long?,
    val songId: Long?,
    val artworkUri: String?,
    val durationMs: Long,
) {
    val isLocal: Boolean get() = songId != null
}

fun Song.toTrack(): Track =
    Track(mediaId, uri.toString(), title, artist, album, albumId, id, null, durationMs)

fun MediaItem.toTrack(): Track = Track(
    mediaId = mediaId,
    uri = localConfiguration?.uri?.toString() ?: mediaId,
    title = mediaMetadata.title?.toString() ?: "未知曲目",
    artist = mediaMetadata.artist?.toString() ?: "",
    album = mediaMetadata.albumTitle?.toString() ?: "",
    albumId = null,
    songId = null,
    artworkUri = mediaMetadata.artworkUri?.toString(),
    durationMs = 0,
)

data class PlayerUiState(
    val song: Song? = null,
    val track: Track? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val connection: PlaybackConnection,
    private val library: MusicLibrary,
    private val playlistRepo: PlaylistRepository,
    private val lyricsRepo: LyricsRepository,
    private val settingsStore: com.musicapp.data.prefs.SettingsStore,
) : ViewModel() {
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()
    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyrics: StateFlow<List<LyricLine>> = _lyrics.asStateFlow()
    val binder: StateFlow<PlaybackService.LocalBinder?> = connection.binder

    private var controller: MediaController? = null
    private var ticker: Job? = null
    private var lastMediaId: String? = null
    private var lyricsMediaId: String? = null
    private var queueDirty = true
    private var cachedQueue: List<Track> = emptyList()
    private var wasPlaying = false
    private var tickCount = 0

    private var lastErrorToastAt = 0L
    private var shownPlaying = false
    private var shownPlayingUntil = 0L
    private var playGeneration = 0

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncState()
        }

        override fun onPlayerError(error: PlaybackException) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastErrorToastAt < 2500) return
            lastErrorToastAt = now
            android.widget.Toast.makeText(context, "播放失败：${error.errorCodeName}", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    init {
        viewModelScope.launch {
            connection.controller.collect { c ->
                controller?.removeListener(listener)
                controller = c
                c?.addListener(listener)
                syncState()
            }
        }
        viewModelScope.launch {
            val c = connection.controller.first { it != null } ?: return@launch
            library.state.first { it.scanned }
            if (c.mediaItemCount > 0) return@launch
            val json = settingsStore.sessionJson.first()
            if (json.isBlank()) return@launch
            runCatching {
                val root = org.json.JSONObject(json)
                val arr = root.getJSONArray("q")
                val items = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    MediaItem.Builder()
                        .setMediaId(o.getString("m"))
                        .setUri(o.getString("u"))
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(o.optString("t"))
                                .setArtist(o.optString("a"))
                                .setAlbumTitle(o.optString("al"))
                                .apply {
                                    if (o.has("aw")) setArtworkUri(android.net.Uri.parse(o.getString("aw")))
                                }
                                .build()
                        )
                        .build()
                }
                if (items.isNotEmpty()) {
                    c.setMediaItems(items, root.optInt("i", 0), root.optLong("p", 0))
                    c.prepare()
                }
            }
        }
    }

    private fun saveSession() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        val q = org.json.JSONArray()
        for (i in 0 until c.mediaItemCount) {
            val mi = c.getMediaItemAt(i)
            q.put(
                org.json.JSONObject().apply {
                    put("m", mi.mediaId)
                    put("u", mi.localConfiguration?.uri?.toString() ?: mi.mediaId)
                    put("t", mi.mediaMetadata.title?.toString() ?: "")
                    put("a", mi.mediaMetadata.artist?.toString() ?: "")
                    put("al", mi.mediaMetadata.albumTitle?.toString() ?: "")
                    mi.mediaMetadata.artworkUri?.let { put("aw", it.toString()) }
                }
            )
        }
        val root = org.json.JSONObject()
            .put("i", c.currentMediaItemIndex)
            .put("p", c.currentPosition)
            .put("q", q)
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            settingsStore.saveSession(root.toString())
        }
    }

    private fun syncState() {
        val c = controller ?: return
        val item = c.currentMediaItem
        val song = library.song(item?.mediaId)
        if (item?.mediaId != lastMediaId) {
            lastMediaId = item?.mediaId
            lyricsMediaId = null
            _lyrics.value = emptyList()
            saveSession()
        }
        if (song != null && lyricsMediaId != song.mediaId) {
            lyricsMediaId = song.mediaId
            val target = song
            viewModelScope.launch {
                val lines = lyricsRepo.load(target)
                if (lyricsMediaId == target.mediaId) _lyrics.value = lines
            }
        }
        if (wasPlaying && !c.isPlaying) saveSession()
        wasPlaying = c.isPlaying
        val actualPlaying = c.isPlaying ||
            (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
        val now = android.os.SystemClock.elapsedRealtime()
        val displayedPlaying = if (now < shownPlayingUntil && actualPlaying != shownPlaying) {
            shownPlaying
        } else {
            shownPlayingUntil = 0L
            actualPlaying
        }
        val count = c.mediaItemCount
        if (queueDirty || cachedQueue.size != count) {
            cachedQueue = (0 until count).map { i ->
                val mi = c.getMediaItemAt(i)
                library.song(mi.mediaId)?.toTrack() ?: mi.toTrack()
            }
            queueDirty = false
        }
        _state.value = PlayerUiState(
            song = song,
            track = song?.toTrack() ?: item?.toTrack(),
            isPlaying = displayedPlaying,
            positionMs = c.currentPosition.coerceAtLeast(0),
            durationMs = c.duration.coerceAtLeast(0),
            shuffle = c.shuffleModeEnabled,
            repeatMode = c.repeatMode,
            queue = cachedQueue,
            currentIndex = c.currentMediaItemIndex,
        )
        manageTicker()
    }

    private fun manageTicker() {
        if (_state.value.isPlaying) {
            if (ticker?.isActive != true) {
                ticker = viewModelScope.launch {
                    while (isActive) {
                        delay(500)
                        tickCount++
                        if (tickCount % 30 == 0) saveSession()
                        controller?.let { c ->
                            _state.update {
                                it.copy(
                                    positionMs = c.currentPosition.coerceAtLeast(0),
                                    durationMs = c.duration.coerceAtLeast(0),
                                )
                            }
                        }
                    }
                }
            }
        } else {
            ticker?.cancel()
            ticker = null
        }
    }

    fun playSongs(
        songs: List<Song>,
        startIndex: Int = 0,
        includeDisliked: Boolean = false,
        sequential: Boolean = false,
    ) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val blocked = if (includeDisliked) emptySet() else playlistRepo.dislikedIds.first()
            playSongsNow(c, songs, startIndex, blocked, if (sequential) false else null)
        }
    }

    private fun playSongsNow(
        c: MediaController,
        songs: List<Song>,
        startIndex: Int,
        blocked: Set<String>,
        shuffle: Boolean?,
    ) {
        val kept = songs.filterIndexed { index, song -> index == startIndex || song.mediaId !in blocked }
        if (kept.isEmpty()) return
        val startId = songs.getOrNull(startIndex)?.mediaId
        val newIndex = kept.indexOfFirst { it.mediaId == startId }.coerceAtLeast(0)
        if (shuffle != null) {
            c.shuffleModeEnabled = shuffle
            if (shuffle) c.repeatMode = Player.REPEAT_MODE_OFF
        }
        queueDirty = true
        c.setMediaItems(kept.map { it.toMediaItem() }, newIndex, 0)
        c.prepare()
        c.playWhenReady = true
    }

    fun playSongsShuffled(songs: List<Song>) {
        val c = controller ?: return
        if (songs.isEmpty()) return
        viewModelScope.launch {
            val blocked = playlistRepo.dislikedIds.first()
            playSongsNow(c, songs, songs.indices.random(), blocked, shuffle = true)
        }
    }

    fun playMediaItems(items: List<MediaItem>, startIndex: Int = 0, shuffle: Boolean? = null) {
        val c = controller ?: return
        if (items.isEmpty()) return
        if (shuffle != null) {
            c.shuffleModeEnabled = shuffle
            if (shuffle) c.repeatMode = Player.REPEAT_MODE_OFF
        }
        queueDirty = true
        c.setMediaItems(items, startIndex, 0)
        c.prepare()
        c.playWhenReady = true
    }

    fun togglePlayPause() {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return
        // Follow the icon the user tapped. The controller can still report
        // "wants to play" after a pause or the end of a song, and play() is then a no-op.
        val next = !_state.value.isPlaying
        val generation = ++playGeneration
        shownPlaying = next
        shownPlayingUntil = android.os.SystemClock.elapsedRealtime() + 1_000
        _state.update { it.copy(isPlaying = next) }
        if (next) c.play() else c.pause()
        viewModelScope.launch {
            delay(1_000)
            if (generation != playGeneration) return@launch
            shownPlayingUntil = 0L
            syncState()
        }
    }

    fun next() {
        controller?.seekToNextMediaItem()
    }

    /** Take these items out of the queue. If one of them is playing, stop instead of jumping ahead. */
    fun dropFromQueue(mediaIds: Set<String>) {
        val c = controller ?: return
        if (mediaIds.isEmpty() || c.mediaItemCount == 0) return
        val items = (0 until c.mediaItemCount).map { c.getMediaItemAt(it) }
        val kept = items.filter { it.mediaId !in mediaIds }
        if (kept.size == items.size) return
        val current = c.currentMediaItem?.mediaId
        val keepPlaying = c.isPlaying && current !in mediaIds
        queueDirty = true
        if (kept.isEmpty()) {
            c.stop()
            c.clearMediaItems()
            return
        }
        val index = kept.indexOfFirst { it.mediaId == current }.coerceAtLeast(0)
        c.setMediaItems(kept, index, 0)
        c.prepare()
        c.playWhenReady = keepPlaying
    }

    fun previous() {
        val c = controller ?: return
        if (c.currentPosition > 3000) c.seekTo(0) else c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) {
        val c = controller ?: return
        val target = ms.coerceAtLeast(0)
        val index = c.currentMediaItemIndex
        if (index >= 0) c.seekTo(index, target) else c.seekTo(target)
        _state.update { it.copy(positionMs = target) }
    }

    fun toggleShuffle() {
        controller?.let {
            val on = !it.shuffleModeEnabled
            it.shuffleModeEnabled = on
            if (on) it.repeatMode = Player.REPEAT_MODE_OFF
        }
    }

    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
            if (it.repeatMode != Player.REPEAT_MODE_OFF) it.shuffleModeEnabled = false
        }
    }

    fun playNext(song: Song) {
        val c = controller ?: return
        queueDirty = true
        val idx = if (c.currentMediaItemIndex >= 0) c.currentMediaItemIndex + 1 else 0
        c.addMediaItem(idx, song.toMediaItem())
    }

    fun addToQueue(song: Song) {
        queueDirty = true
        controller?.addMediaItem(song.toMediaItem())
    }

    fun removeQueueItem(index: Int) {
        queueDirty = true
        controller?.removeMediaItem(index)
    }

    fun moveQueueItem(from: Int, to: Int) {
        queueDirty = true
        controller?.moveMediaItem(from, to)
    }

    fun playQueueItem(index: Int) {
        controller?.let {
            it.seekTo(index, 0)
            it.play()
        }
    }
}

val LocalPlayerViewModel = staticCompositionLocalOf<PlayerViewModel> {
    error("PlayerViewModel not provided")
}