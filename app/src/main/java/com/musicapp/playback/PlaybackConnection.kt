package com.musicapp.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.concurrent.futures.await
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.musicapp.data.prefs.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackConnection @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _controller = MutableStateFlow<MediaController?>(null)
    val controller: StateFlow<MediaController?> = _controller.asStateFlow()
    private val _binder = MutableStateFlow<PlaybackService.LocalBinder?>(null)
    val binder: StateFlow<PlaybackService.LocalBinder?> = _binder.asStateFlow()

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            _binder.value = service as PlaybackService.LocalBinder
        }

        override fun onServiceDisconnected(name: ComponentName) {
            _binder.value = null
        }
    }

    init {
        scope.launch {
            val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
            val controller = MediaController.Builder(context, token).buildAsync().await()
            _controller.value = controller
            context.bindService(
                Intent(context, PlaybackService::class.java).setAction(PlaybackService.ACTION_LOCAL_BIND),
                serviceConnection,
                Context.BIND_AUTO_CREATE,
            )
        }
        scope.launch {
            var wasAvailable = false
            @OptIn(ExperimentalCoroutinesApi::class)
            binder.flatMapLatest { b ->
                b?.service?.equalizerManager?.state ?: flowOf(EqState())
            }.collect { eq ->
                if (eq.available && !wasAvailable) {
                    wasAvailable = true
                    val b = _binder.value ?: return@collect
                    val s = settingsStore.settings.first()
                    b.service.equalizerManager.restore(s.eqEnabled, s.eqPreset, s.eqBands, s.bassStrength)
                } else if (!eq.available) {
                    wasAvailable = false
                }
            }
        }
    }
}