package com.musicapp.di

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.musicapp.data.local.AppDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    private val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS play_history (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "mediaId TEXT NOT NULL, playedAt INTEGER NOT NULL)"
            )
        }
    }

    private val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE play_history ADD COLUMN listenMs INTEGER NOT NULL DEFAULT 0")
        }
    }

    private val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS dislikes (" +
                    "mediaId TEXT NOT NULL PRIMARY KEY, addedAt INTEGER NOT NULL)"
            )
        }
    }

    private val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS song_identity (" +
                    "mediaId TEXT NOT NULL PRIMARY KEY, fingerprint TEXT NOT NULL, " +
                    "path TEXT NOT NULL, updatedAt INTEGER NOT NULL)"
            )
        }
    }

    private val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            // Shared-profile bookkeeping: stable sync ids, local change times and deletion markers.
            db.execSQL("ALTER TABLE playlists ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE playlists ADD COLUMN updatedAt INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE play_history ADD COLUMN syncId TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS sync_tombstones (" +
                    "kind TEXT NOT NULL, `key` TEXT NOT NULL, at INTEGER NOT NULL, " +
                    "PRIMARY KEY(kind, `key`))"
            )
            // Existing rows predate sync: give them an id and keep their creation time as the
            // last change so the merge against the PC picks the more recent side correctly.
            db.query("SELECT id, createdAt FROM playlists").use { cursor ->
                while (cursor.moveToNext()) {
                    db.execSQL(
                        "UPDATE playlists SET syncId = ?, updatedAt = ? WHERE id = ?",
                        arrayOf(java.util.UUID.randomUUID().toString(), cursor.getLong(1), cursor.getLong(0)),
                    )
                }
            }
        }
    }

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "musicapp.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            .build()
}