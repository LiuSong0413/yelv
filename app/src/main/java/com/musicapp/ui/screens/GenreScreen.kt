package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack

@Composable
fun GenreScreen(name: String, mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val songs = lib.songs.filter { com.musicapp.data.model.genreName(it.genre) == name }
        .sortedWith(compareBy({ it.artist }, { it.album }, { it.track }, { it.title }))
    val playerVm = LocalPlayerViewModel.current
    val playing by playerVm.state.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            Text(name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                PlayAllBar(
                    count = songs.size,
                    onPlayAll = { playerVm.playSongs(songs, sequential = true) },
                    onShuffle = { playerVm.playSongsShuffled(songs) },
                )
            }
            itemsIndexed(songs, key = { _, song -> song.mediaId }) { index, song ->
                SongRow(
                    song = song,
                    onClick = { playerVm.playSongs(songs, index) },
                    isPlaying = playing.song?.mediaId == song.mediaId,
                )
            }
        }
    }
}
