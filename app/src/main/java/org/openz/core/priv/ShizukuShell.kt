package org.openz.core.priv

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import org.openz.core.archive.ArchiveFormat
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.shell.IShellService
import rikka.shizuku.Shizuku
import java.io.File
import java.io.InputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional Shizuku bridge. Everything here degrades to `null` when Shizuku is missing,
 * not running, or the user has not granted the API permission.
 */
object ShizukuShell {

    fun available(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun granted(): Boolean =
        available() && runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    fun requestPermission() {
        runCatching { Shizuku.requestPermission(REQUEST_CODE) }
    }

    fun invalidate() {
        synchronized(this) {
            service = null
        }
    }

    /** Children of [dir] as seen by the shell, or null when unavailable. */
    fun list(context: Context, dir: File, showHidden: Boolean, sortBy: SortBy, ascending: Boolean): List<FsEntry>? {
        val raw = runCatching { service(context)?.list(dir.absolutePath) }.getOrNull() ?: return null
        val entries = ArrayList<FsEntry>(raw.size)
        for (line in raw) {
            val parts = line.split('\t', limit = 4)
            if (parts.size < 4) continue
            val name = parts[3]
            if (name.isEmpty() || (name.startsWith(".") && !showHidden)) continue
            val directory = parts[0] == "d"
            entries += FsEntry(
                name = name,
                path = File(dir, name).absolutePath,
                isDirectory = directory,
                size = if (directory) 0L else (parts[1].toLongOrNull() ?: 0L),
                modified = parts[2].toLongOrNull() ?: 0L,
                kind = EntryKind.of(name, directory),
                format = if (directory) null else ArchiveFormat.detect(name)
            )
        }
        return FileOps.order(entries, sortBy, ascending)
    }

    /** Stream for a file the app cannot open itself, or null. */
    fun openRead(context: Context, path: String): InputStream? {
        val fd = runCatching { service(context)?.openRead(path) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd)
    }

    /** Copies a privileged file into the app cache so normal engines can read it. */
    fun localCopy(context: Context, source: File): File? {
        val dir = File(context.cacheDir, "privileged").apply { mkdirs() }
        val name = "${source.absolutePath.hashCode().toUInt().toString(16)}-${source.name}"
        val target = File(dir, name)
        return runCatching {
            val input = openRead(context, source.absolutePath) ?: return null
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
            target.takeIf { it.exists() }
        }.getOrNull()
    }

    // ------------------------------------------------------------------ binding

    private const val REQUEST_CODE = 7711
    private const val BIND_TIMEOUT_MS = 6000L
    private const val SERVICE_VERSION = 1

    @Volatile
    private var service: IShellService? = null

    @Volatile
    private var connection: ServiceConnection? = null

    private fun service(context: Context): IShellService? {
        service?.let { return it }
        if (!granted()) return null
        synchronized(this) {
            service?.let { return it }
            val ref = AtomicReference<IShellService?>(null)
            val latch = CountDownLatch(1)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val api = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
                    ref.set(api)
                    service = api
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    latch.countDown()
                }
            }
            return try {
                if (Shizuku.getVersion() < 10) return null
                Shizuku.bindUserService(args(context), conn)
                latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
                val api = ref.get()
                if (api != null) connection = conn
                api
            } catch (t: Throwable) {
                null
            }
        }
    }

    private fun args(context: Context) =
        Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
            .daemon(false)
            .processNameSuffix("shell")
            .tag("openz-shell")
            .debuggable(false)
            .version(SERVICE_VERSION)
}
