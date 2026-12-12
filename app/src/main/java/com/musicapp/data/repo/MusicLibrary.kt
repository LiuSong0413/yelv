package com.musicapp.data.repo

import com.musicapp.data.media.MediaStoreScanner
import com.musicapp.data.model.Album
import com.musicapp.data.model.Artist
import com.musicapp.data.model.MusicFolder
import com.musicapp.data.model.Song
import com.musicapp.data.model.artistNames
import com.musicapp.data.model.artistRouteId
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
            val albums = songs.groupBy { it.albumId }.map { (id, list) ->
                Album(id, list[0].album, list[0].artist, list[0].artistId, list.size, list.maxOf { it.year }, list[0].id)
            }.sortedBy { it.title }
            val artists = songs.flatMap { song -> artistNames(song.artist).map { name -> name to song } }
                .groupBy { it.first.lowercase() }
                .map { (_, pairs) ->
                    val name = pairs.first().first
                    val list = pairs.map { it.second }
                    Artist(
                        artistRouteId(name),
                        name,
                        list.map { it.albumId }.distinct().size,
                        list.size,
                    )
                }.sortedBy { it.name }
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

    fun songsOfAlbum(albumId: Long): List<Song> =
        _state.value.songs.filter { it.albumId == albumId }.sortedWith(compareBy({ it.track }, { it.title }))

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
        _state.value.songs.groupBy { genreName(it.genre) }.map { (name, list) ->
            MusicFolder(name, name, list.size)
        }.sortedBy { it.name }

    fun songsOfGenre(name: String): List<Song> =
        _state.value.songs.filter { genreName(it.genre) == name }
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
        val artist = parts[0].trim()
        val title = parts[1].trim()
        if (artist.isEmpty() || title.isEmpty()) return s
        return s.copy(
            artist = if (artistMissing) artist else s.artist,
            title = if (titleMissing) title else s.title,
        )
    }

    private fun unknownName(v: String): Boolean =
        v.isBlank() || v.equals("<unknown>", true) || v.equals("unknown", true) ||
            v == "未知艺人" || v.equals(com.musicapp.util.Sidecar.MUSIC, true)

    private fun unknownTitle(title: String, path: String): Boolean {
        if (title.isBlank() || title == "未知曲目" || title.equals("<unknown>", true) || title.equals("unknown", true)) {
            return true
        }
        return title.equals(File(path).nameWithoutExtension, true)
    }
}