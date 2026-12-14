package com.musicapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musicapp.data.repo.SmartKind
import com.musicapp.data.repo.SmartPlaylist

private val smartTones = listOf(
    listOf(Color(0xFF141433), Color(0xFF5B34A8)),
    listOf(Color(0xFFFF2D95), Color(0xFF2B4BFF)),
    listOf(Color(0xFFF7B267), Color(0xFFD95D8A)),
    listOf(Color(0xFF0FBFA8), Color(0xFF12463F)),
    listOf(Color(0xFFB6FF3C), Color(0xFF166B34)),
    listOf(Color(0xFFFFB020), Color(0xFFB3300C)),
    listOf(Color(0xFF2E6BFF), Color(0xFF21D4FD)),
    listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)),
    listOf(Color(0xFF3B4A6B), Color(0xFF93A9D1)),
)

fun smartTone(tone: Int): List<Color> = smartTones.getOrElse(tone) { smartTones.last() }

fun smartIcon(kind: SmartKind): ImageVector = when (kind) {
    SmartKind.MOOD -> Icons.Rounded.AutoAwesome
    SmartKind.ARTIST -> Icons.Rounded.Person
    SmartKind.GENRE -> Icons.Rounded.Album
    SmartKind.ERA -> Icons.Rounded.History
}

@Composable
fun SmartPlaylistCard(
    playlist: SmartPlaylist,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        label = "smartcard",
    )
    val tones = smartTone(playlist.tone)
    Box(
        modifier
            .width(150.dp)
            .graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(RoundedCornerShape(14.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            val artistImage = if (playlist.kind == SmartKind.ARTIST) {
                remember(playlist.key) { findArtistImage(playlist.title, playlist.songs.map { it.path }) }
            } else null
            if (artistImage != null) {
                coil.compose.AsyncImage(
                    model = artistImage,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                )
            } else {
                SmartMosaic(playlist, tones)
            }
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        listOf(tones[0].copy(alpha = 0.28f), tones[1].copy(alpha = 0.55f)),
                    ),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Black.copy(alpha = 0.4f), Color.Transparent),
                        endY = 0.35f,
                    ),
                ),
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)),
                        startY = 0.45f,
                    ),
                ),
            )
            Box(
                Modifier.align(Alignment.TopStart).padding(10.dp).size(28.dp)
                    .clip(CircleShape).background(Color.Black.copy(alpha = 0.28f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(smartIcon(playlist.kind), null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Text(
                playlist.kind.label,
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            )
            Column(Modifier.align(Alignment.BottomStart).padding(12.dp)) {
                Text(
                    playlist.title,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${playlist.songs.size} 首",
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}
@Composable
private fun SmartMosaic(playlist: SmartPlaylist, tones: List<Color>) {
    val picks = playlist.songs.take(4)
    Column(Modifier.fillMaxSize()) {
        for (row in 0 until 2) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                for (col in 0 until 2) {
                    val song = picks.getOrNull(row * 2 + col)
                    Box(Modifier.weight(1f).aspectRatio(1f)) {
                        if (song != null) {
                            AlbumArt(song.albumId, song.id, Modifier.fillMaxSize(), RoundedCornerShape(0.dp))
                        } else {
                            Box(Modifier.fillMaxSize().background(Brush.linearGradient(tones)))
                        }
                    }
                }
            }
        }
    }
}
