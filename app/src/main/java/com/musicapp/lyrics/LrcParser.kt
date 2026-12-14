package com.musicapp.lyrics

data class LyricLine(val timeMs: Long, val text: String, val translation: String = "")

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
            val owned = matches.mapIndexed { i, m ->
                val start = m.range.last + 1
                val end = if (i + 1 < matches.size) matches[i + 1].range.first else line.length
                m to wordTag.replace(line.substring(start, end), "").trim()
            }.filter { it.second.isNotEmpty() }
            if (owned.isEmpty()) return@forEach
            if (owned.size == 1) {
                val text = owned[0].second
                matches.forEach { m -> lines += LyricLine(timestamp(m) - offset, text) }
            } else {
                owned.forEach { (m, text) -> lines += LyricLine(timestamp(m) - offset, text) }
            }
        }
        val sorted = lines.sortedBy { it.timeMs }
        if (sorted.isEmpty() && content.isNotBlank()) {
            return content.lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !it.startsWith("[") }
                .map { LyricLine(-1L, it) }
                .toList()
        }
        return sorted
    }

    private fun timestamp(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val fracStr = m.groupValues[3]
        val frac = when (fracStr.length) {
            1 -> fracStr.toLong() * 100
            2 -> fracStr.toLong() * 10
            3 -> fracStr.toLong()
            else -> 0L
        }
        return min * 60_000 + sec * 1000 + frac
    }
}