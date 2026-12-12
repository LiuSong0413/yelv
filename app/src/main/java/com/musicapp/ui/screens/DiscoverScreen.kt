package com.musicapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.navigation.NavHostController
import coil.compose.AsyncImage
import com.musicapp.data.online.ArchiveClient
import com.musicapp.data.online.CcMixterClient
import com.musicapp.data.online.CcTrack
import com.musicapp.data.online.JamendoClient
import com.musicapp.data.online.JamendoTrack
import com.musicapp.data.online.OnlineItem
import com.musicapp.data.online.RadioChannel
import com.musicapp.data.online.SomaFmClient
import com.musicapp.ui.Routes
import com.musicapp.ui.components.placeholderBrush
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DiscoverState(
    val loading: Boolean = false,
    val error: String? = null,
    val results: List<OnlineItem> = emptyList(),
)

@HiltViewModel
class DiscoverViewModel @Inject constructor(
    private val client: ArchiveClient,
    private val soma: SomaFmClient,
    private val jamendo: JamendoClient,
    private val ccmixter: CcMixterClient,
    private val settingsStore: com.musicapp.data.prefs.SettingsStore,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
) : ViewModel() {
    val settingsFlow = settingsStore.settings
    private val _jamendo = MutableStateFlow<List<JamendoTrack>>(emptyList())
    val jamendoTracks: StateFlow<List<JamendoTrack>> = _jamendo.asStateFlow()
    var jamendoLoading by mutableStateOf(false)
    var jamendoError by mutableStateOf<String?>(null)
    private val _cc = MutableStateFlow<List<CcTrack>>(emptyList())
    val ccTracks: StateFlow<List<CcTrack>> = _cc.asStateFlow()
    var ccLoading by mutableStateOf(false)
    var ccError by mutableStateOf<String?>(null)

    fun loadCc() {
        viewModelScope.launch {
            ccLoading = true
            ccError = null
            runCatching { ccmixter.search(query) }
                .onSuccess {
                    _cc.value = it
                    ccLoading = false
                }
                .onFailure {
                    ccError = it.message
                    ccLoading = false
                }
        }
    }

    fun playCc(t: CcTrack, playerVm: com.musicapp.ui.player.PlayerViewModel) {
        playerVm.playMediaItems(
            listOf(
                MediaItem.Builder()
                    .setMediaId("ccmixter:${t.id}")
                    .setUri(t.streamUrl)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(t.name)
                            .setArtist(t.artist)
                            .setArtworkUri(null)
                            .build()
                    )
                    .build()
            )
        )
    }

    fun downloadCc(t: CcTrack) {
        val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val req = android.app.DownloadManager.Request(Uri.parse(t.streamUrl))
            .addRequestHeader("Referer", "https://ccmixter.org/")
            .setTitle(t.name)
            .setDescription(t.artist)
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                android.os.Environment.DIRECTORY_MUSIC,
                com.musicapp.util.LibraryPaths.musicSubPath("${t.name}-${t.id}.mp3"),
            )
        dm.enqueue(req)
        android.widget.Toast.makeText(context, "已开始下载（CC 授权）：${t.name}", android.widget.Toast.LENGTH_SHORT).show()
    }

    fun loadJamendo() {
        viewModelScope.launch {
            jamendoLoading = true
            jamendoError = null
            runCatching {
                jamendo.search(query, settingsStore.settings.first().jamendoClientId)
            }.onSuccess {
                _jamendo.value = it
                jamendoLoading = false
            }.onFailure {
                jamendoError = it.message
                jamendoLoading = false
            }
        }
    }

    fun playJamendo(t: JamendoTrack, playerVm: com.musicapp.ui.player.PlayerViewModel) {
        playerVm.playMediaItems(
            listOf(
                MediaItem.Builder()
                    .setMediaId("jamendo:${t.id}")
                    .setUri(t.streamUrl)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(t.name)
                            .setArtist(t.artist)
                            .setAlbumTitle(t.album)
                            .setArtworkUri(Uri.parse(t.image))
                            .build()
                    )
                    .build()
            )
        )
    }

    fun downloadJamendo(t: JamendoTrack) {
        val dm = context.getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
        val req = android.app.DownloadManager.Request(Uri.parse(t.downloadUrl.ifBlank { t.streamUrl }))
            .setTitle(t.name)
            .setDescription(t.artist)
            .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(
                android.os.Environment.DIRECTORY_MUSIC,
                com.musicapp.util.LibraryPaths.musicSubPath("${t.name}-${t.id}.mp3"),
            )
        dm.enqueue(req)
        android.widget.Toast.makeText(context, "已开始下载（CC 授权）：${t.name}", android.widget.Toast.LENGTH_SHORT).show()
    }
    private val _state = MutableStateFlow(DiscoverState())
    val state: StateFlow<DiscoverState> = _state.asStateFlow()
    private val _radio = MutableStateFlow<List<RadioChannel>>(emptyList())
    val radio: StateFlow<List<RadioChannel>> = _radio.asStateFlow()
    var query by mutableStateOf("")
    var collection by mutableStateOf<String?>(null)
    var source by mutableStateOf("archive")

    fun load() {
        viewModelScope.launch {
            if (source == "ccmixter") {
                loadCc()
                return@launch
            }
            if (source == "jamendo") {
                loadJamendo()
                return@launch
            }
            if (source == "radio") {
                _state.value = _state.value.copy(loading = true, error = null)
                runCatching { soma.channels() }
                    .onSuccess {
                        _radio.value = it
                        _state.value = DiscoverState(loading = false)
                    }
                    .onFailure { _state.value = DiscoverState(loading = false, error = "加载失败：${it.message}") }
            } else {
                _state.value = _state.value.copy(loading = true, error = null)
                runCatching { client.search(query, collection) }
                    .onSuccess { _state.value = DiscoverState(loading = false, results = it) }
                    .onFailure { _state.value = DiscoverState(loading = false, error = "加载失败：${it.message}") }
            }
        }
    }

    val customStreams = settingsStore.customStreams

    fun addCustom(name: String, url: String) {
        viewModelScope.launch { settingsStore.addCustomStream(name, url) }
    }

    fun playRadio(channel: RadioChannel, playerVm: com.musicapp.ui.player.PlayerViewModel) {
        viewModelScope.launch {
            runCatching { soma.streamUrl(channel.id) }
                .onSuccess { url ->
                    val item = MediaItem.Builder()
                        .setMediaId("somafm:${channel.id}")
                        .setUri(url)
                        .setMediaMetadata(
                            MediaMetadata.Builder()
                                .setTitle(channel.name)
                                .setArtist(channel.genre)
                                .setAlbumTitle("SomaFM 直播")
                                .setArtworkUri(Uri.parse(channel.image))
                                .build()
                        )
                        .build()
                    playerVm.playMediaItems(listOf(item))
                }
        }
    }
}

@Composable
fun DiscoverScreen(navController: NavHostController, vm: DiscoverViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var launched by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!launched) {
            launched = true
            vm.load()
        }
    }
    val collections = listOf(
        null to "全部",
        "etree" to "现场录音",
        "netlabels" to "CC 厂牌",
        "ccmixter" to "CC 混音",
        "78rpm" to "公共域 78 转",
    )
    val radio by vm.radio.collectAsStateWithLifecycle()
    val playerVm = com.musicapp.ui.player.LocalPlayerViewModel.current
    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Text(
            "发现",
            color = Color.White,
            fontSize = 24.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(
                "archive" to "Archive 馆藏",
                "ccmixter" to "ccMixter",
                "radio" to "SomaFM 电台",
                "domestic" to "国内电台",
                "jamendo" to "Jamendo",
            ).forEach { (id, label) ->
                val selected = vm.source == id
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (selected) MaterialTheme.colorScheme.primary else SpotifyCard,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        vm.source = id
                        vm.load()
                    },
                ) {
                    Text(
                        label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }
        }
        if (vm.source == "ccmixter") {
            val tracks by vm.ccTracks.collectAsStateWithLifecycle(initialValue = emptyList())
            TextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = { Text("搜索 ccMixter，留空看最新", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
                trailingIcon = {
                    IconButton(onClick = { vm.loadCc() }) {
                        Icon(Icons.Rounded.Search, "搜索", tint = MaterialTheme.colorScheme.primary)
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = SpotifyCard,
                    unfocusedContainerColor = SpotifyCard,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Text(
                "CC 授权，不用注册。点搜索，或直接点歌播放。",
                color = TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            )
            when {
                vm.ccLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                vm.ccError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载失败：${vm.ccError}", color = TextSecondary)
                }
                tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有结果", color = TextSecondary)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(tracks, key = { it.id }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.playCc(t, playerVm) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(t.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.artist} · ${t.license}", color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { vm.downloadCc(t) }) {
                                Icon(Icons.Rounded.Download, "下载", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
            return@Column
        }
        if (vm.source == "jamendo") {
            val settings by vm.settingsFlow.collectAsStateWithLifecycle(initialValue = com.musicapp.data.prefs.Settings())
            val tracks by vm.jamendoTracks.collectAsStateWithLifecycle(initialValue = emptyList())
            TextField(
                value = vm.query,
                onValueChange = { vm.query = it },
                placeholder = { Text("搜索 Jamendo CC 免费音乐库", color = TextSecondary) },
                leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(8.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = SpotifyCard,
                    unfocusedContainerColor = SpotifyCard,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (settings.jamendoClientId.isBlank()) {
                Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Text(
                        "Jamendo 需要 client_id，dev.jamendo.com 打不开就用上面的 ccMixter。\n已有 client_id 可到 设置→在线 填写。",
                        color = TextSecondary,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                    )
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { navController.navigate(Routes.SETTINGS) },
                    ) {
                        Text("去设置填写", color = Color.Black, modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                    }
                }
            } else when {
                vm.jamendoLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                vm.jamendoError != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("加载失败：${vm.jamendoError}", color = TextSecondary)
                }
                tracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有结果", color = TextSecondary)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(tracks, key = { it.id }) { t ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.playJamendo(t, playerVm) }.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(52.dp).clip(RoundedCornerShape(6.dp)).background(placeholderBrush(t.id.hashCode().toLong()))) {
                                AsyncImage(model = t.image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(t.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${t.artist} • CC", color = TextSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { vm.downloadJamendo(t) }) {
                                Icon(Icons.Rounded.Download, "下载", tint = TextSecondary)
                            }
                        }
                    }
                }
            }
            return@Column
        }
        if (vm.source == "domestic") {
            val custom by vm.customStreams.collectAsStateWithLifecycle(initialValue = emptyList())
            var showAdd by remember { mutableStateOf(false) }
            LazyColumn(Modifier.fillMaxSize()) {
                item {
                    Text(
                        "国内公共电台直播流（公开流聚合）· 台名依公开目录",
                        color = TextSecondary,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                items(com.musicapp.data.online.DomesticRadio.stations, key = { it.id }) { st ->
                    DomesticRow(st.name, st.genre) {
                        playerVm.playMediaItems(listOf(domesticItem(st.name, st.genre, st.streamUrl, "domestic:${st.id}")))
                    }
                }
                items(custom, key = { it.second }) { (name, url) ->
                    DomesticRow(name, "自定义直播流") {
                        playerVm.playMediaItems(listOf(domesticItem(name, "自定义直播流", url, "custom:$url")))
                    }
                }
                item {
                    Row(
                        Modifier.fillMaxWidth().clickable { showAdd = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text("添加自定义直播流（m3u8 / mp3 / aac 地址）", color = Color.White, fontSize = 14.sp)
                    }
                }
            }
            if (showAdd) {
                CustomStreamDialog(
                    onConfirm = { name, url ->
                        vm.addCustom(name, url)
                        showAdd = false
                    },
                    onDismiss = { showAdd = false },
                )
            }
            return@Column
        }
        if (vm.source == "radio") {
            when {
                state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                state.error != null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(state.error!!, color = TextSecondary)
                }
                else -> LazyColumn(Modifier.fillMaxSize()) {
                    items(radio, key = { it.id }) { ch ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.playRadio(ch, playerVm) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(56.dp).clip(RoundedCornerShape(6.dp))
                                    .background(placeholderBrush(ch.id.hashCode().toLong())),
                            ) {
                                AsyncImage(
                                    model = ch.image,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop,
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(ch.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${ch.genre} • ${ch.listeners} 人在听",
                                    color = TextSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text("直播", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                        }
                    }
                }
            }
            return@Column
        }
        TextField(
            value = vm.query,
            onValueChange = { vm.query = it },
            placeholder = { Text("搜索 Internet Archive 免费音乐", color = TextSecondary) },
            leadingIcon = { Icon(Icons.Rounded.Search, null, tint = TextSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(8.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SpotifyCard,
                unfocusedContainerColor = SpotifyCard,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = MaterialTheme.colorScheme.primary,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            collections.forEach { (id, label) ->
                val selected = vm.collection == id
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (selected) MaterialTheme.colorScheme.primary else SpotifyCard,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        vm.collection = id
                        vm.load()
                    },
                ) {
                    Text(
                        label,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }
            }
        }
        when {
            state.loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            state.error != null -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.error!!, color = TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = SpotifyCard,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { vm.load() },
                    ) {
                        Text("重试", color = Color.White, modifier = Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
                    }
                }
            }
            state.results.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("没有结果", color = TextSecondary)
            }
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(state.results, key = { it.id }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { navController.navigate(Routes.online(item.id)) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(56.dp).clip(RoundedCornerShape(6.dp))
                                .background(placeholderBrush(item.id.hashCode().toLong())),
                        ) {
                            AsyncImage(
                                model = item.coverUrl,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title,
                                color = Color.White,
                                fontSize = 15.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                item.creator,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
private fun domesticItem(name: String, genre: String, url: String, mediaId: String): MediaItem =
    MediaItem.Builder()
        .setMediaId(mediaId)
        .setUri(url)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(name)
                .setArtist(genre)
                .setAlbumTitle("国内公共电台")
                .build()
        )
        .build()

@Composable
private fun DomesticRow(name: String, genre: String, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onPlay).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).clip(RoundedCornerShape(6.dp))
                .background(placeholderBrush(name.hashCode().toLong())),
            contentAlignment = Alignment.Center,
        ) {
            Text(name.take(2), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(genre, color = TextSecondary, fontSize = 12.sp)
        }
        Text("直播", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
    }
}

@Composable
private fun CustomStreamDialog(onConfirm: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = com.musicapp.ui.theme.SpotifyElevated,
        title = { Text("添加自定义直播流", color = Color.White) },
        text = {
            Column {
                androidx.compose.material3.TextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("名称", color = TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.TextField(
                    value = url,
                    onValueChange = { url = it },
                    placeholder = { Text("https://… .m3u8 / .mp3 / .aac", color = TextSecondary) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            androidx.compose.material3.TextButton(
                onClick = { if (name.isNotBlank() && url.isNotBlank()) onConfirm(name.trim(), url.trim()) },
                enabled = name.isNotBlank() && url.isNotBlank(),
            ) { Text("添加", color = MaterialTheme.colorScheme.primary) }
        },
        dismissButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text("取消", color = TextSecondary) }
        },
    )
}
