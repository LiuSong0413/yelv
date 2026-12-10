package com.musicapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.musicapp.playback.EqState
import com.musicapp.ui.MainViewModel
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.SpotifyBlack
import com.musicapp.ui.theme.SpotifyCard
import com.musicapp.ui.theme.TextSecondary
import kotlinx.coroutines.flow.flowOf

@Composable
fun EqualizerScreen(mainVm: MainViewModel, navController: NavHostController) {
    val playerVm = LocalPlayerViewModel.current
    val binder by playerVm.binder.collectAsStateWithLifecycle()
    val manager = binder?.service?.equalizerManager
    val eqFlow = remember(manager) { manager?.state ?: flowOf(EqState()) }
    val eq by eqFlow.collectAsStateWithLifecycle(initialValue = EqState())
    val accent = MaterialTheme.colorScheme.primary

    fun persist() {
        mainVm.saveEq(eq.enabled, eq.currentPreset, eq.bandLevels, eq.bassStrength)
    }

    Column(Modifier.fillMaxSize().background(SpotifyBlack).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { navController.popBackStack() }) {
                Icon(Icons.Rounded.ArrowBack, "返回", tint = Color.White)
            }
            Text(
                "均衡器",
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = eq.enabled,
                onCheckedChange = {
                    manager?.setEnabled(it)
                    mainVm.saveEq(it, eq.currentPreset, eq.bandLevels, eq.bassStrength)
                },
                enabled = eq.available,
                colors = SwitchDefaults.colors(checkedTrackColor = accent),
            )
        }
        if (!eq.available) {
            EmptyHint("均衡器不可用\n开始播放音乐后即可调节")
            return@Column
        }
        Text(
            "预设",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 16.dp, bottom = 8.dp),
        )
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PresetChip("自定义", eq.currentPreset == -1, accent) {}
            eq.presets.forEachIndexed { i, name ->
                PresetChip(name, eq.currentPreset == i, accent) {
                    manager?.usePreset(i)
                    persist()
                }
            }
        }
        Text(
            "频段",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
        )
        eq.bandFreqs.forEachIndexed { i, freq ->
            val level = eq.bandLevels.getOrElse(i) { 0 }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 4.dp)) {
                Text(freqLabel(freq), color = TextSecondary, fontSize = 12.sp, modifier = Modifier.width(56.dp))
                Slider(
                    value = level.toFloat(),
                    onValueChange = { manager?.setBandLevel(i, it.toInt()) },
                    onValueChangeFinished = { persist() },
                    valueRange = eq.levelRange.first.toFloat()..eq.levelRange.second.toFloat(),
                    enabled = eq.enabled,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "%+.1fdB".format(level / 100f),
                    color = TextSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.width(56.dp),
                )
            }
        }
        if (eq.bassAvailable) {
            Text(
                "低音增强",
                color = Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = 24.dp, bottom = 8.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = eq.bassStrength.toFloat(),
                    onValueChange = { manager?.setBassStrength(it.toInt()) },
                    onValueChangeFinished = { persist() },
                    valueRange = 0f..1000f,
                    enabled = eq.enabled,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent),
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "${eq.bassStrength / 10}%",
                    color = TextSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.width(48.dp),
                )
            }
        }
    }
}

@Composable
private fun PresetChip(name: String, selected: Boolean, accent: Color, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) accent else SpotifyCard,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable(onClick = onClick),
    ) {
        Text(
            name,
            color = if (selected) Color.Black else Color.White,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

private fun freqLabel(mHz: Int): String {
    val hz = mHz / 1000
    return if (hz >= 1000) "${hz / 1000}kHz" else "${hz}Hz"
}