package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.data.repo.SmartPlaylists
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.rememberIsLandscape
import com.musicapp.ui.components.AlbumArt
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.components.smartIcon
import com.musicapp.ui.components.smartTone
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary

@Composable
fun SmartPlaylistScreen(key: String, mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val blocked by mainVm.playlistRepo.dislikedIds.collectAsStateWithLifecycle(initialValue = emptySet())
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val playlists = remember(lib.songs, blocked) { SmartPlaylists.build(lib.songs, blocked) }
    val playlist = playlists.find { it.key == key }
    val songs = playlist?.songs ?: emptyList()
    val landscape = rememberIsLandscape()
    val tones = smartTone(playlist?.tone ?: 0)

    LazyColumn(Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            Box(
                Modifier.fillMaxWidth().background(
                    Brush.verticalGradient(listOf(tones[1].copy(alpha = 0.55f), SpotifyBlack)),
                ),
            ) {
                val info: @Composable () -> Unit = {
                    Column {
                        Text(
                            playlist?.kind?.label ?: "自动歌单",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            playlist?.title ?: "分类已变化",
                            color = Color.White,
                            fontSize = if (landscape) 22.sp else 26.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            playlist?.subtitle ?: "这一类已经没有歌曲了",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
                if (landscape) {
                    Row(
                        Modifier.fillMaxWidth().padding(start = 64.dp, end = 24.dp, top = 20.dp, bottom = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Mosaic(songs, Modifier.size(120.dp))
                        info()
                    }
                } else {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 56.dp, bottom = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Mosaic(songs, Modifier.size(180.dp))
                        Box(Modifier.padding(top = 16.dp)) { info() }
                    }
                }
                IconButton(
                    onClick = { navController.popBackStack() },
                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                }
                Box(
                    Modifier.align(Alignment.TopEnd).padding(16.dp).size(34.dp)
                        .clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        smartIcon(playlist?.kind ?: com.musicapp.data.repo.SmartKind.MOOD),
                        null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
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
            item { EmptyHint("这一类暂时是空的\n听更多歌、补全标签后会自动出现") }
        }
        itemsIndexed(songs, key = { _, s -> s.mediaId }) { i, s ->
            SongRow(
                song = s,
                onClick = { playerVm.playSongs(songs, i) },
                isPlaying = playerState.song?.mediaId == s.mediaId,
            )
        }
    }
}

@Composable
private fun Mosaic(songs: List<com.musicapp.data.model.Song>, modifier: Modifier = Modifier) {
    val picks = songs.take(4)
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF1E1E1E))) {
        Column(Modifier.fillMaxSize()) {
            for (row in 0 until 2) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    for (col in 0 until 2) {
                        val song = picks.getOrNull(row * 2 + col)
                        Box(Modifier.weight(1f).aspectRatio(1f)) {
                            if (song != null) {
                                AlbumArt(song.albumId, song.id, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}