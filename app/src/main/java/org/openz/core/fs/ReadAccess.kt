package org.openz.core.fs

import org.openz.core.priv.ShizukuShell
import java.io.File
import java.io.IOException
import java.io.InputStream

/**
 * File system reads that fall back to the Shizuku shell, mirroring [WriteAccess].
 *
 * Every call first tries plain `java.io`. Only when the app process is denied (typically
 * `Android/data`, `Android/obb` on Android 11+) does it ask the shell to list, stat, or open
 * the file.
 */
object ReadAccess {

    data class Entry(val file: File, val isDirectory: Boolean, val size: Long, val modified: Long)

    fun isDirectory(file: File): Boolean {
        if (file.isDirectory) return true
        if (file.exists()) return false
        return ShizukuShell.listRaw(file.absolutePath) != null
    }

    fun list(dir: File): List<Entry>? {
        val direct = dir.listFiles()
        if (direct != null) {
            return direct.map { f ->
                val isDir = f.isDirectory
                Entry(
                    file = f,
                    isDirectory = isDir,
                    size = if (isDir) 0L else f.length(),
                    modified = f.lastModified()
                )
            }
        }
        val shell = ShizukuShell.listRaw(dir.absolutePath) ?: return null
        return shell.map { s ->
            Entry(
                file = File(dir, s.name),
                isDirectory = s.isDirectory,
                size = s.size,
                modified = s.modified
            )
        }
    }

    fun open(file: File): InputStream {
        val direct = runCatching { file.inputStream() }.getOrNull()
        if (direct != null) return direct
        return ShizukuShell.openRead(file.absolutePath)
            ?: throw IOException("Cannot read ${file.absolutePath} — grant Shizuku access")
    }

    fun length(file: File): Long {
        if (file.canRead()) return file.length()
        val parent = file.parentFile ?: return file.length()
        return ShizukuShell.listRaw(parent.absolutePath)
            ?.firstOrNull { it.name == file.name }
            ?.size
            ?: file.length()
    }

    fun lastModified(file: File): Long {
        if (file.canRead()) return file.lastModified()
        val parent = file.parentFile ?: return file.lastModified()
        return ShizukuShell.listRaw(parent.absolutePath)
            ?.firstOrNull { it.name == file.name }
            ?.modified
            ?: file.lastModified()
    }
}
