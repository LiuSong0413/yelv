package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.rememberIsLandscape
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.AlbumArtData
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.components.rememberDominantColor
import com.musicapp.ui.components.songUri
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary

@Composable
fun AlbumDetailScreen(albumId: Long, mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val album = lib.albums.find { it.id == albumId }
    val songs = remember(lib.songs, lib.albums, albumId) { mainVm.library.songsOfAlbum(albumId) }
    val dominant = rememberDominantColor(album?.let { AlbumArtData(it.coverAlbumId, songUri(it.firstSongId)) })
    val headerTop = lerp(dominant, SpotifyBlack, 0.5f)
    val landscape = rememberIsLandscape()

    LazyColumn(Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            val meta = buildString {
                append(album?.artist ?: "")
                if ((album?.year ?: 0) > 0) append(" • ${album!!.year}")
                append(" • ${songs.size} 首歌曲")
            }
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(headerTop, SpotifyBlack)))) {
                if (landscape) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 64.dp, end = 24.dp, top = 16.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumArt(album?.coverAlbumId ?: -1L, album?.firstSongId, Modifier.size(132.dp))
                        Column(Modifier.padding(start = 18.dp)) {
                            Text(
                                album?.title ?: "专辑",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(meta, color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 56.dp, bottom = 16.dp),
                    ) {
                        AlbumArt(album?.coverAlbumId ?: -1L, album?.firstSongId, Modifier.size(200.dp))
                        Text(
                            album?.title ?: "专辑",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 16.dp),
                        )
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
                onPlayAll = { playerVm.playSongs(songs, sequential = true) },
                onShuffle = { playerVm.playSongsShuffled(songs) },
            )
        }
        itemsIndexed(songs, key = { _, s -> s.mediaId }) { i, s ->
            SongRow(
                song = s,
                onClick = { playerVm.playSongs(songs, i) },
                showArt = false,
                subtitle = s.artist,
                isPlaying = playerState.song?.mediaId == s.mediaId,
            )
        }
    }
}
