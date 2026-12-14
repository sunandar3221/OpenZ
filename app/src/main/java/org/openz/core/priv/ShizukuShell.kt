package org.openz.core.priv

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import org.openz.core.archive.ArchiveFormat
import org.openz.core.archive.ArchiveService
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.shell.IShellService
import rikka.shizuku.Shizuku
import java.io.File
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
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

    /** No-op beyond installing context; `newProcess` needs no eager bind. */
    fun warmUp(context: Context) {
        install(context)
    }

    /** Human-readable reason for the last failure, shown by the Settings diagnostics. */
    @Volatile
    var lastError: String? = null
        private set

    data class ShellEntry(
        val name: String,
        val isDirectory: Boolean,
        val size: Long,
        val modified: Long,
        val childCount: Int = -1
    )

    /** Children of [dir] as seen by the shell, or null when unavailable. */
    fun list(context: Context, dir: File, showHidden: Boolean, sortBy: SortBy, ascending: Boolean): List<FsEntry>? {
        install(context)
        val rawEntries = execListRaw(dir.absolutePath)
            ?: service(context)?.let { api ->
                runCatching { api.list(dir.absolutePath) }
                    .onFailure { lastError = it.message ?: it.javaClass.simpleName }
                    .getOrNull()
                    ?.let { parseList(it) }
            }
        if (rawEntries == null) {
            if (lastError == null) lastError = "cannot read ${dir.absolutePath}"
            return null
        }
        val entries = ArrayList<FsEntry>(rawEntries.size)
        for (entry in rawEntries) {
            if (entry.name.startsWith(".") && !showHidden) continue
            val file = File(dir, entry.name)
            val format = if (entry.isDirectory) null else ArchiveFormat.detect(entry.name)
            entries += FsEntry(
                name = entry.name,
                path = file.absolutePath,
                isDirectory = entry.isDirectory,
                size = if (entry.isDirectory) 0L else entry.size,
                modified = entry.modified,
                kind = EntryKind.of(entry.name, entry.isDirectory),
                childCount = if (entry.isDirectory) entry.childCount else -1,
                format = format,
                encrypted = if (format != null) (ArchiveService.isEncryptedCached(file, format) ?: false) else false
            )
        }
        return FileOps.order(entries, sortBy, ascending)
    }

    /**
     * Counts direct children per subdirectory inside [dir] using a single `find` invocation.
     * Returns null when Shizuku cannot read [dir].
     */
    fun countChildren(dir: File): Map<String, Int>? {
        val script = "cd -- \"\$1\" 2>/dev/null || exit 1; find . -mindepth 2 -maxdepth 2 2>/dev/null"
        val proc = exec("sh", "-c", script, "--", dir.absolutePath) ?: return null
        val counts = HashMap<String, Int>()
        runCatching {
            proc.inputStream.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val trimmed = line.removePrefix("./")
                    val slash = trimmed.indexOf('/')
                    if (slash <= 0) continue
                    val parent = trimmed.substring(0, slash)
                    if (parent == "." || parent == "..") continue
                    counts[parent] = (counts[parent] ?: 0) + 1
                }
            }
        }
        runCatching { proc.waitFor() }
        return counts
    }

    fun listRaw(path: String): List<ShellEntry>? {
        execListRaw(path)?.let { return it }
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
        install(context)
        execOpenRead(path)?.let { return it }
        val fd = runCatching { service(context)?.openRead(path) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd)
    }

    fun openRead(path: String): InputStream? {
        execOpenRead(path)?.let { return it }
        val fd = runCatching { api()?.openRead(path) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseInputStream(fd)
    }

    /** Copies a privileged file into the app cache so normal engines can read it. */
    fun localCopy(context: Context, source: File): File? {
        val dir = File(context.cacheDir, "privileged").apply { mkdirs() }
        org.openz.core.fs.CacheCleaner.pruneDirectory(dir, 64L * 1024 * 1024)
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
        execOpenWrite(path, append)?.let { return it }
        val fd = runCatching { api()?.openWrite(path, append) }.getOrNull() ?: return null
        return ParcelFileDescriptor.AutoCloseOutputStream(fd)
    }

    fun createDirectories(path: String): Boolean {
        val proc = exec("mkdir", "-p", "--", path)
        if (proc != null) return runCatching { proc.waitFor() == 0 }.getOrDefault(false)
        return runCatching { api()?.makeDirs(path) == true }.getOrDefault(false)
    }

    fun delete(path: String): Boolean {
        val proc = exec("rm", "-rf", "--", path)
        if (proc != null) return runCatching { proc.waitFor() == 0 }.getOrDefault(false)
        return runCatching { api()?.delete(path) == true }.getOrDefault(false)
    }

    fun rename(from: String, to: String): Boolean {
        val proc = exec("mv", "--", from, to)
        if (proc != null) return runCatching { proc.waitFor() == 0 }.getOrDefault(false)
        return runCatching { api()?.rename(from, to) == true }.getOrDefault(false)
    }

    fun exists(path: String): Boolean {
        val proc = exec("sh", "-c", "[ -e \"\$1\" ]", "--", path)
        if (proc != null) return runCatching { proc.waitFor() == 0 }.getOrDefault(false)
        return runCatching { api()?.exists(path) == true }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ newProcess engine

    private val newProcessMethod by lazy {
        Shizuku::class.java.getDeclaredMethod(
            "newProcess",
            Array<String>::class.java,
            Array<String>::class.java,
            String::class.java
        ).apply { isAccessible = true }
    }

    private fun exec(vararg cmd: String): Process? {
        if (!granted()) return null
        return runCatching {
            @Suppress("UNCHECKED_CAST")
            newProcessMethod.invoke(null, arrayOf(*cmd), null, null) as Process
        }.onFailure {
            lastError = (it.cause ?: it).message ?: it.javaClass.simpleName
        }.getOrNull()
    }

    private fun execListRaw(path: String): List<ShellEntry>? {
        val script = """
            dir="${'$'}1"
            [ -d "${'$'}dir" ] && [ -r "${'$'}dir" ] || exit 1
            cd -- "${'$'}dir" || exit 1
            stat -L -c '%F	%s	%Y	%n' -- .* * 2>/dev/null
            exit 0
        """.trimIndent()
        val proc = exec("sh", "-c", script, "--", path) ?: return null
        val lines = runCatching {
            proc.inputStream.bufferedReader().use { it.readLines() }
        }.getOrNull() ?: emptyList()
        val exitCode = runCatching { proc.waitFor() }.getOrDefault(-1)
        if (exitCode != 0 && lines.isEmpty()) return null
        return parseStatLines(lines)
    }

    internal fun parseStatLines(lines: List<String>): List<ShellEntry> {
        val entries = ArrayList<ShellEntry>(lines.size)
        val seen = HashSet<String>(lines.size)
        for (line in lines) {
            val parts = line.split('\t', limit = 5)
            if (parts.size < 4) continue
            val hasCount = parts.size >= 5 && parts[3].toIntOrNull() != null
            val name = if (hasCount) parts[4] else line.split('\t', limit = 4)[3]
            if (name.isEmpty() || name == "." || name == "..") continue
            if (!seen.add(name)) continue
            val directory = parts[0].equals("directory", ignoreCase = true)
            val count = if (hasCount && directory) (parts[3].toIntOrNull() ?: -1) else -1
            entries += ShellEntry(
                name = name,
                isDirectory = directory,
                size = if (directory) 0L else (parts[1].toLongOrNull() ?: 0L),
                modified = (parts[2].toLongOrNull() ?: 0L) * 1000L,
                childCount = count
            )
        }
        return entries
    }

    private fun execOpenRead(path: String): InputStream? {
        val check = exec("sh", "-c", "[ -r \"\$1\" ] && [ ! -d \"\$1\" ]", "--", path) ?: return null
        if (runCatching { check.waitFor() == 0 }.getOrDefault(false).not()) return null
        val proc = exec("cat", "--", path) ?: return null
        return ProcessInputStream(proc)
    }

    private fun execOpenWrite(path: String, append: Boolean): OutputStream? {
        val op = if (append) ">>" else ">"
        val proc = exec("sh", "-c", "mkdir -p -- \"\$(dirname \"\$1\")\" && exec cat $op \"\$1\"", "--", path)
            ?: return null
        return ProcessOutputStream(proc)
    }

    private class ProcessInputStream(private val process: Process) : FilterInputStream(process.inputStream) {
        override fun close() {
            try {
                super.close()
            } finally {
                runCatching { process.waitFor() }
                runCatching { process.destroy() }
            }
        }
    }

    private class ProcessOutputStream(private val process: Process) : FilterOutputStream(process.outputStream) {
        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
        }

        override fun close() {
            var closeErr: Throwable? = null
            try {
                out.flush()
                out.close()
            } catch (t: Throwable) {
                closeErr = t
            }
            val code = runCatching { process.waitFor() }.getOrDefault(-1)
            runCatching { process.destroy() }
            if (closeErr != null) throw closeErr
            if (code != 0) throw IOException("Shell write failed (exit $code)")
        }
    }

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
        val dir = File(android.os.Environment.getExternalStorageDirectory(), "Android/data")
        val directList = execListRaw(dir.absolutePath)
        val count = if (directList != null) {
            directList.size
        } else if (exec("true")?.waitFor() == 0) {
            -1
        } else {
            val api = service(context)
                ?: return "Shizuku v$version, permission OK, shell failed (${lastError ?: "unknown"})"
            runCatching { api.list(dir.absolutePath)?.size ?: -1 }.getOrDefault(-1)
        }
        val write = probeWrite(dir)
        return if (count < 0) {
            "Shizuku v$version, shell OK, could not list Android/data"
        } else {
            "Shizuku v$version, shell OK, Android/data has $count item(s), write $write"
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
