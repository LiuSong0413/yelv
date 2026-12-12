package com.musicapp.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musicapp.lyrics.LyricLine
import com.musicapp.ui.theme.LyricFont
import kotlin.math.abs

@Composable
fun LyricsView(
    lyrics: List<LyricLine>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    verticalPad: Dp = 120.dp,
    activeSize: TextUnit = 26.sp,
) {
    if (lyrics.isEmpty()) {
        Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "暂无歌词",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 18.sp,
                fontFamily = LyricFont,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }
    val synced = lyrics.first().timeMs >= 0
    val currentIndex = if (synced) lyrics.indexOfLast { it.timeMs <= positionMs }.coerceAtLeast(0) else -1
    val listState = rememberLazyListState()
    val accent = MaterialTheme.colorScheme.primary
    LaunchedEffect(currentIndex) {
        if (!synced || currentIndex < 0) return@LaunchedEffect
        val viewport = listState.layoutInfo.viewportSize.height
        val offset = if (viewport > 0) -(viewport * 0.36f).toInt() else -220
        listState.animateScrollToItem(currentIndex, scrollOffset = offset)
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = verticalPad),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(lyrics, key = { i, line -> "$i-${line.timeMs}" }) { i, line ->
            val distance = if (currentIndex < 0) 3 else abs(i - currentIndex)
            val active = synced && i == currentIndex
            val style = lineStyle(distance, active, if (active) activeSize else 18.sp)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = synced && line.timeMs >= 0) { onSeek(line.timeMs) }
                    .padding(horizontal = 28.dp, vertical = if (active) 16.dp else 9.dp),
            ) {
                if (line.text.isBlank()) {
                    Spacer(Modifier.height(if (active) 20.dp else 8.dp))
                } else {
                    Text(
                        line.text,
                        color = style.color,
                        fontSize = style.size,
                        fontWeight = style.weight,
                        fontFamily = LyricFont,
                        textAlign = TextAlign.Center,
                        lineHeight = style.size * 1.35f,
                    )
                    if (line.translation.isNotBlank()) {
                        Text(
                            line.translation,
                            color = if (active) accent.copy(alpha = 0.92f) else style.color.copy(alpha = style.color.alpha * 0.75f),
                            fontSize = style.size * 0.66f,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            lineHeight = style.size * 0.95f,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                }
                if (active) {
                    Box(
                        Modifier
                            .padding(top = 10.dp)
                            .width(22.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(accent),
                    )
                }
            }
        }
    }
}

private data class LineStyle(val color: Color, val size: TextUnit, val weight: FontWeight)

private fun lineStyle(distance: Int, active: Boolean, activeSize: TextUnit): LineStyle = when {
    active -> LineStyle(Color.White, activeSize, FontWeight.Black)
    distance == 1 -> LineStyle(Color.White.copy(alpha = 0.62f), activeSize * 0.69f, FontWeight.Medium)
    distance == 2 -> LineStyle(Color.White.copy(alpha = 0.34f), activeSize * 0.62f, FontWeight.Normal)
    else -> LineStyle(Color.White.copy(alpha = 0.16f), activeSize * 0.58f, FontWeight.Normal)
}
