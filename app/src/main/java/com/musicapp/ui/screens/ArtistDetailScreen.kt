package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.Routes
import com.musicapp.ui.rememberIsLandscape
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.ArtistAvatar
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary

@Composable
fun ArtistDetailScreen(artistId: Long, mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val artist = lib.artists.find { it.id == artistId }
    val songs = remember(lib.songs, artistId) { mainVm.library.songsOfArtist(artistId) }
    val albums = remember(lib.albums, artist?.name) {
        lib.albums.filter { it.artist.equals(artist?.name, ignoreCase = true) }
    }
    val landscape = rememberIsLandscape()

    LazyColumn(Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            Box(Modifier.fillMaxWidth()) {
                val avatar: @Composable (Dp, TextUnit) -> Unit = { side, initial ->
                    ArtistAvatar(
                        name = artist?.name ?: "?",
                        songPaths = songs.map { it.path },
                        modifier = Modifier.size(side),
                        initialSize = initial,
                    )
                }
                val meta = "${songs.size} 首歌曲 • ${albums.size} 张专辑"
                if (landscape) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 64.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        avatar(124.dp, 48.sp)
                        Column(Modifier.padding(start = 18.dp)) {
                            Text(artist?.name ?: "艺人", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Text(meta, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 16.dp),
                    ) {
                        avatar(160.dp, 64.sp)
                        Text(artist?.name ?: "艺人", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
                        Text(meta, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                IconButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
            }
        }
        item {
            PlayAllBar(
                count = songs.size,
                onPlayAll = { playerVm.playSongs(songs) },
                onShuffle = { playerVm.playSongsShuffled(songs) },
            )
        }
        if (albums.isNotEmpty()) {
            item {
                Text(
                    "专辑",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 8.dp),
                )
            }
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(albums, key = { it.id }) { album ->
                        Column(Modifier.width(120.dp).clickable { navController.navigate(Routes.album(album.id)) }) {
                            AlbumArt(album.id, album.firstSongId, Modifier.fillMaxWidth().aspectRatio(1f))
                            Text(
                                album.title,
                                color = Color.White,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        item {
            Text(
                "歌曲",
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
            )
        }
        itemsIndexed(songs, key = { _, s -> s.mediaId }) { i, s ->
            SongRow(
                song = s,
                onClick = { playerVm.playSongs(songs, i) },
                subtitle = s.album,
                isPlaying = playerState.song?.mediaId == s.mediaId,
            )
        }
    }
}