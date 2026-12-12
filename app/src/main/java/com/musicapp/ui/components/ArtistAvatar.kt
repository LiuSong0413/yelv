package com.musicapp.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
    // Tags and sanitised file names mix separators: "A / B", "A _ B", "A, B".
    val parts = name.split(Regex("""\s*[/／&、,]\s*|\s+_|_\s+|\s+feat\.?\s+""", RegexOption.IGNORE_CASE))
        .map { artistFileKey(it) }
        .filter { it.isNotBlank() && !it.equals(exact, ignoreCase = true) }
        .distinct()
    return listOf(exact) + parts
}

fun artistFileKey(name: String): String =
    name.trim().replace(Regex("""[\\/:*?"<>|]"""), "").ifBlank { "unknown" }

private val artistDirIndex = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Map<String, File>>>()

// Android file names are case sensitive, but tags spell the same artist every which way.
fun findArtistImage(name: String, songPaths: List<String>): File? {
    val keys = artistImageKeys(name).map { it.lowercase() }
    val roots = LinkedHashSet<File>()
    songPaths.forEach { roots += com.musicapp.util.Sidecar.roots(it) }
    for (root in roots) {
        val dir = File(root, com.musicapp.util.Sidecar.ARTISTS)
        if (!dir.isDirectory) continue
        val stamp = dir.lastModified()
        val cached = artistDirIndex[dir.absolutePath]
        val index = if (cached != null && cached.first == stamp) {
            cached.second
        } else {
            val listed = (dir.listFiles() ?: emptyArray()).filter { it.isFile }.associateBy { it.name.lowercase() }
            artistDirIndex[dir.absolutePath] = stamp to listed
            listed
        }
        for (key in keys) {
            for (ext in com.musicapp.util.Sidecar.imageExts) {
                val file = index["$key.$ext"] ?: continue
                if (file.canRead()) return file
            }
        }
        // "Le Crayon" should still pick up "Le Crayon Darius.jpg".
        for (key in keys) {
            if (key.length < 4) continue
            val hit = index.entries.firstOrNull { (name, _) ->
                val stem = name.substringBeforeLast('.')
                stem.startsWith("$key ") || stem.startsWith("$key-") || stem.startsWith("${key}_")
            }?.value
            if (hit != null && hit.canRead()) return hit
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
    val image by androidx.compose.runtime.produceState<File?>(null, name, songPaths) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            findArtistImage(name, songPaths)
        }
    }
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
