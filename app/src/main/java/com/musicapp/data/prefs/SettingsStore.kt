package com.musicapp.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore("settings")

data class Settings(
    val minDurationSec: Int = 30,
    val minSizeKb: Int = 100,
    val sortOrder: String = "title",
    val accentIndex: Int = 0,
    val eqEnabled: Boolean = false,
    val eqPreset: Int = -1,
    val eqBands: List<Int> = emptyList(),
    val bassStrength: Int = 0,
    val blurCover: Boolean = false,
    val jamendoClientId: String = "",
    val autoResumeBt: Boolean = false,
    val sidecarDir: String = "",
    val crossfadeSec: Int = 4,
    val scanFolders: Set<String> = emptySet(),
    val userId: String = "",
    val avatarIndex: Int = 0,
    val auddToken: String = "",
)

@Singleton
class SettingsStore @Inject constructor(@ApplicationContext private val context: Context) {
    private object Keys {
        val MIN_DURATION = intPreferencesKey("min_duration")
        val MIN_SIZE = intPreferencesKey("min_size")
        val SORT = stringPreferencesKey("sort")
        val ACCENT = intPreferencesKey("accent")
        val EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        val EQ_PRESET = intPreferencesKey("eq_preset")
        val EQ_BANDS = stringPreferencesKey("eq_bands")
        val BASS = intPreferencesKey("bass")
        val SESSION = stringPreferencesKey("session")
        val SEARCH_HISTORY = stringPreferencesKey("search_history")
        val CUSTOM_STREAMS = stringPreferencesKey("custom_streams")
        val BLUR_COVER = booleanPreferencesKey("blur_cover")
        val JAMENDO_CLIENT_ID = stringPreferencesKey("jamendo_client_id")
        val AUTO_RESUME_BT = booleanPreferencesKey("auto_resume_bt")
        val SIDECAR_DIR = stringPreferencesKey("sidecar_dir")
        val CROSSFADE = intPreferencesKey("crossfade_sec")
        val SCAN_FOLDERS = stringPreferencesKey("scan_folders")
        val USER_ID = stringPreferencesKey("user_id")
        val AVATAR = intPreferencesKey("avatar_index")
        val AUDD_TOKEN = stringPreferencesKey("audd_token")

        /** `name=at` lines: when each synced setting was last changed on this device. */
        val SYNC_SETTING_TIMES = stringPreferencesKey("sync_setting_times")

        /** `at\tquery` lines, parallel to SEARCH_HISTORY, so the shared profile keeps times. */
        val SEARCH_HISTORY_AT = stringPreferencesKey("search_history_at")
    }

    val settings: Flow<Settings> = context.dataStore.data.map { p ->
        Settings(
            minDurationSec = p[Keys.MIN_DURATION] ?: 30,
            minSizeKb = p[Keys.MIN_SIZE] ?: 100,
            sortOrder = p[Keys.SORT] ?: "title",
            accentIndex = p[Keys.ACCENT] ?: 0,
            eqEnabled = p[Keys.EQ_ENABLED] ?: false,
            eqPreset = p[Keys.EQ_PRESET] ?: -1,
            eqBands = (p[Keys.EQ_BANDS] ?: "").split(",").mapNotNull { it.toIntOrNull() },
            bassStrength = p[Keys.BASS] ?: 0,
            blurCover = p[Keys.BLUR_COVER] ?: false,
            jamendoClientId = p[Keys.JAMENDO_CLIENT_ID] ?: "",
            autoResumeBt = p[Keys.AUTO_RESUME_BT] ?: false,
            sidecarDir = p[Keys.SIDECAR_DIR] ?: "",
            crossfadeSec = p[Keys.CROSSFADE] ?: 4,
            scanFolders = (p[Keys.SCAN_FOLDERS] ?: "").split('\n').filter { it.isNotBlank() }.toSet(),
            userId = p[Keys.USER_ID] ?: "",
            avatarIndex = p[Keys.AVATAR] ?: 0,
            auddToken = p[Keys.AUDD_TOKEN] ?: "",
        )
    }

    suspend fun setMinDuration(sec: Int) = context.dataStore.edit { it[Keys.MIN_DURATION] = sec }
    suspend fun setMinSize(kb: Int) = context.dataStore.edit { it[Keys.MIN_SIZE] = kb }
    suspend fun setSort(order: String) = context.dataStore.edit { it[Keys.SORT] = order }
    suspend fun setAccent(index: Int) = context.dataStore.edit { it[Keys.ACCENT] = index }
    suspend fun setEq(enabled: Boolean, preset: Int, bands: List<Int>, bass: Int) = context.dataStore.edit {
        it[Keys.EQ_ENABLED] = enabled
        it[Keys.EQ_PRESET] = preset
        it[Keys.EQ_BANDS] = bands.joinToString(",")
        it[Keys.BASS] = bass
    }

    val sessionJson: Flow<String> = context.dataStore.data.map { it[Keys.SESSION] ?: "" }

    suspend fun saveSession(json: String) = context.dataStore.edit { it[Keys.SESSION] = json }

    val searchHistory: Flow<List<String>> = context.dataStore.data.map { p ->
        (p[Keys.SEARCH_HISTORY] ?: "").split("\n").filter { it.isNotBlank() }
    }

    suspend fun addSearch(query: String) = context.dataStore.edit { p ->
        val q = query.trim()
        if (q.isEmpty()) return@edit
        val now = System.currentTimeMillis()
        val old = (p[Keys.SEARCH_HISTORY] ?: "").split("\n").filter { it.isNotBlank() && it != q }
        val times = parseSearchHistoryTimes(p[Keys.SEARCH_HISTORY_AT] ?: "").toMutableMap()
        times[q] = now
        val keep = (listOf(q) + old).take(8)
        p[Keys.SEARCH_HISTORY] = keep.joinToString("\n")
        p[Keys.SEARCH_HISTORY_AT] = encodeSearchHistoryTimes(times, keep)
    }

    suspend fun clearSearchHistory() = context.dataStore.edit { it[Keys.SEARCH_HISTORY] = "" }

    /** Search history with the timestamp of the last use of each query, newest first. */
    suspend fun searchHistoryEntries(): List<Pair<String, Long>> {
        val p = context.dataStore.data.first()
        val times = parseSearchHistoryTimes(p[Keys.SEARCH_HISTORY_AT] ?: "")
        return (p[Keys.SEARCH_HISTORY] ?: "").split("\n").filter { it.isNotBlank() }
            .map { it to (times[it] ?: 0L) }
    }

    /** Applies the merged search history without letting it look like a new local edit. */
    suspend fun setSearchHistory(entries: List<Pair<String, Long>>) = context.dataStore.edit { p ->
        val clean = entries
            .filter { it.first.isNotBlank() }
            .sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first })
            .distinctBy { it.first }
            .take(8)
        p[Keys.SEARCH_HISTORY] = clean.joinToString("\n") { it.first }
        p[Keys.SEARCH_HISTORY_AT] = encodeSearchHistoryTimes(clean.toMap(), clean.map { it.first })
    }

    /** Timestamps of the settings in [com.musicapp.data.sync.SharedProfile.SYNCED_SETTINGS]. */
    suspend fun settingTimes(): Map<String, Long> {
        val raw = context.dataStore.data.first()[Keys.SYNC_SETTING_TIMES] ?: ""
        val out = LinkedHashMap<String, Long>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val name = line.substringBefore('=', "")
            val at = line.substringAfter('=', "").toLongOrNull() ?: continue
            if (name.isNotBlank()) out[name] = at
        }
        return out
    }

    suspend fun setSettingTimes(times: Map<String, Long>) = context.dataStore.edit {
        it[Keys.SYNC_SETTING_TIMES] = times.entries
            .sortedBy { entry -> entry.key }
            .joinToString("\n") { entry -> "${entry.key}=${entry.value}" }
    }

    private fun parseSearchHistoryTimes(raw: String): Map<String, Long> {
        val out = LinkedHashMap<String, Long>()
        for (line in raw.split('\n')) {
            if (line.isBlank()) continue
            val at = line.substringBefore('\t').toLongOrNull() ?: continue
            val query = line.substringAfter('\t', "")
            if (query.isNotBlank()) out[query] = at
        }
        return out
    }

    private fun encodeSearchHistoryTimes(times: Map<String, Long>, keep: List<String>): String =
        keep.mapNotNull { query -> times[query]?.let { at -> "$at\t$query" } }.joinToString("\n")

    val customStreams: Flow<List<Pair<String, String>>> = context.dataStore.data.map { p ->
        (p[Keys.CUSTOM_STREAMS] ?: "").split("\n").filter { it.contains("\t") }
            .map { line -> line.substringBefore("\t") to line.substringAfter("\t") }
    }

    suspend fun addCustomStream(name: String, url: String) = context.dataStore.edit { p ->
        val old = (p[Keys.CUSTOM_STREAMS] ?: "").split("\n").filter { it.isNotBlank() }
        p[Keys.CUSTOM_STREAMS] = (old + "$name\t$url").take(20).joinToString("\n")
    }

    suspend fun setBlurCover(on: Boolean) = context.dataStore.edit { it[Keys.BLUR_COVER] = on }

    suspend fun setJamendoClientId(id: String) = context.dataStore.edit { it[Keys.JAMENDO_CLIENT_ID] = id }

    suspend fun setAutoResumeBt(on: Boolean) = context.dataStore.edit { it[Keys.AUTO_RESUME_BT] = on }

    suspend fun setSidecarDir(dir: String) = context.dataStore.edit { it[Keys.SIDECAR_DIR] = dir }

    suspend fun setCrossfade(sec: Int) = context.dataStore.edit { it[Keys.CROSSFADE] = sec }

    suspend fun setScanFolders(paths: Set<String>) = context.dataStore.edit {
        it[Keys.SCAN_FOLDERS] = paths.joinToString("\n")
    }

    suspend fun setUserId(id: String) = context.dataStore.edit {
        it[Keys.USER_ID] = id.trim().take(20)
    }

    suspend fun setAvatar(index: Int) = context.dataStore.edit { it[Keys.AVATAR] = index }

    suspend fun setAuddToken(token: String) = context.dataStore.edit { it[Keys.AUDD_TOKEN] = token.trim() }
}