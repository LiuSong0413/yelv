package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.Routes
import com.musicapp.ui.openLibrary
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.components.ArtistAvatar
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.TextSecondary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val playlists by mainVm.playlistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    val history by mainVm.settingsStore.searchHistory.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    LaunchedEffect(query) {
        if (query.isNotBlank()) {
            delay(900)
            mainVm.settingsStore.addSearch(query.trim())
        }
    }

    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "搜索",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = { navController.navigate(Routes.RECOGNIZE) }) {
                Icon(Icons.Rounded.MusicNote, "听歌识曲", tint = MaterialTheme.colorScheme.primary)
            }
        }
        TextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("搜索歌曲、专辑、艺人", color = TextSecondary) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SpotifyCard,
                unfocusedContainerColor = SpotifyCard,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(12.dp))
        if (query.isBlank()) {
            if (history.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    history.forEach { h ->
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = SpotifyCard,
                            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { query = h },
                        ) {
                            Text(
                                h,
                                color = Color.White,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            )
                        }
                    }
                    IconButton(onClick = { scope.launch { mainVm.settingsStore.clearSearchHistory() } }) {
                        Icon(Icons.Rounded.Close, "清除搜索历史", tint = TextSecondary)
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            BrowseGrid(navController)
        } else {
            val q = query.trim().lowercase()
            val songs = lib.songs.filter {
                it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q)
            }.take(50)
            val albums = lib.albums.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) }.take(20)
            val artists = lib.artists.filter { it.name.lowercase().contains(q) }.take(20)
            val matchedPlaylists = playlists.filter { it.name.lowercase().contains(q) }
            if (songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && matchedPlaylists.isEmpty()) {
                EmptyHint("没有找到「$query」相关内容")
            } else {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (songs.isNotEmpty()) {
                        item { ResultHeader("歌曲") }
                        items(songs, key = { it.mediaId }) { song ->
                            SongRow(
                                song = song,
                                onClick = { playerVm.playSongs(songs, songs.indexOf(song)) },
                                isPlaying = playerState.song?.mediaId == song.mediaId,
                            )
                        }
                    }
                    if (albums.isNotEmpty()) {
                        item { ResultHeader("专辑") }
                        items(albums, key = { it.id }) { album ->
                            ResultRow(
                                title = album.title,
                                subtitle = album.artist,
                                icon = Icons.Rounded.Album,
                            ) { navController.navigate(Routes.album(album.id)) }
                        }
                    }
                    if (artists.isNotEmpty()) {
                        item { ResultHeader("艺人") }
                        items(artists, key = { it.id }) { artist ->
                            ResultRow(
                                title = artist.name,
                                subtitle = "${artist.songCount} 首歌曲",
                                icon = Icons.Rounded.Person,
                                circular = true,
                                artistName = artist.name,
                                songPaths = mainVm.library.songsOfArtist(artist.id).map { it.path },
                            ) { navController.navigate(Routes.artist(artist.id)) }
                        }
                    }
                    if (matchedPlaylists.isNotEmpty()) {
                        item { ResultHeader("歌单") }
                        items(matchedPlaylists, key = { it.id }) { playlist ->
                            ResultRow(
                                title = playlist.name,
                                subtitle = "歌单",
                                icon = Icons.Rounded.MusicNote,
                            ) { navController.navigate(Routes.playlist(playlist.id)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultHeader(text: String) {
    Text(
        text,
        color = Color.White,
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun ResultRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    circular: Boolean = false,
    artistName: String? = null,
    songPaths: List<String> = emptyList(),
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artistName != null) {
            ArtistAvatar(artistName, songPaths, Modifier.size(48.dp), initialSize = 18.sp)
        } else {
            androidx.compose.foundation.layout.Box(
                modifier = Modifier.size(48.dp)
                    .clip(if (circular) CircleShape else RoundedCornerShape(8.dp))
                    .background(SpotifyElevated),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = TextSecondary)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, color = Color.White, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun BrowseGrid(navController: NavHostController) {
    val items = listOf(
        Triple("全部歌曲", Icons.Rounded.MusicNote, 0),
        Triple("专辑", Icons.Rounded.Album, 1),
        Triple("艺人", Icons.Rounded.Person, 2),
        Triple("文件夹", Icons.Rounded.Folder, 4),
    )
    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("浏览全部", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                row.forEach { (title, icon, tab) ->
                    androidx.compose.material3.Surface(
                        color = SpotifyCard,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(80.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { navController.openLibrary(tab) },
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}