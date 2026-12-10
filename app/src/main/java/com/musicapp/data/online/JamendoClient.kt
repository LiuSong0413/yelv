package com.musicapp.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class JamendoTrack(
    val id: String,
    val name: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val streamUrl: String,
    val downloadUrl: String,
    val image: String,
    val license: String,
)

@Singleton
class JamendoClient @Inject constructor() {
    suspend fun search(query: String, clientId: String): List<JamendoTrack> = withContext(Dispatchers.IO) {
        val url = "https://api.jamendo.com/v3.0/tracks/?client_id=" + URLEncoder.encode(clientId, "UTF-8") +
            "&format=json&limit=30&audioformat=mp32&search=" + URLEncoder.encode(query.ifBlank { " " }, "UTF-8")
        val root = JSONObject(get(url))
        val results = root.optJSONArray("results") ?: return@withContext emptyList()
        (0 until results.length()).map { i ->
            val t = results.getJSONObject(i)
            JamendoTrack(
                id = t.getString("id"),
                name = t.optString("name", ""),
                artist = t.optString("artist_name", ""),
                album = t.optString("album_name", ""),
                durationMs = t.optLong("duration", 0) * 1000,
                streamUrl = t.optString("audio", ""),
                downloadUrl = t.optString("audiodownload", ""),
                image = t.optString("album_image", ""),
                license = t.optString("license_ccurl", ""),
            )
        }.filter { it.streamUrl.isNotBlank() }
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}