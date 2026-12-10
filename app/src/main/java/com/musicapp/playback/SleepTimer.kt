package com.musicapp.playback

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SleepTimer(
    private val scope: CoroutineScope,
    private val onFade: (Float) -> Unit,
    private val onFinish: () -> Unit,
) {
    private var job: Job? = null
    private var endOfTrack = false
    private val _remainingMs = MutableStateFlow(0L)
    val remainingMs: StateFlow<Long> = _remainingMs.asStateFlow()

    fun start(minutes: Int) {
        cancel()
        job = scope.launch {
            val end = SystemClock.elapsedRealtime() + minutes * 60_000L
            while (isActive) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) break
                _remainingMs.value = left
                if (left <= 10_000) onFade(left / 10_000f)
                delay(500)
            }
            _remainingMs.value = 0
            onFinish()
            onFade(1f)
        }
    }

    fun startEndOfTrack() {
        cancel()
        endOfTrack = true
        _remainingMs.value = -1L
    }

    fun onTrackEnded() {
        if (endOfTrack) {
            endOfTrack = false
            _remainingMs.value = 0
            onFinish()
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        endOfTrack = false
        _remainingMs.value = 0
        onFade(1f)
    }
}