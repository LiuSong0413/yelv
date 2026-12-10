package com.musicapp.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.musicapp.playback.WAVE_BARS
import com.musicapp.ui.theme.SpotifyGreen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

@Composable
fun VisualizerBars(
    levels: StateFlow<FloatArray>?,
    playing: Boolean,
    forceSimulated: Boolean,
    modifier: Modifier = Modifier,
) {
    val display = remember { FloatArray(WAVE_BARS) }
    val target = remember { FloatArray(WAVE_BARS) }
    val sample = remember { FloatArray(WAVE_BARS) }
    val playingNow by rememberUpdatedState(playing)
    val simulatedNow by rememberUpdatedState(forceSimulated)
    var frame by remember { mutableIntStateOf(0) }
    LaunchedEffect(levels) {
        if (levels != null) {
            launch {
                levels.collect { incoming ->
                    for (i in sample.indices) sample[i] = incoming.getOrElse(i) { 0f }
                }
            }
        }
        var simTime = 0f
        var lastFrame = 0L
        var silentFor = 0
        while (isActive) {
            withFrameNanos { now ->
                val dt = if (lastFrame == 0L) 0.016f else ((now - lastFrame) / 1_000_000_000f).coerceIn(0.008f, 0.05f)
                lastFrame = now
                val energy = sample.maxOrNull() ?: 0f
                if (energy < 0.02f) silentFor++ else silentFor = 0
                val useSim = simulatedNow || (playingNow && silentFor > 18)
                if (useSim && playingNow) {
                    simTime += dt
                    dance(target, simTime)
                } else if (!playingNow) {
                    target.fill(0f)
                } else {
                    for (i in target.indices) target[i] = sample[i]
                }
                for (i in display.indices) {
                    val goal = target[i]
                    val k = if (goal > display[i]) 0.45f else 0.16f
                    display[i] += (goal - display[i]) * k
                }
            }
            frame++
        }
    }
    Canvas(modifier) {
        frame
        val w = size.width
        val h = size.height
        val n = display.size
        if (n == 0) return@Canvas
        val slot = w / n
        val barW = slot * 0.46f
        val gap = (slot - barW) / 2f
        val mid = h / 2f
        val maxHalf = h * 0.44f
        val radius = CornerRadius(barW / 2f)
        for (i in 0 until n) {
            val level = display[i].coerceIn(0f, 1f)
            val half = maxOf(barW * 0.55f, level * maxHalf)
            drawRoundRect(
                color = SpotifyGreen,
                topLeft = Offset(i * slot + gap, mid - half),
                size = Size(barW, half * 2f),
                cornerRadius = radius,
            )
        }
    }
}

private fun dance(out: FloatArray, time: Float) {
    val beat = 0.62f + 0.38f * max(0f, sin(time * 2.4f * PI.toFloat()))
    for (i in out.indices) {
        val x = i / (out.size - 1f)
        val env = sin(PI.toFloat() * x)
        val a = sin(time * 3.1f + x * 9.2f)
        val b = sin(time * 5.4f - x * 14f)
        out[i] = (env * (0.42f + 0.33f * a + 0.25f * b) * beat).coerceIn(0.04f, 1f)
    }
}
