package com.musicapp.data.media

import android.content.Context
import android.os.Build
import android.provider.MediaStore
import com.musicapp.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreScanner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Every music row id, ignoring the duration/size filters: used to spot orphan user data. */
    fun allAudioIds(): Set<String> {
        val ids = HashSet<String>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID),
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null,
        )?.use { c ->
            val col = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            while (c.moveToNext()) {
                ids += android.content.ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, c.getLong(col)).toString()
            }
        }
        return ids
    }

    fun scanSongs(minDurationMs: Long, minSizeBytes: Long, sortOrder: String): List<Song> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DATE_ADDED,
        ) + if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            arrayOf(MediaStore.Audio.Media.GENRE)
        } else {
            emptyArray<String>()
        }
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} >= ? AND ${MediaStore.Audio.Media.SIZE} >= ?"
        val args = arrayOf(minDurationMs.toString(), minSizeBytes.toString())
        val order = when (sortOrder) {
            "artist" -> "${MediaStore.Audio.Media.ARTIST_KEY} ASC, ${MediaStore.Audio.Media.TITLE_KEY} ASC"
            "album" -> "${MediaStore.Audio.Media.ALBUM_KEY} ASC, ${MediaStore.Audio.Media.TRACK} ASC"
            "dateAdded" -> "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            else -> "${MediaStore.Audio.Media.TITLE_KEY} ASC"
        }
        val songs = ArrayList<Song>()
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, projection, selection, args, order,
        )?.use { c ->
            val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val artistIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID)
            val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val durationCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val trackCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val yearCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val addedCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val genreCol = c.getColumnIndex(MediaStore.Audio.Media.GENRE)
            while (c.moveToNext()) {
                val rawTrack = c.getInt(trackCol)
                songs += Song(
                    id = c.getLong(idCol),
                    title = c.getString(titleCol) ?: "未知曲目",
                    artist = c.getString(artistCol) ?: "未知艺人",
                    artistId = c.getLong(artistIdCol),
                    album = c.getString(albumCol) ?: "未知专辑",
                    albumId = c.getLong(albumIdCol),
                    durationMs = c.getLong(durationCol),
                    track = if (rawTrack > 0) rawTrack % 1000 else rawTrack,
                    year = c.getInt(yearCol),
                    path = c.getString(dataCol) ?: "",
                    size = c.getLong(sizeCol),
                    dateAdded = c.getLong(addedCol),
                    genre = if (genreCol >= 0) c.getString(genreCol) ?: "" else "",
                )
            }
        }
        return songs
    }
}