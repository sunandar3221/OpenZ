package org.openz.core.fs

import android.content.Context
import android.os.Build
import android.os.Environment
import org.openz.core.archive.ArchiveFormat
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import java.io.File
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class SortBy { NAME, SIZE, DATE, TYPE }

typealias Reporter = (detail: String, current: Int, total: Int) -> Unit

/**
 * Plain java.io file access. OpenZ asks for MANAGE_EXTERNAL_STORAGE on Android 11+
 * so the whole tree (internal storage, SD cards, /) is readable and writable,
 * exactly like ZArchiver does.
 */
object FileOps {

    fun defaultDir(): File = Environment.getExternalStorageDirectory()

    fun hasAllFilesAccess(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Environment.isExternalStorageManager() else true

    fun storageRoots(context: Context): List<File> {
        val roots = LinkedHashSet<File>()
        roots += Environment.getExternalStorageDirectory()
        roots += Environment.getRootDirectory()
        val storage = File("/storage")
        storage.listFiles()?.sortedBy { it.name }?.forEach { if (it.isDirectory && it.canRead()) roots += it }
        // App-specific external dirs expose secondary volumes on Android 9 and below.
        context.getExternalFilesDirs(null)
            .filterNotNull()
            .mapNotNull { path ->
                val marker = "/Android/data/"
                val p = path.absolutePath
                val i = p.indexOf(marker)
                if (i > 0) File(p.substring(0, i)) else null
            }
            .forEach { if (it.isDirectory) roots += it }
        return roots.filter { it.isDirectory }.distinctBy { it.absolutePath }
    }

    fun list(dir: File, showHidden: Boolean, sortBy: SortBy, ascending: Boolean): List<FsEntry> {
        val files = dir.listFiles() ?: return emptyList()
        val entries = ArrayList<FsEntry>(files.size)
        for (f in files) {
            val hidden = f.name.startsWith(".")
            if (hidden && !showHidden) continue
            val format = if (f.isDirectory) null else ArchiveFormat.detect(f.name)
            entries += FsEntry(
                name = f.name,
                path = f.absolutePath,
                isDirectory = f.isDirectory,
                size = if (f.isDirectory) 0L else f.length(),
                modified = f.lastModified(),
                kind = when {
                    f.isDirectory -> EntryKind.FOLDER
                    format != null -> EntryKind.ARCHIVE
                    else -> EntryKind.FILE
                },
                format = format
            )
        }
        val comparator: Comparator<FsEntry> = when (sortBy) {
            SortBy.NAME -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortBy.SIZE -> compareBy { it.size }
            SortBy.DATE -> compareBy { it.modified }
            SortBy.TYPE -> compareBy<FsEntry> { it.kind.ordinal }.thenBy { it.name.lowercase() }
        }
        val sorted = entries.sortedWith(comparator)
        val ordered = if (ascending) sorted else sorted.reversed()
        // Directories first, like ZArchiver.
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
        return DecimalFormat("0.#").format(value) + " " + units[unit]
    }

    fun humanDate(millis: Long): String =
        if (millis <= 0) "" else SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date(millis))

    fun uniqueChild(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($i)$ext")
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
            if (!f.delete() && f.exists()) errors += f.absolutePath
        }
        return errors
    }

    fun copyOrMove(
        sources: List<File>,
        targetDir: File,
        move: Boolean,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        val total = sources.sumOf { countEntries(it) }.coerceAtLeast(1)
        var done = 0
        for (src in sources) {
            if (cancelled.get()) break
            val dest = uniqueChild(targetDir, src.name)
            val before = errors.size
            done = copyOne(src, dest, report, cancelled, done, total, errors)
            if (errors.size != before) continue
            if (move && src.exists() && !deleteQuiet(src)) errors += src.absolutePath
        }
        return errors
    }

    fun rename(file: File, newName: String): File {
        val trimmed = newName.trim()
        require(trimmed.isNotEmpty()) { "Name is empty" }
        require(!trimmed.contains('/')) { "Name contains '/'" }
        val dest = File(file.parentFile ?: File("/"), trimmed)
        require(!dest.exists() || dest.absolutePath == file.absolutePath) { "Already exists" }
        if (!file.renameTo(dest)) error("Rename failed")
        return dest
    }

    fun createDir(parent: File, name: String): File {
        val trimmed = name.trim()
        require(trimmed.isNotEmpty()) { "Name is empty" }
        require(!trimmed.contains('/')) { "Name contains '/'" }
        val dir = File(parent, trimmed)
        require(!dir.exists()) { "Already exists" }
        if (!dir.mkdirs()) error("Cannot create folder")
        return dir
    }

    private fun collect(f: File, out: MutableList<File>) {
        out += f
        if (f.isDirectory) f.listFiles()?.forEach { collect(it, out) }
    }

    private fun countEntries(f: File): Int =
        if (f.isDirectory) 1 + (f.listFiles()?.sumOf { countEntries(it) } ?: 0) else 1

    private fun copyOne(
        src: File,
        dest: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        doneIn: Int,
        total: Int,
        errors: MutableList<String>
    ): Int {
        var done = doneIn
        if (src.isDirectory) {
            if (!dest.exists() && !dest.mkdirs()) {
                errors += src.absolutePath
                return done
            }
            src.listFiles()?.forEach { child ->
                if (!cancelled.get()) {
                    done = copyOne(child, File(dest, child.name), report, cancelled, done, total, errors)
                }
            }
            return done
        }
        try {
            src.inputStream().use { input ->
                dest.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER) }
            }
            dest.setLastModified(src.lastModified())
        } catch (e: Exception) {
            errors += "${src.absolutePath}: ${e.message}"
        }
        done++
        report(src.name, done, total)
        return done
    }

    private fun deleteQuiet(f: File): Boolean {
        if (f.isDirectory) f.listFiles()?.forEach { deleteQuiet(it) }
        return f.delete()
    }

    const val DEFAULT_BUFFER = 128 * 1024
}
