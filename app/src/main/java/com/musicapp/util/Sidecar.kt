package com.musicapp.util

import java.io.File

/**
 * The shared library keeps audio in music/ and its sidecars in sibling folders
 * (info/, lyrics/, covers/, artists/). Older copies sit right next to the audio,
 * so every lookup walks both shapes.
 */
object Sidecar {
    val imageExts = listOf("jpg", "jpeg", "png", "webp")

    const val MUSIC = "music"
    const val LYRICS = "lyrics"
    const val COVERS = "covers"
    const val ARTISTS = "artists"
    const val INFO = "info"
    const val PLAYLISTS = "playlists"

    fun roots(audioPath: String, sidecarDir: String = ""): List<File> {
        val out = LinkedHashSet<File>()
        File(audioPath).parentFile?.let { dir ->
            out += dir
            dir.parentFile?.let { out += it }
        }
        if (sidecarDir.isNotBlank()) {
            val dir = File(sidecarDir)
            out += dir
            dir.parentFile?.let { out += it }
        }
        return out.toList()
    }

    fun infoFile(audioPath: String, sidecarDir: String): File? {
        val base = File(audioPath).nameWithoutExtension
        return firstReadable(roots(audioPath, sidecarDir)) { root ->
            listOf(File(root, "$base.info.json"), File(root, "$INFO/$base.info.json"))
        }
    }

    fun lrcFile(audioPath: String, sidecarDir: String): File? {
        val base = File(audioPath).nameWithoutExtension
        return firstReadable(roots(audioPath, sidecarDir)) { root ->
            listOf(File(root, "$base.lrc"), File(root, "$LYRICS/$base.lrc"))
        }
    }

    /** `<song>.zh.lrc` holds the translation, cued to the original lines. */
    fun translationFile(audioPath: String, sidecarDir: String): File? {
        val base = File(audioPath).nameWithoutExtension
        return firstReadable(roots(audioPath, sidecarDir)) { root ->
            listOf(
                File(root, "$LYRICS/$base.zh.lrc"), File(root, "$base.zh.lrc"),
                File(root, "$LYRICS/$base.tr.lrc"), File(root, "$base.tr.lrc"),
            )
        }
    }

    fun coverFile(audioPath: String, sidecarDir: String): File? {
        val audio = File(audioPath)
        val base = audio.nameWithoutExtension
        firstReadable(roots(audioPath, sidecarDir)) { root ->
            imageExts.map { File(root, "$base.$it") } + imageExts.map { File(root, "$COVERS/$base.$it") }
        }?.let { return it }
        val dir = audio.parentFile ?: return null
        return firstReadable(listOf(dir)) {
            listOf("folder.jpg", "cover.jpg", "folder.png", "cover.png").map { name -> File(it, name) }
        }
    }

    private inline fun firstReadable(roots: List<File>, candidates: (File) -> List<File>): File? {
        for (root in roots) {
            for (file in candidates(root)) {
                if (file.isFile && file.canRead()) return file
            }
        }
        return null
    }
}