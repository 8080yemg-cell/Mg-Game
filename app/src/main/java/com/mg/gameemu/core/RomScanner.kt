package com.mg.gameemu.core

import android.os.Environment
import java.io.File

data class RomItem(
    val title: String,
    val path: String,
    val system: String
)

object RomScanner {

    private val supportedExtensions = setOf("n64", "z64", "v64", "md", "bin", "gen", "smd")

    fun scanRoms(): List<RomItem> {
        val searchRoots = mutableListOf<File>()
        searchRoots.add(File(Environment.getExternalStorageDirectory(), "Roms"))
        searchRoots.add(File(Environment.getExternalStorageDirectory(), "Download"))

        File("/storage").listFiles()?.forEach { entry ->
            if (entry.isDirectory && entry.name != "emulated" && entry.name != "self") {
                searchRoots.add(entry)
            }
        }

        val results = mutableListOf<RomItem>()
        val visited = mutableSetOf<String>()

        for (root in searchRoots) {
            if (!root.exists() || !root.canRead()) continue
            collectRoms(root, results, visited, depth = 0)
        }

        return results.sortedBy { it.title.lowercase() }
    }

    private fun collectRoms(
        dir: File,
        out: MutableList<RomItem>,
        visited: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 3) return
        val canonical = runCatching { dir.canonicalPath }.getOrElse { dir.absolutePath }
        if (!visited.add(canonical)) return

        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory) {
                collectRoms(file, out, visited, depth + 1)
            } else {
                val ext = file.extension.lowercase()
                if (ext in supportedExtensions) {
                    val system = if (ext in setOf("n64", "z64", "v64")) "N64" else "MEGA_DRIVE"
                    out.add(RomItem(file.nameWithoutExtension, file.absolutePath, system))
                }
            }
        }
    }
}
