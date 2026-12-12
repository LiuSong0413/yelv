package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.data.model.Song
import com.musicapp.data.repo.SmartKind
import com.musicapp.data.repo.SmartPlaylists
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.Routes
import com.musicapp.ui.openLibrary
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.SmartPlaylistCard
import com.musicapp.ui.components.UserAvatar
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import java.util.Calendar

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val recent by mainVm.playlistRepo.recentSongs(12).collectAsStateWithLifecycle(initialValue = emptyList())
    val summary by mainVm.playlistRepo.summary(0L).collectAsStateWithLifecycle(
        initialValue = com.musicapp.data.local.ListenSummary(0, 0, 0),
    )
    val favSongs by mainVm.playlistRepo.favoriteSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val playlists by mainVm.playlistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
    val greeting = when (hour) {
        in 5..10 -> "早上好"
        in 11..13 -> "中午好"
        in 14..17 -> "下午好"
        else -> "晚上好"
    }
    val blocked by mainVm.playlistRepo.dislikedIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val smart = remember(lib.songs, blocked) { SmartPlaylists.build(lib.songs, blocked) }
    var smartKind by rememberSaveable { mutableStateOf<String?>(null) }
    val smartShown = remember(smart, smartKind) {
        if (smartKind == null) smart else smart.filter { it.kind.name == smartKind }
    }
    val playback by playerVm.state.collectAsStateWithLifecycle()
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val landscape = androidx.compose.ui.platform.LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE

    Box(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Box(
            Modifier.fillMaxWidth().height(if (landscape) 150.dp else 260.dp).align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f), Color.Transparent),
                    ),
                ),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp),
        ) {
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.clickable { navController.navigate(Routes.PROFILE) }) {
                    UserAvatar(settings.avatarIndex, 40.dp)
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 12.dp)
                        .clickable { navController.navigate(Routes.PROFILE) },
                ) {
                    Text(
                        greeting,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Text(
                        settings.userId.ifBlank { "设置 ID" },
                        color = if (settings.userId.isBlank()) MaterialTheme.colorScheme.primary else TextSecondary,
                        fontSize = 13.sp,
                    )
                }
                IconButton(onClick = { navController.navigate(Routes.SETTINGS) }) {
                    Icon(Icons.Rounded.Settings, contentDescription = "设置", tint = Color.White)
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HomeTile(
                    title = "我喜欢的音乐",
                    count = favSongs.size,
                    gradient = listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)),
                    icon = { Icon(Icons.Rounded.Favorite, null, tint = Color.White) },
                    modifier = Modifier.weight(1f),
                ) {
                    navController.navigate(Routes.playlist(FAVORITES_PLAYLIST_ID))
                }
                HomeTile(
                    title = "全部歌曲",
                    count = lib.songs.size,
                    gradient = listOf(Color(0xFF1DB954), Color(0xFF1ED760)),
                    icon = { Icon(Icons.Rounded.MusicNote, null, tint = Color.Black) },
                    modifier = Modifier.weight(1f),
                ) {
                    navController.openLibrary(0)
                }
                if (landscape) {
                    HomeTile(
                        title = "听歌记录",
                        count = summary.plays,
                        gradient = listOf(Color(0xFF0F8FA8), Color(0xFF6FE3F5)),
                        icon = { Icon(Icons.Rounded.History, null, tint = Color.White) },
                        modifier = Modifier.weight(1f),
                    ) {
                        navController.navigate(Routes.PROFILE)
                    }
                }
            }
        }
        val resume = playback.track
        if (resume != null && !playback.isPlaying && playback.positionMs >= 3_000) {
            item {
                ContinueCard(
                    title = resume.title,
                    artist = resume.artist,
                    positionMs = playback.positionMs,
                    durationMs = playback.durationMs,
                    onClick = { playerVm.togglePlayPause() },
                )
            }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader("最近播放") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recent, key = { it.mediaId }) { song ->
                        SongCard(song) { playerVm.playSongs(recent, recent.indexOf(song)) }
                    }
                }
            }
        }
        if (!landscape) {
            item { SectionHeader("听歌记录") { navController.navigate(Routes.PROFILE) } }
            item { ListenSummaryCard(summary, Modifier.fillMaxWidth()) { navController.navigate(Routes.PROFILE) } }
        }
        if (playlists.isNotEmpty()) {
            item { SectionHeader("你的歌单") }
            items(playlists.chunked(2)) { row ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    row.forEach { playlist ->
                        Surface(
                            color = SpotifyCard,
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.weight(1f).clip(RoundedCornerShape(6.dp))
                                .clickable { navController.navigate(Routes.playlist(playlist.id)) },
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier.size(56.dp).background(SpotifyElevated),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary)
                                }
                                Text(
                                    playlist.name,
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                )
                            }
                        }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
        if (smart.isNotEmpty()) {
            item { SectionHeader("自动歌单") }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        KindChip("全部", smartKind == null) { smartKind = null }
                    }
                    items(SmartKind.entries.toList(), key = { it.name }) { kind ->
                        val count = smart.count { it.kind == kind }
                        if (count > 0) {
                            KindChip("${kind.label} $count", smartKind == kind.name) {
                                smartKind = if (smartKind == kind.name) null else kind.name
                            }
                        }
                    }
                }
            }
            item {
                if (smartShown.isEmpty()) {
                    Text(
                        "这一类还没有足够的歌",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    )
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(smartShown, key = { it.key }) { playlist ->
                            SmartPlaylistCard(playlist) {
                                navController.navigate(Routes.smart(playlist.key))
                            }
                        }
                    }
                }
            }
        }
        if (lib.scanned && lib.songs.isEmpty()) {
            item { EmptyHint("没有找到音乐\n把音频文件放进手机存储后下拉刷新，或在设置中调整过滤条件") }
        }
        }
    }
}

@Composable
private fun ListenSummaryCard(
    summary: com.musicapp.data.local.ListenSummary,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = SpotifyCard,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                if (summary.plays == 0) "还没有听歌记录" else "${summary.plays} 次播放 · ${summary.songs} 首歌",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                if (summary.listenMs > 0) "已听 ${com.musicapp.util.formatListen(summary.listenMs)} · 在用户页查看每首歌" else "在用户页查看每首歌的次数和时长",
                color = TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun KindChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) MaterialTheme.colorScheme.primary else SpotifyCard)
            .clickable(onClick = onClick),
    ) {
        Text(
            label,
            color = if (selected) Color.Black else TextSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun SectionHeader(title: String, onClick: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, end = 8.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f),
        )
        if (onClick != null) {
            Icon(Icons.Rounded.ChevronRight, "查看", tint = TextSecondary)
        }
    }
}

@Composable
private fun HomeTile(
    title: String,
    count: Int,
    gradient: List<Color>,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        color = SpotifyCard,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(56.dp).background(Brush.linearGradient(gradient)),
                contentAlignment = Alignment.Center,
            ) { icon() }
            Column(Modifier.padding(horizontal = 10.dp)) {
                Text(
                    title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text("$count 首", color = TextSecondary, fontSize = 11.sp)
            }
        }
    }
}

@Composable
private fun ContinueCard(
    title: String,
    artist: String,
    positionMs: Long,
    durationMs: Long,
    onClick: () -> Unit,
) {
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Column(
        Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(SpotifyCard)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Text("继续播放", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        Text(artist, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LinearProgressIndicator(
            progress = { fraction },
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(3.dp),
            color = MaterialTheme.colorScheme.primary,
            trackColor = Color.White.copy(alpha = 0.12f),
        )
    }
}

@Composable
private fun SongCard(song: Song, onClick: () -> Unit) {
    Column(Modifier.width(120.dp).clickable(onClick = onClick)) {
        AlbumArt(song.albumId, song.id, Modifier.fillMaxWidth().aspectRatio(1f))
        Text(
            song.title,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp),
        )
        Text(
            song.artist,
            color = TextSecondary,
            fontSize = 12.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}