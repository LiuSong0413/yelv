package com.musicapp.data.sync

import org.json.JSONArray
import org.json.JSONObject

/**
 * The user data shared between the phone and the PC, stored as
 * `MusicFile/user/<user>/profile.json` (see docs/sync.md).
 *
 * This file only knows the document and the merge rules; [SharedProfileSync] connects it to
 * Room, DataStore and the file system. Nothing here touches Android APIs, so the merge rules
 * stay a pure function of the two documents.
 */

/** One "latest change wins" flag: a favourite or a dislike. `on = false` is the removal tombstone. */
data class FlagEntry(val key: String, val on: Boolean, val at: Long)

/** Last play of one song. [count] is that side's counter and is never summed across ends. */
data class RecentEntry(val key: String, val at: Long, val count: Int)

/** One listen. [id] is `"h-" + at + "-" + 短随机串` and is what dedupes both ends. */
data class HistoryEntry(val id: String, val key: String, val at: Long, val listenMs: Long)

data class PlaylistSongEntry(val key: String, val addedAt: Long)

/** A whole playlist, replaced as one unit by the side with the bigger [updatedAt]. */
data class PlaylistEntry(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean,
    val songs: List<PlaylistSongEntry>,
)

/** A synced setting value; the JSON type decides which case it is. */
sealed class SettingValue {
    data class Num(val value: Int) : SettingValue()
    data class Flag(val value: Boolean) : SettingValue()
    data class Text(val value: String) : SettingValue()
    data class Nums(val value: List<Int>) : SettingValue()
}

data class SettingEntry(val value: SettingValue, val at: Long)

data class SearchEntry(val value: String, val at: Long)

/**
 * One `profile.json` document plus the merge rules of docs/sync.md.
 *
 * [extraTopLevel] / [extraSettings] keep JSON fields this build does not understand so a newer
 * peer's data is not deleted just because the phone wrote the file last.
 */
data class SharedProfile(
    val version: Int = VERSION,
    val updatedAt: Long = 0L,
    val favorites: List<FlagEntry> = emptyList(),
    val dislikes: List<FlagEntry> = emptyList(),
    val recent: List<RecentEntry> = emptyList(),
    val history: List<HistoryEntry> = emptyList(),
    val playlists: List<PlaylistEntry> = emptyList(),
    val settings: Map<String, SettingEntry> = emptyMap(),
    val searchHistory: List<SearchEntry> = emptyList(),
    val extraTopLevel: Map<String, String> = emptyMap(),
    val extraSettings: Map<String, String> = emptyMap(),
) {
    fun isEmpty(): Boolean =
        favorites.isEmpty() && dislikes.isEmpty() && recent.isEmpty() && history.isEmpty() &&
            playlists.isEmpty() && settings.isEmpty() && searchHistory.isEmpty()

    fun toJson(): String = render().toString(2)

    companion object {
        const val VERSION = 1

        /**
         * The settings both ends sync: everything that does not depend on the device.
         * Device specific values (`sidecarDir`, `scanFolders`, `userId`, `avatarIndex`, `session`)
         * are deliberately absent.
         */
        val SYNCED_SETTINGS: List<String> = listOf(
            "accentIndex",
            "blurCover",
            "minDurationSec",
            "minSizeKb",
            "sortOrder",
            "crossfadeSec",
            "eqEnabled",
            "eqPreset",
            "eqBands",
            "bassStrength",
            "autoResumeBt",
            "jamendoClientId",
            "auddToken",
        )

        private val KNOWN_KEYS = setOf(
            "version", "updatedAt", "favorites", "dislikes", "recent", "history",
            "playlists", "settings", "searchHistory",
        )

        /** Parses one document; throws on malformed JSON so the caller can keep the old file. */
        fun parse(text: String): SharedProfile {
            val o = JSONObject(text.trimStart('\uFEFF'))
            val favorites = parseFlags(o.optJSONArray("favorites"))
            val dislikes = parseFlags(o.optJSONArray("dislikes"))
            val recent = parseRecent(o.optJSONArray("recent"))
            val history = parseHistory(o.optJSONArray("history"))
            val playlists = parsePlaylists(o.optJSONArray("playlists"))

            val settings = LinkedHashMap<String, SettingEntry>()
            val extraSettings = LinkedHashMap<String, String>()
            o.optJSONObject("settings")?.let { so ->
                for (name in so.keys()) {
                    if (name !in SYNCED_SETTINGS) {
                        rawText(so.opt(name))?.let { extraSettings[name] = it }
                        continue
                    }
                    val entry = so.optJSONObject(name) ?: continue
                    val value = valueOf(entry.opt("v")) ?: continue
                    settings[name] = SettingEntry(value, entry.optLong("at", 0L))
                }
            }

            val search = ArrayList<SearchEntry>()
            o.optJSONArray("searchHistory")?.let { a ->
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val v = e.optString("v", "")
                    if (v.isBlank()) continue
                    search += SearchEntry(v, e.optLong("at", 0L))
                }
            }

            val extras = LinkedHashMap<String, String>()
            for (key in o.keys()) {
                if (key in KNOWN_KEYS) continue
                rawText(o.opt(key))?.let { extras[key] = it }
            }

            return SharedProfile(
                version = o.optInt("version", VERSION).coerceAtLeast(VERSION),
                updatedAt = o.optLong("updatedAt", 0L),
                favorites = favorites,
                dislikes = dislikes,
                recent = recent,
                history = history,
                playlists = playlists,
                settings = settings,
                searchHistory = search,
                extraTopLevel = extras,
                extraSettings = extraSettings,
            )
        }

        /**
         * Merges two documents following docs/sync.md: every record keeps the side with the
         * bigger timestamp, playlists are one unit keyed by `id`, history is a union keyed by
         * `id`, settings merge per field. Applying it twice with the same inputs gives the same
         * result, which is what makes repeated syncs cheap and lossless.
         */
        fun merge(remote: SharedProfile, local: SharedProfile): SharedProfile {
            val favorites = mergeFlags(remote.favorites, local.favorites)
            val dislikes = mergeFlags(remote.dislikes, local.dislikes)
            val recent = mergeRecent(remote.recent, local.recent)
            val history = mergeHistory(remote.history, local.history)
            val playlists = mergePlaylists(remote.playlists, local.playlists)

            val settings = LinkedHashMap<String, SettingEntry>()
            for (name in remote.settings.keys + local.settings.keys) {
                val a = remote.settings[name]
                val b = local.settings[name]
                val pick = when {
                    a == null -> b
                    b == null -> a
                    a.at > b.at -> a
                    b.at > a.at -> b
                    a.value == b.value -> a
                    // Same millisecond on both ends: pick deterministically so both ends agree.
                    else -> if (valueSignature(a.value) >= valueSignature(b.value)) a else b
                }
                if (pick != null) settings[name] = pick
            }

            val search = mergeSearch(remote.searchHistory, local.searchHistory)
            val updatedAt = maxOf(
                remote.updatedAt,
                local.updatedAt,
                favorites.maxOfOrNull { it.at } ?: 0L,
                dislikes.maxOfOrNull { it.at } ?: 0L,
                recent.maxOfOrNull { it.at } ?: 0L,
                history.maxOfOrNull { it.at } ?: 0L,
                playlists.maxOfOrNull { it.updatedAt } ?: 0L,
                settings.values.maxOfOrNull { it.at } ?: 0L,
                search.maxOfOrNull { it.at } ?: 0L,
            )
            return SharedProfile(
                version = maxOf(remote.version, local.version, VERSION),
                updatedAt = updatedAt,
                favorites = favorites,
                dislikes = dislikes,
                recent = recent,
                history = history,
                playlists = playlists,
                settings = settings,
                searchHistory = search,
                extraTopLevel = remote.extraTopLevel + local.extraTopLevel,
                extraSettings = remote.extraSettings + local.extraSettings,
            )
        }

        /** Favourite / dislike merge: per key the later `at` wins, ties prefer the `on = false` tombstone. */
        fun mergeFlags(a: List<FlagEntry>, b: List<FlagEntry>): List<FlagEntry> {
            val map = LinkedHashMap<String, FlagEntry>()
            for (e in a + b) {
                val old = map[e.key]
                map[e.key] = when {
                    old == null -> e
                    e.at > old.at -> e
                    e.at < old.at -> old
                    else -> if (!e.on) e else old
                }
            }
            return map.values.sortedBy { it.key }
        }

        /** Playlist merge: per sync id the bigger [PlaylistEntry.updatedAt] wins, ties prefer deletion. */
        fun mergePlaylists(a: List<PlaylistEntry>, b: List<PlaylistEntry>): List<PlaylistEntry> {
            val map = LinkedHashMap<String, PlaylistEntry>()
            for (e in a + b) {
                val old = map[e.id]
                map[e.id] = when {
                    old == null -> e
                    e.updatedAt > old.updatedAt -> e
                    e.updatedAt < old.updatedAt -> old
                    e.deleted != old.deleted -> if (e.deleted) e else old
                    playlistSignature(e) >= playlistSignature(old) -> e
                    else -> old
                }
            }
            return map.values.sortedBy { it.id }
        }

        private fun mergeRecent(a: List<RecentEntry>, b: List<RecentEntry>): List<RecentEntry> {
            val map = LinkedHashMap<String, RecentEntry>()
            for (e in a + b) {
                val old = map[e.key]
                map[e.key] = when {
                    old == null -> e
                    e.at > old.at -> e
                    e.at < old.at -> old
                    // Same instant: take the bigger counter, and never sum the two ends.
                    e.count > old.count -> e
                    e.count < old.count -> old
                    else -> e
                }
            }
            return map.values.sortedBy { it.key }
        }

        private fun mergeHistory(a: List<HistoryEntry>, b: List<HistoryEntry>): List<HistoryEntry> {
            val map = LinkedHashMap<String, HistoryEntry>()
            for (e in a + b) {
                val old = map[e.id]
                map[e.id] = when {
                    old == null -> e
                    e.at > old.at -> e
                    e.at < old.at -> old
                    e.listenMs > old.listenMs -> e
                    e.listenMs < old.listenMs -> old
                    else -> e
                }
            }
            return map.values.sortedBy { it.id }
        }

        private fun mergeSearch(a: List<SearchEntry>, b: List<SearchEntry>): List<SearchEntry> {
            val map = LinkedHashMap<String, SearchEntry>()
            for (e in a + b) {
                val old = map[e.value]
                map[e.value] = when {
                    old == null -> e
                    e.at >= old.at -> e
                    else -> old
                }
            }
            return map.values.sortedWith(compareByDescending<SearchEntry> { it.at }.thenBy { it.value })
        }

        private fun playlistSignature(p: PlaylistEntry): String = buildString {
            append(p.name).append('|').append(p.createdAt)
            for (song in p.songs) append('|').append(song.key).append(':').append(song.addedAt)
        }

        private fun valueSignature(v: SettingValue): String = when (v) {
            is SettingValue.Num -> "n:${v.value}"
            is SettingValue.Flag -> "b:${v.value}"
            is SettingValue.Text -> "s:${v.value}"
            is SettingValue.Nums -> "a:${v.value.joinToString(",")}"
        }

        // ---- JSON in / out -------------------------------------------------------------

        private fun parseFlags(a: JSONArray?): List<FlagEntry> {
            if (a == null) return emptyList()
            val out = ArrayList<FlagEntry>(a.length())
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val key = o.optString("key", "").trim()
                if (key.isEmpty()) continue
                out += FlagEntry(key, o.optBoolean("on", true), o.optLong("at", 0L))
            }
            return out
        }

        private fun parseRecent(a: JSONArray?): List<RecentEntry> {
            if (a == null) return emptyList()
            val out = ArrayList<RecentEntry>(a.length())
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val key = o.optString("key", "").trim()
                if (key.isEmpty()) continue
                out += RecentEntry(key, o.optLong("at", 0L), o.optInt("count", 1))
            }
            return out
        }

        private fun parseHistory(a: JSONArray?): List<HistoryEntry> {
            if (a == null) return emptyList()
            val out = ArrayList<HistoryEntry>(a.length())
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val key = o.optString("key", "").trim()
                if (key.isEmpty()) continue
                val at = o.optLong("at", 0L)
                val id = o.optString("id", "").ifBlank {
                    "h-$at-${Integer.toHexString(key.hashCode())}"
                }
                out += HistoryEntry(id, key, at, o.optLong("listenMs", 0L))
            }
            return out
        }

        private fun parsePlaylists(a: JSONArray?): List<PlaylistEntry> {
            if (a == null) return emptyList()
            val out = ArrayList<PlaylistEntry>(a.length())
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty()) continue
                val songs = ArrayList<PlaylistSongEntry>()
                o.optJSONArray("songs")?.let { sa ->
                    for (j in 0 until sa.length()) {
                        val so = sa.optJSONObject(j) ?: continue
                        val key = so.optString("key", "").trim()
                        if (key.isEmpty()) continue
                        songs += PlaylistSongEntry(key, so.optLong("addedAt", 0L))
                    }
                }
                out += PlaylistEntry(
                    id = id,
                    name = o.optString("name", ""),
                    createdAt = o.optLong("createdAt", 0L),
                    updatedAt = o.optLong("updatedAt", 0L),
                    deleted = o.optBoolean("deleted", false),
                    songs = songs,
                )
            }
            return out
        }

        private fun valueOf(v: Any?): SettingValue? = when (v) {
            null, JSONObject.NULL -> null
            is Boolean -> SettingValue.Flag(v)
            is String -> SettingValue.Text(v)
            is Int -> SettingValue.Num(v)
            is Long -> SettingValue.Num(v.toInt())
            is Number -> SettingValue.Num(v.toInt())
            is JSONArray -> SettingValue.Nums(
                (0 until v.length()).mapNotNull { index ->
                    if (v.isNull(index)) null else v.optInt(index, 0)
                }
            )
            else -> null
        }

        private fun encodeValue(v: SettingValue): Any = when (v) {
            is SettingValue.Num -> v.value
            is SettingValue.Flag -> v.value
            is SettingValue.Text -> v.value
            is SettingValue.Nums -> JSONArray(v.value)
        }

        /** Canonical JSON text of a value, used to keep tie-breaks deterministic. */
        private fun rawText(v: Any?): String? = when (v) {
            null, JSONObject.NULL -> null
            is JSONObject -> v.toString()
            is JSONArray -> v.toString()
            is String -> JSONObject.quote(v)
            is Number, is Boolean -> v.toString()
            else -> null
        }

        private fun <T> arrayOf(items: List<T>, build: (T) -> JSONObject): JSONArray {
            val a = JSONArray()
            for (item in items) a.put(build(item))
            return a
        }

        /**
         * Puts a value back by parsing it as JSON first, so preserved fields keep their original
         * type (number, string, object, array) instead of turning into strings.
         */
        private fun putRaw(target: JSONObject, key: String, raw: String) {
            val wrapper = runCatching { JSONObject("{\"v\":$raw}") }.getOrNull()
            if (wrapper != null) target.put(key, wrapper.get("v")) else target.put(key, raw)
        }
    }

    private fun render(): JSONObject {
        val o = JSONObject()
        o.put("version", version)
        o.put("updatedAt", updatedAt)
        o.put(
            "favorites",
            arrayOf(favorites.sortedBy { it.key }) { e ->
                JSONObject().put("key", e.key).put("on", e.on).put("at", e.at)
            },
        )
        o.put(
            "dislikes",
            arrayOf(dislikes.sortedBy { it.key }) { e ->
                JSONObject().put("key", e.key).put("on", e.on).put("at", e.at)
            },
        )
        o.put(
            "recent",
            arrayOf(recent.sortedBy { it.key }) { e ->
                JSONObject().put("key", e.key).put("at", e.at).put("count", e.count)
            },
        )
        o.put(
            "history",
            arrayOf(history.sortedBy { it.id }) { e ->
                JSONObject().put("id", e.id).put("key", e.key).put("at", e.at).put("listenMs", e.listenMs)
            },
        )
        o.put(
            "playlists",
            arrayOf(playlists.sortedBy { it.id }) { p ->
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("createdAt", p.createdAt)
                    .put("updatedAt", p.updatedAt)
                    .put("deleted", p.deleted)
                    .put(
                        "songs",
                        arrayOf(p.songs) { s -> JSONObject().put("key", s.key).put("addedAt", s.addedAt) },
                    )
            },
        )
        val settingsJson = JSONObject()
        for (name in settings.keys.sorted()) {
            val entry = settings.getValue(name)
            settingsJson.put(name, JSONObject().put("v", encodeValue(entry.value)).put("at", entry.at))
        }
        for (name in extraSettings.keys.sorted()) {
            putRaw(settingsJson, name, extraSettings.getValue(name))
        }
        o.put("settings", settingsJson)
        o.put(
            "searchHistory",
            arrayOf(searchHistory.sortedWith(compareByDescending<SearchEntry> { it.at }.thenBy { it.value })) { e ->
                JSONObject().put("v", e.value).put("at", e.at)
            },
        )
        for (name in extraTopLevel.keys.sorted()) {
            putRaw(o, name, extraTopLevel.getValue(name))
        }
        return o
    }
}
