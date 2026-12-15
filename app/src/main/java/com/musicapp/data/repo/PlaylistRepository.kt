package com.musicapp.data.repo

import com.musicapp.data.local.AppDatabase
import com.musicapp.data.local.DislikeEntity
import com.musicapp.data.local.FavoriteEntity
import com.musicapp.data.local.ListenSummary
import com.musicapp.data.sync.SharedProfileSync
import kotlinx.coroutines.flow.map
import com.musicapp.data.local.PlaylistEntity
import com.musicapp.data.local.PlaylistSongRef
import com.musicapp.data.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class SongRank(val song: Song, val count: Int, val listenMs: Long)

@Singleton
class PlaylistRepository @Inject constructor(
    private val db: AppDatabase,
    private val library: MusicLibrary,
    private val sync: SharedProfileSync,
) {
    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().observeAll()
    val dislikedIds: Flow<Set<String>> = db.dislikeDao().observeIds().map { it.toSet() }

    fun playlistSongs(playlistId: Long): Flow<List<Song>> =
        db.playlistDao().observeSongs(playlistId).combine(library.state) { refs, lib ->
            refs.mapNotNull { lib.songByMediaId[it.mediaId] }
        }

    fun favoriteSongs(): Flow<List<Song>> =
        db.favoriteDao().observeAll().combine(library.state) { favs, lib ->
            favs.mapNotNull { lib.songByMediaId[it.mediaId] }
        }

    fun recentSongs(limit: Int = 20): Flow<List<Song>> =
        db.recentPlayDao().observeRecent(limit).combine(library.state) { recs, lib ->
            recs.mapNotNull { lib.songByMediaId[it.mediaId] }
        }

    fun mostPlayedSongs(limit: Int = 12): Flow<List<Song>> =
        db.recentPlayDao().observeMostPlayed(limit).combine(library.state) { recs, lib ->
            recs.mapNotNull { lib.songByMediaId[it.mediaId] }
        }

    fun isFavorite(mediaId: String): Flow<Boolean> = db.favoriteDao().isFavorite(mediaId)

    fun isDisliked(mediaId: String): Flow<Boolean> = db.dislikeDao().isDisliked(mediaId)

    fun dislikedSongs(): Flow<List<Song>> =
        db.dislikeDao().observeIds().combine(library.state) { ids, lib ->
            ids.mapNotNull { lib.songByMediaId[it] }
        }

    suspend fun toggleDislike(mediaId: String) {
        val now = System.currentTimeMillis()
        if (db.dislikeDao().isDisliked(mediaId).first()) {
            db.dislikeDao().remove(mediaId)
            sync.onDislikeChanged(mediaId, false, now)
        } else {
            db.dislikeDao().add(DislikeEntity(mediaId, now))
            // A song is favourite xor disliked; mirror that in the shared file too.
            if (db.favoriteDao().isFavorite(mediaId).first()) {
                db.favoriteDao().remove(mediaId)
                sync.onFavoriteChanged(mediaId, false, now)
            }
            sync.onDislikeChanged(mediaId, true, now)
        }
    }

    suspend fun toggleFavorite(mediaId: String) {
        val now = System.currentTimeMillis()
        if (db.favoriteDao().isFavorite(mediaId).first()) {
            db.favoriteDao().remove(mediaId)
            sync.onFavoriteChanged(mediaId, false, now)
        } else {
            db.favoriteDao().add(FavoriteEntity(mediaId, now))
            if (db.dislikeDao().isDisliked(mediaId).first()) {
                db.dislikeDao().remove(mediaId)
                sync.onDislikeChanged(mediaId, false, now)
            }
            sync.onFavoriteChanged(mediaId, true, now)
        }
    }

    suspend fun createPlaylist(name: String): Long {
        val now = System.currentTimeMillis()
        val id = db.playlistDao().insert(
            PlaylistEntity(
                name = name,
                createdAt = now,
                syncId = UUID.randomUUID().toString(),
                updatedAt = now,
            )
        )
        sync.requestExport()
        return id
    }

    suspend fun renamePlaylist(id: Long, name: String) {
        db.playlistDao().rename(id, name, System.currentTimeMillis())
        sync.requestExport()
    }

    suspend fun deletePlaylist(id: Long) {
        val now = System.currentTimeMillis()
        val row = db.playlistDao().byId(id)
        db.playlistDao().clearSongs(id)
        db.playlistDao().delete(id)
        if (row != null) sync.onPlaylistDeleted(row.syncId, now) else sync.requestExport()
    }

    suspend fun addToPlaylist(playlistId: Long, mediaIds: List<String>) {
        if (mediaIds.isEmpty()) return
        val dao = db.playlistDao()
        var pos = dao.maxPosition(playlistId)
        val now = System.currentTimeMillis()
        mediaIds.forEach { dao.addSong(PlaylistSongRef(playlistId, it, ++pos, now)) }
        dao.touch(playlistId, now)
        sync.requestExport()
    }

    suspend fun removeFromPlaylist(playlistId: Long, mediaId: String) {
        db.playlistDao().removeSong(playlistId, mediaId)
        db.playlistDao().touch(playlistId, System.currentTimeMillis())
        sync.requestExport()
    }

    suspend fun reorderPlaylist(playlistId: Long, mediaIds: List<String>) {
        val refs = db.playlistDao().getSongs(playlistId).associateBy { it.mediaId }
        db.playlistDao().updateRefs(mediaIds.mapIndexed { i, id -> refs.getValue(id).copy(position = i) })
        db.playlistDao().touch(playlistId, System.currentTimeMillis())
        sync.requestExport()
    }

    suspend fun recordPlay(mediaId: String): Long {
        val now = System.currentTimeMillis()
        db.recentPlayDao().record(mediaId, now)
        val historyId = db.playHistoryDao().insert(
            com.musicapp.data.local.PlayHistoryEntity(mediaId = mediaId, playedAt = now),
        )
        sync.requestPlaybackExport()
        return historyId
    }

    suspend fun addListen(historyId: Long, deltaMs: Long) {
        if (historyId <= 0 || deltaMs <= 0) return
        db.playHistoryDao().addListen(historyId, deltaMs.coerceAtMost(15_000))
        sync.requestPlaybackExport()
    }

    fun summary(since: Long): Flow<ListenSummary> = db.playHistoryDao().observeSummary(since)

    fun ranking(since: Long): Flow<List<SongRank>> =
        db.playHistoryDao().observeRanking(since).combine(library.state) { rows, lib ->
            rows.mapNotNull { r ->
                lib.songByMediaId[r.mediaId]?.let { SongRank(it, r.cnt, r.listenMs) }
            }
        }

    /** Drop every local trace of these songs and tell the other device they are no longer disliked. */
    suspend fun purgeDeleted(mediaIds: Collection<String>) {
        if (mediaIds.isEmpty()) return
        val now = System.currentTimeMillis()
        for (id in mediaIds) {
            sync.onDislikeChanged(id, disliked = false, at = now)
            purgeMedia(id)
        }
        sync.requestExport()
    }

    suspend fun purgeMedia(mediaId: String) {
        db.favoriteDao().purgeMedia(mediaId)
        db.dislikeDao().remove(mediaId)
        db.playlistDao().purgeMedia(mediaId)
        db.recentPlayDao().purgeMedia(mediaId)
        db.playHistoryDao().purgeMedia(mediaId)
    }

    suspend fun clearRecent() = db.recentPlayDao().clear()
}