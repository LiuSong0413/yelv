package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.rememberIsLandscape
import com.musicapp.ui.MainViewModel
import com.musicapp.data.model.Song
import com.musicapp.ui.components.ConfirmDialog
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.components.TextInputDialog
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun PlaylistDetailScreen(playlistId: Long, mainVm: MainViewModel, navController: NavHostController) {
    val isFavorites = playlistId == FAVORITES_PLAYLIST_ID
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val playlists by mainVm.playlistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val playlist = playlists.find { it.id == playlistId }
    val songsFlow = remember(playlistId) {
        if (isFavorites) mainVm.playlistRepo.favoriteSongs() else mainVm.playlistRepo.playlistSongs(playlistId)
    }
    val songs by songsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var localSongs by remember { mutableStateOf<List<Song>>(emptyList()) }
    LaunchedEffect(songs) { localSongs = songs }
    var persistJob by remember { mutableStateOf<Job?>(null) }
    val lazyState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(lazyState) { from, to ->
        if (!isFavorites) {
            val fromId = (from.key as String).substringBeforeLast('#')
            val toId = (to.key as String).substringBeforeLast('#')
            val fi = localSongs.indexOfFirst { it.mediaId == fromId }
            val ti = localSongs.indexOfFirst { it.mediaId == toId }
            if (fi >= 0 && ti >= 0 && fi != ti) {
                localSongs = localSongs.toMutableList().apply { add(ti, removeAt(fi)) }
                persistJob?.cancel()
                persistJob = scope.launch {
                    delay(400)
                    mainVm.playlistRepo.reorderPlaylist(playlistId, localSongs.map { it.mediaId })
                }
            }
        }
    }
    var menuOpen by remember { mutableStateOf(false) }
    var showRename by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    fun exportM3u() {
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val dir = com.musicapp.util.LibraryPaths.playlistsDir()
            val safe = com.musicapp.util.LibraryPaths.sanitize(playlist?.name ?: "playlist")
            val f = java.io.File(dir, "$safe.m3u8")
            f.writeText(
                buildString {
                    appendLine("#EXTM3U")
                    songs.forEach { s ->
                        appendLine("#EXTINF:${s.durationMs / 1000},${s.artist} - ${s.title}")
                        appendLine(s.path)
                    }
                }
            )
            android.media.MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                android.widget.Toast.makeText(context, "已导出：${f.absolutePath}", android.widget.Toast.LENGTH_LONG).show()
            }
        }
    }
    val title = if (isFavorites) "我喜欢的音乐" else playlist?.name ?: "歌单"
    val landscape = rememberIsLandscape()

    LazyColumn(state = lazyState, modifier = Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                val cover: @Composable (Dp) -> Unit = { side ->
                    Box(
                        modifier = Modifier.size(side).background(
                            if (isFavorites) Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)))
                            else Brush.linearGradient(listOf(SpotifyElevated, SpotifyElevated))
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (isFavorites) Icons.Rounded.Favorite else Icons.Rounded.MusicNote,
                            null,
                            tint = if (isFavorites) Color.White else TextSecondary,
                            modifier = Modifier.size(side * 0.36f),
                        )
                    }
                }
                if (landscape) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 64.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        cover(130.dp)
                        Column(Modifier.padding(start = 18.dp)) {
                            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text("${songs.size} 首歌曲", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 16.dp),
                    ) {
                        cover(180.dp)
                        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                        Text("${songs.size} 首歌曲", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                IconButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                if (!isFavorites) {
                    Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "更多", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                            containerColor = SpotifyElevated,
                        ) {
                            DropdownMenuItem(
                                text = { Text("重命名", color = Color.White) },
                                onClick = { menuOpen = false; showRename = true },
                            )
                            DropdownMenuItem(
                                text = { Text("导出为 M3U", color = Color.White) },
                                onClick = { menuOpen = false; exportM3u() },
                            )
                            DropdownMenuItem(
                                text = { Text("删除歌单", color = Color(0xFFE91429)) },
                                onClick = { menuOpen = false; showDelete = true },
                            )
                        }
                    }
                }
            }
        }
        item {
            PlayAllBar(
                count = songs.size,
                onPlayAll = { playerVm.playSongs(songs, sequential = true) },
                onShuffle = { playerVm.playSongsShuffled(songs) },
            )
        }
        if (songs.isEmpty()) {
            item { EmptyHint(if (isFavorites) "还没有收藏歌曲\n点击歌曲菜单中的「收藏」即可添加" else "歌单是空的\n在歌曲菜单中选择「添加到歌单」") }
        }
        itemsIndexed(localSongs, key = { i, s -> "${s.mediaId}#$i" }) { i, s ->
            ReorderableItem(reorderState, key = "${s.mediaId}#$i") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SongRow(
                            song = s,
                            onClick = { playerVm.playSongs(localSongs, i) },
                            isPlaying = playerState.song?.mediaId == s.mediaId,
                            onRemove = {
                                scope.launch {
                                    if (isFavorites) mainVm.playlistRepo.toggleFavorite(s.mediaId)
                                    else mainVm.playlistRepo.removeFromPlaylist(playlistId, s.mediaId)
                                }
                            },
                        )
                    }
                    if (!isFavorites) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = "拖动排序",
                            tint = TextTertiary,
                            modifier = Modifier.longPressDraggableHandle().padding(end = 8.dp),
                        )
                    }
                }
            }
        }
    }

    if (showRename && playlist != null) {
        TextInputDialog(
            title = "重命名歌单",
            initial = playlist.name,
            onConfirm = { name ->
                scope.launch { mainVm.playlistRepo.renamePlaylist(playlistId, name) }
                showRename = false
            },
            onDismiss = { showRename = false },
        )
    }
    if (showDelete) {
        ConfirmDialog(
            title = "删除歌单",
            message = "确定删除「$title」？歌曲文件不会被删除。",
            onConfirm = {
                scope.launch {
                    mainVm.playlistRepo.deletePlaylist(playlistId)
                    navController.popBackStack()
                }
                showDelete = false
            },
            onDismiss = { showDelete = false },
        )
    }
}