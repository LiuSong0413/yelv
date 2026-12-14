package com.musicapp.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.musicapp.ui.player.LocalPlayerViewModel
import com.musicapp.ui.theme.TextSecondary

@Composable
fun PlayAllBar(
    count: Int,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val playerState by LocalPlayerViewModel.current.state.collectAsStateWithLifecycle()
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "$count 首歌曲",
            color = TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.weight(1f),
        )
        ModeButton(
            selected = playerState.shuffle,
            onClick = onShuffle,
            icon = Icons.Rounded.Shuffle,
            description = "随机播放",
        )
        ModeButton(
            selected = !playerState.shuffle,
            onClick = onPlayAll,
            icon = Icons.Rounded.PlayArrow,
            description = "顺序播放",
        )
    }
}

@Composable
private fun ModeButton(
    selected: Boolean,
    onClick: () -> Unit,
    icon: ImageVector,
    description: String,
) {
    if (selected) {
        SmallFloatingActionButton(
            onClick = onClick,
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = Color.Black,
            elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            modifier = Modifier.size(48.dp),
        ) {
            Icon(icon, contentDescription = description, modifier = Modifier.size(26.dp))
        }
    } else {
        IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
            Icon(
                icon,
                contentDescription = description,
                tint = TextSecondary,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}