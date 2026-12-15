package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.ConfirmDialog
import com.musicapp.ui.components.SongRow
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.util.LibraryRemoval
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DislikeScreen(mainVm: MainViewModel, navController: NavHostController) {
    val songs by mainVm.playlistRepo.dislikedSongs().collectAsStateWithLifecycle(initialValue = emptyList())
    val playerVm = LocalPlayerViewModel.current
    val playing by playerVm.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            Text("不喜欢", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            if (songs.isNotEmpty()) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text("删除全部", color = Color(0xFFE91429), fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            "这里的歌不会进入随机、全部播放和自动下一首。点开这一首才会放。",
            color = TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        if (songs.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("还没有不喜欢的歌", color = TextSecondary)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed(songs, key = { _, song -> song.mediaId }) { index, song ->
                    SongRow(
                        song = song,
                        onClick = { playerVm.playSongs(songs, index, includeDisliked = true) },
                        isPlaying = playing.song?.mediaId == song.mediaId,
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "删除全部",
            message = "将这 ${songs.size} 首从手机彻底删除，歌词和封面一并移除。下次同步时，电脑上的同一份文件也会删除。此操作不可恢复。",
            confirmLabel = "删除全部",
            onConfirm = {
                val targets = songs.toList()
                confirmDelete = false
                scope.launch {
                    playerVm.dropFromQueue(targets.map { it.mediaId }.toSet())
                    val outcome = withContext(Dispatchers.IO) {
                        val missed = mutableListOf<String>()
                        val rels = mutableListOf<String>()
                        val removed = mutableListOf<String>()
                        for (song in targets) {
                            var error = false
                            val songRels = mutableListOf<String>()
                            for (file in LibraryRemoval.ownedFiles(song.path)) {
                                if (!file.exists()) continue
                                val rel = LibraryRemoval.relativeToLibrary(file.path)
                                if (file.delete()) {
                                    if (rel != null) songRels += rel
                                } else {
                                    error = true
                                }
                            }
                            if (error) missed += song.title
                            else {
                                rels += songRels
                                removed += song.mediaId
                            }
                        }
                        LibraryRemoval.rememberRemoved(rels)
                        missed to removed
                    }
                    mainVm.playlistRepo.purgeDeleted(outcome.second)
                    mainVm.rescan()
                    if (outcome.first.isNotEmpty()) {
                        android.widget.Toast.makeText(
                            context,
                            "有 ${outcome.first.distinct().size} 首没删掉",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
            onDismiss = { confirmDelete = false },
        )
    }
}
