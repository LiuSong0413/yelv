package com.musicapp.ui.player

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import com.musicapp.data.model.Song
import com.musicapp.data.model.artistNames
import com.musicapp.data.model.artistRouteId
import com.musicapp.ui.LocalSongActions
import com.musicapp.ui.Routes
import com.musicapp.ui.components.TrackArt
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import com.musicapp.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SongInfoSheet(
    track: Track?,
    song: Song?,
    navController: NavHostController,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val actions = LocalSongActions.current
    var tech by remember { mutableStateOf("") }
    LaunchedEffect(song?.mediaId) {
        if (song == null) {
            tech = "在线流播"
            return@LaunchedEffect
        }
        tech = withContext(Dispatchers.IO) {
            runCatching {
                val mmr = android.media.MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, song.uri)
                    val bitrate = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0
                    val mime = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_MIMETYPE) ?: ""
                    val kbps = if (bitrate > 0) "${bitrate / 1000} kbps" else ""
                    listOf(mime, kbps).filter { it.isNotBlank() }.joinToString(" · ")
                } finally {
                    mmr.release()
                }
            }.getOrDefault("")
        }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SpotifyElevated,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp),
        ) {
            TrackArt(track, Modifier.size(160.dp).clip(RoundedCornerShape(12.dp)))
            Spacer(Modifier.height(16.dp))
            Text(
                track?.title ?: "",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                track?.artist ?: "",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 16.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOfNotNull(
                    track?.album?.takeIf { it.isNotBlank() },
                    song?.year?.takeIf { it > 0 }?.toString(),
                    song?.genre?.takeIf { it.isNotBlank() },
                ).forEach { chip ->
                    Surface(shape = RoundedCornerShape(50), color = SpotifyCard) {
                        Text(
                            chip,
                            color = TextSecondary,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            if (!song?.intro.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text("歌曲介绍", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    song!!.intro,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (!song?.artistBio.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Text("关于歌手", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                Text(
                    song!!.artistBio,
                    color = TextSecondary,
                    fontSize = 14.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            if (!song?.credits.isNullOrBlank()) {
                Spacer(Modifier.height(12.dp))
                Text(song!!.credits, color = TextTertiary, fontSize = 12.sp, lineHeight = 18.sp)
            }
            if (song != null && (song.label.isNotBlank() || song.copyright.isNotBlank() || song.isrc.isNotBlank() || song.source.isNotBlank())) {
                Spacer(Modifier.height(16.dp))
                Text("发行信息", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (song.label.isNotBlank()) {
                    Text("厂牌：${song.label}", color = TextSecondary, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                }
                if (song.copyright.isNotBlank()) {
                    Text(song.copyright, color = TextTertiary, fontSize = 12.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 4.dp))
                }
                if (song.isrc.isNotBlank()) {
                    Text("ISRC：${song.isrc}", color = TextTertiary, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                if (song.source.isNotBlank()) {
                    Text("数据来源：${song.source}", color = TextTertiary, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp))
                }
            }
            Spacer(Modifier.height(16.dp))
            Text("文件信息", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                listOfNotNull(
                    tech.takeIf { it.isNotBlank() },
                    song?.let { formatDuration(it.durationMs) },
                    song?.let { "%.1f MB".format(it.size / 1048576.0) },
                ).joinToString(" · "),
                color = TextSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (song != null) {
                Text(
                    song.path,
                    color = TextTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            onDismiss()
                            actions.goToAlbum(song)
                        },
                    ) {
                        Text("查看专辑", color = Color.Black, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = SpotifyCard,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            onDismiss()
                            navController.navigate(Routes.artist(artistRouteId(artistNames(song.artist).first())))
                        },
                    ) {
                        Text("查看歌手", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                    }
                }
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}
