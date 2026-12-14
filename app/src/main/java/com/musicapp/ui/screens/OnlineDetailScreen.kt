package com.musicapp.ui.screens

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.musicapp.data.online.ArchiveClient
import com.musicapp.data.online.OnlineItem
import com.musicapp.data.online.OnlineTrack
import com.musicapp.ui.components.PlayAllBar
import com.musicapp.ui.components.placeholderBrush
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.util.formatDuration
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

data class OnlineDetailState(
    val loading: Boolean = true,
    val error: String? = null,
    val item: OnlineItem? = null,
    val tracks: List<OnlineTrack> = emptyList(),
)

@HiltViewModel
class OnlineDetailViewModel @Inject constructor(
    private val client: ArchiveClient,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val _state = MutableStateFlow(OnlineDetailState())
    val state: StateFlow<OnlineDetailState> = _state.asStateFlow()

    fun load(id: String) {
        if (_state.value.item?.id == id) return
        viewModelScope.launch {
            _state.value = OnlineDetailState(loading = true)
            runCatching { client.open(id) }.onSuccess { (item, tracks) ->
                _state.value = OnlineDetailState(loading = false, item = item, tracks = tracks)
            }.onFailure {
                _state.value = OnlineDetailState(loading = false, error = "加载失败：${it.message}")
            }
        }
    }

    fun download(track: OnlineTrack, item: OnlineItem) {
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val req = DownloadManager.Request(Uri.parse(track.url))
            .setTitle(track.title)
            .setDescription(item.creator)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_MUSIC,
                com.musicapp.util.LibraryPaths.musicSubPath("${item.title}-${track.name}"),
            )
        dm.enqueue(req)
        Toast.makeText(context, "已开始下载：${track.title}", Toast.LENGTH_SHORT).show()
    }
}

fun OnlineTrack.toMediaItem(item: OnlineItem): MediaItem = MediaItem.Builder()
    .setMediaId("archive:${item.id}/$name")
    .setUri(url)
    .setMediaMetadata(
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(item.creator)
            .setAlbumTitle(item.title)
            .setArtworkUri(Uri.parse(item.coverUrl))
            .build()
    )
    .build()

@Composable
fun OnlineDetailScreen(itemId: String, navController: NavHostController, vm: OnlineDetailViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(itemId) { vm.load(Uri.decode(itemId)) }
    val playerVm = LocalPlayerViewModel.current
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent) {
                val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (id < 0) return
                val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                dm.query(DownloadManager.Query().setFilterById(id)).use { cur ->
                    if (cur.moveToFirst()) {
                        val path = cur.getString(cur.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_FILENAME))
                        MediaScannerConnection.scanFile(c, arrayOf(path), null, null)
                        Toast.makeText(c, "下载完成，已加入媒体库", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_EXPORTED,
        )
        onDispose { context.unregisterReceiver(receiver) }
    }
    val item = state.item
    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(Modifier.padding(start = 8.dp, top = 8.dp)) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(state.error!!, color = TextSecondary)
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                    ) {
                        Box(
                            Modifier.size(180.dp).clip(RoundedCornerShape(8.dp))
                                .background(placeholderBrush(itemId.hashCode().toLong())),
                        ) {
                            AsyncImage(
                                model = item?.coverUrl,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Text(
                            item?.title ?: "",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                        Text(
                            item?.creator ?: "",
                            color = TextSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                        Text(
                            "Internet Archive · 免费/公共域馆藏 · 流播不占存储",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                item {
                    PlayAllBar(
                        count = state.tracks.size,
                        onPlayAll = {
                            item?.let { it ->
                                playerVm.playMediaItems(state.tracks.map { t -> t.toMediaItem(it) }, shuffle = false)
                            }
                        },
                        onShuffle = {
                            item?.let { it ->
                                val tracks = state.tracks
                                playerVm.playMediaItems(
                                    tracks.map { t -> t.toMediaItem(it) },
                                    startIndex = tracks.indices.randomOrNull() ?: 0,
                                    shuffle = true,
                                )
                            }
                        },
                    )
                }
                if (state.tracks.isEmpty()) {
                    item {
                        Text(
                            "这个馆藏里没有可播放的音频。",
                            color = TextSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp),
                        )
                    }
                }
                itemsIndexed(state.tracks, key = { _, t -> t.name }) { i, track ->
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                color = Color.White,
                                fontSize = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${track.format} • ${formatDuration(track.durationMs)}",
                                color = TextSecondary,
                                fontSize = 12.sp,
                            )
                        }
                        IconButton(onClick = {
                            item?.let { it ->
                                playerVm.playMediaItems(state.tracks.map { t -> t.toMediaItem(it) }, i)
                            }
                        }) {
                            Icon(Icons.Rounded.PlayArrow, "流播", tint = MaterialTheme.colorScheme.primary)
                        }
                        IconButton(onClick = { item?.let { vm.download(track, it) } }) {
                            Icon(Icons.Rounded.Download, "下载到本地", tint = TextSecondary)
                        }
                    }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
    }
}