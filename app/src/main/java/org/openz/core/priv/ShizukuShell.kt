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
import java.io.OutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Optional Shizuku bridge. Everything here degrades to `null` when Shizuku is missing,
 * not running, or the user has not granted the API permission.
 */
object ShizukuShell {

    /**
     * Application context used by the write helpers below. They are called from archive and file
     * engines that have no Context of their own, so the context is installed once by the UI.
     */
    @Volatile
    private var app: Context? = null

    fun install(context: Context) {
        app = context.applicationContext
    }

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
            retryAfterMs = 0L
        }
    }

    /** Binds the user service ahead of the first protected-path listing. */
    fun warmUp(context: Context) {
        install(context)
        if (System.currentTimeMillis() < retryAfterMs) return
        service(context)
    }

    /** Human-readable reason for the last failure, shown by the Settings diagnostics. */
    @Volatile
    var lastError: String? = null
        private set

    data class ShellEntry(val name: String, val isDirectory: Boolean, val size: Long, val modified: Long)

    /** Children of [dir] as seen by the shell, or null when unavailable. */
    fun list(context: Context, dir: File, showHidden: Boolean, sortBy: SortBy, ascending: Boolean): List<FsEntry>? {
        val api = service(context) ?: return null
        val raw = runCatching { api.list(dir.absolutePath) }
            .onFailure { lastError = it.message ?: it.javaClass.simpleName }
            .getOrNull()
        if (raw == null) {
            lastError = "cannot read ${dir.absolutePath}"
            return null
        }
        val entries = ArrayList<FsEntry>(raw.size)
        for (entry in parseList(raw)) {
            if (entry.name.startsWith(".") && !showHidden) continue
            entries += FsEntry(
                name = entry.name,
                path = File(dir, entry.name).absolutePath,
                isDirectory = entry.isDirectory,
                size = if (entry.isDirectory) 0L else entry.size,
                modified = entry.modified,
                kind = EntryKind.of(entry.name, entry.isDirectory),
                format = if (entry.isDirectory) null else ArchiveFormat.detect(entry.name)
            )
        }
        return FileOps.order(entries, sortBy, ascending)
    }

    fun listRaw(path: String): List<ShellEntry>? {
        val raw = runCatching { api()?.list(path) }.getOrNull() ?: return null
        return parseList(raw)
    }

    private fun parseList(raw: Array<String>): List<ShellEntry> {
        val entries = ArrayList<ShellEntry>(raw.size)
        for (line in raw) {
            val parts = line.split('\t', limit = 4)
            if (parts.size < 4) continue
            val name = parts[3]
            if (name.isEmpty()) continue
            val directory = parts[0] == "d"
            entries += ShellEntry(
                name = name,
                isDirectory = directory,
                size = if (directory) 0L else (parts[1].toLongOrNull() ?: 0L),
                modified = parts[2].toLongOrNull() ?: 0L
            )
        }
        return entries
    }

    /** Stream for a file the app cannot open itself, or null. */
    fun openRead(context: Context, path: String): InputStream? {
        val fd = runCatching { service(context)?.openRead(path) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd)
    }

    fun openRead(path: String): InputStream? {
        val fd = runCatching { api()?.openRead(path) }.getOrNull() ?: return null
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

    // ------------------------------------------------------------------ writes

    private fun api(): IShellService? {
        val context = app ?: return null
        return service(context)
    }

    /** Shell-side write stream for [path]; missing parents are created by the shell. */
    fun openWrite(path: String, append: Boolean = false): OutputStream? {
        val fd = runCatching { api()?.openWrite(path, append) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseOutputStream(fd)
    }

    fun createDirectories(path: String): Boolean =
        runCatching { api()?.makeDirs(path) == true }.getOrDefault(false)

    fun delete(path: String): Boolean =
        runCatching { api()?.delete(path) == true }.getOrDefault(false)

    fun rename(from: String, to: String): Boolean =
        runCatching { api()?.rename(from, to) == true }.getOrDefault(false)

    fun exists(path: String): Boolean =
        runCatching { api()?.exists(path) == true }.getOrDefault(false)

    // ------------------------------------------------------------------ binding

    private const val REQUEST_CODE = 7711
    private const val BIND_TIMEOUT_MS = 15000L
    private const val RETRY_DELAY_MS = 30000L
    private const val SERVICE_VERSION = 3

    @Volatile
    private var service: IShellService? = null

    @Volatile
    private var connection: ServiceConnection? = null

    /** Back off after a failed bind so every directory tap does not block for the timeout. */
    @Volatile
    private var retryAfterMs = 0L

    /** One-line report used by Settings > "Test shell access". */
    fun probe(context: Context): String {
        install(context)
        if (!available()) return "Shizuku is not running"
        val version = runCatching { Shizuku.getVersion() }.getOrDefault(-1)
        if (!granted()) return "Shizuku v$version is running, API permission not granted"
        val api = service(context)
            ?: return "Shizuku v$version, permission OK, user service failed (${lastError ?: "unknown"})"
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "Android/data")
        val count = runCatching { api.list(dir.absolutePath)?.size ?: -1 }.getOrDefault(-1)
        val write = probeWrite(dir)
        return if (count < 0) {
            "Shizuku v$version, service OK, shell could not list Android/data"
        } else {
            "Shizuku v$version, service OK, Android/data has $count item(s), write $write"
        }
    }

    /** Round-trips a throwaway file through the shell so the report covers writes too. */
    private fun probeWrite(dir: File): String {
        val probe = File(dir, ".openz-write-probe")
        return try {
            openWrite(probe.absolutePath)?.use { out ->
                out.write("openz".toByteArray())
                out.flush()
            } ?: return "failed (no descriptor)"
            if (!probe.delete()) delete(probe.absolutePath)
            "OK"
        } catch (e: Exception) {
            delete(probe.absolutePath)
            "failed (${e.message ?: e.javaClass.simpleName})"
        }
    }

    private fun service(context: Context): IShellService? {
        service?.let { return it }
        if (!granted()) {
            lastError = "permission denied"
            return null
        }
        if (System.currentTimeMillis() < retryAfterMs) return null
        synchronized(this) {
            service?.let { return it }
            val ref = AtomicReference<IShellService?>(null)
            val latch = CountDownLatch(1)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                    val api = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
                    if (api == null) lastError = "empty binder"
                    ref.set(api)
                    service = api
                    latch.countDown()
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    service = null
                    lastError = "service disconnected"
                    latch.countDown()
                }
            }
            val result = try {
                if (Shizuku.getVersion() < 10) {
                    lastError = "Shizuku 10+ required"
                    return null
                }
                Shizuku.bindUserService(args(context), conn)
                if (!latch.await(BIND_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                    lastError = "bind timed out"
                }
                ref.get()
            } catch (t: Throwable) {
                lastError = t.message ?: t.javaClass.simpleName
                null
            }
            if (result != null) {
                connection = conn
                retryAfterMs = 0L
            } else {
                retryAfterMs = System.currentTimeMillis() + RETRY_DELAY_MS
            }
            return result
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
