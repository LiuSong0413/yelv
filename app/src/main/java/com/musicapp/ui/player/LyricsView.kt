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
        contentPadding = PaddingValues(vertical = 160.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        itemsIndexed(lyrics, key = { i, line -> "$i-${line.timeMs}" }) { i, line ->
            val distance = if (currentIndex < 0) 3 else abs(i - currentIndex)
            val active = synced && i == currentIndex
            val style = lineStyle(distance, active)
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

private data class LineStyle(val color: Color, val size: androidx.compose.ui.unit.TextUnit, val weight: FontWeight)

private fun lineStyle(distance: Int, active: Boolean): LineStyle = when {
    active -> LineStyle(Color.White, 26.sp, FontWeight.Black)
    distance == 1 -> LineStyle(Color.White.copy(alpha = 0.62f), 18.sp, FontWeight.Medium)
    distance == 2 -> LineStyle(Color.White.copy(alpha = 0.34f), 16.sp, FontWeight.Normal)
    else -> LineStyle(Color.White.copy(alpha = 0.16f), 15.sp, FontWeight.Normal)
}
