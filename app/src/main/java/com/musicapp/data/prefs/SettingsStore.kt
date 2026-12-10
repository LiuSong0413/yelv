package com.musicapp.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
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
        val list = (p[Keys.SEARCH_HISTORY] ?: "").split("\n").filter { it.isNotBlank() && it != query }
        p[Keys.SEARCH_HISTORY] = (listOf(query) + list).take(8).joinToString("\n")
    }

    suspend fun clearSearchHistory() = context.dataStore.edit { it[Keys.SEARCH_HISTORY] = "" }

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
}