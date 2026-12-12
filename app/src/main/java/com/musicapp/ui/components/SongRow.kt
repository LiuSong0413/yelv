package com.musicapp.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ThumbDown
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musicapp.data.model.Song
import com.musicapp.ui.LocalSongActions
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.util.formatDuration
import kotlinx.coroutines.flow.collect

@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showArt: Boolean = true,
    subtitle: String = "${song.artist} • ${song.album}",
    isPlaying: Boolean = false,
    showMenu: Boolean = true,
    onRemove: (() -> Unit)? = null,
) {
    val actions = LocalSongActions.current
    var menuOpen by remember { mutableStateOf(false) }
    val fav by produceState(initialValue = false, menuOpen, song.mediaId) {
        if (!menuOpen) {
            value = false
        } else {
            actions.isFavorite(song.mediaId).collect { value = it }
        }
    }
    val disliked by produceState(initialValue = false, menuOpen, song.mediaId) {
        if (!menuOpen) {
            value = false
        } else {
            actions.isDisliked(song.mediaId).collect { value = it }
        }
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showArt) {
            AlbumArt(song.albumId, song.id, Modifier.size(48.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                song.title,
                color = if (isPlaying) MaterialTheme.colorScheme.primary else Color.White,
                fontSize = 16.sp,
                fontWeight = if (isPlaying) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = TextSecondary,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isPlaying) {
            PlayingBars(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        Text(
            formatDuration(song.durationMs),
            color = TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(start = 8.dp),
        )
        if (showMenu) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "更多", tint = TextSecondary)
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = SpotifyElevated,
                ) {
                    DropdownMenuItem(
                        text = { Text("下一首播放", color = Color.White) },
                        leadingIcon = { Icon(Icons.Rounded.SkipNext, null, tint = TextSecondary) },
                        onClick = { actions.playNext(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("添加到播放队列", color = Color.White) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = TextSecondary) },
                        onClick = { actions.addToQueue(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text(if (fav) "取消收藏" else "收藏", color = Color.White) },
                        leadingIcon = {
                            Icon(
                                if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                null,
                                tint = if (fav) MaterialTheme.colorScheme.primary else TextSecondary,
                            )
                        },
                        onClick = { actions.toggleFavorite(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text(if (disliked) "移出不喜欢" else "不喜欢", color = Color.White) },
                        leadingIcon = { Icon(Icons.Rounded.ThumbDown, null, tint = TextSecondary) },
                        onClick = { actions.toggleDislike(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("添加到歌单", color = Color.White) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = TextSecondary) },
                        onClick = { actions.requestAddToPlaylist(song); menuOpen = false },
                    )
                    if (onRemove != null) {
                        DropdownMenuItem(
                            text = { Text("从歌单移除", color = Color.White) },
                            leadingIcon = { Icon(Icons.Rounded.RemoveCircleOutline, null, tint = TextSecondary) },
                            onClick = { onRemove(); menuOpen = false },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("删除歌曲", color = Color(0xFFE91429)) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, null, tint = Color(0xFFE91429)) },
                        onClick = { actions.requestDelete(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("查看专辑", color = Color.White) },
                        leadingIcon = { Icon(Icons.Rounded.Album, null, tint = TextSecondary) },
                        onClick = { actions.goToAlbum(song); menuOpen = false },
                    )
                    DropdownMenuItem(
                        text = { Text("查看艺人", color = Color.White) },
                        leadingIcon = { Icon(Icons.Rounded.Person, null, tint = TextSecondary) },
                        onClick = { actions.goToArtist(song); menuOpen = false },
                    )
                }
            }
        }
    }
}