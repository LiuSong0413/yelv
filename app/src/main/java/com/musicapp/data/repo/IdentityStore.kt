package com.musicapp.data.repo

import com.musicapp.data.local.AppDatabase
import com.musicapp.data.local.SongIdentityEntity
import com.musicapp.data.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Moving a file gives it a new MediaStore id, which would orphan every favorite,
 * dislike and play record keyed by the old id. Fingerprinting each scan lets the
 * rows follow the file instead.
 */
@Singleton
class IdentityStore @Inject constructor(private val db: AppDatabase) {
    suspend fun reconcile(scanned: List<Song>) = withContext(Dispatchers.IO) {
        val dao = db.songIdentityDao()
        val stored = dao.all()
        val present = scanned.mapTo(HashSet()) { it.mediaId }
        val byFingerprint = HashMap<String, MutableList<SongIdentityEntity>>()
        stored.filter { it.mediaId !in present }.forEach { row ->
            byFingerprint.getOrPut(row.fingerprint) { mutableListOf() }.add(row)
        }
        val moved = HashMap<String, String>()
        scanned.forEach { song ->
            val orphans = byFingerprint.remove(fingerprint(song)) ?: return@forEach
            orphans.forEach { orphan ->
                if (song.id > 0 && orphan.mediaId != song.mediaId) moved[orphan.mediaId] = song.mediaId
            }
        }
        moved.forEach { (oldId, newId) -> remap(oldId, newId) }
        val now = System.currentTimeMillis()
        dao.upsertAll(scanned.map { SongIdentityEntity(it.mediaId, fingerprint(it), it.path, now) })
        // Only trust a missing file when the scan can actually see the library.
        if (scanned.any { java.io.File(it.path).exists() }) {
            stored.filter { it.mediaId !in present && !java.io.File(it.path).exists() }
                .forEach { dao.remove(it.mediaId) }
        }
    }

    /**
     * Rows keyed by a MediaStore id that no longer exists can never be exported or shown;
     * drop them so both ends count the same living records.
     */
    fun purgeOrphans(liveIds: Set<String>, libraryIds: Set<String>) {
        if (liveIds.isEmpty()) return
        val handle = db.openHelper.writableDatabase
        handle.beginTransaction()
        try {
            listOf("favorites", "dislikes", "recent_plays", "play_history", "playlist_songs").forEach { table ->
                val dead = ArrayList<String>()
                handle.query("SELECT DISTINCT mediaId FROM $table").use { c ->
                    while (c.moveToNext()) {
                        val id = c.getString(0)
                        // A mid-scan MediaStore view can be partial; the library scan is the second witness.
                        if (id !in liveIds && id !in libraryIds) dead += id
                    }
                }
                dead.forEach { handle.execSQL("DELETE FROM $table WHERE mediaId = ?", arrayOf(it)) }
            }
            handle.setTransactionSuccessful()
        } finally {
            handle.endTransaction()
        }
    }

    private fun fingerprint(song: Song): String =
        "${song.size}|${song.durationMs}|${song.title.trim().lowercase()}|${song.artist.trim().lowercase()}"

    private fun remap(oldId: String, newId: String) {
        val handle = db.openHelper.writableDatabase
        handle.beginTransaction()
        try {
            listOf("favorites", "dislikes", "playlist_songs", "recent_plays", "play_history").forEach { table ->
                handle.execSQL("UPDATE OR IGNORE $table SET mediaId = ? WHERE mediaId = ?", arrayOf(newId, oldId))
                handle.execSQL("DELETE FROM $table WHERE mediaId = ?", arrayOf(oldId))
            }
            handle.execSQL("DELETE FROM song_identity WHERE mediaId = ?", arrayOf(oldId))
            handle.setTransactionSuccessful()
        } finally {
            handle.endTransaction()
        }
    }
}