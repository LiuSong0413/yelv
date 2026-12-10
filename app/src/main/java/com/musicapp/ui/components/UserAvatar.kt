package com.musicapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class AvatarPreset(
    val name: String,
    val background: Color,
    val icon: ImageVector,
)

val AvatarPresets = listOf(
    AvatarPreset("音柱", Color(0xFF1DB954), Icons.Rounded.GraphicEq),
    AvatarPreset("月色", Color(0xFF3949AB), Icons.Rounded.DarkMode),
    AvatarPreset("耳机", Color(0xFF00897B), Icons.Rounded.Headphones),
    AvatarPreset("星星", Color(0xFFF9A825), Icons.Rounded.Star),
    AvatarPreset("猫", Color(0xFF8E24AA), Icons.Rounded.Pets),
    AvatarPreset("唱片", Color(0xFFD81B60), Icons.Rounded.Album),
)

fun avatarPreset(index: Int): AvatarPreset =
    AvatarPresets[index.coerceIn(0, AvatarPresets.lastIndex)]

@Composable
fun UserAvatar(index: Int, size: Dp = 40.dp) {
    val preset = avatarPreset(index)
    Box(
        Modifier.size(size).clip(CircleShape).background(preset.background),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            preset.icon,
            contentDescription = preset.name,
            tint = Color.White,
            modifier = Modifier.size(size * 0.55f),
        )
    }
}
