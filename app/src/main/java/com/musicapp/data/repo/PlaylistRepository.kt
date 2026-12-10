package com.musicapp.data.repo

import com.musicapp.data.local.AppDatabase
import com.musicapp.data.local.FavoriteEntity
import com.musicapp.data.local.ListenSummary
import com.musicapp.data.local.PlaylistEntity
import com.musicapp.data.local.PlaylistSongRef
import com.musicapp.data.model.Song
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

data class SongRank(val song: Song, val count: Int, val listenMs: Long)

@Singleton
class PlaylistRepository @Inject constructor(
    private val db: AppDatabase,
    private val library: MusicLibrary,
) {
    val playlists: Flow<List<PlaylistEntity>> = db.playlistDao().observeAll()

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

    suspend fun toggleFavorite(mediaId: String) {
        if (db.favoriteDao().isFavorite(mediaId).first()) {
            db.favoriteDao().remove(mediaId)
        } else {
            db.favoriteDao().add(FavoriteEntity(mediaId, System.currentTimeMillis()))
        }
    }

    suspend fun createPlaylist(name: String): Long =
        db.playlistDao().insert(PlaylistEntity(name = name, createdAt = System.currentTimeMillis()))

    suspend fun renamePlaylist(id: Long, name: String) = db.playlistDao().rename(id, name)

    suspend fun deletePlaylist(id: Long) {
        db.playlistDao().clearSongs(id)
        db.playlistDao().delete(id)
    }

    suspend fun addToPlaylist(playlistId: Long, mediaIds: List<String>) {
        val dao = db.playlistDao()
        var pos = dao.maxPosition(playlistId)
        val now = System.currentTimeMillis()
        mediaIds.forEach { dao.addSong(PlaylistSongRef(playlistId, it, ++pos, now)) }
    }

    suspend fun removeFromPlaylist(playlistId: Long, mediaId: String) =
        db.playlistDao().removeSong(playlistId, mediaId)

    suspend fun reorderPlaylist(playlistId: Long, mediaIds: List<String>) {
        val refs = db.playlistDao().getSongs(playlistId).associateBy { it.mediaId }
        db.playlistDao().updateRefs(mediaIds.mapIndexed { i, id -> refs.getValue(id).copy(position = i) })
    }

    suspend fun recordPlay(mediaId: String): Long {
        val now = System.currentTimeMillis()
        db.recentPlayDao().record(mediaId, now)
        return db.playHistoryDao().insert(
            com.musicapp.data.local.PlayHistoryEntity(mediaId = mediaId, playedAt = now),
        )
    }

    suspend fun addListen(historyId: Long, deltaMs: Long) {
        if (historyId <= 0 || deltaMs <= 0) return
        db.playHistoryDao().addListen(historyId, deltaMs.coerceAtMost(15_000))
    }

    fun summary(since: Long): Flow<ListenSummary> = db.playHistoryDao().observeSummary(since)

    fun ranking(since: Long): Flow<List<SongRank>> =
        db.playHistoryDao().observeRanking(since).combine(library.state) { rows, lib ->
            rows.mapNotNull { r ->
                lib.songByMediaId[r.mediaId]?.let { SongRank(it, r.cnt, r.listenMs) }
            }
        }

    suspend fun purgeMedia(mediaId: String) {
        db.favoriteDao().purgeMedia(mediaId)
        db.playlistDao().purgeMedia(mediaId)
        db.recentPlayDao().purgeMedia(mediaId)
        db.playHistoryDao().purgeMedia(mediaId)
    }

    suspend fun clearRecent() = db.recentPlayDao().clear()
}