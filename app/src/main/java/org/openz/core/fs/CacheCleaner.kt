package org.openz.core.fs

import android.content.Context
import java.io.File

object CacheCleaner {

    private val EPHEMERAL_DIRS = listOf(
        "saf", "saf-extract", "archcopy", "privileged", "preview", "opened", "import", "compress", "install", "plugin", "thumbs"
    )
    private const val MAX_IMAGE_CACHE_BYTES = 16L * 1024 * 1024

    fun pruneOnStartup(context: Context, keepPaths: Set<String> = emptySet()) {
        val root = context.cacheDir ?: return
        pruneEphemeral(root, keepPaths)
        pruneDirectory(File(root, "image_cache"), MAX_IMAGE_CACHE_BYTES)
    }

    fun pruneEphemeral(cacheRoot: File, keepPaths: Set<String> = emptySet()) {
        val now = System.currentTimeMillis()
        for (name in EPHEMERAL_DIRS) {
            val dir = File(cacheRoot, name)
            if (!dir.exists()) continue
            if (name == "import" || keepPaths.isNotEmpty()) {
                val files = dir.walkBottomUp().toList()
                for (f in files) {
                    if (f.isFile) {
                        if (name == "import" && now - f.lastModified() <= 60_000L) continue
                        if (f.absolutePath !in keepPaths) f.delete()
                    } else if (f != dir && f.list().isNullOrEmpty()) {
                        f.delete()
                    }
                }
                if (dir.list().isNullOrEmpty()) dir.delete()
            } else {
                dir.deleteRecursively()
            }
        }
    }

    fun pruneOpenedAndTemp(context: Context, keepPaths: Set<String> = emptySet()) {
        val root = context.cacheDir ?: return
        val now = System.currentTimeMillis()
        for (name in EPHEMERAL_DIRS) {
            val dir = File(root, name)
            if (!dir.exists()) continue
            val files = dir.walkBottomUp().toList()
            for (f in files) {
                if (f.isFile) {
                    if (name == "import" && now - f.lastModified() <= 60_000L) continue
                    if (f.absolutePath !in keepPaths) {
                        f.delete()
                    }
                } else if (f != dir && f.list().isNullOrEmpty()) {
                    f.delete()
                }
            }
            if (dir.list().isNullOrEmpty()) {
                dir.delete()
            }
        }
        pruneDirectory(File(root, "image_cache"), MAX_IMAGE_CACHE_BYTES)
    }

    fun pruneDirectory(dir: File, maxBytes: Long) {
        if (!dir.isDirectory) return
        val files = dir.walkTopDown().filter { it.isFile }.sortedBy { it.lastModified() }.toList()
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (f in files) {
            if (total <= maxBytes) break
            val len = f.length()
            if (f.delete()) total -= len
        }
    }

    fun cacheSizeBytes(context: Context): Long {
        val root = context.cacheDir ?: return 0L
        return root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun clearAll(context: Context): Long {
        val root = context.cacheDir ?: return 0L
        val before = cacheSizeBytes(context)
        pruneEphemeral(root)
        File(root, "image_cache").takeIf { it.exists() }?.deleteRecursively()
        root.listFiles()?.forEach { child ->
            if (child.isFile) child.delete()
        }
        val after = cacheSizeBytes(context)
        return (before - after).coerceAtLeast(0L)
    }
}
