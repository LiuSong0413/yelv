package com.musicapp.util

import android.os.Environment
import java.io.File

/**
 * The one shared library both the PC and the phone sync from, so downloads land
 * beside the user's own files instead of a per-source folder.
 */
object LibraryPaths {
    const val ROOT = "MusicFile"
    const val MUSIC = "music"
    const val PLAYLISTS = "playlists"

    val rootDir: File
        get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), ROOT)

    /** Subpath below DIRECTORY_MUSIC, which is what DownloadManager accepts. */
    fun musicSubPath(name: String): String = "$ROOT/$MUSIC/${sanitize(name)}"

    fun playlistsDir(): File = File(rootDir, PLAYLISTS).apply { mkdirs() }

    fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\n\\r]"), "_").trim().trimEnd('.').ifBlank { "track" }.take(140)
}