package com.musicapp.ui.components

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

private val placeholderPalettes = listOf(
    listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)),
    listOf(Color(0xFF1DB954), Color(0xFF1ED760)),
    listOf(Color(0xFFE1338C), Color(0xFFF573A0)),
    listOf(Color(0xFF509BF5), Color(0xFF8FC3FF)),
    listOf(Color(0xFFFF6437), Color(0xFFFFB347)),
    listOf(Color(0xFFB49BC8), Color(0xFFE0D3EB)),
    listOf(Color(0xFF0D7377), Color(0xFF14BDEB)),
    listOf(Color(0xFF8C1932), Color(0xFFE91429)),
)

fun placeholderBrush(seed: Long): Brush {
    val n = placeholderPalettes.size.toLong()
    val p = placeholderPalettes[(((seed % n) + n) % n).toInt()]
    return Brush.linearGradient(p)
}