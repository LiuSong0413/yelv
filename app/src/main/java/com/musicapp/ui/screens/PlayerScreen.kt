package com.musicapp.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.Routes
import com.musicapp.ui.components.AlbumArtData
import com.musicapp.ui.components.SleepTimerDialog
import com.musicapp.ui.components.TrackArt
import com.musicapp.ui.components.VisualizerBars
import com.musicapp.ui.components.rememberDominantColor
import com.musicapp.ui.components.songUri
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.player.LyricsView
import com.musicapp.ui.player.QueueSheet
import com.musicapp.ui.player.SongInfoSheet
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.util.formatDuration
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlin.math.abs

enum class PlayerMode { COVER, LYRICS, VISUALIZER }

@Composable
fun PlayerScreen(mainVm: MainViewModel, navController: NavHostController) {
    val playerVm = LocalPlayerViewModel.current
    val state by playerVm.state.collectAsStateWithLifecycle()
    val lyrics by playerVm.lyrics.collectAsStateWithLifecycle()
    val song = state.song
    val track = state.track
    val artModel = track?.let {
        if (it.songId != null) AlbumArtData(it.albumId ?: -1L, songUri(it.songId)) else it.artworkUri
    }
    val dominant = rememberDominantColor(artModel)
    val topColor = lerp(dominant, SpotifyBlack, 0.45f)
    var showQueue by remember { mutableStateOf(false) }
    var showTimer by remember { mutableStateOf(false) }
    var showInfo by remember { mutableStateOf(false) }
    var mode by rememberSaveable { mutableStateOf(PlayerMode.COVER) }
    val scope = rememberCoroutineScope()
    val binder by playerVm.binder.collectAsStateWithLifecycle()
    val enterVisualizer = {
        binder?.service?.setVisualizerEnabled(true)
        mode = PlayerMode.VISUALIZER
    }
    LaunchedEffect(mode, binder) {
        binder?.service?.setVisualizerEnabled(mode == PlayerMode.VISUALIZER)
    }
    val favFlow = remember(song?.mediaId) {
        if (song != null) mainVm.playlistRepo.isFavorite(song.mediaId) else flowOf(false)
    }
    val fav by favFlow.collectAsStateWithLifecycle(initialValue = false)
    val timerFlow = remember(binder) { binder?.service?.sleepTimer?.remainingMs ?: flowOf(0L) }
    val timerRemaining by timerFlow.collectAsStateWithLifecycle(initialValue = 0L)
    val accent = MaterialTheme.colorScheme.primary
    val kb by rememberInfiniteTransition(label = "kb").animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(18000), RepeatMode.Reverse),
        label = "kbs",
    )
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()

    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val gestures = Modifier.pointerInput(Unit) {
        val slop = viewConfiguration.touchSlop * 3f
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero },
            onDrag = { change, drag ->
                change.consume()
                total += drag
            },
            onDragEnd = {
                if (abs(total.x) > abs(total.y) && abs(total.x) > slop) {
                    if (total.x < 0) playerVm.next() else playerVm.previous()
                }
            },
        )
    }.pointerInput(Unit) {
        detectTapGestures(onTap = { showInfo = true })
    }

    Box(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Crossfade(targetState = mode, animationSpec = tween(350), label = "mode") { m ->
            when (m) {
                PlayerMode.COVER -> TrackArt(
                    track,
                    Modifier.fillMaxSize()
                        .graphicsLayer(scaleX = kb, scaleY = kb)
                        .then(if (settings.blurCover) Modifier.blur(28.dp) else Modifier),
                    RoundedCornerShape(0.dp),
                    decodeMaxPx = if (settings.blurCover) 384 else 1080,
                )
                PlayerMode.VISUALIZER -> Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(topColor, SpotifyBlack))),
                )
                PlayerMode.LYRICS -> Box(
                    Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(topColor, SpotifyBlack))),
                )
            }
        }
        if (mode != PlayerMode.LYRICS) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.5f), Color.Transparent, Color.Black.copy(alpha = 0.72f)),
                    ),
                ),
            )
        }
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(32.dp))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        when (mode) {
                            PlayerMode.COVER -> "正在播放专辑"
                            PlayerMode.LYRICS -> "歌词"
                            PlayerMode.VISUALIZER -> "音浪"
                        },
                        color = TextSecondary,
                        fontSize = 11.sp,
                    )
                    Text(
                        track?.album ?: "",
                        color = Color.White,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { navController.navigate(Routes.EQUALIZER) }) {
                    Icon(Icons.Rounded.Equalizer, "均衡器", tint = Color.White)
                }
            }
            if (mode == PlayerMode.LYRICS) {
                Box(
                    Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp).then(gestures),
                ) {
                    if (track == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("未在播放", color = TextSecondary)
                        }
                    } else {
                        LyricsView(lyrics, state.positionMs, { playerVm.seekTo(it) }, Modifier.fillMaxSize())
                    }
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth().then(gestures)) {
                    if (mode == PlayerMode.VISUALIZER) {
                        VisualizerBars(
                            levels = binder?.service?.bars,
                            playing = state.isPlaying,
                            forceSimulated = false,
                            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModeButton(Icons.Rounded.Image, "封面", mode == PlayerMode.COVER, accent) { mode = PlayerMode.COVER }
                    Spacer(Modifier.width(10.dp))
                    ModeButton(Icons.Rounded.Lyrics, "歌词", mode == PlayerMode.LYRICS, accent) { mode = PlayerMode.LYRICS }
                    Spacer(Modifier.width(10.dp))
                    ModeButton(Icons.Rounded.GraphicEq, "音浪", mode == PlayerMode.VISUALIZER, accent) { enterVisualizer() }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            track?.title ?: "未在播放",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track?.artist ?: "",
                            color = TextSecondary,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (song != null) {
                        IconButton(onClick = { scope.launch { mainVm.playlistRepo.toggleFavorite(song.mediaId) } }) {
                            Icon(
                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                "收藏",
                                tint = if (fav) accent else TextSecondary,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                }
                var sliderPos by remember { mutableStateOf<Float?>(null) }
                Slider(
                    value = (sliderPos ?: state.positionMs.toFloat()).coerceIn(0f, maxOf(1f, state.durationMs.toFloat())),
                    onValueChange = { sliderPos = it },
                    onValueChangeFinished = {
                        sliderPos?.let { playerVm.seekTo(it.toLong()) }
                        sliderPos = null
                    },
                    valueRange = 0f..maxOf(1f, state.durationMs.toFloat()),
                    enabled = state.durationMs > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color(0xFF4D4D4D),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        formatDuration((sliderPos ?: state.positionMs.toFloat()).toLong()),
                        color = TextSecondary,
                        fontSize = 11.sp,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        if (state.durationMs > 0) formatDuration(state.durationMs) else "直播",
                        color = TextSecondary,
                        fontSize = 11.sp,
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { playerVm.toggleShuffle() }) {
                        Icon(Icons.Rounded.Shuffle, "随机播放", tint = if (state.shuffle) accent else TextSecondary)
                    }
                    IconButton(onClick = { playerVm.previous() }) {
                        Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(accent)
                            .graphicsLayer(scaleX = if (playPressed) 0.94f else 1f, scaleY = if (playPressed) 0.94f else 1f)
                            .clickable(interactionSource = playInteraction, indication = null) { playerVm.togglePlayPause() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            "播放/暂停",
                            tint = Color.Black,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                    IconButton(onClick = { playerVm.next() }) {
                        Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    IconButton(onClick = { playerVm.cycleRepeat() }) {
                        Icon(
                            if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            "循环模式",
                            tint = if (state.repeatMode == Player.REPEAT_MODE_OFF) TextSecondary else accent,
                        )
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = { showQueue = true }) {
                        Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", tint = TextSecondary)
                    }
                    IconButton(onClick = { scope.launch { mainVm.settingsStore.setBlurCover(!settings.blurCover) } }) {
                        Icon(
                            if (settings.blurCover) Icons.Rounded.BlurOn else Icons.Rounded.BlurOff,
                            "封面模糊",
                            tint = if (settings.blurCover) accent else TextSecondary,
                        )
                    }
                    IconButton(onClick = { showTimer = true }) {
                        Icon(Icons.Rounded.Timer, "睡眠定时器", tint = if (timerRemaining != 0L) accent else TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (showQueue) {
        QueueSheet(state.queue, state.currentIndex, playerVm) { showQueue = false }
    }
    if (showTimer) {
        SleepTimerDialog(playerVm) { showTimer = false }
    }
    if (showInfo) {
        SongInfoSheet(state.track, state.song, navController) { showInfo = false }
    }
}
@Composable
private fun ModeButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) accent else Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            label,
            tint = if (selected) Color.Black else Color.White,
            modifier = Modifier.size(20.dp),
        )
    }
}
