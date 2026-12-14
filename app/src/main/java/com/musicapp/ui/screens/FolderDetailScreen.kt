package com.musicapp.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import java.io.File

@Composable
fun FolderDetailScreen(path: String, mainVm: MainViewModel, navController: NavHostController) {
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val playerVm = LocalPlayerViewModel.current
    val playerState by playerVm.state.collectAsStateWithLifecycle()
    val songs = remember(lib.songs, path) { mainVm.library.songsInFolder(path) }

    LazyColumn(Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 48.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "返回", tint = Color.White)
                }
                Box(
                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)).background(SpotifyElevated),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = TextSecondary, modifier = Modifier.size(32.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        File(path).name,
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        path,
                        color = TextTertiary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
        itemsIndexed(songs, key = { _, s -> s.mediaId }) { i, s ->
            SongRow(
                song = s,
                onClick = { playerVm.playSongs(songs, i) },
                subtitle = s.artist,
                isPlaying = playerState.song?.mediaId == s.mediaId,
            )
        }
    }
}