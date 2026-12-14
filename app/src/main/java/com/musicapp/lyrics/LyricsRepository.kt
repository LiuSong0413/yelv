package com.musicapp.lyrics

import android.content.Context
import com.musicapp.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsStore: com.musicapp.data.prefs.SettingsStore,
) {
    init {
        java.util.logging.Logger.getLogger("org.jaudiotagger").level = java.util.logging.Level.OFF
    }

    suspend fun load(song: Song): List<LyricLine> = withContext(Dispatchers.IO) {
        val dir = settingsStore.settings.first().sidecarDir
        val lines = sidecar(song, dir) ?: embedded(song).takeIf { it.isNotEmpty() } ?: remote(song)
        if (lines.isEmpty()) lines else attachTranslation(lines, song, dir)
    }

    private fun sidecar(song: Song, dir: String): List<LyricLine>? {
        val lrc = com.musicapp.util.Sidecar.lrcFile(song.path, dir) ?: return null
        return runCatching { LrcParser.parse(lrc.readText()) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun embedded(song: Song): List<LyricLine> = runCatching {
        val tag = AudioFileIO.read(File(song.path)).tag ?: return@runCatching emptyList()
        val text = tag.getFirst(FieldKey.LYRICS)
        if (text.isNullOrBlank()) emptyList() else LrcParser.parse(text)
    }.getOrDefault(emptyList())

    private fun remote(song: Song): List<LyricLine> {
        val body = runCatching { fromLrcLib(song) }.getOrNull() ?: return emptyList()
        return LrcParser.parse(body)
    }

    // NetEase cues its translation to the original lines, but the stamps drift a bit.
    private fun attachTranslation(lines: List<LyricLine>, song: Song, dir: String): List<LyricLine> {
        val file = com.musicapp.util.Sidecar.translationFile(song.path, dir) ?: return lines
        val tr = runCatching { LrcParser.parse(file.readText()) }.getOrNull()
            ?.filter { it.timeMs >= 0 && it.text.isNotBlank() }.orEmpty()
        if (tr.isEmpty()) return lines
        val used = HashSet<Int>()
        return lines.map { line ->
            if (line.timeMs < 0) line else {
                val idx = tr.indices
                    .filter { it !in used }
                    .minByOrNull { kotlin.math.abs(tr[it].timeMs - line.timeMs) }
                val hit = idx?.takeIf { kotlin.math.abs(tr[it].timeMs - line.timeMs) <= 900 }
                if (hit != null) used += hit
                line.copy(translation = if (hit != null) tr[hit].text else "")
            }
        }
    }

    private val misses = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun fromLrcLib(song: Song): String? {
        val (artist, title) = resolveNames(song)
        if (title.isBlank()) return null
        val duration = (song.durationMs / 1000).toInt()
        val key = "$artist|$title|$duration"
        if (key in misses) return null
        val cached = File(File(context.cacheDir, "lyrics").apply { mkdirs() }, key.hashCode().toUInt().toString(16) + ".lrc")
        if (cached.isFile) {
            val text = cached.readText()
            if (text.isNotBlank()) return text
        }
        val text = lookup(artist, title, duration)
            ?: artist.split(Regex("""\s*[&/、]\s*""")).firstOrNull()?.trim()?.takeIf { it.isNotBlank() && it != artist }
                ?.let { lookup(it, title, duration) }
        if (text.isNullOrBlank()) {
            misses.add(key)
            return null
        }
        cached.writeText(text)
        return text
    }

    private fun resolveNames(song: Song): Pair<String, String> {
        var artist = song.artist.trim()
        var title = song.title.trim()
        val unknown = artist.isBlank() || artist.equals("<unknown>", true) || artist == "未知艺人"
        if (unknown && " - " in title) {
            val parts = title.split(" - ", limit = 2)
            artist = parts[0].trim()
            title = parts[1].trim()
        } else if (artist.isNotBlank() && title.startsWith(artist) && " - " in title) {
            title = title.substringAfter(" - ").trim()
        }
        title = title.replace(Regex("\\s*\\((?:feat|ft)\\.[^)]*\\)", RegexOption.IGNORE_CASE), "").trim()
        return artist to title
    }

    private fun lookup(artist: String, title: String, duration: Int): String? =
        fetchExact(artist, title, duration) ?: fetchSearch(artist, title, duration)

    private fun fetchExact(artist: String, title: String, duration: Int): String? {
        val url = "https://lrclib.net/api/get?artist_name=${enc(artist)}&track_name=${enc(title)}&duration=$duration"
        val body = http(url) ?: return null
        return pickLyrics(org.json.JSONObject(body), title, duration)
    }

    private fun fetchSearch(artist: String, title: String, duration: Int): String? {
        val url = "https://lrclib.net/api/search?artist_name=${enc(artist)}&track_name=${enc(title)}"
        val body = http(url) ?: return null
        val arr = org.json.JSONArray(body)
        var best: org.json.JSONObject? = null
        var bestScore = Int.MAX_VALUE
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val score = matchScore(item, title, duration)
            if (score < bestScore) {
                bestScore = score
                best = item
            }
        }
        if (best == null || bestScore > 15) return null
        return pickLyrics(best, title, duration)
    }

    private fun matchScore(item: org.json.JSONObject, title: String, duration: Int): Int {
        val name = item.optString("trackName")
        if (!titlesClose(name, title)) return 100
        val got = item.optDouble("duration", -1.0).toInt()
        val delta = if (got < 0 || duration <= 0) 5 else kotlin.math.abs(got - duration)
        if (delta > 8) return 100
        val hasLyrics = item.optString("syncedLyrics").isNotBlank() || item.optString("plainLyrics").isNotBlank()
        return delta + if (hasLyrics) 0 else 20
    }

    private fun titlesClose(a: String, b: String): Boolean {
        fun core(s: String) = s.lowercase().substringBefore("(").substringBefore("（").trim()
        val x = core(a)
        val y = core(b)
        return x.isNotBlank() && (x == y || x.startsWith(y) || y.startsWith(x))
    }

    private fun pickLyrics(item: org.json.JSONObject, title: String, duration: Int): String? {
        if (!titlesClose(item.optString("trackName").ifBlank { title }, title)) return null
        val got = item.optDouble("duration", duration.toDouble()).toInt()
        if (duration > 0 && got > 0 && kotlin.math.abs(got - duration) > 8) return null
        val synced = item.optString("syncedLyrics")
        if (synced.isNotBlank()) return synced
        val plain = item.optString("plainLyrics")
        return plain.ifBlank { null }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun http(url: String): String? {
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 12000
            setRequestProperty("User-Agent", "MusicApp/1.7 (com.musicapp)")
            instanceFollowRedirects = true
        }
        return try {
            if (conn.responseCode != 200) null else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}