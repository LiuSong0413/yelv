package com.musicapp.data.local

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAt: Long,
)

@Entity(tableName = "playlist_songs", primaryKeys = ["playlistId", "mediaId"])
data class PlaylistSongRef(
    val playlistId: Long,
    val mediaId: String,
    val position: Int,
    val addedAt: Long,
)

@Entity(tableName = "favorites")
data class FavoriteEntity(
    @PrimaryKey val mediaId: String,
    val addedAt: Long,
)

@Entity(tableName = "recent_plays")
data class RecentPlayEntity(
    @PrimaryKey val mediaId: String,
    val playedAt: Long,
    val playCount: Int,
)

@Entity(tableName = "play_history")
data class PlayHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val mediaId: String,
    val playedAt: Long,
    val listenMs: Long = 0,
)

data class RankedCount(val mediaId: String, val cnt: Int, val listenMs: Long)

data class ListenSummary(val plays: Int, val listenMs: Long, val songs: Int)

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PlaylistEntity>>

    @Insert
    suspend fun insert(playlist: PlaylistEntity): Long

    @Query("UPDATE playlists SET name = :name WHERE id = :id")
    suspend fun rename(id: Long, name: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun clearSongs(playlistId: Long)

    @Query("SELECT * FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position ASC")
    fun observeSongs(playlistId: Long): Flow<List<PlaylistSongRef>>

    @Query("SELECT * FROM playlist_songs WHERE playlistId = :playlistId ORDER BY position ASC")
    suspend fun getSongs(playlistId: Long): List<PlaylistSongRef>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addSong(ref: PlaylistSongRef)

    @Query("DELETE FROM playlist_songs WHERE playlistId = :playlistId AND mediaId = :mediaId")
    suspend fun removeSong(playlistId: Long, mediaId: String)

    @Query("DELETE FROM playlist_songs WHERE mediaId = :mediaId")
    suspend fun purgeMedia(mediaId: String)

    @Update
    suspend fun updateRefs(refs: List<PlaylistSongRef>)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_songs WHERE playlistId = :playlistId")
    suspend fun maxPosition(playlistId: Long): Int
}

@Dao
interface FavoriteDao {
    @Query("SELECT * FROM favorites ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<FavoriteEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM favorites WHERE mediaId = :mediaId)")
    fun isFavorite(mediaId: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun add(fav: FavoriteEntity)

    @Query("DELETE FROM favorites WHERE mediaId = :mediaId")
    suspend fun remove(mediaId: String)

    @Query("DELETE FROM favorites WHERE mediaId = :mediaId")
    suspend fun purgeMedia(mediaId: String)
}

@Dao
interface RecentPlayDao {
    @Query("SELECT * FROM recent_plays ORDER BY playedAt DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<RecentPlayEntity>>

    @Query("SELECT * FROM recent_plays WHERE playCount > 1 ORDER BY playCount DESC, playedAt DESC LIMIT :limit")
    fun observeMostPlayed(limit: Int): Flow<List<RecentPlayEntity>>

    @Query(
        "INSERT OR REPLACE INTO recent_plays (mediaId, playedAt, playCount) " +
            "VALUES (:mediaId, :playedAt, COALESCE((SELECT playCount FROM recent_plays WHERE mediaId = :mediaId), 0) + 1)"
    )
    suspend fun record(mediaId: String, playedAt: Long)

    @Query("DELETE FROM recent_plays")
    suspend fun clear()

    @Query("DELETE FROM recent_plays WHERE mediaId = :mediaId")
    suspend fun purgeMedia(mediaId: String)
}

@Dao
interface PlayHistoryDao {
    @Insert
    suspend fun insert(e: PlayHistoryEntity): Long

    @Query("UPDATE play_history SET listenMs = listenMs + :delta WHERE id = :id")
    suspend fun addListen(id: Long, delta: Long)

    @Query(
        "SELECT mediaId, COUNT(*) AS cnt, SUM(listenMs) AS listenMs FROM play_history WHERE playedAt >= :since " +
            "GROUP BY mediaId ORDER BY cnt DESC, listenMs DESC, MAX(playedAt) DESC LIMIT 100"
    )
    fun observeRanking(since: Long): Flow<List<RankedCount>>

    @Query(
        "SELECT COUNT(*) AS plays, COALESCE(SUM(listenMs), 0) AS listenMs, COUNT(DISTINCT mediaId) AS songs " +
            "FROM play_history WHERE playedAt >= :since"
    )
    fun observeSummary(since: Long): Flow<ListenSummary>

    @Query("DELETE FROM play_history WHERE mediaId = :mediaId")
    suspend fun purgeMedia(mediaId: String)
}

@Database(
    entities = [PlaylistEntity::class, PlaylistSongRef::class, FavoriteEntity::class, RecentPlayEntity::class, PlayHistoryEntity::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlistDao(): PlaylistDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun recentPlayDao(): RecentPlayDao
    abstract fun playHistoryDao(): PlayHistoryDao
}