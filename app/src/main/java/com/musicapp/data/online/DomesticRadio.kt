package com.musicapp.data.online

data class DomesticStation(val id: String, val name: String, val genre: String) {
    val streamUrl: String get() = "https://ls.qingting.fm/live/$id.m3u8"
}

object DomesticRadio {
    val stations = listOf(
        DomesticStation("4915", "音乐之声 · 中央广播电视总台", "华语流行"),
    )
}