package com.musicapp.ui.components

import android.graphics.drawable.BitmapDrawable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.palette.graphics.Palette
import coil.Coil
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun rememberDominantColor(model: Any?): Color {
    val context = LocalContext.current
    var color by remember(model) { mutableStateOf(Color(0xFF333333)) }
    LaunchedEffect(model) {
        if (model == null) return@LaunchedEffect
        val bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val request = ImageRequest.Builder(context)
                    .data(model)
                    .size(64)
                    .allowHardware(false)
                    .build()
                (Coil.imageLoader(context).execute(request).drawable as? BitmapDrawable)?.bitmap
            }.getOrNull()
        } ?: return@LaunchedEffect
        val palette = withContext(Dispatchers.Default) {
            Palette.from(bitmap).maximumColorCount(8).generate()
        }
        color = Color(palette.getDominantColor(0xFF333333.toInt()))
    }
    return color
}