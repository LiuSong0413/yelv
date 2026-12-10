package com.musicapp.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class CcTrack(
    val id: String,
    val name: String,
    val artist: String,
    val durationMs: Long,
    val streamUrl: String,
    val license: String,
)

@Singleton
class CcMixterClient @Inject constructor() {
    suspend fun search(query: String): List<CcTrack> = withContext(Dispatchers.IO) {
        val q = query.trim()
        val url = buildString {
            append("https://ccmixter.org/api/query?f=json&limit=30&datasource=uploads")
            if (q.isNotBlank()) append("&search=").append(URLEncoder.encode(q, "UTF-8"))
        }
        val arr = JSONArray(get(url))
        (0 until arr.length()).mapNotNull { i -> toTrack(arr.optJSONObject(i)) }
    }

    private fun toTrack(item: JSONObject?): CcTrack? {
        if (item == null) return null
        val files = item.optJSONArray("files") ?: return null
        val file = (0 until files.length()).map { files.getJSONObject(it) }.firstOrNull { f ->
            val nick = f.optString("file_nicname")
            val mime = f.optJSONObject("file_format_info")?.optString("mime_type").orEmpty()
            nick == "mp3" || mime == "audio/mpeg" || f.optString("file_name").endsWith(".mp3", true)
        } ?: return null
        val url = file.optString("download_url")
        if (url.isBlank()) return null
        val info = file.optJSONObject("file_format_info")
        return CcTrack(
            id = item.optString("upload_id", file.optString("file_id")),
            name = item.optString("upload_name", file.optString("file_name")),
            artist = item.optString("user_name", ""),
            durationMs = parseClock(info?.optString("ps").orEmpty()),
            streamUrl = url,
            license = item.optString("license_name", "CC"),
        )
    }

    private fun parseClock(s: String): Long {
        if (!s.contains(':')) return ((s.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        var sec = 0L
        s.split(':').forEach { sec = sec * 60 + (it.toLongOrNull() ?: 0L) }
        return sec * 1000
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 12000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "MusicApp/1.9 (com.musicapp)")
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
