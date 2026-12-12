package com.musicapp.data.sync

import android.os.SystemClock
import android.util.Log
import com.musicapp.data.local.AppDatabase
import com.musicapp.data.local.DislikeEntity
import com.musicapp.data.local.FavoriteEntity
import com.musicapp.data.local.PlayHistoryEntity
import com.musicapp.data.local.PlaylistEntity
import com.musicapp.data.local.PlaylistSongRef
import com.musicapp.data.local.SyncTombstoneEntity
import com.musicapp.data.prefs.Settings
import com.musicapp.data.prefs.SettingsStore
import com.musicapp.data.repo.LibraryState
import com.musicapp.data.repo.MusicLibrary
import com.musicapp.util.LibraryPaths
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads and writes `MusicFile/user/<user>/profile.json` and keeps Room/DataStore in step with it.
 *
 * Wire-up (see docs/sync.md):
 * - every user-data write in [com.musicapp.data.repo.PlaylistRepository] calls [requestExport]
 *   (or [requestPlaybackExport] for high-frequency listen-time updates) and the write happens
 *   after a short debounce;
 * - a scan finishing calls [onLibraryScanned], which merges once (import → export) with the
 *   song key mapping available;
 * - a 10 s poll notices local setting changes (setters are not wrapped one by one) and files that
 *   the PC side rewrote, then merges again.
 *
 * Song keys are paths relative to [LibraryPaths.rootDir] with `/` separators. Songs outside that
 * root cannot be represented in the shared file, so they keep their local records only.
 */
@Singleton
class SharedProfileSync @Inject constructor(
    private val db: AppDatabase,
    private val library: MusicLibrary,
    private val settingsStore: SettingsStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val syncMutex = Mutex()
    private val loadMutex = Mutex()

    @Volatile private var syncJob: Job? = null
    @Volatile private var pendingTarget = 0L
    @Volatile private var running = false
    @Volatile private var dirty = false

    private var loaded = false
    private var settingSnapshot: Settings? = null
    private var settingTimes = LinkedHashMap<String, Long>()
    private var searchSnapshot: List<Pair<String, Long>> = emptyList()
    private var lastSignature: String? = null
    private var lastUserDir: String? = null

    private var mapFor: LibraryState? = null
    private var keyToMedia: Map<String, String> = emptyMap()
    private var mediaToKey: Map<String, String> = emptyMap()

    private val rootPrefix: String by lazy {
        LibraryPaths.rootDir.absolutePath.replace('\\', '/').trimEnd('/') + "/"
    }

    init {
        scope.launch { pollLoop() }
    }

    // ---- hooks used by the rest of the app ------------------------------------------------

    /** Export local user data to the shared file after the write debounce. */
    fun requestExport() = requestSync(EXPORT_DELAY_MS)

    /**
     * Playback touches recent plays / listen time every few seconds. A longer debounce keeps the
     * file from being rewritten constantly while still flushing during a listening session.
     */
    fun requestPlaybackExport() = requestSync(PLAYBACK_EXPORT_MS)

    /** A scan finished: import what other devices wrote, then export in one merge. */
    fun onLibraryScanned() = requestSync(0L)

    /** Shared-file key (relative path under the shared root) for a local song. */
    fun songKey(mediaId: String): String? {
        refreshKeyMap()
        return mediaToKey[mediaId]
    }

    /** Local media id currently mapping to a shared key, or null when the song is not here. */
    fun mediaIdForKey(key: String): String? {
        refreshKeyMap()
        return keyToMedia[key]
    }

    /** Favourite added/removed; removals leave a tombstone so the deletion reaches the PC. */
    suspend fun onFavoriteChanged(mediaId: String, favorite: Boolean, at: Long) {
        val key = songKey(mediaId)
        if (key != null) {
            if (favorite) db.syncTombstoneDao().remove(KIND_FAVORITE, key)
            else db.syncTombstoneDao().put(SyncTombstoneEntity(KIND_FAVORITE, key, at))
        }
        requestExport()
    }

    /** Dislike added/removed; removals leave a tombstone for the same reason. */
    suspend fun onDislikeChanged(mediaId: String, disliked: Boolean, at: Long) {
        val key = songKey(mediaId)
        if (key != null) {
            if (disliked) db.syncTombstoneDao().remove(KIND_DISLIKE, key)
            else db.syncTombstoneDao().put(SyncTombstoneEntity(KIND_DISLIKE, key, at))
        }
        requestExport()
    }

    /** A playlist row was deleted locally: remember its sync id so the deletion propagates. */
    suspend fun onPlaylistDeleted(syncId: String, at: Long) {
        if (syncId.isNotBlank()) {
            db.syncTombstoneDao().put(SyncTombstoneEntity(KIND_PLAYLIST, syncId, at))
        }
        requestExport()
    }

    // ---- scheduling -----------------------------------------------------------------------

    private fun requestSync(delayMs: Long) {
        dirty = true
        val target = SystemClock.elapsedRealtime() + delayMs
        val job = syncJob
        if (job != null && job.isActive) {
            // A sync that is already running will loop again because `dirty` is set.
            if (running) return
            val pending = pendingTarget
            if (pending <= 0L || pending <= target) return
            job.cancel()
            syncJob = null
        }
        pendingTarget = target
        syncJob = scope.launch {
            try {
                val wait = pendingTarget - SystemClock.elapsedRealtime()
                if (wait > 0L) delay(wait)
                while (isActive) {
                    dirty = false
                    running = true
                    pendingTarget = 0L
                    try {
                        syncMutex.withLock { runSync() }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        Log.w(TAG, "shared profile sync failed", t)
                    } finally {
                        running = false
                    }
                    if (!dirty) break
                }
            } catch (c: CancellationException) {
                throw c
            }
        }
    }

    private suspend fun pollLoop() {
        while (true) {
            runCatching { ensureLoaded() }
            delay(POLL_INTERVAL_MS)
            runCatching { pollOnce() }.onFailure { Log.w(TAG, "shared profile poll failed", it) }
        }
    }

    private suspend fun pollOnce() {
        ensureLoaded()
        val current = settingsStore.settings.first()
        val snapshot = settingSnapshot
        // Detection only; the merge itself records the change under the sync lock.
        val settingsChanged = snapshot != null && !sameSyncedSettings(snapshot, current)
        val search = settingsStore.searchHistoryEntries()
        val searchChanged = search != searchSnapshot
        val userDir = userDirName(current.userId)
        val file = profileFile(userDir)
        if (settingsChanged || searchChanged || userDir != lastUserDir || lastSignature != signature(file)) {
            requestSync(EXPORT_DELAY_MS)
        }
    }

    private fun sameSyncedSettings(a: Settings, b: Settings): Boolean {
        if (a == b) return true
        return SharedProfile.SYNCED_SETTINGS.all { name ->
            val left = settingValueOf(name, a) ?: return@all true
            val right = settingValueOf(name, b) ?: return@all true
            left == right
        }
    }

    // ---- one merge ------------------------------------------------------------------------

    private suspend fun runSync() {
        ensureLoaded()
        refreshKeyMap()
        // Without a scan there is no key → media id mapping; writing then would wipe the shared
        // favourites/history of the other end with empty local data.
        if (!library.state.value.scanned) return

        val settings = settingsStore.settings.first()
        detectLocalSettings(settings)
        val userDir = userDirName(settings.userId)
        val file = profileFile(userDir)

        val remote = readProfile(file)
        val search = settingsStore.searchHistoryEntries()
        if (search != searchSnapshot) searchSnapshot = search
        val local = buildLocalSnapshot(settings, search)
        val merged = SharedProfile.merge(remote ?: SharedProfile(), local.toProfile())
        applyRemote(merged, local, settings)

        val normalizedRemote = remote?.let { SharedProfile.merge(it, it) }
        val changed = normalizedRemote == null || merged != normalizedRemote
        if (changed && !(normalizedRemote == null && merged.isEmpty())) {
            runCatching { writeProfile(file, merged) }
                .onFailure { Log.w(TAG, "writing ${file.absolutePath} failed", it) }
        }
        lastSignature = signature(file)
        lastUserDir = userDir

        // A setting/search change that landed while this merge was running is exported by the
        // next loop iteration instead of waiting for the 10 s poll.
        val after = settingsStore.settings.first()
        if (detectLocalSettings(after)) dirty = true
        val afterSearch = settingsStore.searchHistoryEntries()
        if (afterSearch != searchSnapshot) {
            searchSnapshot = afterSearch
            dirty = true
        }
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            settingTimes = LinkedHashMap(settingsStore.settingTimes())
            settingSnapshot = settingsStore.settings.first()
            searchSnapshot = settingsStore.searchHistoryEntries()
            loaded = true
        }
    }

    // ---- local snapshot -------------------------------------------------------------------

    private class LocalSnapshot(val settings: Settings) {
        val favoriteRows = LinkedHashMap<String, FavoriteEntity>()
        val favoriteTombs = LinkedHashMap<String, Long>()
        val dislikeRows = LinkedHashMap<String, DislikeEntity>()
        val dislikeTombs = LinkedHashMap<String, Long>()
        val historyRows = LinkedHashMap<String, PlayHistoryEntity>()
        val historyEntries = LinkedHashMap<String, HistoryEntry>()
        val playlistRows = LinkedHashMap<String, PlaylistEntity>()
        val playlistRefs = LinkedHashMap<String, List<PlaylistSongRef>>()
        val playlistTombs = LinkedHashMap<String, Long>()
        var favoriteView: Map<String, FlagEntry> = emptyMap()
        var dislikeView: Map<String, FlagEntry> = emptyMap()
        var recentView: Map<String, RecentEntry> = emptyMap()
        var playlistView: Map<String, PlaylistEntry> = emptyMap()
        val settingEntries = LinkedHashMap<String, SettingEntry>()
        var search: List<SearchEntry> = emptyList()

        fun toProfile(): SharedProfile = SharedProfile(
            favorites = favoriteView.values.sortedBy { it.key },
            dislikes = dislikeView.values.sortedBy { it.key },
            recent = recentView.values.sortedBy { it.key },
            history = historyEntries.values.sortedBy { it.id },
            playlists = playlistView.values.sortedBy { it.id },
            settings = settingEntries,
            searchHistory = search,
        )
    }

    private suspend fun buildLocalSnapshot(settings: Settings, search: List<Pair<String, Long>>): LocalSnapshot {
        val snap = LocalSnapshot(settings)

        // Favourites / dislikes, plus their tombstones.
        for (row in db.favoriteDao().getAll()) mediaToKey[row.mediaId]?.let { snap.favoriteRows[it] = row }
        for (t in db.syncTombstoneDao().byKind(KIND_FAVORITE)) snap.favoriteTombs[t.key] = t.at
        for (row in db.dislikeDao().getAll()) mediaToKey[row.mediaId]?.let { snap.dislikeRows[it] = row }
        for (t in db.syncTombstoneDao().byKind(KIND_DISLIKE)) snap.dislikeTombs[t.key] = t.at
        snap.favoriteView = flagView(snap.favoriteRows.map { (k, r) -> FlagEntry(k, true, r.addedAt) }, snap.favoriteTombs)
        snap.dislikeView = flagView(snap.dislikeRows.map { (k, r) -> FlagEntry(k, true, r.addedAt) }, snap.dislikeTombs)

        // Recent plays.
        val recent = LinkedHashMap<String, RecentEntry>()
        for (row in db.recentPlayDao().getAll()) {
            val key = mediaToKey[row.mediaId] ?: continue
            recent[key] = RecentEntry(key, row.playedAt, row.playCount)
        }
        snap.recentView = recent

        // Listen history: each local row needs a stable shared id, generated once and stored.
        for (row in db.playHistoryDao().getAll()) {
            val key = mediaToKey[row.mediaId] ?: continue
            var effective = row
            if (effective.syncId.isBlank()) {
                var id = newHistoryId(effective.playedAt)
                while (snap.historyEntries.containsKey(id)) id = newHistoryId(effective.playedAt)
                db.playHistoryDao().setSyncId(effective.id, id)
                effective = effective.copy(syncId = id)
            }
            snap.historyRows[effective.syncId] = effective
            snap.historyEntries[effective.syncId] = HistoryEntry(
                effective.syncId, key, effective.playedAt, effective.listenMs,
            )
        }

        // Playlists with their songs; songs outside the shared root are silently skipped.
        val playlistEntries = LinkedHashMap<String, PlaylistEntry>()
        for (row in db.playlistDao().getAll()) {
            var playlistRow = row
            if (playlistRow.syncId.isBlank()) {
                val id = UUID.randomUUID().toString()
                db.playlistDao().setSyncId(playlistRow.id, id)
                playlistRow = playlistRow.copy(syncId = id)
            }
            val refs = db.playlistDao().getSongs(playlistRow.id)
            val songs = refs.mapNotNull { ref ->
                mediaToKey[ref.mediaId]?.let { PlaylistSongEntry(it, ref.addedAt) }
            }
            playlistEntries[playlistRow.syncId] = PlaylistEntry(
                id = playlistRow.syncId,
                name = playlistRow.name,
                createdAt = playlistRow.createdAt,
                updatedAt = playlistRow.updatedAt,
                deleted = false,
                songs = songs,
            )
            snap.playlistRows[playlistRow.syncId] = playlistRow
            snap.playlistRefs[playlistRow.syncId] = refs
        }
        for (t in db.syncTombstoneDao().byKind(KIND_PLAYLIST)) snap.playlistTombs[t.key] = t.at
        val tombPlaylists = snap.playlistTombs.map { (id, at) ->
            PlaylistEntry(id, "", 0L, at, true, emptyList())
        }
        snap.playlistView = SharedProfile.mergePlaylists(tombPlaylists, playlistEntries.values.toList())
            .associateBy { it.id }

        // Settings: only fields that were actually changed locally carry a timestamp.
        for (name in SharedProfile.SYNCED_SETTINGS) {
            val at = settingTimes[name] ?: 0L
            if (at <= 0L) continue
            val value = settingValueOf(name, settings) ?: continue
            snap.settingEntries[name] = SettingEntry(value, at)
        }

        snap.search = search.map { SearchEntry(it.first, it.second) }
        return snap
    }

    private fun flagView(rows: List<FlagEntry>, tombs: Map<String, Long>): Map<String, FlagEntry> {
        val tombEntries = tombs.map { FlagEntry(it.key, false, it.value) }
        return SharedProfile.mergeFlags(tombEntries, rows).associateBy { it.key }
    }

    private fun newHistoryId(at: Long): String =
        "h-$at-${UUID.randomUUID().toString().replace("-", "").take(8)}"

    // ---- applying the merged document -----------------------------------------------------

    private suspend fun applyRemote(merged: SharedProfile, snap: LocalSnapshot, built: Settings) {
        applyFlags(
            kind = KIND_FAVORITE,
            merged = merged.favorites,
            local = snap.favoriteView,
            localMediaIds = snap.favoriteRows.mapValues { it.value.mediaId },
            localTombs = snap.favoriteTombs,
            add = { mediaId, at -> db.favoriteDao().add(FavoriteEntity(mediaId, at)) },
            remove = { mediaId -> db.favoriteDao().remove(mediaId) },
        )
        applyFlags(
            kind = KIND_DISLIKE,
            merged = merged.dislikes,
            local = snap.dislikeView,
            localMediaIds = snap.dislikeRows.mapValues { it.value.mediaId },
            localTombs = snap.dislikeTombs,
            add = { mediaId, at -> db.dislikeDao().add(DislikeEntity(mediaId, at)) },
            remove = { mediaId -> db.dislikeDao().remove(mediaId) },
        )
        applyRecent(merged.recent, snap.recentView)
        applyHistory(merged.history, snap)
        applyPlaylists(merged.playlists, snap)
        applySettings(merged, built)
        applySearch(merged)
    }

    private suspend fun applyFlags(
        kind: String,
        merged: List<FlagEntry>,
        local: Map<String, FlagEntry>,
        localMediaIds: Map<String, String>,
        localTombs: Map<String, Long>,
        add: suspend (String, Long) -> Unit,
        remove: suspend (String) -> Unit,
    ) {
        for (entry in merged) {
            val current = local[entry.key]
            if (current == entry) continue
            if (current != null && current.at > entry.at) continue
            if (entry.on) {
                val mediaId = mediaIdForKey(entry.key) ?: localMediaIds[entry.key] ?: continue
                add(mediaId, entry.at)
                if (localTombs.containsKey(entry.key)) db.syncTombstoneDao().remove(kind, entry.key)
            } else {
                val mediaId = localMediaIds[entry.key] ?: mediaIdForKey(entry.key)
                if (mediaId != null) remove(mediaId)
                if ((localTombs[entry.key] ?: 0L) < entry.at) {
                    db.syncTombstoneDao().put(SyncTombstoneEntity(kind, entry.key, entry.at))
                }
            }
        }
    }

    private suspend fun applyRecent(merged: List<RecentEntry>, local: Map<String, RecentEntry>) {
        for (entry in merged) {
            val current = local[entry.key]
            if (current == entry) continue
            if (current != null && current.at > entry.at) continue
            val mediaId = mediaIdForKey(entry.key) ?: continue
            db.recentPlayDao().upsert(mediaId, entry.at, entry.count)
        }
    }

    private suspend fun applyHistory(merged: List<HistoryEntry>, snap: LocalSnapshot) {
        for (entry in merged) {
            val current = snap.historyEntries[entry.id]
            if (current == null) {
                val mediaId = mediaIdForKey(entry.key) ?: continue
                db.playHistoryDao().insert(
                    PlayHistoryEntity(
                        mediaId = mediaId,
                        playedAt = entry.at,
                        listenMs = entry.listenMs,
                        syncId = entry.id,
                    )
                )
            } else if (entry.listenMs > current.listenMs) {
                val row = snap.historyRows[entry.id] ?: continue
                db.playHistoryDao().addListen(row.id, entry.listenMs - current.listenMs)
            }
        }
    }

    private suspend fun applyPlaylists(merged: List<PlaylistEntry>, snap: LocalSnapshot) {
        for (entry in merged) {
            if (entry.id.isBlank()) continue
            val row = snap.playlistRows[entry.id]
            val tombAt = snap.playlistTombs[entry.id] ?: 0L
            if (entry.deleted) {
                if (row != null) {
                    db.playlistDao().clearSongs(row.id)
                    db.playlistDao().delete(row.id)
                }
                if (tombAt < entry.updatedAt) {
                    db.syncTombstoneDao().put(SyncTombstoneEntity(KIND_PLAYLIST, entry.id, entry.updatedAt))
                }
                continue
            }
            if (row == null) {
                // Locally deleted after this playlist was last touched: keep the deletion.
                if (tombAt >= entry.updatedAt) continue
                val newId = db.playlistDao().insert(
                    PlaylistEntity(
                        name = entry.name,
                        createdAt = if (entry.createdAt > 0L) entry.createdAt else entry.updatedAt,
                        syncId = entry.id,
                        updatedAt = entry.updatedAt,
                    )
                )
                insertPlaylistSongs(newId, entry.songs)
                db.syncTombstoneDao().remove(KIND_PLAYLIST, entry.id)
                continue
            }
            val localUpdatedAt = snap.playlistView[entry.id]?.updatedAt ?: row.updatedAt
            when {
                entry.updatedAt > localUpdatedAt -> {
                    db.playlistDao().updateMeta(row.id, entry.name, entry.updatedAt)
                    rebuildPlaylistSongs(row.id, entry, snap.playlistRefs[entry.id] ?: emptyList())
                }
                entry.updatedAt == localUpdatedAt -> {
                    if (row.name != entry.name) db.playlistDao().updateMeta(row.id, entry.name, entry.updatedAt)
                    appendMissingSongs(row.id, entry, snap.playlistRefs[entry.id] ?: emptyList())
                }
                else -> Unit
            }
            if (tombAt > 0L) db.syncTombstoneDao().remove(KIND_PLAYLIST, entry.id)
        }
    }

    private suspend fun insertPlaylistSongs(playlistId: Long, songs: List<PlaylistSongEntry>) {
        var position = -1
        val used = HashSet<String>()
        for (song in songs) {
            val mediaId = mediaIdForKey(song.key) ?: continue
            if (!used.add(mediaId)) continue
            db.playlistDao().addSong(PlaylistSongRef(playlistId, mediaId, ++position, song.addedAt))
        }
    }

    private suspend fun rebuildPlaylistSongs(
        playlistId: Long,
        entry: PlaylistEntry,
        localRefs: List<PlaylistSongRef>,
    ) {
        db.playlistDao().clearSongs(playlistId)
        var position = -1
        val used = HashSet<String>()
        for (song in entry.songs) {
            val mediaId = mediaIdForKey(song.key) ?: continue
            if (!used.add(mediaId)) continue
            db.playlistDao().addSong(PlaylistSongRef(playlistId, mediaId, ++position, song.addedAt))
        }
        // Songs outside the shared root cannot be written to profile.json; keep those local rows.
        for (ref in localRefs) {
            if (mediaToKey[ref.mediaId] != null) continue
            if (!used.add(ref.mediaId)) continue
            db.playlistDao().addSong(PlaylistSongRef(playlistId, ref.mediaId, ++position, ref.addedAt))
        }
    }

    /** Keys the other end added while the local playlist listed no such song yet (or could not map it). */
    private suspend fun appendMissingSongs(
        playlistId: Long,
        entry: PlaylistEntry,
        localRefs: List<PlaylistSongRef>,
    ) {
        val haveKeys = localRefs.mapNotNull { ref -> mediaToKey[ref.mediaId] }.toHashSet()
        var position = db.playlistDao().maxPosition(playlistId)
        for (song in entry.songs) {
            if (song.key in haveKeys) continue
            val mediaId = mediaIdForKey(song.key) ?: continue
            if (!haveKeys.add(song.key)) continue
            db.playlistDao().addSong(PlaylistSongRef(playlistId, mediaId, ++position, song.addedAt))
        }
    }

    private suspend fun applySettings(merged: SharedProfile, built: Settings) {
        val times = LinkedHashMap(settingTimes)
        var desired = built
        for (name in SharedProfile.SYNCED_SETTINGS) {
            val entry = merged.settings[name] ?: continue
            if (entry.at > (times[name] ?: 0L)) times[name] = entry.at
            desired = withSetting(desired, name, entry.value) ?: desired
        }
        settingTimes = times
        runCatching { settingsStore.setSettingTimes(times) }

        if (desired != built) {
            if (desired.accentIndex != built.accentIndex) setter { settingsStore.setAccent(desired.accentIndex) }
            if (desired.blurCover != built.blurCover) setter { settingsStore.setBlurCover(desired.blurCover) }
            if (desired.minDurationSec != built.minDurationSec) setter { settingsStore.setMinDuration(desired.minDurationSec) }
            if (desired.minSizeKb != built.minSizeKb) setter { settingsStore.setMinSize(desired.minSizeKb) }
            if (desired.sortOrder != built.sortOrder) setter { settingsStore.setSort(desired.sortOrder) }
            if (desired.crossfadeSec != built.crossfadeSec) setter { settingsStore.setCrossfade(desired.crossfadeSec) }
            if (desired.jamendoClientId != built.jamendoClientId) setter { settingsStore.setJamendoClientId(desired.jamendoClientId) }
            if (desired.autoResumeBt != built.autoResumeBt) setter { settingsStore.setAutoResumeBt(desired.autoResumeBt) }
            if (desired.auddToken != built.auddToken) setter { settingsStore.setAuddToken(desired.auddToken) }
            if (desired.eqEnabled != built.eqEnabled || desired.eqPreset != built.eqPreset ||
                desired.eqBands != built.eqBands || desired.bassStrength != built.bassStrength
            ) {
                setter { settingsStore.setEq(desired.eqEnabled, desired.eqPreset, desired.eqBands, desired.bassStrength) }
            }
        }
        // Imported values are not local edits: the next poll compares against what we applied.
        settingSnapshot = desired
    }

    private suspend fun applySearch(merged: SharedProfile) {
        val wanted = merged.searchHistory.take(8).map { it.value to it.at }
        val current = settingsStore.searchHistoryEntries().take(8)
        if (wanted != current) {
            runCatching { settingsStore.setSearchHistory(merged.searchHistory.map { it.value to it.at }) }
        }
        searchSnapshot = settingsStore.searchHistoryEntries()
    }

    private suspend fun setter(block: suspend () -> Unit) {
        try {
            block()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.w(TAG, "applying a synced setting failed", t)
        }
    }

    // ---- settings mapping -----------------------------------------------------------------

    private suspend fun detectLocalSettings(current: Settings): Boolean {
        val snapshot = settingSnapshot
        if (snapshot == null) {
            settingSnapshot = current
            return false
        }
        if (snapshot == current) return false
        var changed = false
        val now = System.currentTimeMillis()
        for (name in SharedProfile.SYNCED_SETTINGS) {
            val before = settingValueOf(name, snapshot) ?: continue
            val after = settingValueOf(name, current) ?: continue
            if (before == after) continue
            settingTimes[name] = now
            changed = true
        }
        settingSnapshot = current
        if (changed) runCatching { settingsStore.setSettingTimes(settingTimes) }
        return changed
    }

    private fun settingValueOf(name: String, settings: Settings): SettingValue? = when (name) {
        "accentIndex" -> SettingValue.Num(settings.accentIndex)
        "blurCover" -> SettingValue.Flag(settings.blurCover)
        "minDurationSec" -> SettingValue.Num(settings.minDurationSec)
        "minSizeKb" -> SettingValue.Num(settings.minSizeKb)
        "sortOrder" -> SettingValue.Text(settings.sortOrder)
        "crossfadeSec" -> SettingValue.Num(settings.crossfadeSec)
        "eqEnabled" -> SettingValue.Flag(settings.eqEnabled)
        "eqPreset" -> SettingValue.Num(settings.eqPreset)
        "eqBands" -> SettingValue.Nums(settings.eqBands)
        "bassStrength" -> SettingValue.Num(settings.bassStrength)
        "autoResumeBt" -> SettingValue.Flag(settings.autoResumeBt)
        "jamendoClientId" -> SettingValue.Text(settings.jamendoClientId)
        "auddToken" -> SettingValue.Text(settings.auddToken)
        else -> null
    }

    private fun withSetting(settings: Settings, name: String, value: SettingValue): Settings? = when (name) {
        "accentIndex" -> (value as? SettingValue.Num)?.let { settings.copy(accentIndex = it.value) }
        "blurCover" -> (value as? SettingValue.Flag)?.let { settings.copy(blurCover = it.value) }
        "minDurationSec" -> (value as? SettingValue.Num)?.let { settings.copy(minDurationSec = it.value) }
        "minSizeKb" -> (value as? SettingValue.Num)?.let { settings.copy(minSizeKb = it.value) }
        "sortOrder" -> (value as? SettingValue.Text)?.let { settings.copy(sortOrder = it.value) }
        "crossfadeSec" -> (value as? SettingValue.Num)?.let { settings.copy(crossfadeSec = it.value) }
        "eqEnabled" -> (value as? SettingValue.Flag)?.let { settings.copy(eqEnabled = it.value) }
        "eqPreset" -> (value as? SettingValue.Num)?.let { settings.copy(eqPreset = it.value) }
        "eqBands" -> (value as? SettingValue.Nums)?.let { settings.copy(eqBands = it.value) }
        "bassStrength" -> (value as? SettingValue.Num)?.let { settings.copy(bassStrength = it.value) }
        "autoResumeBt" -> (value as? SettingValue.Flag)?.let { settings.copy(autoResumeBt = it.value) }
        "jamendoClientId" -> (value as? SettingValue.Text)?.let { settings.copy(jamendoClientId = it.value) }
        "auddToken" -> (value as? SettingValue.Text)?.let { settings.copy(auddToken = it.value) }
        else -> null
    }

    // ---- key mapping ----------------------------------------------------------------------

    private fun refreshKeyMap() {
        val state = library.state.value
        if (mapFor === state) return
        mapFor = state
        val toMedia = HashMap<String, String>(state.songs.size)
        val toKey = HashMap<String, String>(state.songs.size)
        for (song in state.songs) {
            val key = keyForPath(song.path) ?: continue
            if (key in toMedia) continue
            toMedia[key] = song.mediaId
            toKey[song.mediaId] = key
        }
        keyToMedia = toMedia
        mediaToKey = toKey
    }

    private fun keyForPath(rawPath: String): String? {
        if (rawPath.isBlank()) return null
        var path = rawPath.replace('\\', '/')
        if (!path.startsWith(rootPrefix)) {
            // MediaStore sometimes reports /sdcard/... instead of /storage/emulated/0/...
            if (path.startsWith("/sdcard/")) path = "/storage/emulated/0/" + path.removePrefix("/sdcard/")
            if (!path.startsWith(rootPrefix)) {
                path = runCatching { File(rawPath).canonicalPath.replace('\\', '/') }.getOrNull() ?: return null
                if (!path.startsWith(rootPrefix)) return null
            }
        }
        return path.substring(rootPrefix.length).ifBlank { null }
    }

    // ---- files ----------------------------------------------------------------------------

    private fun userDirName(userId: String): String {
        val cleaned = userId.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_")
            .trim()
            .trimEnd('.')
        return cleaned.ifBlank { DEFAULT_USER }.take(64)
    }

    private fun profileFile(userDir: String): File =
        File(File(File(LibraryPaths.rootDir, USER_DIR), userDir), PROFILE_NAME)

    /**
     * Cheap "did the other end rewrite the file" probe. Includes a content hash for normal sized
     * files so a pushed file with a preserved mtime is still noticed; huge histories fall back to
     * size + mtime to keep the 10 s poll cheap.
     */
    private fun signature(file: File): String {
        if (!file.isFile) return "${file.absolutePath}|absent"
        val length = file.length()
        val base = "${file.absolutePath}|$length|${file.lastModified()}"
        if (length > 256 * 1024) return base
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return base
        return "$base|${text.hashCode()}"
    }

    private fun readProfile(file: File): SharedProfile? {
        if (!file.isFile) return null
        val text = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return runCatching { SharedProfile.parse(text) }.getOrElse { error ->
            Log.w(TAG, "${file.absolutePath} is unreadable: ${error.message}")
            runCatching { file.copyTo(File(file.parentFile, "$PROFILE_NAME.bad"), overwrite = true) }
            null
        }
    }

    private fun writeProfile(file: File, profile: SharedProfile) {
        val dir = file.parentFile ?: return
        if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) {
            Log.w(TAG, "cannot create ${dir.absolutePath}")
            return
        }
        val text = profile.toJson()
        val tmp = File(dir, "$PROFILE_NAME.tmp")
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
            runCatching { out.fd.sync() }
        }
        if (!tmp.renameTo(file)) {
            // Some providers refuse to replace on rename; retry once after removing the target.
            file.delete()
            if (!tmp.renameTo(file)) {
                runCatching { tmp.delete() }
                Log.w(TAG, "atomic replace of ${file.absolutePath} failed")
            }
        }
        Log.i(TAG, "wrote ${file.absolutePath} (${text.length} chars)")
    }

    companion object {
        private const val TAG = "SharedProfileSync"
        const val USER_DIR = "user"
        const val PROFILE_NAME = "profile.json"
        const val DEFAULT_USER = "default"

        const val KIND_FAVORITE = "favorite"
        const val KIND_DISLIKE = "dislike"
        const val KIND_PLAYLIST = "playlist"

        private const val EXPORT_DELAY_MS = 2_000L
        private const val PLAYBACK_EXPORT_MS = 12_000L
        private const val POLL_INTERVAL_MS = 10_000L
    }
}
