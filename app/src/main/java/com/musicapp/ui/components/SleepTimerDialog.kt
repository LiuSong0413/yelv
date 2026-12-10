package com.musicapp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicapp.ui.player.PlayerViewModel
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.util.formatRemaining
import kotlinx.coroutines.flow.flowOf

@Composable
fun SleepTimerDialog(playerVm: PlayerViewModel, onDismiss: () -> Unit) {
    val binder by playerVm.binder.collectAsStateWithLifecycle()
    val timer = binder?.service?.sleepTimer
    val remainingFlow = remember(timer) { timer?.remainingMs ?: flowOf(0L) }
    val remaining by remainingFlow.collectAsStateWithLifecycle(initialValue = 0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpotifyElevated,
        title = { Text("睡眠定时器", color = Color.White) },
        text = {
            Column {
                if (remaining == -1L) {
                    Text(
                        "将在本曲播完后停止",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    TextButton(onClick = { timer?.cancel() }) {
                        Text("取消定时", color = Color(0xFFE91429))
                    }
                } else if (remaining > 0) {
                    Text(
                        "${formatRemaining(remaining)} 后淡出停止",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 16.sp,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    TextButton(onClick = { timer?.cancel() }) {
                        Text("取消定时", color = Color(0xFFE91429))
                    }
                } else {
                    listOf(15, 30, 45, 60, 90).forEach { minutes ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    timer?.start(minutes)
                                    onDismiss()
                                }
                                .padding(vertical = 14.dp),
                        ) {
                            Text("$minutes 分钟", color = Color.White, fontSize = 16.sp)
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                timer?.startEndOfTrack()
                                onDismiss()
                            }
                            .padding(vertical = 14.dp),
                    ) {
                        Text("播完本曲", color = Color.White, fontSize = 16.sp)
                    }
                    Text(
                        "播放将在倒计时结束时淡出并暂停",
                        color = TextSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", color = TextSecondary) }
        },
    )
}