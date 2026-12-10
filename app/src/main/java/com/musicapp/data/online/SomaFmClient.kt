package com.musicapp.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton

data class RadioChannel(
    val id: String,
    val name: String,
    val genre: String,
    val description: String,
    val image: String,
    val listeners: String,
)

@Singleton
class SomaFmClient @Inject constructor() {
    suspend fun channels(): List<RadioChannel> = withContext(Dispatchers.IO) {
        val xml = get("https://somafm.com/channels.xml")
        val out = ArrayList<RadioChannel>()
        val channelRe = Regex("<channel\\s+id=\"([^\"]+)\"[^>]*>([\\s\\S]*?)</channel>")
        channelRe.findAll(xml).forEach { m ->
            val id = m.groupValues[1]
            val body = m.groupValues[2]
            fun tag(t: String): String {
                val raw = Regex("<$t>([\\s\\S]*?)</$t>").find(body)?.groupValues?.get(1)?.trim() ?: ""
                return Regex("<!\\[CDATA\\[([\\s\\S]*?)\\]\\]>").find(raw)?.groupValues?.get(1)?.trim() ?: raw
            }
            out += RadioChannel(
                id = id,
                name = tag("title"),
                genre = tag("genre"),
                description = tag("description"),
                image = tag("xlimage").ifBlank { tag("image") },
                listeners = tag("listeners"),
            )
        }
        out
    }

    suspend fun streamUrl(id: String): String = withContext(Dispatchers.IO) {
        val pls = get("https://somafm.com/$id.pls")
        Regex("File1=(.+)").find(pls)?.groupValues?.get(1)?.trim()
            ?: "https://ice1.somafm.com/$id-128-mp3"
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