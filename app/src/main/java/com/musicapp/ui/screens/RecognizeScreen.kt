package com.musicapp.ui.screens

import android.Manifest
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavHostController
import com.musicapp.data.online.SongRecognizer
import com.musicapp.data.prefs.Settings
import com.musicapp.data.prefs.SettingsStore
import com.musicapp.ui.Routes
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.TextSecondary
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class RecognizeViewModel @Inject constructor(
    private val recognizer: SongRecognizer,
    val settingsStore: SettingsStore,
) : ViewModel() {
    var status by mutableStateOf("对着手机放几秒音乐")
    var busy by mutableStateOf(false)
    var resultTitle by mutableStateOf("")
    var resultArtist by mutableStateOf("")

    fun listen(token: String) {
        if (busy) return
        viewModelScope.launch {
            busy = true
            status = "正在听…"
            resultTitle = ""
            runCatching {
                val pcm = recordPcm()
                recognizer.recognize(token, pcm, 44100)
            }.onSuccess {
                resultTitle = it.title
                resultArtist = it.artist
                status = "听出来了"
            }.onFailure {
                status = it.message ?: "没有听出来"
            }
            busy = false
        }
    }
}

private suspend fun recordPcm(): ByteArray = withContext(Dispatchers.IO) {
    val rate = 44100
    val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val recorder = AudioRecord(
        MediaRecorder.AudioSource.MIC,
        rate,
        AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
        min.coerceAtLeast(rate),
    )
    val seconds = 6
    val target = rate * 2 * seconds
    val out = ByteArray(target)
    recorder.startRecording()
    try {
        var written = 0
        while (written < target) {
            val n = recorder.read(out, written, target - written)
            if (n <= 0) break
            written += n
        }
        if (written == target) out else out.copyOf(written)
    } finally {
        recorder.stop()
        recorder.release()
    }
}

@Composable
fun RecognizeScreen(
    navController: NavHostController,
    vm: RecognizeViewModel = hiltViewModel(),
) {
    val settings by vm.settingsStore.settings.collectAsStateWithLifecycle(initialValue = Settings())
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED,
        )
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (it && settings.auddToken.isNotBlank()) vm.listen(settings.auddToken)
    }
    Column(Modifier.fillMaxSize().background(SpotifyBlack)) {
        Row(Modifier.fillMaxWidth().padding(start = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            Text("听歌识曲", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            vm.status,
            color = TextSecondary,
            fontSize = 15.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        if (settings.auddToken.isBlank()) {
            Text(
                "识别需要 AudD 令牌。到设置 → 在线里填写，令牌只保存在本机。",
                color = TextSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            Button(
                onClick = { navController.navigate(Routes.SETTINGS) },
                modifier = Modifier.padding(16.dp),
            ) { Text("去填写令牌") }
        } else {
            Button(
                onClick = {
                    if (!granted) permission.launch(Manifest.permission.RECORD_AUDIO)
                    else vm.listen(settings.auddToken)
                },
                enabled = !vm.busy,
                modifier = Modifier.padding(16.dp),
            ) { Text(if (vm.busy) "听歌中" else "开始听") }
        }
        if (vm.busy) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(16.dp))
        }
        if (vm.resultTitle.isNotBlank()) {
            Text(vm.resultTitle, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            Text(vm.resultArtist, color = TextSecondary, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 16.dp))
            Button(
                onClick = { navController.navigate(Routes.SEARCH) },
                modifier = Modifier.padding(16.dp),
            ) {
                Text("回搜索看看本地有没有")
            }
        }
    }
}
