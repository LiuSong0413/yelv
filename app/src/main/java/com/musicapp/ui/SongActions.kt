package com.musicapp.ui

import androidx.compose.runtime.staticCompositionLocalOf
import com.musicapp.data.model.Song
import kotlinx.coroutines.flow.Flow

data class SongActions(
    val playNext: (Song) -> Unit,
    val addToQueue: (Song) -> Unit,
    val toggleFavorite: (Song) -> Unit,
    val isFavorite: (String) -> Flow<Boolean>,
    val toggleDislike: (Song) -> Unit,
    val isDisliked: (String) -> Flow<Boolean>,
    val requestAddToPlaylist: (Song) -> Unit,
    val goToAlbum: (Song) -> Unit,
    val goToArtist: (Song) -> Unit,
    val requestDelete: (Song) -> Unit,
)

val LocalSongActions = staticCompositionLocalOf<SongActions> {
    error("SongActions not provided")
}