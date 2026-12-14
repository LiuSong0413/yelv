package com.musicapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.content.res.Configuration
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.musicapp.data.model.Song
import com.musicapp.data.model.artistNames
import com.musicapp.data.model.artistRouteId
import com.musicapp.ui.components.MiniPlayer
import com.musicapp.ui.components.ConfirmDialog
import com.musicapp.ui.components.PlaylistPickerDialog
import com.musicapp.ui.components.RequireAudioPermission
import com.musicapp.ui.components.TextInputDialog
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.player.PlayerViewModel
import com.musicapp.ui.screens.AlbumDetailScreen
import com.musicapp.ui.screens.ArtistDetailScreen
import com.musicapp.ui.screens.DiscoverScreen
import com.musicapp.ui.screens.EqualizerScreen
import com.musicapp.ui.screens.FolderDetailScreen
import com.musicapp.ui.screens.HomeScreen
import com.musicapp.ui.screens.LibraryScreen
import com.musicapp.ui.screens.OnlineDetailScreen
import com.musicapp.ui.screens.DislikeScreen
import com.musicapp.ui.screens.GenreScreen
import com.musicapp.ui.screens.PlayerScreen
import com.musicapp.ui.screens.ProfileScreen
import com.musicapp.ui.screens.RecognizeScreen
import com.musicapp.ui.screens.PlaylistDetailScreen
import com.musicapp.ui.screens.RankingScreen
import com.musicapp.ui.screens.SearchScreen
import com.musicapp.ui.screens.SettingsScreen
import com.musicapp.ui.screens.SmartPlaylistScreen
import com.musicapp.ui.theme.AccentColors
import com.musicapp.ui.theme.MusicTheme
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.TextSecondary
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val SEARCH = "search"
    const val DISCOVER = "discover"
    const val LIBRARY = "library"
    const val PLAYER = "player"
    const val SETTINGS = "settings"
    const val EQUALIZER = "equalizer"
    const val ALBUM = "album/{albumId}"
    const val ARTIST = "artist/{artistId}"
    const val PLAYLIST = "playlist/{playlistId}"
    const val FOLDER = "folder/{path}"
    const val ONLINE = "online/{itemId}"
    const val RANKING = "ranking"
    const val PROFILE = "profile"
    const val GENRE = "genre/{name}"
    const val SMART = "smart/{key}"
    const val DISLIKE = "dislike"
    const val RECOGNIZE = "recognize"
    fun genre(name: String) = "genre/${Uri.encode(name)}"
    fun smart(key: String) = "smart/${Uri.encode(key)}"
    fun library(tab: Int = 0) = LIBRARY
    fun album(id: Long) = "album/$id"
    fun artist(id: Long) = "artist/$id"
    fun playlist(id: Long) = "playlist/$id"
    fun folder(path: String) = "folder/${Uri.encode(path)}"
    fun online(id: String) = "online/${Uri.encode(id)}"
}

fun NavHostController.openLibrary(tab: Int? = null) {
    if (currentDestination?.route != Routes.LIBRARY) {
        navigate(Routes.LIBRARY) {
            popUpTo(graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    if (tab != null) {
        getBackStackEntry(Routes.LIBRARY).savedStateHandle["tab"] = tab
    }
}

private data class BottomTab(val route: String, val label: String, val icon: ImageVector)

private fun NavHostController.switchTab(route: String, isLibrary: Boolean) {
    if (isLibrary) {
        openLibrary()
        return
    }
    navigate(route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Landscape leaves little vertical room, so the tab bar drops to a single compact row. */
@Composable
private fun CompactTabBar(currentRoute: String?, navController: NavHostController) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(SpotifyBlack)
            .navigationBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bottomTabs.forEach { tab ->
            val selected = currentRoute == tab.route
            Column(
                Modifier
                    .weight(1f)
                    .clickable { navController.switchTab(tab.route, tab.route == Routes.LIBRARY) }
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) MaterialTheme.colorScheme.primary else TextSecondary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    tab.label,
                    color = if (selected) Color.White else TextSecondary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

private val bottomTabs = listOf(
    BottomTab(Routes.HOME, "首页", Icons.Filled.Home),
    BottomTab(Routes.SEARCH, "搜索", Icons.Filled.Search),
    BottomTab(Routes.DISCOVER, "发现", Icons.Rounded.Explore),
    BottomTab(Routes.LIBRARY, "媒体库", Icons.Rounded.LibraryMusic),
)

@Composable
fun MusicApp() {
    val mainVm: MainViewModel = hiltViewModel()
    val playerVm: PlayerViewModel = hiltViewModel()
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val accent = AccentColors.getOrElse(settings.accentIndex) { SpotifyGreen }
    MusicTheme(accent = accent) {
        val navController = rememberNavController()
        val scope = rememberCoroutineScope()
        val context = LocalContext.current
        var pendingSong by remember { mutableStateOf<Song?>(null) }
        var pendingDelete by remember { mutableStateOf<Song?>(null) }
        var deletingSong by remember { mutableStateOf<Song?>(null) }
        val deleteLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            val s = deletingSong
            if (result.resultCode == android.app.Activity.RESULT_OK && s != null) {
                scope.launch { mainVm.playlistRepo.purgeMedia(s.mediaId) }
                mainVm.rescan()
            }
            deletingSong = null
        }
        var showCreatePlaylist by remember { mutableStateOf(false) }
        var songForNewPlaylist by remember { mutableStateOf<Song?>(null) }
        val playlists by mainVm.playlistRepo.playlists.collectAsStateWithLifecycle(initialValue = emptyList())

        val backStackEntry by navController.currentBackStackEntryAsState()
        val currentRoute = backStackEntry?.destination?.route
        val showBottomBar = bottomTabs.any { it.route == currentRoute }
        val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val playerState by playerVm.state.collectAsStateWithLifecycle()
        val bottomChrome = currentRoute != Routes.PLAYER && (showBottomBar || playerState.track != null)

        val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        LaunchedEffect(playerState.song != null) {
            if (playerState.song != null && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        val actions = remember(navController, playerVm, mainVm) {
            SongActions(
                playNext = playerVm::playNext,
                addToQueue = playerVm::addToQueue,
                toggleFavorite = { song -> scope.launch { mainVm.playlistRepo.toggleFavorite(song.mediaId) } },
                isFavorite = { mediaId -> mainVm.playlistRepo.isFavorite(mediaId) },
                // PlaybackService skips the current track once the dislike list changes.
                toggleDislike = { song -> scope.launch { mainVm.playlistRepo.toggleDislike(song.mediaId) } },
                isDisliked = { mediaId -> mainVm.playlistRepo.isDisliked(mediaId) },
                requestAddToPlaylist = { pendingSong = it },
                goToAlbum = { navController.navigate(Routes.album(mainVm.library.albumIdForSong(it))) },
                goToArtist = { navController.navigate(Routes.artist(artistRouteId(artistNames(it.artist).first()))) },
                requestDelete = { pendingDelete = it },
            )
        }

        CompositionLocalProvider(
            LocalPlayerViewModel provides playerVm,
            LocalSongActions provides actions,
        ) {
            RequireAudioPermission(onGranted = { mainVm.rescan() }) {
                Scaffold(
                    containerColor = SpotifyBlack,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    bottomBar = {
                        if (bottomChrome) {
                            Column(if (!showBottomBar) Modifier.navigationBarsPadding() else Modifier) {
                                if (playerState.track != null) {
                                    MiniPlayer(onClick = { navController.navigate(Routes.PLAYER) })
                                }
                                if (showBottomBar) {
                                    if (landscape) {
                                        CompactTabBar(currentRoute, navController)
                                    } else {
                                        NavigationBar(containerColor = SpotifyBlack, tonalElevation = 0.dp) {
                                            bottomTabs.forEach { tab ->
                                                NavigationBarItem(
                                                    selected = currentRoute == tab.route,
                                                    onClick = { navController.switchTab(tab.route, tab.route == Routes.LIBRARY) },
                                                    icon = {
                                                    val sc by animateFloatAsState(
                                                        targetValue = if (currentRoute == tab.route) 1.12f else 1f,
                                                        label = "navscale",
                                                    )
                                                    Icon(
                                                        tab.icon,
                                                        contentDescription = tab.label,
                                                        modifier = Modifier.graphicsLayer(scaleX = sc, scaleY = sc),
                                                    )
                                                },
                                                    label = { Text(tab.label) },
                                                    colors = NavigationBarItemDefaults.colors(
                                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                                        selectedTextColor = Color.White,
                                                        indicatorColor = Color.Transparent,
                                                        unselectedIconColor = TextSecondary,
                                                        unselectedTextColor = TextSecondary,
                                                    ),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    },
                ) { padding ->
                    NavHost(
                        navController = navController,
                        startDestination = Routes.HOME,
                        modifier = Modifier
                            .padding(padding)
                            .then(
                                when {
                                    currentRoute == Routes.PLAYER || currentRoute == Routes.HOME -> Modifier
                                    bottomChrome -> Modifier.statusBarsPadding()
                                    else -> Modifier.statusBarsPadding().navigationBarsPadding()
                                },
                            )
                            .windowInsetsPadding(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
                            ),
                        enterTransition = { fadeIn(tween(150)) },
                        exitTransition = { fadeOut(tween(120)) },
                        popEnterTransition = { fadeIn(tween(150)) },
                        popExitTransition = { fadeOut(tween(120)) },
                    ) {
                        composable(Routes.HOME) { HomeScreen(mainVm, navController) }
                        composable(Routes.SEARCH) { SearchScreen(mainVm, navController) }
                        composable(Routes.DISCOVER) { DiscoverScreen(navController) }
                        composable(
                            Routes.ONLINE,
                            arguments = listOf(navArgument("itemId") { type = NavType.StringType }),
                        ) { entry ->
                            OnlineDetailScreen(entry.arguments?.getString("itemId") ?: "", navController)
                        }
                        composable(Routes.LIBRARY) { entry ->
                            val tab by entry.savedStateHandle.getStateFlow("tab", 0).collectAsStateWithLifecycle()
                            LibraryScreen(mainVm, navController, tab) {
                                showCreatePlaylist = true
                            }
                        }
                        composable(
                            Routes.ALBUM,
                            arguments = listOf(navArgument("albumId") { type = NavType.LongType }),
                        ) { entry ->
                            AlbumDetailScreen(entry.arguments?.getLong("albumId") ?: 0L, mainVm, navController)
                        }
                        composable(
                            Routes.ARTIST,
                            arguments = listOf(navArgument("artistId") { type = NavType.LongType }),
                        ) { entry ->
                            ArtistDetailScreen(entry.arguments?.getLong("artistId") ?: 0L, mainVm, navController)
                        }
                        composable(
                            Routes.PLAYLIST,
                            arguments = listOf(navArgument("playlistId") { type = NavType.LongType }),
                        ) { entry ->
                            PlaylistDetailScreen(entry.arguments?.getLong("playlistId") ?: 0L, mainVm, navController)
                        }
                        composable(
                            Routes.FOLDER,
                            arguments = listOf(navArgument("path") { type = NavType.StringType }),
                        ) { entry ->
                            FolderDetailScreen(entry.arguments?.getString("path") ?: "", mainVm, navController)
                        }
                        composable(Routes.PLAYER) { PlayerScreen(mainVm, navController) }
                        composable(Routes.SETTINGS) { SettingsScreen(mainVm, navController) }
                        composable(Routes.PROFILE) { ProfileScreen(mainVm, navController) }
                        composable(Routes.DISLIKE) { DislikeScreen(mainVm, navController) }
                        composable(Routes.RECOGNIZE) { RecognizeScreen(navController) }
                        composable(
                            Routes.GENRE,
                            arguments = listOf(navArgument("name") { type = NavType.StringType }),
                        ) { entry ->
                            GenreScreen(Uri.decode(entry.arguments?.getString("name") ?: ""), mainVm, navController)
                        }
                        composable(Routes.RANKING) { RankingScreen(mainVm, navController) }
                        composable(Routes.EQUALIZER) { EqualizerScreen(mainVm, navController) }
                        composable(
                            Routes.SMART,
                            arguments = listOf(navArgument("key") { type = NavType.StringType }),
                        ) { entry ->
                            SmartPlaylistScreen(Uri.decode(entry.arguments?.getString("key") ?: ""), mainVm, navController)
                        }
                    }
                }
            }
        }

        pendingDelete?.let { song ->
            ConfirmDialog(
                title = "删除歌曲",
                message = "将「${song.title}」从设备删除？文件将被移除，不可恢复。",
                confirmLabel = "删除",
                onConfirm = {
                    pendingDelete = null
                    deletingSong = song
                    if (Build.VERSION.SDK_INT >= 30) {
                        runCatching {
                            val req = android.provider.MediaStore.createDeleteRequest(
                                context.contentResolver,
                                listOf(song.uri),
                            )
                            deleteLauncher.launch(
                                androidx.activity.result.IntentSenderRequest.Builder(req.intentSender).build()
                            )
                        }.onFailure {
                            deletingSong = null
                            android.widget.Toast.makeText(context, "无法删除：${it.message}", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        try {
                            context.contentResolver.delete(song.uri, null, null)
                            scope.launch { mainVm.playlistRepo.purgeMedia(song.mediaId) }
                            mainVm.rescan()
                            deletingSong = null
                        } catch (e: android.app.RecoverableSecurityException) {
                            deleteLauncher.launch(
                                androidx.activity.result.IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                            )
                        } catch (e: SecurityException) {
                            deletingSong = null
                            android.widget.Toast.makeText(context, "无删除权限", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onDismiss = { pendingDelete = null },
            )
        }
        pendingSong?.let { song ->
            PlaylistPickerDialog(
                playlists = playlists,
                onPick = { id ->
                    scope.launch { mainVm.playlistRepo.addToPlaylist(id, listOf(song.mediaId)) }
                    pendingSong = null
                },
                onCreateNew = {
                    songForNewPlaylist = song
                    pendingSong = null
                    showCreatePlaylist = true
                },
                onDismiss = { pendingSong = null },
            )
        }
        if (showCreatePlaylist) {
            TextInputDialog(
                title = "新建歌单",
                onConfirm = { name ->
                    scope.launch {
                        val id = mainVm.playlistRepo.createPlaylist(name)
                        songForNewPlaylist?.let { mainVm.playlistRepo.addToPlaylist(id, listOf(it.mediaId)) }
                        songForNewPlaylist = null
                    }
                    showCreatePlaylist = false
                },
                onDismiss = {
                    showCreatePlaylist = false
                    songForNewPlaylist = null
                },
            )
        }
    }
}
