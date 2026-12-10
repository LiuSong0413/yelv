package com.musicapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.CircleShape
import coil.compose.AsyncImage
import coil.request.ImageRequest
import java.io.File

fun artistImageKeys(name: String): List<String> {
    val exact = artistFileKey(name)
    val parts = name.split(Regex("""\s*[/&、]\s*|\s+feat\.?\s+""", RegexOption.IGNORE_CASE))
        .map { artistFileKey(it) }
        .filter { it.isNotBlank() && !it.equals(exact, ignoreCase = true) }
    return listOf(exact) + parts
}

fun artistFileKey(name: String): String =
    name.trim().replace(Regex("""[\\/:*?"<>|]"""), "").ifBlank { "unknown" }

fun findArtistImage(name: String, songPaths: List<String>): File? {
    val keys = artistImageKeys(name)
    val dirs = songPaths.mapNotNull { path -> File(path).parentFile }.distinct()
    val exts = listOf("jpg", "jpeg", "png", "webp")
    for (dir in dirs) {
        for (key in keys) {
            for (ext in exts) {
                val file = File(dir, "artists/$key.$ext")
                if (file.isFile && file.canRead()) return file
            }
        }
    }
    return null
}

@Composable
fun ArtistAvatar(
    name: String,
    songPaths: List<String>,
    modifier: Modifier = Modifier,
    initialSize: TextUnit = 22.sp,
) {
    val context = LocalContext.current
    val image = remember(name, songPaths) { findArtistImage(name, songPaths) }
    val initial = name.trim().removePrefix("<").take(1).uppercase().ifBlank { "?" }
    Box(
        modifier = modifier.clip(CircleShape).background(
            Brush.linearGradient(listOf(Color(0xFF535353), Color(0xFF282828))),
        ),
        contentAlignment = Alignment.Center,
    ) {
        Text(initial, color = Color.White, fontSize = initialSize, fontWeight = FontWeight.Bold)
        if (image != null) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(image).crossfade(true).build(),
                contentDescription = name,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
