package com.musicapp.data.repo

import com.musicapp.data.media.MediaStoreScanner
import com.musicapp.data.model.Album
import com.musicapp.data.model.Artist
import com.musicapp.data.model.MusicFolder
import com.musicapp.data.model.Song
import com.musicapp.data.model.UNKNOWN_ALBUM
import com.musicapp.data.model.VARIOUS_ARTISTS
import com.musicapp.data.model.albumGroupKey
import com.musicapp.data.model.artistNames
import com.musicapp.data.model.artistRouteId
import com.musicapp.data.model.genreKey
import com.musicapp.data.model.genreName
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class LibraryState(
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val folders: List<MusicFolder> = emptyList(),
    val allFolders: List<MusicFolder> = emptyList(),
    val songByMediaId: Map<String, Song> = emptyMap(),
    val scanned: Boolean = false,
)

@Singleton
class MusicLibrary @Inject constructor(
    private val scanner: MediaStoreScanner,
    private val settingsStore: com.musicapp.data.prefs.SettingsStore,
    private val identities: IdentityStore,
    /** Deferred: SharedProfileSync needs this library's state, so the dependency loops back. */
    private val sharedSync: dagger.Lazy<com.musicapp.data.sync.SharedProfileSync>,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var scanGen = 0
    private val _state = MutableStateFlow(LibraryState())
    val state: StateFlow<LibraryState> = _state.asStateFlow()
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    fun refresh(minDurationMs: Long, minSizeBytes: Long, sortOrder: String, scanFolders: Set<String>) {
        val gen = ++scanGen
        val wanted = scanFolders.map(::normFolder).filter { it.isNotEmpty() }.toSet()
        scope.launch {
            _refreshing.value = true
            try {
            val start = android.os.SystemClock.elapsedRealtime()
            val sidecarDir = settingsStore.settings.first().sidecarDir
            val raw = scanner.scanSongs(minDurationMs, minSizeBytes, sortOrder)
            val allSongs = raw.map { mergeInfo(it, sidecarDir) }
            if (gen != scanGen) return@launch
            val songs = if (wanted.isEmpty()) allSongs else allSongs.filter { normFolder(it.folder) in wanted }
            val albums = buildAlbums(songs)
            val artists = buildArtists(songs)
            fun folderList(source: List<Song>) = source.groupBy { it.folder }.map { (path, list) ->
                MusicFolder(path, File(path).name.ifBlank { path }, list.size)
            }.sortedBy { it.name }
            val folders = folderList(songs)
            val allFolders = folderList(allSongs)
            if (gen != scanGen) return@launch
            _state.value = LibraryState(songs, albums, artists, folders, allFolders, songs.associateBy { it.mediaId }, true)
            identities.reconcile(raw)
            identities.purgeOrphans(scanner.allAudioIds(), songs.mapTo(HashSet()) { it.mediaId })
            // The path → media id map is now ready: merge the shared profile once (import → export).
            runCatching { sharedSync.get().onLibraryScanned() }
                .onFailure { android.util.Log.w("MusicLibrary", "shared profile sync", it) }
            android.util.Log.i("MusicLibrary", "scan ${songs.size} songs in ${android.os.SystemClock.elapsedRealtime() - start}ms")
            } finally {
                if (gen == scanGen) _refreshing.value = false
            }
        }
    }

    private fun normFolder(path: String) = path.trim().trimEnd('\\', '/')

    /**
     * Albums are grouped by [albumGroupKey] rather than MediaStore's albumId, so that
     * same-title releases stay apart and tracks spread across folders/albums merge cleanly.
     */
    private fun buildAlbums(songs: List<Song>): List<Album> =
        songs.groupBy { albumGroupKey(it) }.map { (groupKey, list) ->
            val ordered = list.sortedWith(compareBy({ it.track }, { it.title }))
            val first = ordered.first()
            val artist = albumArtistName(list)
            Album(
                id = groupKey.hashCode().toLong(),
                title = modeFirst(list.map { it.album }).ifBlank { UNKNOWN_ALBUM },
                artist = artist,
                artistId = artistRouteId(artist),
                songCount = list.size,
                year = list.maxOf { it.year },
                firstSongId = first.id,
                coverAlbumId = first.albumId,
                groupKey = groupKey,
            )
        }.sortedBy { it.title }

    /** Most frequent value; ties go to the value that appeared first. */
    private fun modeFirst(values: List<String>): String {
        val counts = LinkedHashMap<String, Int>()
        for (v in values) counts[v] = (counts[v] ?: 0) + 1
        return mostFrequentSpelling(counts)
    }

    /** Most frequent spelling; ties go to the spelling that appeared first (map iteration order). */
    private fun mostFrequentSpelling(spellings: Map<String, Int>): String {
        var best = ""
        var bestCount = 0
        for ((name, count) in spellings) {
            if (count > bestCount) {
                best = name
                bestCount = count
            }
        }
        return best
    }

    /**
     * Album artist: artists credited on more than half of the songs, most frequent first,
     * ties in first-appearance order. Falls back to "群星" when nobody has a majority.
     */
    private fun albumArtistName(list: List<Song>): String {
        if (list.isEmpty()) return VARIOUS_ARTISTS
        class Tally {
            var count = 0
            var firstIndex = Int.MAX_VALUE
            val spellings = LinkedHashMap<String, Int>()
        }
        val tallies = LinkedHashMap<String, Tally>()
        list.forEachIndexed { index, song ->
            for (name in artistNames(song.artist)) {
                val tally = tallies.getOrPut(name.lowercase()) { Tally() }
                tally.count++
                if (index < tally.firstIndex) tally.firstIndex = index
                tally.spellings[name] = (tally.spellings[name] ?: 0) + 1
            }
        }
        val majority = tallies.values
            .filter { it.count * 2 > list.size }
            .sortedWith(compareByDescending<Tally> { it.count }.thenBy { it.firstIndex })
            .map { mostFrequentSpelling(it.spellings) }
        return majority.joinToString(", ").ifBlank { VARIOUS_ARTISTS }
    }

    private fun buildArtists(songs: List<Song>): List<Artist> {
        val grouped = LinkedHashMap<String, MutableList<Pair<String, Song>>>()
        for (song in songs) {
            for (name in artistNames(song.artist)) {
                grouped.getOrPut(name.lowercase()) { mutableListOf() } += name to song
            }
        }
        return grouped.map { (_, pairs) ->
            val spellings = LinkedHashMap<String, Int>()
            for ((name, _) in pairs) spellings[name] = (spellings[name] ?: 0) + 1
            val display = mostFrequentSpelling(spellings)
            Artist(
                id = artistRouteId(display),
                name = display,
                albumCount = pairs.map { albumGroupKey(it.second) }.distinct().size,
                songCount = pairs.size,
            )
        }.sortedBy { it.name }
    }

    /** Album id for a song: its album group's id, or the MediaStore albumId if the album is absent. */
    fun albumIdForSong(song: Song): Long {
        val key = albumGroupKey(song)
        return _state.value.albums.find { it.groupKey == key }?.id ?: song.albumId
    }

    fun songsOfAlbum(albumId: Long): List<Song> {
        val state = _state.value
        val album = state.albums.find { it.id == albumId }
        val songs = if (album != null) {
            state.songs.filter { albumGroupKey(it) == album.groupKey }
        } else {
            // Unknown id (e.g. a stale route): keep the old MediaStore albumId lookup as fallback.
            state.songs.filter { it.albumId == albumId }
        }
        return songs.sortedWith(compareBy({ it.track }, { it.title }))
    }

    /** Albums the artist takes part in, ignoring name casing; library title order is preserved. */
    fun albumsOfArtist(artistId: Long): List<Album> {
        val state = _state.value
        val name = state.artists.find { it.id == artistId }?.name ?: return emptyList()
        val keys = state.songs.asSequence()
            .filter { song -> artistNames(song.artist).any { it.equals(name, ignoreCase = true) } }
            .map { albumGroupKey(it) }
            .toHashSet()
        return state.albums.filter { it.groupKey in keys }
    }

    fun songsOfArtist(artistId: Long): List<Song> {
        val name = _state.value.artists.find { it.id == artistId }?.name ?: return emptyList()
        return _state.value.songs.filter { song ->
            artistNames(song.artist).any { it.equals(name, ignoreCase = true) }
        }.sortedWith(compareBy({ it.album }, { it.track }, { it.title }))
    }

    fun songsInFolder(path: String): List<Song> =
        _state.value.songs.filter { it.folder == path }

    fun song(mediaId: String?): Song? = mediaId?.let { _state.value.songByMediaId[it] }

    fun genres(): List<MusicFolder> =
        _state.value.songs.groupBy { genreKey(it.genre) }.map { (_, list) ->
            val label = list.groupingBy { genreName(it.genre) }.eachCount().maxBy { it.value }.key
            MusicFolder(label, label, list.size)
        }.sortedBy { it.name }

    fun songsOfGenre(name: String): List<Song> =
        _state.value.songs.filter { genreKey(it.genre) == genreKey(name) }
            .sortedWith(compareBy({ it.artist }, { it.album }, { it.track }, { it.title }))

    private val infoCache = HashMap<String, Pair<Long, Song>>()

    private fun mergeInfo(s: Song, dir: String): Song {
        val named = fillFromFileName(s)
        val file = com.musicapp.util.Sidecar.infoFile(named.path, dir) ?: return named
        val modified = file.lastModified()
        val key = file.absolutePath + "|" + named.artist + "|" + named.title + "|" + named.album + "|" + named.year
        val cached = infoCache[key]
        if (cached != null && cached.first == modified) return cached.second
        val j = runCatching { org.json.JSONObject(file.readText()) }.getOrNull() ?: return named
        fun str(k: String): String = j.optString(k, "")
        val merged = named.copy(
            artist = if (unknownName(named.artist) && str("artist").isNotBlank()) str("artist") else named.artist,
            album = if (unknownName(named.album) && str("album").isNotBlank()) str("album") else named.album,
            year = if (named.year == 0 && j.optInt("year", 0) > 0) j.optInt("year") else named.year,
            genre = str("genre").ifBlank { named.genre },
            intro = str("intro"),
            credits = str("credits"),
            artistBio = str("artistBio"),
            label = str("label"),
            copyright = str("copyright"),
            isrc = str("isrc"),
            source = str("source"),
            albumGroup = str("albumGroup"),
        )
        infoCache[key] = modified to merged
        return merged
    }

    private fun fillFromFileName(s: Song): Song {
        val artistMissing = unknownName(s.artist)
        val titleMissing = unknownTitle(s.title, s.path)
        if (!artistMissing && !titleMissing) return s
        val name = File(s.path).nameWithoutExtension
        val parts = name.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        if (parts.size != 2) return s
        val artist = parts[0].trim().replace(Regex("\\s+_\\s+"), "、")
        val title = parts[1].trim()
        if (artist.isEmpty() || title.isEmpty()) return s
        val titleFromFile = titleMissing && (artistMissing || artist.equals(s.artist, ignoreCase = true))
        return s.copy(
            artist = if (artistMissing) artist else s.artist,
            title = if (titleFromFile) title else s.title,
        )
    }

    private fun unknownName(v: String): Boolean =
        v.isBlank() || v.equals("<unknown>", true) || v.equals("unknown", true) ||
            v == "未知艺人" || v == "未知专辑" || v.equals(com.musicapp.util.Sidecar.MUSIC, true)

    private fun unknownTitle(title: String, path: String): Boolean {
        if (title.isBlank() || title == "未知曲目" || title.equals("<unknown>", true) || title.equals("unknown", true)) {
            return true
        }
        return title.equals(File(path).nameWithoutExtension, true)
    }
}
