package com.musicapp

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.musicapp.ui.components.AlbumArtFetcher
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class MusicApplication : Application(), ImageLoaderFactory {
    @javax.inject.Inject lateinit var settingsStore: com.musicapp.data.prefs.SettingsStore

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components { add(AlbumArtFetcher.Factory(this@MusicApplication, settingsStore)) }
        .memoryCache {
            MemoryCache.Builder(this)
                .maxSizeBytes(32 * 1024 * 1024)
                .build()
        }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("album_art"))
                .maxSizeBytes(64L * 1024 * 1024)
                .build()
        }
        .crossfade(false)
        .build()
}