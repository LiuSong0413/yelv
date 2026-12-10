package com.musicapp.lyrics

data class LyricLine(val timeMs: Long, val text: String)

object LrcParser {
    private val timeTag = Regex("\\[(\\d{1,2}):(\\d{1,2})(?:[.:](\\d{1,3}))?]")
    private val wordTag = Regex("<\\d{1,2}:\\d{1,2}(?:[.:]\\d{1,3})?>")
    private val offsetTag = Regex("\\[offset:\\s*(-?\\d+)\\s*]")

    fun parse(content: String): List<LyricLine> {
        // 正 offset 表示歌词整体提前
        val offset = offsetTag.find(content)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()
        content.lineSequence().forEach { line ->
            val matches = timeTag.findAll(line).toList()
            if (matches.isEmpty()) return@forEach
            val parts = mutableListOf<String>()
            for (i in matches.indices) {
                val start = matches[i].range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else line.length
                val piece = wordTag.replace(line.substring(start, end), "").trim()
                if (piece.isNotBlank()) parts += piece
            }
            val text = parts.joinToString(" ")
            if (text.isBlank()) return@forEach
            val m = matches.first()
            val min = m.groupValues[1].toLong()
            val sec = m.groupValues[2].toLong()
            val fracStr = m.groupValues[3]
            val frac = when (fracStr.length) {
                1 -> fracStr.toLong() * 100
                2 -> fracStr.toLong() * 10
                3 -> fracStr.toLong()
                else -> 0L
            }
            lines += LyricLine(min * 60_000 + sec * 1000 + frac - offset, text)
        }
        val sorted = lines.sortedBy { it.timeMs }
        if (sorted.isEmpty() && content.isNotBlank()) {
            return content.lines().filter { it.isNotBlank() }.map { LyricLine(-1L, it.trim()) }
        }
        return sorted
    }
}