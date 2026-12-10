package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.data.local.ListenSummary
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.AvatarPresets
import com.musicapp.ui.components.TextInputDialog
import com.musicapp.ui.components.UserAvatar
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import com.musicapp.util.formatListen
import kotlinx.coroutines.launch

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ProfileScreen(mainVm: MainViewModel, navController: NavHostController) {
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    var range by rememberSaveable { mutableIntStateOf(0) }
    val now = System.currentTimeMillis()
    val since = when (range) {
        1 -> now - 7L * 24 * 3600 * 1000
        2 -> now - 30L * 24 * 3600 * 1000
        else -> 0L
    }
    val summary by mainVm.playlistRepo.summary(since).collectAsStateWithLifecycle(
        initialValue = ListenSummary(0, 0, 0),
    )
    val ranks by mainVm.playlistRepo.ranking(since).collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    val playerVm = LocalPlayerViewModel.current
    val songs = ranks.map { it.song }
    val topCount = ranks.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    val topArtist = ranks
        .groupBy { it.song.artist.ifBlank { "未知艺人" } }
        .maxByOrNull { (_, rows) -> rows.sumOf { it.count } }
        ?.key
        ?: "—"

    LazyColumn(
        Modifier.fillMaxSize().background(SpotifyBlack),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                }
                Text("用户", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        item {
            Column(
                Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                UserAvatar(settings.avatarIndex, 88.dp)
                Text(
                    settings.userId.ifBlank { "未设置 ID" },
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 14.dp),
                )
                Text(
                    "修改 ID",
                    color = MaterialTheme.colorScheme.primary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .clickable { editing = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        item {
            Text(
                "头像",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 8.dp, bottom = 12.dp),
            )
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                AvatarPresets.forEachIndexed { index, _ ->
                    val selected = index == settings.avatarIndex.coerceIn(0, AvatarPresets.lastIndex)
                    Box(contentAlignment = Alignment.Center) {
                        Box(Modifier.clickable { scope.launch { mainVm.settingsStore.setAvatar(index) } }) {
                            UserAvatar(index, 48.dp)
                        }
                        if (selected) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(Color.White),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(11.dp))
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(
                "听歌记录",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 28.dp, bottom = 4.dp),
            )
            Text(
                "次数和已听时长都只存在这台手机。",
                color = TextSecondary,
                fontSize = 12.sp,
                modifier = Modifier.padding(start = 16.dp, bottom = 12.dp),
            )
        }
        item {
            Row(
                Modifier.padding(horizontal = 16.dp),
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
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("播放次数", "${summary.plays}", Modifier.weight(1f))
                    StatTile("已听时长", formatListen(summary.listenMs), Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("歌曲", "${summary.songs}", Modifier.weight(1f))
                    StatTile("常听", topArtist, Modifier.weight(1f))
                }
            }
        }
        if (ranks.isEmpty()) {
            item {
                Text(
                    "这个时间段还没有记录。\n放一首歌，听过的次数和时长会记在这里。",
                    color = TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                )
            }
        } else {
            item {
                Text(
                    "每首歌",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, bottom = 6.dp),
                )
            }
            itemsIndexed(ranks, key = { _, rank -> rank.song.mediaId }) { index, rank ->
                val song = rank.song
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clickable { playerVm.playSongs(songs, index) }
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${index + 1}",
                            color = if (index < 3) MaterialTheme.colorScheme.primary else TextTertiary,
                            fontSize = if (index < 3) 18.sp else 14.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.width(28.dp),
                        )
                        AlbumArt(song.albumId, song.id, Modifier.padding(start = 8.dp).size(48.dp))
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(song.title, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${rank.count} 次", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            if (rank.listenMs > 0) {
                                Text(formatListen(rank.listenMs), color = TextSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { rank.count / topCount.toFloat() },
                        modifier = Modifier
                            .padding(start = 36.dp, top = 8.dp)
                            .fillMaxWidth()
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = SpotifyCard,
                    )
                }
            }
        }
    }

    if (editing) {
        TextInputDialog(
            title = "自定义 ID",
            initial = settings.userId,
            confirmLabel = "保存",
            onConfirm = { name ->
                scope.launch { mainVm.settingsStore.setUserId(name.take(20)) }
                editing = false
            },
            onDismiss = { editing = false },
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, shape = RoundedCornerShape(12.dp), color = SpotifyCard) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, color = TextSecondary, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                value,
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
