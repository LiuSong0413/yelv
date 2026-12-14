package com.musicapp.data.repo

import com.musicapp.data.model.Song
import com.musicapp.data.model.artistNames
import com.musicapp.data.model.genreName

enum class SmartKind(val label: String) {
    MOOD("情绪"),
    ARTIST("歌手"),
    GENRE("流派"),
    ERA("年代"),
}

data class SmartPlaylist(
    val key: String,
    val title: String,
    val subtitle: String,
    val kind: SmartKind,
    val tone: Int,
    val songs: List<Song>,
)

/** Collections derived from the tags already on the files — no manual curation, no stored rows. */
object SmartPlaylists {
    private const val MIN_MOOD = 3
    private const val MIN_GROUP = 3
    private const val MIN_ERA = 4

    private data class Mood(
        val key: String,
        val title: String,
        val subtitle: String,
        val words: List<String>,
    )

    private val moods = listOf(
        Mood(
            "night", "深夜电台", "低语、氛围与慢拍",
            listOf("ambient", "氛围", "downtempo", "chill", "lo-fi", "lofi", "jazz", "爵士", "soul", "灵魂", "r&b", "dream pop", "trip-hop", "bedroom"),
        ),
        Mood(
            "pulse", "心跳加速", "电子、舞曲与高能节拍",
            listOf("house", "techno", "trance", "electro", "电子", "dance", "舞曲", "edm", "drum", "bass", "garage", "breakbeat", "club", "rave", "hardcore"),
        ),
        Mood(
            "soft", "温柔时刻", "抒情、民谣与原声",
            listOf("ballad", "抒情", "folk", "民谣", "acoustic", "原声", "piano", "钢琴", "singer", "唱作", "治愈", "温柔", "ballade"),
        ),
        Mood(
            "focus", "专注心流", "纯音乐与长线条",
            listOf("instrumental", "纯音乐", "post-rock", "后摇", "classical", "古典", "soundtrack", "原声带", "score", "配乐", "ambient", "氛围", "minimal"),
        ),
        Mood(
            "urban", "街头律动", "嘻哈、说唱与节奏",
            listOf("hip-hop", "hiphop", "rap", "说唱", "嘻哈", "trap", "grime", "urban", "节奏布鲁斯", "funk", "放克"),
        ),
        Mood(
            "retro", "复古回声", "老歌与旧日音色",
            listOf("oldies", "复古", "retro", "disco", "motown", "经典", "怀旧", "city pop", "昭和"),
        ),
    )

    fun build(songs: List<Song>, blocked: Set<String> = emptySet()): List<SmartPlaylist> {
        val pool = songs.filter { it.mediaId !in blocked }
        if (pool.isEmpty()) return emptyList()
        val out = mutableListOf<SmartPlaylist>()

        moods.forEachIndexed { index, mood ->
            val hits = pool.filter { song -> matchesMood(song, mood) }
            if (hits.size >= MIN_MOOD) {
                out += SmartPlaylist(
                    key = "mood:${mood.key}",
                    title = mood.title,
                    subtitle = mood.subtitle,
                    kind = SmartKind.MOOD,
                    tone = index,
                    songs = hits.sortedWith(compareBy({ it.artist }, { it.title })),
                )
            }
        }

        pool.flatMap { song -> artistNames(song.artist).map { it to song } }
            .groupBy { it.first.lowercase() }
            .map { (_, pairs) -> pairs.first().first to pairs.map { it.second } }
            .filter { it.second.size >= MIN_GROUP }
            .sortedWith(compareByDescending<Pair<String, List<Song>>> { it.second.size }.thenBy { it.first })
            .take(6)
            .forEach { (name, list) ->
                out += SmartPlaylist(
                    key = "artist:$name",
                    title = name,
                    subtitle = "${list.size} 首 · 这位歌手的全部",
                    kind = SmartKind.ARTIST,
                    tone = 6,
                    songs = list.sortedWith(compareBy({ it.album }, { it.track }, { it.title })),
                )
            }

        pool.filter { it.genre.isNotBlank() }
            .groupBy { com.musicapp.data.model.genreKey(it.genre) }
            .filter { it.value.size >= MIN_GROUP }
            .entries.sortedWith(compareByDescending<Map.Entry<String, List<Song>>> { it.value.size }.thenBy { it.key })
            .take(6)
            .forEach { (_, list) ->
                val name = list.groupingBy { com.musicapp.data.model.genreName(it.genre) }.eachCount().maxBy { it.value }.key
                out += SmartPlaylist(
                    key = "genre:$name",
                    title = name,
                    subtitle = "${list.size} 首 · 同一种声音",
                    kind = SmartKind.GENRE,
                    tone = 7,
                    songs = list.sortedWith(compareBy({ it.artist }, { it.album }, { it.title })),
                )
            }

        pool.filter { it.year > 0 }
            .groupBy { it.year / 10 * 10 }
            .filter { it.value.size >= MIN_ERA }
            .entries.sortedByDescending { it.key }
            .take(4)
            .forEach { (decade, list) ->
                out += SmartPlaylist(
                    key = "era:$decade",
                    title = "${decade} 年代",
                    subtitle = "${list.size} 首 · $decade–${decade + 9}",
                    kind = SmartKind.ERA,
                    tone = 8,
                    songs = list.sortedWith(compareBy({ it.year }, { it.artist }, { it.title })),
                )
            }

        return out
    }

    private fun matchesMood(song: Song, mood: Mood): Boolean {
        val text = "${song.genre} ${song.album} ${song.title} ${song.intro}".lowercase()
        return mood.words.any { word ->
            if (word.any { it.code > 127 }) word in text
            else Regex("(?<![a-z0-9])${Regex.escape(word)}(?![a-z0-9])").containsMatchIn(text)
        }
    }
}