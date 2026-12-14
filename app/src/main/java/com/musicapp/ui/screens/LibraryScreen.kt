package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material3.Icon
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.data.local.PlaylistEntity
import com.musicapp.data.model.Album
import com.musicapp.data.model.Artist
import com.musicapp.data.model.MusicFolder
import com.musicapp.data.model.Song
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.Routes
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.ArtistAvatar
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.player.PlayerUiState
import com.musicapp.ui.player.PlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import kotlinx.coroutines.launch

const val FAVORITES_PLAYLIST_ID = -1L

@Composable
fun LibraryScreen(
    mainVm: MainViewModel,
    navController: NavHostController,
    initialTab: Int = 0,
    onCreatePlaylist: () -> Unit,
) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val playlists by mainVm.playlistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    val favSongs by mainVm.playlistRepo.favoriteSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    LaunchedEffect(initialTab) { tab = initialTab }
    val refreshing by mainVm.library.refreshing.collectAsStateWithLifecycle()
    val tabs = listOf("歌曲", "专辑", "艺人", "风格", "文件夹", "歌单")

    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Text(
            "媒体库",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tabs.forEachIndexed { i, t ->
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (tab == i) Brush.horizontalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.primary,
                                    lerp(MaterialTheme.colorScheme.primary, Color.White, 0.3f),
                                ),
                            ) else Brush.horizontalGradient(listOf(SpotifyCard, SpotifyCard)),
                        )
                        .clickable {
                            tab = i
                            navController.currentBackStackEntry?.savedStateHandle?.set("tab", i)
                        },
                ) {
                    Text(
                        t,
                        color = if (tab == i) Color.Black else Color.White,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        when (tab) {
            0 -> SongsTab(lib.songs, lib.scanned, playerState, playerVm, refreshing) { mainVm.rescan() }
            1 -> AlbumsGrid(lib.albums, navController)
            2 -> ArtistsList(mainVm, lib.artists, navController)
            3 -> GenresList(mainVm.library.genres(), navController)
            4 -> FoldersList(lib.folders, navController)
            5 -> PlaylistsTab(playlists, favSongs.size, navController, onCreatePlaylist, mainVm)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SongsTab(
    songs: List<Song>,
    scanned: Boolean,
    playerState: PlayerUiState,
    playerVm: PlayerViewModel,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        if (songs.isEmpty()) {
            EmptyHint(if (scanned) "没有找到音乐\n可在设置中调整扫描过滤条件" else "正在扫描…")
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    PlayAllBar(
                        count = songs.size,
                        onPlayAll = { playerVm.playSongs(songs, sequential = true) },
                        onShuffle = { playerVm.playSongsShuffled(songs) },
                    )
                }
                itemsIndexed(songs, key = { _, s -> s.mediaId }) { i, s ->
                    SongRow(
                        song = s,
                        onClick = { playerVm.playSongs(songs, i) },
                        isPlaying = playerState.song?.mediaId == s.mediaId,
                        modifier = Modifier.animateItemPlacement(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumsGrid(albums: List<Album>, navController: NavHostController) {
    if (albums.isEmpty()) {
        EmptyHint("没有专辑")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(150.dp),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(albums, key = { it.id }) { album ->
            Column(Modifier.clickable { navController.navigate(Routes.album(album.id)) }) {
                AlbumArt(album.coverAlbumId, album.firstSongId, Modifier.fillMaxWidth().aspectRatio(1f))
                Text(
                    album.title,
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                Text(
                    album.artist,
                    color = TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ArtistsList(mainVm: MainViewModel, artists: List<Artist>, navController: NavHostController) {
    if (artists.isEmpty()) {
        EmptyHint("没有艺人")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(300.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(artists, key = { it.id }) { artist ->
            val artistSongs = remember(mainVm, artist.id) { mainVm.library.songsOfArtist(artist.id) }
            Row(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate(Routes.artist(artist.id)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ArtistAvatar(
                    name = artist.name,
                    songPaths = artistSongs.map { it.path },
                    modifier = Modifier.size(56.dp),
                    initialSize = 22.sp,
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(artist.name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${artist.songCount} 首歌曲 • ${artist.albumCount} 张专辑",
                        color = TextSecondary,
                        fontSize = 13.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun GenresList(genres: List<MusicFolder>, navController: NavHostController) {
    if (genres.isEmpty()) {
        EmptyHint("还没有读到风格标签")
    } else {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(240.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(genres, key = { it.path }) { genre ->
                Row(
                    Modifier.fillMaxWidth().clickable { navController.navigate(Routes.genre(genre.name)) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(genre.name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${genre.songCount} 首", color = TextSecondary, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun FoldersList(folders: List<MusicFolder>, navController: NavHostController) {
    if (folders.isEmpty()) {
        EmptyHint("没有文件夹")
        return
    }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(320.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(folders, key = { it.path }) { folder ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate(Routes.folder(folder.path)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = TextSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(folder.name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        folder.path,
                        color = TextTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text("${folder.songCount} 首", color = TextSecondary, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PlaylistsTab(
    playlists: List<PlaylistEntity>,
    favCount: Int,
    navController: NavHostController,
    onCreatePlaylist: () -> Unit,
    mainVm: MainViewModel,
) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val disliked by mainVm.playlistRepo.dislikedSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val m3uLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val displayName = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else null
            } ?: "导入歌单"
            val lines = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readLines() ?: emptyList()
            val lib = mainVm.library.state.value
            val matched = mutableListOf<String>()
            var pendingDisplay: String? = null
            for (line in lines) {
                val t = line.trim()
                when {
                    t.startsWith("#EXTINF:") -> pendingDisplay = t.substringAfter(",").trim()
                    t.isBlank() || t.startsWith("#") -> {}
                    else -> {
                        val byPath = lib.songs.firstOrNull { it.path == t || it.path.equals(t, true) }
                        val byName = pendingDisplay?.let { d ->
                            val title = d.substringAfterLast(" - ").trim().ifBlank { d }
                            lib.songs.firstOrNull { s ->
                                s.title.equals(d, true) ||
                                    s.title.equals(title, true) ||
                                    d.equals("${s.artist} - ${s.title}", true)
                            }
                        }
                        val song = byPath ?: byName
                        if (song != null && song.mediaId !in matched) matched += song.mediaId
                        pendingDisplay = null
                    }
                }
            }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                if (matched.isEmpty()) {
                    android.widget.Toast.makeText(context, "未匹配到本地歌曲", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    val id = mainVm.playlistRepo.createPlaylist(displayName.removeSuffix(".m3u8").removeSuffix(".m3u"))
                    mainVm.playlistRepo.addToPlaylist(id, matched)
                    android.widget.Toast.makeText(context, "已导入 ${matched.size} 首到「$displayName」", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate(Routes.playlist(FAVORITES_PLAYLIST_ID)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFF450AF5), Color(0xFF8E8EE5)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Favorite, null, tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("我喜欢的音乐", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("$favCount 首歌曲", color = TextSecondary, fontSize = 13.sp)
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate(Routes.DISLIKE) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("不喜欢", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("${disliked.size} 首 · 不会自动播放", color = TextSecondary, fontSize = 13.sp)
                }
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onCreatePlaylist)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, null, tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Text("新建歌单", color = Color.White, fontSize = 16.sp)
            }
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth().clickable { m3uLauncher.launch(arrayOf("*/*")) }.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlaylistAdd, null, tint = Color.White)
                }
                Spacer(Modifier.width(12.dp))
                Text("导入 M3U 歌单", color = Color.White, fontSize = 16.sp)
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            Row(
                modifier = Modifier.fillMaxWidth().clickable { navController.navigate(Routes.playlist(playlist.id)) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MusicNote, null, tint = TextSecondary)
                }
                Spacer(Modifier.width(12.dp))
                Text(playlist.name, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun EmptyHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp)
    }
}
