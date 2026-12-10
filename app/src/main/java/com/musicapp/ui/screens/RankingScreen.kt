package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import com.musicapp.util.formatListen
import com.musicapp.util.playStat

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun RankingScreen(mainVm: MainViewModel, navController: NavHostController) {
    var range by rememberSaveable { mutableIntStateOf(0) }
    val now = System.currentTimeMillis()
    val since = when (range) {
        1 -> now - 7L * 24 * 3600 * 1000
        2 -> now - 30L * 24 * 3600 * 1000
        else -> 0L
    }
    val rows by mainVm.playlistRepo.ranking(since).collectAsStateWithLifecycle(initialValue = emptyList())
    val allTime by mainVm.playlistRepo.ranking(0L).collectAsStateWithLifecycle(initialValue = emptyList())
    val totalPlays = allTime.sumOf { it.count }
    val totalListen = formatListen(allTime.sumOf { it.listenMs })
    val topArtist = allTime.groupBy { it.song.artist }
        .mapValues { e -> e.value.sumOf { it.listenMs } }
        .maxByOrNull { it.value }?.key
    val playerVm = LocalPlayerViewModel.current
    val songs = rows.map { it.song }

    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            Text(
                "听歌排行",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("全部", "近 7 天", "近 30 天").forEachIndexed { i, label ->
                val selected = range == i
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (selected) MaterialTheme.colorScheme.primary else SpotifyCard,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { range = i },
                ) {
                    Text(
                        label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "播放 $totalPlays 次",
                "已听 $totalListen",
                "常听 ${topArtist ?: "-"}",
            ).forEach { label ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = SpotifyCard,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(
                        label,
                        color = Color.White,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                }
            }
        }
        if (rows.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("暂无播放记录\n多听几首再来看看吧", color = TextSecondary, fontSize = 14.sp)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(rows, key = { _, r -> r.song.mediaId }) { i, rank ->
                    val song = rank.song
                    Row(
                        Modifier.fillMaxWidth().animateItemPlacement().clickable { playerVm.playSongs(songs, i) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${i + 1}",
                            style = if (i < 3) TextStyle(
                                brush = Brush.linearGradient(
                                    listOf(
                                        MaterialTheme.colorScheme.primary,
                                        lerp(MaterialTheme.colorScheme.primary, Color.White, 0.45f),
                                    ),
                                ),
                            ) else TextStyle(color = TextTertiary),
                            fontSize = if (i < 3) 20.sp else 15.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(32.dp),
                        )
                        AlbumArt(song.albumId, song.id, Modifier.size(48.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                song.title,
                                color = Color.White,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                song.artist,
                                color = TextSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            playStat(rank.count, rank.listenMs),
                            color = TextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            }
        }
    }
}