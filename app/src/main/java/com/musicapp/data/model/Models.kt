package com.musicapp.data.model

import android.content.ContentUris
import android.net.Uri
import android.provider.MediaStore
import java.io.File

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val album: String,
    val albumId: Long,
    val durationMs: Long,
    val track: Int,
    val year: Int,
    val path: String,
    val size: Long,
    val dateAdded: Long,
    val genre: String = "",
    val intro: String = "",
    val credits: String = "",
    val artistBio: String = "",
    val label: String = "",
    val copyright: String = "",
    val isrc: String = "",
    val source: String = "",
) {
    val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
    val mediaId: String get() = uri.toString()
    val folder: String get() = File(path).parent ?: ""
}

data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val songCount: Int,
    val year: Int,
    val firstSongId: Long,
)

data class Artist(
    val id: Long,
    val name: String,
    val albumCount: Int,
    val songCount: Int,
)

data class MusicFolder(
    val path: String,
    val name: String,
    val songCount: Int,
)

fun artistRouteId(name: String): Long = name.trim().lowercase().hashCode().toLong()

fun artistNames(raw: String): List<String> {
    val parts = raw.split(Regex("\\s*[/／]\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
    return parts.ifEmpty { listOf(if (raw.isBlank()) "未知艺人" else raw.trim()) }
}

fun genreName(raw: String): String = raw.trim().ifBlank { "未分类" }