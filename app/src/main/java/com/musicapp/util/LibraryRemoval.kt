package com.musicapp.util

import java.io.File

/**
 * Deletes a song and the sidecars that belong to it, and records the relative paths so the
 * next sync removes the same files on the other device. Artist photos and folder covers stay.
 */
object LibraryRemoval {
    private val sidecarNames: (String) -> List<String> = { base ->
        listOf("$base.lrc", "$base.zh.lrc", "$base.tr.lrc", "$base.info.json") +
            Sidecar.imageExts.map { "$base.$it" }
    }

    fun ownedFiles(audioPath: String): List<File> {
        val audio = File(audioPath)
        val found = LinkedHashSet<File>()
        if (audio.isFile) found += audio
        val base = audio.nameWithoutExtension
        val parent = audio.parentFile
        val root = parent?.parentFile
        val dirs = buildList {
            if (parent != null) add(parent)
            if (root != null) {
                add(root)
                add(File(root, Sidecar.LYRICS))
                add(File(root, Sidecar.COVERS))
                add(File(root, Sidecar.INFO))
            }
        }
        for (dir in dirs.distinctBy { it.absolutePath }) {
            for (name in sidecarNames(base)) {
                val file = File(dir, name)
                if (file.isFile) found += file
            }
        }
        return found.toList()
    }

    /** Path under [LibraryPaths.rootDir], or null when the file lives outside the shared library. */
    fun relativeToLibrary(path: String): String? {
        val root = LibraryPaths.rootDir.absoluteFile
        val file = File(path).absoluteFile
        val rootPath = root.path.trimEnd('/', '\\')
        val full = file.path
        val prefix = rootPath + File.separator
        if (!full.startsWith(prefix, ignoreCase = true)) return null
        val rel = full.substring(prefix.length).replace('\\', '/')
        if (rel.isEmpty() || rel.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
        return rel
    }

    fun rememberRemoved(rels: Collection<String>) {
        val incoming = rels.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        if (incoming.isEmpty()) return
        val file = File(LibraryPaths.rootDir, ".yelv-sync/removed.txt")
        file.parentFile?.mkdirs()
        val existing = if (file.isFile) file.readLines() else emptyList()
        val merged = (existing + incoming)
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .distinct()
        file.writeText(merged.joinToString("\n") + "\n")
    }
}
