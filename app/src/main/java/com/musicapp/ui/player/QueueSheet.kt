package com.musicapp.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.musicapp.data.model.Song
import com.musicapp.ui.components.PlayingBars
import com.musicapp.ui.components.TrackArt
import com.musicapp.ui.theme.SpotifyElevated
import com.musicapp.ui.theme.SpotifyGreen
import com.musicapp.ui.theme.SpotifySurface
import com.musicapp.ui.theme.TextSecondary
import com.musicapp.ui.theme.TextTertiary
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun QueueSheet(
    queue: List<Track>,
    currentIndex: Int,
    playerVm: PlayerViewModel,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = SpotifySurface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = TextTertiary) },
    ) {
        Text(
            "播放队列",
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, bottom = 8.dp),
        )
        val lazyState = rememberLazyListState()
        LaunchedEffect(currentIndex) {
            if (currentIndex > 0) lazyState.scrollToItem(currentIndex)
        }
        val reorderState = rememberReorderableLazyListState(lazyState) { from, to ->
            playerVm.moveQueueItem(from.index, to.index)
        }
        LazyColumn(
            state = lazyState,
            modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp),
        ) {
            itemsIndexed(queue, key = { i, s -> "${s.mediaId}#$i" }) { index, track ->
                ReorderableItem(reorderState, key = "${track.mediaId}#$index") { isDragging ->
                    val isCurrent = index == currentIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .animateItemPlacement()
                            .background(if (isDragging) SpotifyElevated else Color.Transparent)
                            .clickable { playerVm.playQueueItem(index) }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TrackArt(track, Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                track.title,
                                color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.White,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                track.artist,
                                color = TextSecondary,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (isCurrent) {
                            PlayingBars(
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(end = 8.dp),
                            )
                        }
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = "拖动排序",
                            tint = TextTertiary,
                            modifier = Modifier.longPressDraggableHandle().padding(4.dp),
                        )
                        IconButton(onClick = { playerVm.removeQueueItem(index) }) {
                            Icon(Icons.Rounded.Close, "移除", tint = TextTertiary, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}