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
    /** Sidecar albumGroup: distinguishes same-title releases (e.g. two "Orion" singles). */
    val albumGroup: String = "",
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
    /** MediaStore albumId of the representative song, used for MediaStore album-art fallback. */
    val coverAlbumId: Long = -1L,
    /** albumGroupKey() shared by every song in this album. */
    val groupKey: String = "",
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

const val UNKNOWN_ARTIST = "未知艺人"
const val UNKNOWN_ALBUM = "未知专辑"
const val VARIOUS_ARTISTS = "群星"

/** Real artist names containing separators (`&`, `,`, `/`) that must survive multi-artist splitting. */
private val protectedArtistNames = listOf(
    "Above & Beyond",
    "Dok & Martin",
    "King Gizzard & The Lizard Wizard",
    "Earth, Wind & Fire",
    "Tyler, The Creator",
    "Simon & Garfunkel",
    "R!N/Gemie",
)

/** Whitespace matched by C#/.NET `\s`: ASCII plus common Unicode spaces (e.g. U+3000, U+00A0). */
private const val WS = "\\s\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000"

/**
 * Multi-artist separators:
 * - `/ ／ 、 , ， & ×` split with or without surrounding spaces;
 * - `_ x X feat. ft. featuring with vs.` split only between spaces, so names such as
 *   "i_o", "X Ambassadors", "Charli XCX" or "With Confidence" stay intact.
 */
private val artistSeparator = Regex(
    "[$WS]*(?:[/／、,，&×])[$WS]*|[$WS]+(?:featuring|feat\\.?|ft\\.?|with|vs\\.?|[xX_])[$WS]+",
    RegexOption.IGNORE_CASE,
)

private val artistPlaceholder = Regex("\\uE000(\\d+)\\uE001")

/** Trailing explicit markers: (Explicit), （Explicit）, [Explicit], 【Explicit】 (one or more). */
private val trailingExplicit = Regex(
    "(?:[$WS]*[（(\\[【][$WS]*explicit[$WS]*[)）\\]】])+[$WS]*\$",
    RegexOption.IGNORE_CASE,
)

private val repeatedSpaces = Regex("[$WS]+")

private fun String.trimWs(): String = trim { it.isWhitespace() }

fun artistNames(raw: String): List<String> {
    if (raw.isBlank()) return listOf(UNKNOWN_ARTIST)
    // Shield band names that contain `&` or `,` behind placeholders before splitting.
    var text = raw
    val protected = ArrayList<String>()
    for (name in protectedArtistNames) {
        text = Regex(Regex.escape(name), RegexOption.IGNORE_CASE).replace(text) { match ->
            val token = "\uE000${protected.size}\uE001"
            protected += match.value
            token
        }
    }
    val seen = LinkedHashMap<String, String>()
    for (part in text.split(artistSeparator)) {
        val restored = artistPlaceholder.replace(part) { match ->
            val index = match.groupValues[1].toIntOrNull() ?: -1
            protected.getOrNull(index) ?: match.value
        }
        val name = restored.trimWs()
        if (name.isNotEmpty()) seen.putIfAbsent(name.lowercase(), name)
    }
    return seen.values.toList().ifEmpty { listOf(UNKNOWN_ARTIST) }
}

/** Album title normalized for grouping: no trailing explicit markers, collapsed spaces, lowercase. */
fun albumTitleKey(raw: String): String =
    raw.trimWs()
        .replace(trailingExplicit, "")
        .replace(repeatedSpaces, " ")
        .trimWs()
        .lowercase()

/**
 * Album identity: an explicit sidecar albumGroup wins (so two "Orion" singles can stay apart);
 * otherwise fall back to the normalized album title. Missing titles map to "未知专辑".
 */
fun albumGroupKey(song: Song): String {
    val group = song.albumGroup.trimWs()
    if (group.isNotEmpty()) return "g:" + group.lowercase()
    return "t:" + albumTitleKey(song.album).ifBlank { UNKNOWN_ALBUM }
}

fun genreName(raw: String): String = raw.trim().ifBlank { "未分类" }

fun genreKey(raw: String): String = genreName(raw).lowercase()
