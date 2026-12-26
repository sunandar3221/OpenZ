package org.openz.core.fs

import org.openz.core.priv.ShizukuShell
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * File system writes that fall back to the Shizuku shell.
 *
 * Every call first tries plain `java.io`, which covers internal storage and SD cards. Only when
 * the app process is denied (typically `Android/data`, `Android/obb` on Android 11+) does it ask
 * the shell to create directories, open the file, rename or delete. Without a granted shell the
 * fallback returns false/null and the caller reports the usual permission error.
 */
object WriteAccess {

    fun mkdirs(dir: File): Boolean {
        if (dir.isDirectory) return true
        if (dir.mkdirs() || dir.isDirectory) return true
        return ShizukuShell.createDirectories(dir.absolutePath)
    }

    /**
     * Opens [target] for writing, creating parent directories. Throws [IOException] when neither
     * the app nor the shell may write it, so extraction can record a real error per entry.
     */
    fun open(target: File, append: Boolean = false): OutputStream {
        target.parentFile?.let { parent -> if (!parent.isDirectory) mkdirs(parent) }
        val direct = runCatching {
            if (append) FileOutputStream(target, true) else target.outputStream()
        }.getOrNull()
        if (direct != null) return direct
        return ShizukuShell.openWrite(target.absolutePath, append)
            ?: throw IOException("Cannot write ${target.absolutePath} — grant Shizuku access")
    }

    /**
     * `File.exists()` lies under `Android/data`: the app cannot stat the path even when the entry
     * is there, so a negative answer is confirmed with the shell only for directories the app
     * cannot list.
     */
    fun exists(target: File): Boolean {
        if (target.exists()) return true
        val parent = target.parentFile ?: return false
        if (!unreadable(parent)) return false
        return ShizukuShell.exists(target.absolutePath)
    }

    fun delete(target: File): Boolean {
        if (target.delete() || !target.exists() && !ShizukuShell.exists(target.absolutePath)) return true
        return ShizukuShell.delete(target.absolutePath)
    }

    fun deleteRecursively(target: File): Boolean {
        if (target.isDirectory) {
            target.listFiles()?.forEach { deleteRecursively(it) }
        }
        if (delete(target)) return true
        return ShizukuShell.delete(target.absolutePath)
    }

    fun rename(from: File, to: File): Boolean =
        from.renameTo(to) || ShizukuShell.rename(from.absolutePath, to.absolutePath)

    /** Last-modified is best effort: the shell has no separate chmod/utime call. */
    fun touch(target: File, millis: Long) {
        if (millis > 0) target.setLastModified(millis)
    }

    /**
     * Copies [source] over [target] byte for byte, routed through the shell when needed. Used by
     * the editor to push a cached copy back into a protected path.
     */
    fun copyOver(source: File, target: File): Boolean = runCatching {
        source.inputStream().use { input ->
            open(target).use { out -> input.copyTo(out, FileOps.DEFAULT_BUFFER) }
        }
        touch(target, source.lastModified())
        true
    }.getOrDefault(false)

    private fun unreadable(dir: File): Boolean = runCatching { dir.list() == null }.getOrDefault(true)
}
