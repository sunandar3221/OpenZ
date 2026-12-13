package org.openz.core.priv

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import org.openz.shell.IShellService
import java.io.File

/**
 * Shizuku user service: lives in a process started by Shizuku with shell/root uid, so plain
 * java.io calls here can read and write paths the app itself is denied. Declared as a user
 * service in [ShizukuShell] and kept by ProGuard.
 */
@Keep
class ShellService : IShellService.Stub {

    constructor() : super()

    @Keep
    @Suppress("UNUSED_PARAMETER")
    constructor(context: Context) : super()

    override fun destroy() {
        System.exit(0)
    }

    override fun list(path: String): Array<String>? {
        val files = File(path).listFiles() ?: return null
        return files.map { f ->
            val type = if (f.isDirectory) "d" else "f"
            "$type\t${f.length()}\t${f.lastModified()}\t${f.name}"
        }.toTypedArray()
    }

    override fun openRead(path: String): ParcelFileDescriptor? =
        runCatching {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()

    override fun openWrite(path: String, append: Boolean): ParcelFileDescriptor? =
        runCatching {
            val file = File(path)
            file.parentFile?.mkdirs()
            val base = ParcelFileDescriptor.MODE_WRITE_ONLY or ParcelFileDescriptor.MODE_CREATE
            val mode = if (append) base or ParcelFileDescriptor.MODE_APPEND
            else base or ParcelFileDescriptor.MODE_TRUNCATE
            ParcelFileDescriptor.open(file, mode)
        }.getOrNull()

    override fun makeDirs(path: String): Boolean = runCatching {
        val dir = File(path)
        dir.isDirectory || dir.mkdirs() || dir.isDirectory
    }.getOrDefault(false)

    override fun delete(path: String): Boolean = runCatching {
        deleteRecursively(File(path))
    }.getOrDefault(false)

    override fun rename(from: String, to: String): Boolean = runCatching {
        File(from).renameTo(File(to))
    }.getOrDefault(false)

    override fun exists(path: String): Boolean = runCatching { File(path).exists() }.getOrDefault(false)

    private fun deleteRecursively(file: File): Boolean {
        if (file.isDirectory) file.listFiles()?.forEach { deleteRecursively(it) }
        return file.delete() || !file.exists()
    }
}
