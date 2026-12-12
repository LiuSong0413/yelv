package com.musicapp.data.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.inject.Inject
import javax.inject.Singleton

data class RecognizedSong(val title: String, val artist: String)

@Singleton
class SongRecognizer @Inject constructor() {
    suspend fun recognize(token: String, pcm: ByteArray, sampleRate: Int): RecognizedSong =
        withContext(Dispatchers.IO) {
            if (token.isBlank()) throw IllegalStateException("还没有填写识别令牌")
            val wav = pcmToWav(pcm, sampleRate)
            val boundary = "----YelvBoundary"
            val body = ByteArrayOutputStream()
            fun field(name: String, value: String) {
                body.write("--$boundary\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
            }
            field("api_token", token)
            field("return", "apple_music,spotify")
            body.write(
                "--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"sample.wav\"\r\nContent-Type: audio/wav\r\n\r\n"
                    .toByteArray(),
            )
            body.write(wav)
            body.write("\r\n--$boundary--\r\n".toByteArray())
            val conn = (URL("https://api.audd.io/").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 12000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray()) }
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                val root = JSONObject(text)
                if (root.optString("status") != "success") {
                    throw IllegalStateException(root.optString("error", "没有识别到"))
                }
                val result = root.optJSONObject("result") ?: throw IllegalStateException("没有听出这首歌")
                RecognizedSong(
                    title = result.optString("title").ifBlank { "未知曲目" },
                    artist = result.optString("artist").ifBlank { "未知艺人" },
                )
            } finally {
                conn.disconnect()
            }
        }
}

private fun pcmToWav(pcm: ByteArray, sampleRate: Int): ByteArray {
    val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
    header.put("RIFF".toByteArray())
    header.putInt(36 + pcm.size)
    header.put("WAVE".toByteArray())
    header.put("fmt ".toByteArray())
    header.putInt(16)
    header.putShort(1)
    header.putShort(1)
    header.putInt(sampleRate)
    header.putInt(sampleRate * 2)
    header.putShort(2)
    header.putShort(16)
    header.put("data".toByteArray())
    header.putInt(pcm.size)
    return header.array() + pcm
}
