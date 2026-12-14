package com.musicapp.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOff
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Equalizer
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
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.ThumbDownOffAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.res.Configuration
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.navigation.NavHostController
import com.musicapp.ui.LocalSongActions
import com.musicapp.ui.rememberIsLandscape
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
import kotlin.math.abs

private enum class PlayerMode(val label: String, val icon: ImageVector) {
    COVER("封面", Icons.Rounded.Image),
    LYRICS("歌词", Icons.Rounded.Lyrics),
    WAVE("音浪", Icons.Rounded.GraphicEq),
    IMMERSIVE("沉浸", Icons.Rounded.AutoAwesome),
}

private val modeOrder = PlayerMode.entries

private val PlayerModeSaver = Saver<PlayerMode, Int>(
    save = { it.ordinal },
    restore = { modeOrder.getOrNull(it) ?: PlayerMode.COVER },
)

@Composable
fun PlayerScreen(mainVm: MainViewModel, navController: NavHostController) {
    val playerVm = LocalPlayerViewModel.current
    val actions = LocalSongActions.current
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
    var mode by rememberSaveable(stateSaver = PlayerModeSaver) { mutableStateOf(PlayerMode.COVER) }
    var dragX by remember { mutableFloatStateOf(0f) }
    var swipeDir by remember { mutableStateOf(1) }
    val scope = rememberCoroutineScope()
    val binder by playerVm.binder.collectAsStateWithLifecycle()
    val showWave = mode == PlayerMode.WAVE || mode == PlayerMode.IMMERSIVE
    val showLyrics = mode == PlayerMode.LYRICS || mode == PlayerMode.IMMERSIVE
    LaunchedEffect(showWave, binder) {
        binder?.service?.setVisualizerEnabled(showWave)
    }
    val landscape = rememberIsLandscape()
    val favFlow = remember(song?.mediaId) {
        if (song != null) mainVm.playlistRepo.isFavorite(song.mediaId) else flowOf(false)
    }
    val fav by favFlow.collectAsStateWithLifecycle(initialValue = false)
    val dislikedFlow = remember(song?.mediaId) {
        if (song != null) mainVm.playlistRepo.isDisliked(song.mediaId) else flowOf(false)
    }
    val disliked by dislikedFlow.collectAsStateWithLifecycle(initialValue = false)
    val timerFlow = remember(binder) { binder?.service?.sleepTimer?.remainingMs ?: flowOf(0L) }
    val timerRemaining by timerFlow.collectAsStateWithLifecycle(initialValue = 0L)
    val accent = MaterialTheme.colorScheme.primary
    val kb by rememberInfiniteTransition(label = "kb").animateFloat(
        initialValue = 1f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(tween(18000), RepeatMode.Reverse),
        label = "kbs",
    )
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val blurred = settings.blurCover || showLyrics
    val decodePx = if (blurred && mode != PlayerMode.COVER) 512 else 1080

    val stageGestures = Modifier.pointerInput(mode) {
        val slop = viewConfiguration.touchSlop * 3f
        var total = Offset.Zero
        detectDragGestures(
            onDragStart = { total = Offset.Zero; dragX = 0f },
            onDrag = { change, drag ->
                change.consume()
                total += drag
                if (abs(total.x) > abs(total.y)) dragX = total.x
            },
            onDragEnd = {
                if (abs(total.x) > abs(total.y) && abs(total.x) > slop) {
                    swipeDir = if (total.x < 0) 1 else -1
                    val next = (mode.ordinal + swipeDir + modeOrder.size) % modeOrder.size
                    mode = modeOrder[next]
                } else if (abs(total.y) > slop) {
                    if (total.y < 0) playerVm.next() else playerVm.previous()
                }
                dragX = 0f
            },
        )
    }.pointerInput(Unit) {
        detectTapGestures(onTap = { showInfo = true })
    }

    Box(Modifier.fillMaxSize().background(SpotifyBlack)) {
        TrackArt(
            track,
            Modifier.fillMaxSize()
                .graphicsLayer {
                    rotationY = (dragX / size.width.coerceAtLeast(1f)) * 70f
                    cameraDistance = 12 * density
                    scaleX = kb
                    scaleY = kb
                }
                .then(if (blurred) Modifier.blur(if (showLyrics) 46.dp else 28.dp) else Modifier),
            RoundedCornerShape(0.dp),
            decodeMaxPx = decodePx,
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    listOf(
                        Color.Black.copy(alpha = if (showLyrics) 0.84f else 0.45f),
                        if (showLyrics) Color.Black.copy(alpha = 0.72f) else topColor.copy(alpha = 0.22f),
                        Color.Black.copy(alpha = if (showLyrics) 0.95f else 0.72f),
                    ),
                ),
            ),
        )
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                .padding(horizontal = if (landscape) 24.dp else 20.dp),
        ) {
            PlayerTopBar(
                album = track?.album ?: "",
                mode = mode,
                accent = accent,
                onCollapse = { navController.popBackStack() },
                onEqualizer = { navController.navigate(Routes.EQUALIZER) },
            )
            if (landscape) {
                Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    PlayerStage(
                        mode = mode,
                        track = track,
                        lyrics = lyrics,
                        positionMs = state.positionMs,
                        levels = binder?.service?.bars,
                        playing = state.isPlaying,
                        accent = accent,
                        decodePx = decodePx,
                        compact = true,
                        gestures = stageGestures,
                        dragX = dragX,
                        swipeDir = swipeDir,
                        onSeek = playerVm::seekTo,
                        modifier = Modifier.weight(1.05f).fillMaxSize().padding(end = 20.dp),
                    )
                    Column(
                        Modifier.weight(1f).fillMaxSize().verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        PlayerControls(
                            playerVm = playerVm,
                            actions = actions,
                            mainVm = mainVm,
                            state = state,
                            mode = mode,
                            onMode = { swipeDir = modeOrder.indexOf(it) - modeOrder.indexOf(mode); mode = it },
                            song = song,
                            track = track,
                            fav = fav,
                            disliked = disliked,
                            timerRemaining = timerRemaining,
                            accent = accent,
                            landscape = true,
                            scope = scope,
                            onQueue = { showQueue = true },
                            onTimer = { showTimer = true },
                        )
                    }
                }
            } else {
                PlayerStage(
                    mode = mode,
                    track = track,
                    lyrics = lyrics,
                    positionMs = state.positionMs,
                    levels = binder?.service?.bars,
                    playing = state.isPlaying,
                    accent = accent,
                    decodePx = decodePx,
                    compact = false,
                    gestures = stageGestures,
                    dragX = dragX,
                    swipeDir = swipeDir,
                    onSeek = playerVm::seekTo,
                    modifier = Modifier.fillMaxWidth().weight(1f),
                )
                PlayerControls(
                    playerVm = playerVm,
                    actions = actions,
                    mainVm = mainVm,
                    state = state,
                    mode = mode,
                    onMode = { swipeDir = modeOrder.indexOf(it) - modeOrder.indexOf(mode); mode = it },
                    song = song,
                    track = track,
                    fav = fav,
                    disliked = disliked,
                    timerRemaining = timerRemaining,
                    accent = accent,
                    landscape = false,
                    scope = scope,
                    onQueue = { showQueue = true },
                    onTimer = { showTimer = true },
                )
            }
            Spacer(Modifier.height(8.dp))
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
private fun PlayerTopBar(
    album: String,
    mode: PlayerMode,
    accent: Color,
    onCollapse: () -> Unit,
    onEqualizer: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onCollapse) {
            Icon(Icons.Rounded.KeyboardArrowDown, "收起", tint = Color.White, modifier = Modifier.size(32.dp))
        }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(mode.label, color = TextSecondary, fontSize = 11.sp)
            Text(
                album,
                color = Color.White,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onEqualizer) {
            Icon(Icons.Rounded.Equalizer, "均衡器", tint = accent)
        }
    }
}

@Composable
private fun PlayerStage(
    mode: PlayerMode,
    track: com.musicapp.ui.player.Track?,
    lyrics: List<com.musicapp.lyrics.LyricLine>,
    positionMs: Long,
    levels: kotlinx.coroutines.flow.StateFlow<FloatArray>?,
    playing: Boolean,
    accent: Color,
    decodePx: Int,
    compact: Boolean,
    gestures: Modifier,
    dragX: Float,
    swipeDir: Int,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.then(gestures)) {
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                val shift = if (swipeDir >= 0) 1 else -1
                (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { shift * it / 6 })
                    .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(220)) { -shift * it / 6 })
            },
            label = "playerMode",
        ) { current ->
            when (current) {
                PlayerMode.COVER -> CoverStage(track, decodePx)
                PlayerMode.LYRICS -> LyricsStage(lyrics, positionMs, onSeek, compact, 1f)
                PlayerMode.WAVE -> WaveStage(levels, playing, accent, Modifier.fillMaxSize())
                PlayerMode.IMMERSIVE -> Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f)) {
                        LyricsStage(lyrics, positionMs, onSeek, compact = true, activeScale = 0.78f)
                    }
                    WaveStage(
                        levels,
                        playing,
                        accent,
                        Modifier.fillMaxWidth().height(if (compact) 54.dp else 76.dp),
                    )
                }
            }
        }
        if (dragX != 0f) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.horizontalGradient(
                        listOf(
                            if (dragX > 0) Color.White.copy(alpha = 0.05f) else Color.Transparent,
                            if (dragX < 0) Color.White.copy(alpha = 0.05f) else Color.Transparent,
                        ),
                    ),
                ),
            )
        }
    }
}

@Composable
private fun CoverStage(track: com.musicapp.ui.player.Track?, decodePx: Int) {
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val side = (minOf(maxWidth, maxHeight) * 0.86f).coerceAtMost(420.dp)
        Box(
            Modifier.size(side)
                .shadow(30.dp, RoundedCornerShape(22.dp), clip = false)
                .clip(RoundedCornerShape(22.dp)),
        ) {
            TrackArt(track, Modifier.fillMaxSize(), RoundedCornerShape(22.dp), decodeMaxPx = decodePx)
        }
    }
}

@Composable
private fun LyricsStage(
    lyrics: List<com.musicapp.lyrics.LyricLine>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    compact: Boolean,
    activeScale: Float,
) {
    LyricsView(
        lyrics = lyrics,
        positionMs = positionMs,
        onSeek = onSeek,
        modifier = Modifier.fillMaxSize(),
        verticalPad = if (compact) 28.dp else 96.dp,
        activeSize = (26.sp * activeScale),
    )
}

@Composable
private fun WaveStage(
    levels: kotlinx.coroutines.flow.StateFlow<FloatArray>?,
    playing: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier.background(
            Brush.verticalGradient(
                listOf(Color.Transparent, accent.copy(alpha = 0.10f), Color.Transparent),
            ),
        ),
        contentAlignment = Alignment.Center,
    ) {
        VisualizerBars(
            levels = levels,
            playing = playing,
            forceSimulated = false,
            modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun PlayerControls(
    playerVm: com.musicapp.ui.player.PlayerViewModel,
    actions: com.musicapp.ui.SongActions,
    mainVm: MainViewModel,
    state: com.musicapp.ui.player.PlayerUiState,
    mode: PlayerMode,
    onMode: (PlayerMode) -> Unit,
    song: com.musicapp.data.model.Song?,
    track: com.musicapp.ui.player.Track?,
    fav: Boolean,
    disliked: Boolean,
    timerRemaining: Long,
    accent: Color,
    landscape: Boolean,
    scope: kotlinx.coroutines.CoroutineScope,
    onQueue: () -> Unit,
    onTimer: () -> Unit,
) {
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val playInteraction = remember { MutableInteractionSource() }
    val playPressed by playInteraction.collectIsPressedAsState()
    var sliderPos by remember { mutableStateOf<Float?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var holdUntil by remember { mutableStateOf(0L) }
    val playSize = if (landscape) 56.dp else 64.dp
    val iconSize = if (landscape) 30.dp else 36.dp

    Column(Modifier.fillMaxWidth()) {
        ModeSelector(mode = mode, accent = accent, onSelect = onMode, compact = landscape)
        Row(
            Modifier.fillMaxWidth().padding(top = if (landscape) 6.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    track?.title ?: "未在播放",
                    color = Color.White,
                    fontSize = if (landscape) 18.sp else 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track?.artist ?: "",
                    color = TextSecondary,
                    fontSize = if (landscape) 13.sp else 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (song != null) {
                ReactionButton(
                    icon = if (disliked) Icons.Rounded.ThumbDown else Icons.Rounded.ThumbDownOffAlt,
                    label = if (disliked) "移出不喜欢" else "不喜欢",
                    active = disliked,
                    activeColor = Color(0xFFE91429),
                    inactiveColor = TextSecondary,
                    size = if (landscape) 24.dp else 28.dp,
                ) { actions.toggleDislike(song) }
                Spacer(Modifier.width(if (landscape) 2.dp else 6.dp))
                ReactionButton(
                    icon = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    label = if (fav) "取消收藏" else "收藏",
                    active = fav,
                    activeColor = accent,
                    inactiveColor = TextSecondary,
                    size = if (landscape) 24.dp else 28.dp,
                ) { actions.toggleFavorite(song) }
            }
        }
        SeekBar(
            positionMs = sliderPos?.toLong() ?: state.positionMs,
            durationMs = state.durationMs,
            enabled = state.durationMs > 0,
            onPreview = { ms ->
                dragging = true
                sliderPos = ms.toFloat()
                holdUntil = android.os.SystemClock.elapsedRealtime() + 800
            },
            onSeek = { playerVm.seekTo(it) },
            onSeekFinished = { dragging = false },
        )
        LaunchedEffect(state.positionMs, sliderPos, dragging) {
            if (dragging) return@LaunchedEffect
            val held = sliderPos ?: return@LaunchedEffect
            val caughtUp = kotlin.math.abs(state.positionMs - held) < 900f
            val expired = android.os.SystemClock.elapsedRealtime() > holdUntil
            if (caughtUp || expired) sliderPos = null
        }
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
            Modifier.fillMaxWidth().padding(vertical = if (landscape) 2.dp else 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { playerVm.toggleShuffle() }) {
                Icon(Icons.Rounded.Shuffle, "随机播放", tint = if (state.shuffle) accent else TextSecondary)
            }
            IconButton(onClick = { playerVm.previous() }) {
                Icon(Icons.Rounded.SkipPrevious, "上一首", tint = Color.White, modifier = Modifier.size(iconSize))
            }
            Box(
                Modifier.size(playSize).clip(CircleShape).background(accent)
                    .graphicsLayer(scaleX = if (playPressed) 0.94f else 1f, scaleY = if (playPressed) 0.94f else 1f)
                    .clickable(interactionSource = playInteraction, indication = null) { playerVm.togglePlayPause() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    "播放/暂停",
                    tint = Color.Black,
                    modifier = Modifier.size(if (landscape) 30.dp else 36.dp),
                )
            }
            IconButton(onClick = { playerVm.next() }) {
                Icon(Icons.Rounded.SkipNext, "下一首", tint = Color.White, modifier = Modifier.size(iconSize))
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
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onQueue) {
                Icon(Icons.AutoMirrored.Rounded.QueueMusic, "播放队列", tint = TextSecondary)
            }
            IconButton(onClick = { scope.launch { mainVm.settingsStore.setBlurCover(!settings.blurCover) } }) {
                Icon(
                    if (settings.blurCover) Icons.Rounded.BlurOn else Icons.Rounded.BlurOff,
                    "封面模糊",
                    tint = if (settings.blurCover) accent else TextSecondary,
                )
            }
            IconButton(onClick = onTimer) {
                Icon(Icons.Rounded.Timer, "睡眠定时器", tint = if (timerRemaining != 0L) accent else TextSecondary)
            }
        }
    }
}

@Composable
private fun SeekBar(
    positionMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onPreview: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .pointerInput(durationMs, enabled) {
                if (!enabled || durationMs <= 0L) return@pointerInput
                fun at(x: Float): Long {
                    val width = size.width.toFloat().coerceAtLeast(1f)
                    return ((x / width).coerceIn(0f, 1f) * durationMs).toLong()
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    down.consume()
                    var latest = at(down.position.x)
                    onPreview(latest)
                    onSeek(latest)
                    var lastSeek = android.os.SystemClock.elapsedRealtime()
                    drag(down.id) { change ->
                        change.consume()
                        latest = at(change.position.x)
                        onPreview(latest)
                        val now = android.os.SystemClock.elapsedRealtime()
                        if (now - lastSeek >= 60) {
                            lastSeek = now
                            onSeek(latest)
                        }
                    }
                    onSeek(latest)
                    onSeekFinished()
                }
            },
    ) {
        val trackY = size.height / 2f
        val stroke = 6.dp.toPx()
        drawLine(
            color = Color(0xFF4D4D4D),
            start = Offset(0f, trackY),
            end = Offset(size.width, trackY),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawLine(
            color = Color.White,
            start = Offset(0f, trackY),
            end = Offset(size.width * fraction, trackY),
            strokeWidth = stroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round,
        )
        drawCircle(
            color = Color.White,
            radius = 8.dp.toPx(),
            center = Offset(size.width * fraction, trackY),
        )
    }
}

@Composable
private fun ReactionButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    inactiveColor: Color,
    size: Dp,
    onClick: () -> Unit,
) {
    val pop by animateFloatAsState(
        targetValue = if (active) 1.12f else 1f,
        animationSpec = spring(
            dampingRatio = 0.42f,
            stiffness = 900f,
        ),
        label = "reaction",
    )
    IconButton(onClick = onClick) {
        Icon(
            icon,
            contentDescription = label,
            tint = if (active) activeColor else inactiveColor,
            modifier = Modifier.size(size).graphicsLayer(scaleX = pop, scaleY = pop),
        )
    }
}

@Composable
private fun ModeSelector(
    mode: PlayerMode,
    accent: Color,
    onSelect: (PlayerMode) -> Unit,
    compact: Boolean,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.07f))
            .padding(3.dp),
    ) {
        modeOrder.forEach { item ->
            val selected = item == mode
            val picked by animateFloatAsState(
                targetValue = if (selected) 1f else 0f,
                animationSpec = tween(200),
                label = "modePick",
            )
            val tint = lerp(Color.White.copy(alpha = 0.72f), Color.Black, picked)
            val bg = lerp(Color(0xFF000000), accent, picked).copy(alpha = picked)
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(bg)
                    .clickable { onSelect(item) }
                    .padding(vertical = if (compact) 5.dp else 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(item.icon, null, tint = tint, modifier = Modifier.size(14.dp))
                if (!compact) {
                    Text(
                        item.label,
                        color = tint,
                        fontSize = 10.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
        }
    }
}
