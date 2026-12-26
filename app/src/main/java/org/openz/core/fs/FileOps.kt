package org.openz.core.fs

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import org.openz.core.archive.ArchiveFormat
import org.openz.core.archive.ArchiveService
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

enum class SortBy { NAME, SIZE, DATE, TYPE }

private val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
private val SHORT_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yy")

typealias Reporter = (detail: String, current: Int, total: Int) -> Unit

enum class FileConflictAction(val code: Int) {
    OVERWRITE(0),
    SKIP(1),
    KEEP_BOTH(2),
    CANCEL(3)
}

/**
 * Plain java.io file access. OpenZ asks for MANAGE_EXTERNAL_STORAGE on Android 11+
 * so the whole tree (internal storage, SD cards, /) is readable and writable,
 * exactly like ZArchiver does.
 */
object FileOps {

    fun defaultDir(): File = Environment.getExternalStorageDirectory()

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    data class StorageVolumeInfo(
        val file: File,
        val label: String,
        val isRemovable: Boolean,
        val isUsb: Boolean
    )

    fun storageVolumes(context: Context, privileged: Boolean = false): List<StorageVolumeInfo> {
        val out = LinkedHashMap<String, StorageVolumeInfo>()
        fun add(file: File, label: String, removable: Boolean, usb: Boolean) {
            if (!file.isDirectory) return
            val path = file.absolutePath
            if (path !in out) {
                out[path] = StorageVolumeInfo(file, label, removable, usb)
            }
        }

        val primary = Environment.getExternalStorageDirectory()
        add(primary, "Internal storage", removable = false, usb = false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching {
                val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
                sm?.storageVolumes?.forEach { vol ->
                    val dir = vol.directory ?: return@forEach
                    val desc = runCatching { vol.getDescription(context) }.getOrNull().orEmpty()
                    val isPrimary = dir.absolutePath == primary.absolutePath
                    val label = when {
                        isPrimary -> "Internal storage"
                        desc.isNotBlank() -> desc
                        else -> dir.name.ifEmpty { dir.absolutePath }
                    }
                    val usb = label.contains("usb", ignoreCase = true) ||
                        dir.name.contains("usb", ignoreCase = true) ||
                        dir.name.contains("otg", ignoreCase = true)
                    add(dir, label, removable = vol.isRemovable, usb = usb)
                }
            }
        }

        val storage = File("/storage")
        storage.listFiles()?.sortedBy { it.name }?.forEach { dir ->
            if (dir.isDirectory && dir.canRead() && dir.name != "emulated" && dir.name != "self") {
                val usb = dir.name.contains("usb", ignoreCase = true) || dir.name.contains("otg", ignoreCase = true)
                add(dir, if (usb) "USB (${dir.name})" else "SD Card (${dir.name})", removable = true, usb = usb)
            }
        }

        if (privileged) {
            File("/mnt/media_rw").listFiles()?.sortedBy { it.name }?.forEach { dir ->
                if (dir.isDirectory) {
                    val usb = dir.name.contains("usb", ignoreCase = true) || dir.name.contains("otg", ignoreCase = true)
                    add(dir, if (usb) "USB (${dir.name})" else "SD Card (${dir.name})", removable = true, usb = usb)
                }
            }
        }

        context.getExternalFilesDirs(null)
            .filterNotNull()
            .mapNotNull { path ->
                val marker = "/Android/data/"
                val p = path.absolutePath
                val i = p.indexOf(marker)
                if (i > 0) File(p.substring(0, i)) else null
            }
            .forEach { dir ->
                val usb = dir.name.contains("usb", ignoreCase = true)
                add(dir, if (dir.absolutePath == primary.absolutePath) "Internal storage" else dir.name, removable = dir.absolutePath != primary.absolutePath, usb = usb)
            }

        add(Environment.getRootDirectory(), "Root", removable = false, usb = false)
        if (privileged) add(File("/data"), "Data", removable = false, usb = false)
        return out.values.toList()
    }

    fun storageRoots(context: Context, privileged: Boolean = false): List<File> =
        storageVolumes(context, privileged).map { it.file }

    /** Null when the directory cannot be listed with app permissions. */
    fun list(dir: File, showHidden: Boolean, sortBy: SortBy, ascending: Boolean): List<FsEntry>? {
        val files = dir.listFiles() ?: return null
        val entries = ArrayList<FsEntry>(files.size)
        for (f in files) {
            val hidden = f.name.startsWith(".")
            if (hidden && !showHidden) continue
            val directory = f.isDirectory
            val format = if (directory) null else ArchiveFormat.detect(f.name)
            entries += FsEntry(
                name = f.name,
                path = f.absolutePath,
                isDirectory = directory,
                size = if (directory) 0L else f.length(),
                modified = f.lastModified(),
                kind = EntryKind.of(f.name, directory),
                childCount = -1,
                format = format,
                encrypted = if (format != null) (ArchiveService.isEncryptedCached(f, format) ?: false) else false
            )
        }
        return order(entries, sortBy, ascending)
    }

    /** Sorts and puts directories first, like ZArchiver. */
    fun order(entries: List<FsEntry>, sortBy: SortBy, ascending: Boolean): List<FsEntry> {
        val comparator: Comparator<FsEntry> = when (sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.TYPE -> compareBy<FsEntry> { it.kind.ordinal }.thenBy { it.name.lowercase() }
        }
        val sorted = entries.sortedWith(comparator)
        val ordered = if (ascending) sorted else sorted.reversed()
        return ordered.filter { it.isDirectory } + ordered.filterNot { it.isDirectory }
    }

    fun childCount(dir: File): Int = dir.list()?.size ?: 0

    fun humanSize(bytes: Long): String {
        if (bytes < 0) return ""
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unit = -1
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        val rounded = (value * 10).roundToInt() / 10.0
        val text = if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
        return "$text ${units[unit]}"
    }

    fun humanDate(millis: Long): String =
        if (millis <= 0) "" else Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(DATE_FORMAT)

    fun shortDate(millis: Long): String =
        if (millis <= 0) "" else Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(SHORT_DATE_FORMAT)

    fun storageStats(dir: File): Pair<Long, Long>? = runCatching {
        val stat = android.os.StatFs(dir.absolutePath)
        val total = stat.totalBytes
        val avail = stat.availableBytes
        (total - avail).coerceAtLeast(0L) to total
    }.getOrNull()

    fun splitNameExt(name: String): Pair<String, String> {
        val stripped = ArchiveFormat.stripExtension(name)
        if (stripped != name && stripped.isNotEmpty()) {
            return stripped to name.substring(stripped.length)
        }
        val dot = name.lastIndexOf('.')
        return if (dot > 0) name.substring(0, dot) to name.substring(dot) else name to ""
    }

    fun numberedName(name: String, index: Int): String {
        val (base, ext) = splitNameExt(name)
        return "$base ($index)$ext"
    }

    fun uniqueName(existingNames: Set<String>, desired: String): String {
        if (existingNames.none { it.equals(desired, ignoreCase = true) }) return desired
        var i = 1
        while (true) {
            val candidate = numberedName(desired, i)
            if (existingNames.none { it.equals(candidate, ignoreCase = true) }) return candidate
            i++
        }
    }

    fun uniqueChild(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!WriteAccess.exists(candidate)) return candidate
        var i = 1
        while (WriteAccess.exists(candidate)) {
            candidate = File(dir, numberedName(name, i))
            i++
        }
        return candidate
    }

    fun delete(targets: List<File>, report: Reporter, cancelled: AtomicBoolean): List<String> {
        val errors = ArrayList<String>()
        val all = ArrayList<File>()
        for (t in targets) collect(t, all)
        val total = all.size
        var done = 0
        // Deepest first so directories are empty when removed.
        for (f in all.sortedByDescending { it.absolutePath.length }) {
            if (cancelled.get()) break
            done++
            report(f.name, done, total)
            if (!WriteAccess.delete(f)) errors += f.absolutePath
        }
        return errors
    }

    fun copyOrMove(
        sources: List<File>,
        targetDir: File,
        move: Boolean,
        report: Reporter,
        cancelled: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.KEEP_BOTH }
    ): List<String> {
        val errors = ArrayList<String>()
        val total = sources.sumOf { countEntries(it) }.coerceAtLeast(1)
        var done = 0
        for (src in sources) {
            if (cancelled.get()) break
            if (move && src.parentFile?.absolutePath == targetDir.absolutePath) {
                continue
            }
            val srcPath = src.absolutePath
            val destDirPath = targetDir.absolutePath
            if (destDirPath == srcPath || destDirPath.startsWith(srcPath + File.separator)) {
                errors += "${src.name}: Cannot copy folder into itself"
                continue
            }
            val srcIsDir = ReadAccess.isDirectory(src)
            val sameDirCopy = !move && src.parentFile?.absolutePath == targetDir.absolutePath
            val candidate = File(targetDir, src.name)
            val dest = if (sameDirCopy) {
                uniqueChild(targetDir, src.name)
            } else if (WriteAccess.exists(candidate)) {
                when (onConflict(src.name, srcIsDir)) {
                    FileConflictAction.CANCEL -> {
                        cancelled.set(true)
                        break
                    }
                    FileConflictAction.SKIP -> continue
                    FileConflictAction.KEEP_BOTH -> uniqueChild(targetDir, src.name)
                    FileConflictAction.OVERWRITE -> {
                        val destIsDir = ReadAccess.isDirectory(candidate)
                        if (srcIsDir && !destIsDir) {
                            WriteAccess.delete(candidate)
                        } else if (!srcIsDir && destIsDir) {
                            WriteAccess.deleteRecursively(candidate)
                        }
                        candidate
                    }
                }
            } else {
                candidate
            }

            if (move && !WriteAccess.exists(dest) && WriteAccess.rename(src, dest)) {
                done += countEntries(dest)
                report(src.name, done.coerceAtMost(total), total)
                continue
            }

            val before = errors.size
            val skippedFlag = AtomicBoolean(false)
            done = copyOne(src, dest, report, cancelled, done, total, errors, skippedFlag, onConflict)
            if (cancelled.get() || errors.size != before || skippedFlag.get()) continue
            if (move && WriteAccess.exists(src) && !WriteAccess.deleteRecursively(src)) {
                errors += src.absolutePath
            }
        }
        return errors
    }

    fun rename(file: File, newName: String): File {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Name is empty" }
        require(!trimmed.contains('/')) { "Name contains '/'" }
        val dest = File(file.parentFile ?: File("/"), trimmed)
        require(!WriteAccess.exists(dest) || dest.absolutePath == file.absolutePath) { "Already exists" }
        if (!WriteAccess.rename(file, dest)) error("Rename failed")
        return dest
    }

    fun createDir(parent: File, name: String): File {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Name is empty" }
        require(!trimmed.contains('/')) { "Name contains '/'" }
        val dir = File(parent, trimmed)
        require(!WriteAccess.exists(dir)) { "Already exists" }
        if (!WriteAccess.mkdirs(dir)) error("Cannot create folder - grant Shizuku access")
        return dir
    }

    fun createFile(parent: File, name: String, overwrite: Boolean = false): File {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Name is empty" }
        require(!trimmed.contains('/')) { "Name contains '/'" }
        val file = File(parent, trimmed)
        if (!overwrite) require(!WriteAccess.exists(file)) { "Already exists" }
        WriteAccess.open(file).close()
        return file
    }

    private fun collect(f: File, out: MutableList<File>) {
        out += f
        if (f.isDirectory) {
            val direct = f.listFiles()
            if (direct != null) {
                direct.forEach { collect(it, out) }
            } else {
                ReadAccess.list(f)?.forEach { collect(it.file, out) }
            }
        } else if (!f.exists() && ReadAccess.isDirectory(f)) {
            ReadAccess.list(f)?.forEach { collect(it.file, out) }
        }
    }

    private fun countEntries(f: File): Int =
        if (ReadAccess.isDirectory(f)) 1 + (ReadAccess.list(f)?.sumOf { countEntries(it.file) } ?: 0) else 1

    private fun copyOne(
        src: File,
        dest: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        doneIn: Int,
        total: Int,
        errors: MutableList<String>,
        skipped: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction
    ): Int {
        var done = doneIn
        if (ReadAccess.isDirectory(src)) {
            if (!ReadAccess.isDirectory(dest) && !WriteAccess.mkdirs(dest)) {
                errors += src.absolutePath
                return done
            }
            ReadAccess.list(src)?.forEach { child ->
                if (cancelled.get()) return@forEach
                val childIsDir = child.isDirectory
                val childCandidate = File(dest, child.file.name)
                val childDest = if (WriteAccess.exists(childCandidate)) {
                    when (onConflict(child.file.name, childIsDir)) {
                        FileConflictAction.CANCEL -> {
                            cancelled.set(true)
                            return@forEach
                        }
                        FileConflictAction.SKIP -> {
                            skipped.set(true)
                            return@forEach
                        }
                        FileConflictAction.KEEP_BOTH -> uniqueChild(dest, child.file.name)
                        FileConflictAction.OVERWRITE -> {
                            val existingIsDir = ReadAccess.isDirectory(childCandidate)
                            if (childIsDir && !existingIsDir) {
                                WriteAccess.delete(childCandidate)
                            } else if (!childIsDir && existingIsDir) {
                                WriteAccess.deleteRecursively(childCandidate)
                            }
                            childCandidate
                        }
                    }
                } else {
                    childCandidate
                }
                done = copyOne(child.file, childDest, report, cancelled, done, total, errors, skipped, onConflict)
            }
            return done
        }
        try {
            ReadAccess.open(src).use { input ->
                WriteAccess.open(dest).use { output -> input.copyTo(output, DEFAULT_BUFFER) }
            }
            WriteAccess.touch(dest, ReadAccess.lastModified(src))
        } catch (e: Exception) {
            errors += "${src.absolutePath}: ${e.message}"
        }
        done++
        report(src.name, done, total)
        return done
    }

    /** Pushes a locally edited copy back to its original path, through the shell if needed. */
    fun writeBackTo(source: File, target: File): Boolean = WriteAccess.copyOver(source, target)

    const val DEFAULT_BUFFER = 128 * 1024
}
