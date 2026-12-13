package org.openz.core.priv

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.annotation.Keep
import org.openz.shell.IShellService
import java.io.File

/**
 * Shizuku user service: lives in a process started by Shizuku with shell/root uid, so plain
 * java.io calls here can read paths the app itself is denied. Declared as a user service in
 * [ShizukuShell] and kept by ProGuard.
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

    override fun list(path: String): Array<String> {
        val files = File(path).listFiles() ?: return emptyArray()
        return files.map { f ->
            val type = if (f.isDirectory) "d" else "f"
            "$type\t${f.length()}\t${f.lastModified()}\t${f.name}"
        }.toTypedArray()
    }

    override fun openRead(path: String): ParcelFileDescriptor? =
        runCatching {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        }.getOrNull()
}
