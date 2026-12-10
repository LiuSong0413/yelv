package com.musicapp.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.musicapp.data.prefs.Settings
import com.musicapp.data.prefs.SettingsStore
import com.musicapp.data.repo.MusicLibrary
import com.musicapp.data.repo.PlaylistRepository
import com.musicapp.playback.PlaybackConnection
import com.musicapp.ui.components.hasAudioPermission
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    val library: MusicLibrary,
    val playlistRepo: PlaylistRepository,
    val settingsStore: SettingsStore,
    private val connection: PlaybackConnection,
) : ViewModel() {
    val libraryState = library.state
    val settings: StateFlow<Settings> = settingsStore.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())
    private var libraryWatch: Job? = null
    private val libraryObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleRescan()
        }
    }

    init {
        context.contentResolver.registerContentObserver(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            true,
            libraryObserver,
        )
        viewModelScope.launch {
            settingsStore.settings
                .distinctUntilChangedBy { listOf(it.minDurationSec, it.minSizeKb, it.sortOrder, it.scanFolders.sorted()) }
                .collect { s ->
                    if (hasAudioPermission(context)) {
                        library.refresh(s.minDurationSec * 1000L, s.minSizeKb * 1024L, s.sortOrder, s.scanFolders)
                    }
                }
        }
    }

    private fun scheduleRescan() {
        libraryWatch?.cancel()
        libraryWatch = viewModelScope.launch {
            delay(700)
            rescan()
        }
    }

    override fun onCleared() {
        context.contentResolver.unregisterContentObserver(libraryObserver)
        super.onCleared()
    }

    fun rescan() {
        val s = settings.value
        if (hasAudioPermission(context)) {
            library.refresh(s.minDurationSec * 1000L, s.minSizeKb * 1024L, s.sortOrder, s.scanFolders)
        }
    }

    fun saveEq(enabled: Boolean, preset: Int, bands: List<Int>, bass: Int) {
        viewModelScope.launch { settingsStore.setEq(enabled, preset, bands, bass) }
    }
}