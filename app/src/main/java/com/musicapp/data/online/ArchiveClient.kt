package com.musicapp.data.online

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class OnlineItem(
    val id: String,
    val title: String,
    val creator: String,
    val collection: String,
) {
    val coverUrl: String get() = "https://archive.org/services/img/$id"
}

data class OnlineTrack(
    val name: String,
    val title: String,
    val format: String,
    val durationMs: Long,
    val url: String,
)

@Singleton
class ArchiveClient @Inject constructor() {
    suspend fun search(query: String, collection: String?): List<OnlineItem> = withContext(Dispatchers.IO) {
        val coll = collection?.let { "collection:$it" }
            ?: "collection:(etree OR netlabels OR ccmixter OR 78rpm)"
        val q = if (query.isBlank()) "*:*" else "(${query.trim()})"
        val expr = "mediatype:audio AND $q AND $coll"
        val url = "https://archive.org/advancedsearch.php?q=" +
            URLEncoder.encode(expr, "UTF-8") +
            "&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=collection&rows=40&output=json"
        val root = JSONObject(get(url))
        val docs = root.getJSONObject("response").getJSONArray("docs")
        (0 until docs.length()).map { i ->
            val d = docs.getJSONObject(i)
            OnlineItem(
                id = d.getString("identifier"),
                title = text(d, "title", d.getString("identifier")),
                creator = text(d, "creator", "未知艺人"),
                collection = text(d, "collection", ""),
            )
        }
    }

    suspend fun item(id: String): OnlineItem = withContext(Dispatchers.IO) {
        val meta = JSONObject(get("https://archive.org/metadata/$id"))
        val m = meta.getJSONObject("metadata")
        OnlineItem(
            id = id,
            title = text(m, "title", id),
            creator = text(m, "creator", "未知艺人"),
            collection = text(m, "collection", ""),
        )
    }

    suspend fun tracks(itemId: String): List<OnlineTrack> = withContext(Dispatchers.IO) {
        val meta = JSONObject(get("https://archive.org/metadata/$itemId"))
        val files = meta.getJSONArray("files")
        val wanted = setOf("VBR MP3", "128Kbps MP3", "64Kbps MP3", "MP3", "Ogg Vorbis", "FLAC")
        val out = ArrayList<OnlineTrack>()
        for (i in 0 until files.length()) {
            val f = files.getJSONObject(i)
            val format = f.optString("format", "")
            if (format !in wanted) continue
            val name = f.getString("name")
            if (name.endsWith("_meta.xml") || name.endsWith("_files.xml")) continue
            out += OnlineTrack(
                name = name,
                title = f.optString("title", name.substringAfterLast('/').substringBeforeLast('.')),
                format = format,
                durationMs = parseLength(f.optString("length", "0")),
                url = "https://archive.org/download/$itemId/" + Uri.encode(name),
            )
        }
        out
    }

    private fun text(obj: JSONObject, key: String, fallback: String): String {
        val value = obj.opt(key) ?: return fallback
        val raw = when (value) {
            is String -> value
            is org.json.JSONArray -> (0 until value.length()).joinToString(", ") { value.optString(it) }
            else -> value.toString()
        }.trim()
        return raw.ifBlank { fallback }
    }

    private fun parseLength(s: String): Long {
        if (s.contains(':')) {
            val parts = s.split(":")
            var sec = 0L
            parts.forEach { sec = sec * 60 + (it.toLongOrNull() ?: 0L) }
            return sec * 1000
        }
        return ((s.toDoubleOrNull() ?: 0.0) * 1000).toLong()
    }

    private fun get(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("User-Agent", "MusicApp/1.3 (local player; contact: none)")
        try {
            if (conn.responseCode !in 200..299) throw java.io.IOException("HTTP ${conn.responseCode}")
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}