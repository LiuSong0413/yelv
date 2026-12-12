package com.musicapp.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.components.TextInputDialog
import com.musicapp.ui.theme.AccentColors
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(mainVm: MainViewModel, navController: NavHostController) {
    val settings by mainVm.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var allFiles by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager())
    }
    var picker by remember { mutableStateOf<String?>(null) }
    var showJamendoDialog by remember { mutableStateOf(false) }
    var showAuddDialog by remember { mutableStateOf(false) }
    var showSidecarDialog by remember { mutableStateOf(false) }
    var showFolders by remember { mutableStateOf(false) }
    var folderPick by remember { mutableStateOf(setOf<String>()) }
    val lib by mainVm.libraryState.collectAsStateWithLifecycle()
    val btManager = context.getSystemService(android.bluetooth.BluetoothManager::class.java)
    var btGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 31 ||
                ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        )
    }
    var btList by remember { mutableStateOf<List<com.musicapp.data.bt.BtBattery>>(emptyList()) }
    var btLoading by remember { mutableStateOf(false) }
    fun loadBt() {
        scope.launch {
            btLoading = true
            btList = com.musicapp.data.bt.BatteryReader.read(context, btManager?.adapter)
            btLoading = false
        }
    }
    val btLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        btGranted = it
        if (it) loadBt()
    }
    LaunchedEffect(btGranted) { if (btGranted) loadBt() }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                allFiles = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(Modifier.fillMaxSize().background(SpotifyBlack)) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 8.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { navController.popBackStack() }) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
                }
                Text("设置", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        }
        item { SettingsSection("用户") }
        item {
            SettingsRow("ID 与头像", settings.userId.ifBlank { "未设置" }) {
                navController.navigate(com.musicapp.ui.Routes.PROFILE)
            }
        }
        item { SettingsSection("扫描过滤") }
        item {
            SettingsRow("最短时长", "${settings.minDurationSec} 秒") { picker = "duration" }
        }
        item {
            SettingsRow("最小文件大小", "${settings.minSizeKb} KB") { picker = "size" }
        }
        item {
            SettingsRow("排序方式", sortLabel(settings.sortOrder)) { picker = "sort" }
        }
        item { SettingsSection("外观") }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text("主题色", color = Color.White, fontSize = 16.sp)
                Row(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    AccentColors.forEachIndexed { i, color ->
                        Box(
                            Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(color)
                                .then(
                                    if (i == settings.accentIndex) Modifier.border(2.dp, Color.White, CircleShape)
                                    else Modifier
                                )
                                .clickable { scope.launch { mainVm.settingsStore.setAccent(i) } },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (i == settings.accentIndex) {
                                Icon(Icons.Rounded.Check, null, tint = Color.Black, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("全屏封面模糊", color = Color.White, fontSize = 16.sp)
                    Text("封面模式毛玻璃背景（Android 12+）", color = TextSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.blurCover,
                    onCheckedChange = { scope.launch { mainVm.settingsStore.setBlurCover(it) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                )
            }
        }
        item { SettingsSection("播放") }
        item {
            SettingsRow(
                "切歌淡入淡出",
                if (settings.crossfadeSec == 0) "关闭" else "${settings.crossfadeSec} 秒",
            ) { picker = "crossfade" }
        }
        item {
            SettingsRow(
                "扫描目录",
                if (settings.scanFolders.isEmpty()) "全部文件夹" else "${settings.scanFolders.size} 个文件夹",
            ) {
                val paths = lib.allFolders.map { it.path }
                folderPick = settings.scanFolders.ifEmpty { paths.toSet() }
                showFolders = true
            }
        }
        item { SettingsSection("在线") }
        item {
            SettingsRow(
                "听歌识曲令牌",
                if (settings.auddToken.isBlank()) "未设置" else "已设置",
            ) { showAuddDialog = true }
        }
        item {
            SettingsRow(
                "Jamendo Client ID",
                if (settings.jamendoClientId.isBlank()) "未设置" else settings.jamendoClientId.take(4) + "…",
            ) { showJamendoDialog = true }
        }
        item { SettingsSection("蓝牙耳机电池") }
        item {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                if (!btGranted) {
                    Text("读取耳机电量需要蓝牙权限", color = TextSecondary, fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                            btLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                        },
                    ) {
                        Text("授予权限", color = Color.Black, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
                    }
                } else if (btLoading) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                } else if (btList.isEmpty()) {
                    Text("没有已配对的蓝牙设备，或蓝牙未开启", color = TextSecondary, fontSize = 13.sp)
                } else {
                    btList.forEach { b ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(b.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(
                                b.percent?.let { "$it%" } ?: "未上报",
                                color = if (b.percent != null) MaterialTheme.colorScheme.primary else TextSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            if (b.source.isNotBlank()) Text(" · ${b.source}", color = TextTertiary, fontSize = 11.sp)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "电量取决于耳机是否支持 HFP 电量上报或 BLE 电池服务",
                        color = TextTertiary,
                        fontSize = 11.sp,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { if (btGranted) loadBt() }) {
                        Icon(Icons.Rounded.Refresh, "刷新电量", tint = TextSecondary)
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("耳机连接自动续播", color = Color.White, fontSize = 16.sp)
                    Text("蓝牙/有线耳机连接时恢复暂停的播放", color = TextSecondary, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.autoResumeBt,
                    onCheckedChange = { scope.launch { mainVm.settingsStore.setAutoResumeBt(it) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                )
            }
        }
        item { SettingsSection("歌词与文件") }
        item {
            SettingsRow(
                "歌词/封面数据目录",
                if (settings.sidecarDir.isBlank()) "自动（音乐库的 info / lyrics / covers）" else settings.sidecarDir.substringAfterLast('/'),
            ) { showSidecarDialog = true }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("所有文件访问", color = Color.White, fontSize = 16.sp)
                    Text(
                        "可选：更可靠地读取 .lrc 歌词文件",
                        color = TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                Switch(
                    checked = allFiles,
                    onCheckedChange = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                                    Uri.parse("package:${context.packageName}"),
                                )
                            )
                        }.onFailure {
                            context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary),
                )
            }
        }
        item { SettingsSection("数据") }
        item {
            SettingsRow("清除最近播放记录", "") {
                scope.launch { mainVm.playlistRepo.clearRecent() }
            }
        }
        item { SettingsSection("关于") }
        item {
            Text(
                "夜律 v${com.musicapp.BuildConfig.VERSION_NAME}\n本地播放 + CC 授权在线源 · 数据仅保存在本机",
                color = TextSecondary,
                fontSize = 13.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(16.dp),
            )
        }
    }

    if (showFolders) {
        val choices = lib.allFolders
        AlertDialog(
            onDismissRequest = { showFolders = false },
            containerColor = SpotifyElevated,
            title = { Text("扫描目录", color = Color.White) },
            text = {
                if (choices.isEmpty()) {
                    Text("媒体库还是空的，先允许读取音频再回来。", color = TextSecondary)
                } else {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Text(
                            "只勾选要出现在媒体库里的文件夹。全部勾选时，以后新拷进来的目录也会被扫到。",
                            color = TextSecondary,
                            fontSize = 12.sp,
                        )
                        choices.forEach { folder ->
                            val checked = folder.path in folderPick
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(
                                    checked = checked,
                                    onCheckedChange = { on ->
                                        folderPick = if (on) folderPick + folder.path else folderPick - folder.path
                                    },
                                    colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(folder.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${folder.songCount} 首", color = TextTertiary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Text(
                    "保存",
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(12.dp).clickable {
                        val all = choices.map { it.path }.toSet()
                        scope.launch {
                            mainVm.settingsStore.setScanFolders(if (folderPick.isEmpty() || folderPick.containsAll(all)) emptySet() else folderPick)
                        }
                        showFolders = false
                    },
                )
            },
            dismissButton = {
                Text("取消", color = TextSecondary, modifier = Modifier.padding(12.dp).clickable { showFolders = false })
            },
        )
    }
    if (showSidecarDialog) {
        TextInputDialog(
            title = "歌词/封面数据目录",
            initial = settings.sidecarDir,
            confirmLabel = "保存",
            onConfirm = {
                scope.launch { mainVm.settingsStore.setSidecarDir(it) }
                showSidecarDialog = false
            },
            onDismiss = { showSidecarDialog = false },
        )
    }
    if (showJamendoDialog) {
        TextInputDialog(
            title = "Jamendo Client ID",
            initial = settings.jamendoClientId,
            confirmLabel = "保存",
            onConfirm = {
                scope.launch { mainVm.settingsStore.setJamendoClientId(it) }
                showJamendoDialog = false
            },
            onDismiss = { showJamendoDialog = false },
        )
    }
    if (showAuddDialog) {
        TextInputDialog(
            title = "AudD 令牌",
            initial = settings.auddToken,
            confirmLabel = "保存",
            onConfirm = {
                scope.launch { mainVm.settingsStore.setAuddToken(it) }
                showAuddDialog = false
            },
            onDismiss = { showAuddDialog = false },
        )
    }
    when (picker) {
        "duration" -> OptionPickerDialog(
            title = "最短时长",
            options = listOf(0, 15, 30, 60, 90),
            selected = settings.minDurationSec,
            label = { if (it == 0) "不限" else "$it 秒" },
            onSelect = { scope.launch { mainVm.settingsStore.setMinDuration(it) }; picker = null },
            onDismiss = { picker = null },
        )
        "size" -> OptionPickerDialog(
            title = "最小文件大小",
            options = listOf(0, 50, 100, 500, 1000),
            selected = settings.minSizeKb,
            label = { if (it == 0) "不限" else "$it KB" },
            onSelect = { scope.launch { mainVm.settingsStore.setMinSize(it) }; picker = null },
            onDismiss = { picker = null },
        )
        "crossfade" -> OptionPickerDialog(
            title = "切歌淡入淡出",
            options = listOf(0, 2, 4, 6, 8),
            selected = settings.crossfadeSec,
            label = { if (it == 0) "关闭" else "$it 秒" },
            onSelect = { scope.launch { mainVm.settingsStore.setCrossfade(it) }; picker = null },
            onDismiss = { picker = null },
        )
        "sort" -> OptionPickerDialog(
            title = "排序方式",
            options = listOf("title", "artist", "album", "dateAdded"),
            selected = settings.sortOrder,
            label = { sortLabel(it) },
            onSelect = { scope.launch { mainVm.settingsStore.setSort(it) }; picker = null },
            onDismiss = { picker = null },
        )
    }
}

private fun sortLabel(order: String): String = when (order) {
    "artist" -> "按艺人"
    "album" -> "按专辑"
    "dateAdded" -> "按添加时间"
    else -> "按标题"
}

@Composable
private fun SettingsSection(title: String) {
    Text(
        title,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingsRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(value, color = TextSecondary, fontSize = 14.sp)
    }
}

@Composable
private fun <T> OptionPickerDialog(
    title: String,
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpotifyElevated,
        title = { Text(title, color = Color.White) },
        text = {
            Column {
                options.forEach { option ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(option) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            label(option),
                            color = if (option == selected) MaterialTheme.colorScheme.primary else Color.White,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (option == selected) {
                            Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = {},
    )
}