package com.musicapp.playback

import android.content.Intent
import android.os.Binder
import android.os.IBinder
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.ListenableFuture
import com.musicapp.R
import com.musicapp.data.repo.MusicLibrary
import com.musicapp.data.repo.PlaylistRepository
import com.musicapp.ui.player.toMediaItem
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class PlaybackService : MediaLibraryService() {
    @Inject lateinit var library: MusicLibrary

    @Inject lateinit var playlistRepo: PlaylistRepository

    @Inject lateinit var settingsStore: com.musicapp.data.prefs.SettingsStore

    private val btReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context, intent: android.content.Intent) {
            val connected = when (intent.action) {
                android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED ->
                    intent.getIntExtra(android.bluetooth.BluetoothAdapter.EXTRA_CONNECTION_STATE, -1) ==
                        android.bluetooth.BluetoothAdapter.STATE_CONNECTED
                android.media.AudioManager.ACTION_HEADSET_PLUG -> intent.getIntExtra("state", 0) == 1
                else -> false
            }
            if (!connected) return
            scope.launch {
                if (settingsStore.settings.first().autoResumeBt) {
                    val p = mediaSession?.player
                    if (p != null && p.mediaItemCount > 0 && !p.playWhenReady) p.play()
                }
            }
        }
    }

    private var mediaSession: MediaLibrarySession? = null
    private var listenJob: Job? = null
    private var listenMediaId: String? = null
    private var historyId = -1L
    private var listenGen = 0
    private var pendingListenMs = 0L
    private var lastListenMark = 0L
    private val dislikedIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private var skippingDisliked = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var rawPlayer: ExoPlayer? = null
    private var crossfade: CrossfadeController? = null
    val equalizerManager = EqualizerManager()
    lateinit var sleepTimer: SleepTimer
        private set

    private val waveProcessor = PlaybackWaveProcessor { _bars.value = it }
    private val _bars = MutableStateFlow(FloatArray(WAVE_BARS))
    val bars: StateFlow<FloatArray> = _bars.asStateFlow()

    fun setVisualizerEnabled(on: Boolean) {
        waveProcessor.listening = on
        if (!on) _bars.value = FloatArray(WAVE_BARS)
    }

    inner class LocalBinder : Binder() {
        val service: PlaybackService get() = this@PlaybackService
    }

    private val localBinder = LocalBinder()

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(ccAwareMediaSourceFactory())
            .setRenderersFactory(object : DefaultRenderersFactory(this) {
                override fun buildAudioSink(
                    context: android.content.Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink {
                    return DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(enableFloatOutput)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .setAudioProcessors(arrayOf(waveProcessor))
                        .build()
                }
            })
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        rawPlayer = player
        val fade = CrossfadeController(player, scope, settingsStore) {
            val left = if (::sleepTimer.isInitialized) sleepTimer.remainingMs.value else 0L
            left == 0L || left > 15_000L
        }
        crossfade = fade
        val sessionPlayer = FadeAwarePlayer(player, fade)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                equalizerManager.attach(audioSessionId)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying && player.audioSessionId != C.AUDIO_SESSION_ID_UNSET) {
                    equalizerManager.attach(player.audioSessionId)
                }
                if (isPlaying) ensureListen(player.currentMediaItem?.mediaId) else pauseListen()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) sleepTimer.onTrackEnded()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val blocked = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (!skippingDisliked && blocked && mediaItem?.mediaId in dislikedIds) {
                    skipDisliked(player)
                    if (!player.isPlaying) sleepTimer.onTrackEnded()
                    return
                }
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                ) {
                    sleepTimer.onTrackEnded()
                }
                onTrackChanged(player, mediaItem?.mediaId, reason)
            }
        })
        scope.launch {
            playlistRepo.dislikedIds.collect { ids ->
                dislikedIds.clear()
                dislikedIds.addAll(ids)
                val playing = rawPlayer ?: return@collect
                val current = playing.currentMediaItem?.mediaId
                if (current != null && current in dislikedIds && playing.isPlaying) {
                    skipDisliked(playing)
                }
            }
        }
        listenJob = scope.launch {
            while (isActive) {
                delay(1000)
                tickListen(player)
            }
        }
        mediaSession = MediaLibrarySession.Builder(this, sessionPlayer, LibraryCallback())
            .build()
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelName(R.string.playback_channel)
                .build()
        )
        sleepTimer = SleepTimer(
            scope = scope,
            onFade = { player.volume = it },
            onFinish = { player.pause() },
        )
        fade.start()
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            btReceiver,
            android.content.IntentFilter(android.bluetooth.BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED).apply {
                addAction(android.media.AudioManager.ACTION_HEADSET_PLUG)
            },
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        if (intent?.action == ACTION_LOCAL_BIND) return localBinder
        return super.onBind(intent)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        captureOpenListen()
        val row = historyId
        val leftover = pendingListenMs
        pendingListenMs = 0
        if (row > 0 && leftover > 0) {
            runBlocking(Dispatchers.IO) { playlistRepo.addListen(row, leftover) }
        }
        scope.cancel()
        runCatching { unregisterReceiver(btReceiver) }
        crossfade?.release()
        crossfade = null
        equalizerManager.release()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            LibraryResult.ofItem(browsable("root", "音乐"), params)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            val lib = library.state.first { it.scanned }
            val list: List<MediaItem> = when {
                parentId == "root" -> listOf(
                    browsable("songs", "歌曲"),
                    browsable("albums", "专辑"),
                    browsable("artists", "艺人"),
                    browsable("playlists", "歌单"),
                )
                parentId == "songs" -> lib.songs.map { it.toMediaItem() }
                parentId == "albums" -> lib.albums.map {
                    browsable("album:${it.id}", it.title, it.artist)
                }
                parentId.startsWith("album:") ->
                    library.songsOfAlbum(parentId.removePrefix("album:").toLong()).map { it.toMediaItem() }
                parentId == "artists" -> lib.artists.map {
                    browsable("artist:${it.id}", it.name)
                }
                parentId.startsWith("artist:") ->
                    library.songsOfArtist(parentId.removePrefix("artist:").toLong()).map { it.toMediaItem() }
                parentId == "playlists" -> {
                    val lists = playlistRepo.playlists.first()
                    listOf(browsable("favorites", "我喜欢的音乐")) +
                        lists.map { browsable("playlist:${it.id}", it.name) }
                }
                parentId == "favorites" ->
                    playlistRepo.favoriteSongs().first().map { it.toMediaItem() }
                parentId.startsWith("playlist:") ->
                    playlistRepo.playlistSongs(parentId.removePrefix("playlist:").toLong())
                        .first().map { it.toMediaItem() }
                else -> emptyList()
            }
            val from = (page * pageSize).coerceAtMost(list.size)
            val to = (from + pageSize).coerceAtMost(list.size)
            LibraryResult.ofItemList(ImmutableList.copyOf(list.subList(from, to)), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            val lib = library.state.first { it.scanned }
            LibraryResult.ofItem(
                lib.songByMediaId[mediaId]?.toMediaItem() ?: browsable(mediaId, mediaId),
                null,
            )
        }
    }

    private fun ccAwareMediaSourceFactory(): DefaultMediaSourceFactory {
        val http = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true)
        val resolving = DataSource.Factory {
            ResolvingDataSource(http.createDataSource()) { spec ->
                val host = spec.uri.host.orEmpty()
                if (host == "ccmixter.org" || host.endsWith(".ccmixter.org")) {
                    spec.withAdditionalHeaders(mapOf("Referer" to "https://ccmixter.org/"))
                } else {
                    spec
                }
            }
        }
        return DefaultMediaSourceFactory(DefaultDataSource.Factory(this, resolving))
    }

    private fun skipDisliked(player: Player) {
        if (skippingDisliked) return
        skippingDisliked = true
        try {
            var guard = 0
            while (player.currentMediaItem?.mediaId in dislikedIds && guard++ < player.mediaItemCount) {
                if (!player.hasNextMediaItem()) {
                    player.pause()
                    return
                }
                player.seekToNextMediaItem()
            }
            if (player.playbackState != Player.STATE_IDLE) player.play()
        } finally {
            skippingDisliked = false
        }
    }

    private fun onTrackChanged(player: Player, mediaId: String?, reason: Int) {
        val sameSong = mediaId != null && mediaId == listenMediaId && historyId > 0
        val queueEdit = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED &&
            sameSong && player.currentPosition > 1_500
        if (queueEdit) return
        finishListen()
        listenMediaId = mediaId
        if (player.isPlaying) ensureListen(mediaId)
    }

    private fun ensureListen(mediaId: String?) {
        if (mediaId.isNullOrBlank() || historyId >= 0) return
        historyId = 0
        val gen = listenGen
        scope.launch {
            val id = playlistRepo.recordPlay(mediaId)
            if (gen == listenGen && listenMediaId == mediaId) {
                historyId = id
                flushListen()
            }
        }
    }

    private fun pauseListen() {
        captureOpenListen()
        flushListen()
    }

    private fun finishListen() {
        captureOpenListen()
        flushListen()
        listenGen++
        historyId = -1
        pendingListenMs = 0
        lastListenMark = 0
    }

    private fun captureOpenListen() {
        if (lastListenMark == 0L) return
        val delta = SystemClock.elapsedRealtime() - lastListenMark
        lastListenMark = 0
        if (delta in 1..2_500) pendingListenMs += delta
    }

    private fun tickListen(player: Player) {
        if (!player.isPlaying) {
            lastListenMark = 0
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (lastListenMark == 0L) {
            lastListenMark = now
            return
        }
        val delta = now - lastListenMark
        lastListenMark = now
        if (delta in 1..2_500) pendingListenMs += delta
        if (pendingListenMs >= 4_000) flushListen()
    }

    private fun flushListen() {
        val id = historyId
        val delta = pendingListenMs
        if (delta <= 0 || id <= 0) return
        pendingListenMs = 0
        scope.launch { playlistRepo.addListen(id, delta) }
    }

    private fun browsable(id: String, title: String, subtitle: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()

    companion object {
        const val ACTION_LOCAL_BIND = "com.musicapp.LOCAL_BIND"
    }
}

const val WAVE_BARS = 36