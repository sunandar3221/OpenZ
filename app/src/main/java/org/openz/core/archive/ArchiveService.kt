package org.openz.core.archive

import org.openz.core.fs.FileConflictAction
import org.openz.core.fs.FileOps
import org.openz.core.fs.ReadAccess
import org.openz.core.fs.Reporter
import org.openz.core.fs.WriteAccess
import org.openz.core.model.ArchiveNode
import java.io.File
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class PasswordRequiredException : Exception {
    constructor() : super("Password required")
    constructor(message: String) : super(message)
}
class WrongPasswordException : Exception {
    constructor() : super("Wrong password")
    constructor(message: String) : super(message)
}
class UnsupportedFormatException(format: ArchiveFormat) :
    Exception("${format.label} creation is not supported by OpenZ yet")
class UnsupportedEncryptionException(message: String) : Exception(message)

/**
 * Archive read/write engine backed by native Rust (`openz_engine` via JNI).
 *
 * All entry paths are validated before they touch the file system, so a crafted
 * archive cannot write outside the chosen destination (zip-slip).
 */
object ArchiveService {

    private val encryptedCache = ConcurrentHashMap<String, Boolean>()

    private fun callback(
        report: Reporter,
        cancelled: AtomicBoolean,
        onConflict: (String, Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.OVERWRITE }
    ): NativeProgressCallback =
        object : NativeProgressCallback {
            override fun onProgress(detail: String, current: Int, total: Int) {
                report(detail, current, total)
            }

            override fun isCancelled(): Boolean = cancelled.get()

            override fun onConflict(name: String, isDir: Boolean): Int =
                onConflict(name, isDir).code
        }

    fun open(
        file: File,
        format: ArchiveFormat,
        password: String?,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<ArchiveNode> = withReadableFile(file) { readable ->
        val raw = RustArchiveEngine.list(
            path = readable.absolutePath,
            format = format.name,
            password = password,
            callback = callback(report, cancelled)
        )
        RustArchiveEngine.decodeNodes(raw)
    }

    fun extract(
        file: File,
        format: ArchiveFormat,
        password: String?,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        onConflict: (String, Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.OVERWRITE }
    ): List<String> {
        WriteAccess.mkdirs(destDir)
        return withReadableFile(file) { readable ->
            if (canWriteInDir(destDir)) {
                val raw = RustArchiveEngine.extract(
                    path = readable.absolutePath,
                    format = format.name,
                    password = password,
                    destDir = destDir.absolutePath,
                    callback = callback(report, cancelled, onConflict)
                )
                RustArchiveEngine.decodeStrings(raw)
            } else {
                val tmpDir = Files.createTempDirectory("openz-extract").toFile()
                try {
                    val raw = RustArchiveEngine.extract(
                        path = readable.absolutePath,
                        format = format.name,
                        password = password,
                        destDir = tmpDir.absolutePath,
                        callback = callback(report, cancelled)
                    )
                    val errors = RustArchiveEngine.decodeStrings(raw).toMutableList()
                    copyTreeWithWriteAccess(tmpDir, destDir, errors, cancelled, onConflict)
                    errors
                } finally {
                    tmpDir.deleteRecursively()
                }
            }
        }
    }

    fun create(
        sources: List<File>,
        dest: File,
        format: ArchiveFormat,
        password: String?,
        level: Int,
        report: Reporter,
        cancelled: AtomicBoolean,
        scratchDir: File? = null
    ) {
        if (sources.isEmpty()) error("Nothing to compress")
        if (format == ArchiveFormat.RAR) throw UnsupportedFormatException(format)

        // A protected destination (`Android/data`) cannot be opened by the app process, so the
        // archive is built in the cache first and copied over with the shell afterwards.
        val direct = canWriteDirectly(dest)
        val target = if (direct || scratchDir == null) dest else File(scratchDir, dest.name)
        if (target != dest) {
            scratchDir?.let { WriteAccess.mkdirs(it) }
            target.delete()
        }

        val stageDir = if (sources.any { !it.canRead() }) {
            Files.createTempDirectory("openz-stage").toFile()
        } else {
            null
        }

        try {
            val sourcePaths = Array(sources.size) { i ->
                val src = sources[i]
                if (src.canRead() || stageDir == null) {
                    src.absolutePath
                } else {
                    val staged = File(stageDir, "${i}_${src.name}")
                    stageWithReadAccess(src, staged)
                    staged.absolutePath
                }
            }
            val sourceNames = Array(sources.size) { i -> sources[i].name }

            RustArchiveEngine.create(
                sourcePaths = sourcePaths,
                sourceNames = sourceNames,
                destPath = target.absolutePath,
                format = format.name,
                password = password,
                level = level,
                callback = callback(report, cancelled)
            )
            if (cancelled.get()) {
                target.delete()
                return
            }
            if (target != dest) {
                val copied = WriteAccess.copyOver(target, dest)
                target.delete()
                if (!copied) error("Cannot write ${dest.absolutePath} — grant Shizuku access")
            }
        } catch (t: Throwable) {
            target.delete()
            throw t
        } finally {
            stageDir?.deleteRecursively()
        }
    }

    fun shouldProbeEncryption(fileName: String): Boolean {
        val n = fileName.lowercase()
        return n.endsWith(".zip") || n.endsWith(".7z") || n.endsWith(".rar") || n.endsWith(".r00") || n.endsWith(".cbr")
    }

    fun isEncryptedCached(file: File, format: ArchiveFormat?): Boolean? {
        if (format != ArchiveFormat.ZIP && format != ArchiveFormat.SEVEN_ZIP && format != ArchiveFormat.RAR) {
            return false
        }
        if (!shouldProbeEncryption(file.name)) return false
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        return encryptedCache[key]
    }

    fun isEncrypted(file: File, format: ArchiveFormat): Boolean {
        if (!file.isFile || !file.canRead() || file.length() < 4L) return false
        if (format != ArchiveFormat.ZIP && format != ArchiveFormat.SEVEN_ZIP && format != ArchiveFormat.RAR) {
            return false
        }
        if (!shouldProbeEncryption(file.name)) return false
        val key = "${file.absolutePath}|${file.lastModified()}|${file.length()}"
        encryptedCache[key]?.let { return it }
        if (encryptedCache.size > 2000) encryptedCache.clear()
        val result = runCatching {
            RustArchiveEngine.isEncrypted(file.absolutePath, format.name)
        }.getOrDefault(false)
        encryptedCache[key] = result
        return result
    }

    fun updateZipEntry(archiveFile: File, entryPath: String, replacement: File, password: String?) {
        RustArchiveEngine.updateZipEntry(
            archivePath = archiveFile.absolutePath,
            entryPath = entryPath,
            replacementPath = replacement.absolutePath,
            password = password
        )
    }

    fun deleteZipEntries(archiveFile: File, entryPaths: List<String>, password: String?) {
        RustArchiveEngine.deleteZipEntries(
            archivePath = archiveFile.absolutePath,
            entryPaths = entryPaths.toTypedArray()
        )
    }

    fun addFileToZip(archiveFile: File, source: File, entryPath: String, password: String?, level: Int) {
        withReadableFile(source) { readable ->
            RustArchiveEngine.addFileToZip(
                archivePath = archiveFile.absolutePath,
                sourcePath = readable.absolutePath,
                entryPath = entryPath,
                password = password,
                level = level
            )
        }
    }

    /** Extracts one entry, used by preview and the text viewer. */
    fun extractEntry(
        file: File,
        format: ArchiveFormat,
        password: String?,
        entryName: String,
        dest: File
    ): Boolean = withReadableFile(file) { readable ->
        val parent = dest.parentFile
        if (parent != null && canWriteInDir(parent)) {
            RustArchiveEngine.extractEntry(
                path = readable.absolutePath,
                format = format.name,
                password = password,
                entryName = entryName,
                destPath = dest.absolutePath
            )
        } else {
            val tmpFile = Files.createTempFile("openz-entry", ".tmp").toFile()
            tmpFile.delete()
            try {
                val found = RustArchiveEngine.extractEntry(
                    path = readable.absolutePath,
                    format = format.name,
                    password = password,
                    entryName = entryName,
                    destPath = tmpFile.absolutePath
                )
                if (found) {
                    if (tmpFile.isDirectory) {
                        WriteAccess.mkdirs(dest)
                    } else if (tmpFile.exists()) {
                        WriteAccess.copyOver(tmpFile, dest)
                    }
                }
                found
            } finally {
                tmpFile.deleteRecursively()
            }
        }
    }

    /**
     * Extracts only the selected files/folders (relative to [innerBase]) into [destDir].
     * Detects password errors and throws [PasswordRequiredException] or [WrongPasswordException].
     */
    fun extractSelected(
        file: File,
        format: ArchiveFormat,
        password: String?,
        innerBase: String,
        selectedEntries: List<Pair<String, Boolean>>,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        onConflict: (String, Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.OVERWRITE }
    ): List<String> {
        if (selectedEntries.isEmpty()) return emptyList()
        WriteAccess.mkdirs(destDir)
        val selPaths = Array(selectedEntries.size) { i -> selectedEntries[i].first }
        val selDirs = BooleanArray(selectedEntries.size) { i -> selectedEntries[i].second }
        return withReadableFile(file) { readable ->
            if (canWriteInDir(destDir)) {
                val raw = RustArchiveEngine.extractSelected(
                    path = readable.absolutePath,
                    format = format.name,
                    password = password,
                    innerBase = innerBase,
                    selectedPaths = selPaths,
                    selectedDirs = selDirs,
                    destDir = destDir.absolutePath,
                    callback = callback(report, cancelled, onConflict)
                )
                RustArchiveEngine.decodeStrings(raw)
            } else {
                val tmpDir = Files.createTempDirectory("openz-sel").toFile()
                try {
                    val raw = RustArchiveEngine.extractSelected(
                        path = readable.absolutePath,
                        format = format.name,
                        password = password,
                        innerBase = innerBase,
                        selectedPaths = selPaths,
                        selectedDirs = selDirs,
                        destDir = tmpDir.absolutePath,
                        callback = callback(report, cancelled)
                    )
                    val errors = RustArchiveEngine.decodeStrings(raw).toMutableList()
                    copyTreeWithWriteAccess(tmpDir, destDir, errors, cancelled, onConflict)
                    errors
                } finally {
                    tmpDir.deleteRecursively()
                }
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    /** Resolves [entryName] under [root], refusing absolute paths and `..` segments (zip-slip). */
    internal fun safeResolve(root: File, entryName: String): File {
        val cleaned = entryName.replace('\\', '/').trimStart('/')
        val parts = cleaned.split('/').filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) throw IllegalStateException("Unsafe path")
        var target = root
        for (part in parts) target = File(target, part)
        val rootPath = root.absolutePath
        if (!target.absolutePath.startsWith(rootPath) && target.absolutePath != rootPath) {
            throw IllegalStateException("Unsafe path")
        }
        return target
    }

    private fun canWriteDirectly(dest: File): Boolean {
        dest.parentFile?.let { WriteAccess.mkdirs(it) }
        return runCatching {
            dest.outputStream().close()
            dest.delete()
            true
        }.getOrDefault(false)
    }

    private fun canWriteInDir(dir: File): Boolean = runCatching {
        if (!dir.isDirectory && !dir.mkdirs()) return@runCatching false
        val probe = File(dir, ".openz_probe_${System.nanoTime()}")
        probe.outputStream().close()
        probe.delete()
        true
    }.getOrDefault(false)

    private inline fun <T> withReadableFile(file: File, block: (File) -> T): T {
        if (file.canRead()) return block(file)
        val tmp = Files.createTempFile("openz-read", ".tmp").toFile()
        try {
            ReadAccess.open(file).use { input ->
                tmp.outputStream().use { out -> input.copyTo(out, FileOps.DEFAULT_BUFFER) }
            }
            return block(tmp)
        } finally {
            tmp.delete()
        }
    }

    private fun stageWithReadAccess(src: File, dest: File) {
        if (ReadAccess.isDirectory(src)) {
            dest.mkdirs()
            ReadAccess.list(src)?.forEach { child ->
                stageWithReadAccess(child.file, File(dest, child.file.name))
            }
        } else {
            dest.parentFile?.mkdirs()
            ReadAccess.open(src).use { input ->
                dest.outputStream().use { out -> input.copyTo(out, FileOps.DEFAULT_BUFFER) }
            }
        }
    }

    private fun copyTreeWithWriteAccess(
        srcDir: File,
        destDir: File,
        errors: MutableList<String>,
        cancelled: AtomicBoolean = AtomicBoolean(false),
        onConflict: (String, Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.OVERWRITE }
    ) {
        srcDir.listFiles()?.forEach { child ->
            if (cancelled.get()) return
            var target = File(destDir, child.name)
            if (WriteAccess.exists(target)) {
                val targetIsDir = ReadAccess.isDirectory(target)
                when (onConflict(child.name, child.isDirectory || targetIsDir)) {
                    FileConflictAction.CANCEL -> {
                        cancelled.set(true)
                        return
                    }
                    FileConflictAction.SKIP -> return@forEach
                    FileConflictAction.KEEP_BOTH -> {
                        target = FileOps.uniqueChild(destDir, child.name)
                    }
                    FileConflictAction.OVERWRITE -> {
                        if (child.isDirectory != targetIsDir) {
                            WriteAccess.deleteRecursively(target)
                        }
                    }
                }
            }
            if (child.isDirectory) {
                if (!WriteAccess.mkdirs(target)) {
                    errors += "${child.name}: cannot create folder"
                } else {
                    copyTreeWithWriteAccess(child, target, errors, cancelled, onConflict)
                }
            } else {
                if (!WriteAccess.copyOver(child, target)) {
                    errors += "${child.name}: cannot write file"
                }
            }
        }
    }
}
