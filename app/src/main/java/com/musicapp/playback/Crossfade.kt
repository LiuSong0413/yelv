package com.musicapp.playback

import android.os.SystemClock
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.musicapp.data.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Manual skip is immediate. Near the end of a track the current song fades out,
 * and the next song fades in from the beginning. A second player is not used,
 * so skipping cannot get stuck or jump several seconds into the next song.
 */
class CrossfadeController(
    private val main: ExoPlayer,
    private val scope: CoroutineScope,
    private val settingsStore: SettingsStore,
    private val allowFade: () -> Boolean,
) {
    private var fadeJob: Job? = null
    private var crossfadeMs = 0
    private var fadingOut = false

    fun start() {
        main.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val auto = reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                    reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT
                if (auto && crossfadeMs > 0 && allowFade()) {
                    fadeIn()
                } else if (fadingOut) {
                    fadingOut = false
                    if (allowFade()) main.volume = 1f
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // The last song fades to silence and then ends. Without a following
                // track nothing fades back in, so the next play press stays mute.
                if (playbackState == Player.STATE_ENDED) {
                    fadingOut = false
                    fadeJob?.cancel()
                    if (allowFade()) main.volume = 1f
                }
            }
        })
        scope.launch {
            settingsStore.settings.collect { crossfadeMs = it.crossfadeSec * 1000 }
        }
        scope.launch {
            settingsStore.settings.first()
            while (isActive) {
                val ms = crossfadeMs
                val duration = main.duration
                val remain = if (duration > 0 && duration != androidx.media3.common.C.TIME_UNSET) {
                    duration - main.currentPosition
                } else {
                    Long.MAX_VALUE
                }
                val nearEnd = ms > 0 && main.isPlaying && remain <= ms + 1_000
                if (!nearEnd && fadingOut && allowFade()) {
                    fadingOut = false
                    main.volume = 1f
                }
                if (nearEnd) tickFadeOut()
                delay(if (nearEnd) 50 else 400)
            }
        }
    }

    fun skipNext() {
        fadeJob?.cancel()
        fadingOut = false
        main.volume = 1f
        main.seekToNextMediaItem()
    }

    fun cancel() {
        fadeJob?.cancel()
        fadingOut = false
        if (allowFade()) main.volume = 1f
    }

    fun release() {
        cancel()
    }

    private fun tickFadeOut() {
        val ms = crossfadeMs
        if (ms <= 0 || !main.isPlaying || !allowFade()) {
            if (fadingOut) {
                fadingOut = false
                main.volume = 1f
            }
            return
        }
        val duration = main.duration
        if (duration <= 0 || duration == androidx.media3.common.C.TIME_UNSET || duration < ms * 2) return
        val remain = duration - main.currentPosition
        if (remain in 0..ms) {
            fadingOut = true
            main.volume = (remain.toFloat() / ms).coerceIn(0f, 1f)
        } else if (fadingOut) {
            fadingOut = false
            main.volume = 1f
        }
    }

    private fun fadeIn() {
        fadingOut = false
        fadeJob?.cancel()
        val ms = crossfadeMs.toLong().coerceAtLeast(1L)
        val started = SystemClock.elapsedRealtime()
        fadeJob = scope.launch {
            while (isActive) {
                val t = ((SystemClock.elapsedRealtime() - started).toFloat() / ms).coerceIn(0f, 1f)
                main.volume = t
                if (t >= 1f) break
                delay(40)
            }
            main.volume = 1f
        }
    }
}

class FadeAwarePlayer(
    raw: ExoPlayer,
    private val crossfade: CrossfadeController,
) : ForwardingPlayer(raw) {
    override fun seekToNext() = crossfade.skipNext()

    override fun seekToNextMediaItem() = crossfade.skipNext()

    override fun seekTo(positionMs: Long) {
        crossfade.cancel()
        super.seekTo(positionMs)
    }

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) {
        crossfade.cancel()
        super.seekTo(mediaItemIndex, positionMs)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) {
        crossfade.cancel()
        super.setMediaItems(mediaItems, resetPosition)
    }

    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) {
        crossfade.cancel()
        super.setMediaItems(mediaItems, startIndex, startPositionMs)
    }

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (!playWhenReady) crossfade.cancel()
        super.setPlayWhenReady(playWhenReady)
    }

    override fun pause() {
        crossfade.cancel()
        super.pause()
    }

    override fun play() {
        // Pause and natural end both leave playWhenReady set, or the fade at 0.
        // A plain play() then changes nothing the listener can see.
        crossfade.cancel()
        if (playbackState == Player.STATE_IDLE && mediaItemCount > 0) prepare()
        if (playbackState == Player.STATE_ENDED && mediaItemCount > 0) {
            seekTo(currentMediaItemIndex.coerceAtLeast(0), 0L)
        }
        val stuck = playWhenReady && !isPlaying &&
            playbackState != Player.STATE_BUFFERING &&
            playbackState != Player.STATE_IDLE &&
            playbackState != Player.STATE_ENDED
        if (stuck) super.setPlayWhenReady(false)
        super.play()
    }
}
