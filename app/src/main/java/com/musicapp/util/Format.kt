package com.musicapp.util

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

fun playStat(count: Int, listenMs: Long): String =
    if (listenMs > 0) "$count 次 · ${formatListen(listenMs)}" else "$count 次"

fun formatListen(ms: Long): String {
    if (ms <= 0) return "0 分钟"
    if (ms < 60_000) return "${(ms / 1000).coerceAtLeast(1)} 秒"
    val min = ms / 60_000
    val h = min / 60
    val m = min % 60
    return if (h > 0) "${h} 小时 ${m} 分" else "${m} 分钟"
}

fun formatRemaining(ms: Long): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}