package org.openz.core.fs

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import org.openz.core.archive.ArchiveFormat
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import java.io.File
import java.io.OutputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Built-in SAF virtual folder mounts (similar to saf-plugin-zarchiver), allowing users to
 * mount external DocumentProvider roots such as Termux ($HOME), Acode, or cloud providers.
 */
object SafStore {

    data class SafMount(val uriString: String, val label: String)

    private const val PREF_KEY = "saf_mounts"

    fun loadMounts(prefs: SharedPreferences): List<SafMount> {
        val raw = prefs.getStringSet(PREF_KEY, emptySet()) ?: return emptyList()
        return raw.mapNotNull { entry ->
            val idx = entry.indexOf('|')
            if (idx <= 0) null else SafMount(entry.substring(idx + 1), entry.substring(0, idx))
        }.sortedBy { it.label.lowercase() }
    }

    fun addMount(context: Context, prefs: SharedPreferences, treeUri: Uri): SafMount? {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val doc = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val label = doc.name?.takeIf { it.isNotBlank() }
            ?: treeUri.authority?.substringAfterLast('.')?.ifBlank { "SAF" }
            ?: "SAF"
        val mount = SafMount(treeUri.toString(), label)
        val current = loadMounts(prefs).filterNot { it.uriString == mount.uriString } + mount
        saveMounts(prefs, current)
        return mount
    }

    fun removeMount(context: Context, prefs: SharedPreferences, uriString: String) {
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.releasePersistableUriPermission(Uri.parse(uriString), flags)
        }
        val updated = loadMounts(prefs).filterNot { it.uriString == uriString }
        saveMounts(prefs, updated)
    }

    private fun saveMounts(prefs: SharedPreferences, mounts: List<SafMount>) {
        prefs.edit().putStringSet(PREF_KEY, mounts.map { "${it.label}|${it.uriString}" }.toSet()).apply()
    }

    fun list(
        context: Context,
        docUri: Uri,
        showHidden: Boolean,
        sortBy: SortBy,
        ascending: Boolean
    ): List<FsEntry>? {
        val dir = DocumentFile.fromTreeUri(context, docUri) ?: return null
        val children = dir.listFiles()
        val entries = ArrayList<FsEntry>(children.size)
        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".") && !showHidden) continue
            val isDir = child.isDirectory
            entries += FsEntry(
                name = name,
                path = child.uri.toString(),
                isDirectory = isDir,
                size = if (isDir) 0L else child.length(),
                modified = child.lastModified(),
                kind = EntryKind.of(name, isDir),
                format = if (isDir) null else ArchiveFormat.detect(name)
            )
        }
        return FileOps.order(entries, sortBy, ascending)
    }

    private fun mimeForName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun findChild(context: Context, parentUri: Uri, name: String): DocumentFile? {
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return null
        return parent.listFiles().firstOrNull { it.name?.equals(name, ignoreCase = true) == true }
    }

    fun existingNames(context: Context, parentUri: Uri): Set<String> {
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return emptySet()
        return parent.listFiles().mapNotNull { it.name }.toSet()
    }

    fun createDir(context: Context, parentUri: Uri, name: String): Boolean =
        DocumentFile.fromTreeUri(context, parentUri)?.createDirectory(name.trim()) != null

    fun createFile(context: Context, parentUri: Uri, name: String, overwrite: Boolean = false): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return null
        if (overwrite) {
            val existing = findChild(context, parentUri, trimmed)
            if (existing != null) {
                if (writeBytes(context, existing.uri, ByteArray(0))) return existing.name ?: trimmed
                delete(context, existing.uri)
            }
        }
        val mime = mimeForName(trimmed)
        val createdUri = runCatching {
            DocumentsContract.createDocument(context.contentResolver, parent.uri, mime, trimmed)
        }.getOrNull()
        if (createdUri != null) return trimmed
        return parent.createFile(mime, trimmed)?.name
    }

    fun delete(context: Context, docUri: Uri): Boolean {
        if (runCatching { DocumentsContract.deleteDocument(context.contentResolver, docUri) }.getOrDefault(false)) {
            return true
        }
        return DocumentFile.fromTreeUri(context, docUri)?.delete()
            ?: DocumentFile.fromSingleUri(context, docUri)?.delete()
            ?: false
    }

    fun rename(context: Context, docUri: Uri, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        if (runCatching { DocumentsContract.renameDocument(context.contentResolver, docUri, trimmed) != null }.getOrDefault(false)) {
            return true
        }
        return DocumentFile.fromTreeUri(context, docUri)?.renameTo(trimmed)
            ?: DocumentFile.fromSingleUri(context, docUri)?.renameTo(trimmed)
            ?: false
    }

    fun openOutput(context: Context, docUri: Uri): OutputStream? {
        for (mode in arrayOf("wt", "w", "rwt")) {
            val out = runCatching { context.contentResolver.openOutputStream(docUri, mode) }.getOrNull()
            if (out != null) return out
        }
        return null
    }

    fun writeFile(context: Context, targetUri: Uri, source: File): Boolean = runCatching {
        val out = openOutput(context, targetUri) ?: return false
        source.inputStream().use { input -> out.use { input.copyTo(it, FileOps.DEFAULT_BUFFER) } }
        true
    }.getOrDefault(false)

    fun writeBytes(context: Context, targetUri: Uri, bytes: ByteArray): Boolean = runCatching {
        val out = openOutput(context, targetUri) ?: return false
        out.use { it.write(bytes) }
        true
    }.getOrDefault(false)

    fun copyLocalToSaf(
        context: Context,
        src: File,
        parentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        val targetName = FileOps.uniqueName(existingNames(context, parentUri), src.name)
        copyLocalNodeToSaf(context, src, targetName, parentUri, report, cancelled, errors)
        return errors
    }

    private fun copyLocalNodeToSaf(
        context: Context,
        src: File,
        targetName: String,
        parentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>
    ) {
        if (cancelled.get()) return
        val parent = DocumentFile.fromTreeUri(context, parentUri)
        if (parent == null) {
            errors += src.name
            return
        }
        if (ReadAccess.isDirectory(src)) {
            val dirDoc = parent.createDirectory(targetName)
            if (dirDoc == null) {
                errors += src.name
                return
            }
            ReadAccess.list(src)?.forEach { child ->
                if (!cancelled.get()) {
                    copyLocalNodeToSaf(context, child.file, child.file.name, dirDoc.uri, report, cancelled, errors)
                }
            }
            return
        }
        val doc = parent.createFile(mimeForName(targetName), targetName)
        if (doc == null || !writeFile(context, doc.uri, src)) {
            errors += src.name
        } else {
            report(targetName, 1, 1)
        }
    }

    fun copySafToLocal(
        context: Context,
        docUri: Uri,
        name: String,
        destDir: File,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        val doc = DocumentFile.fromTreeUri(context, docUri) ?: DocumentFile.fromSingleUri(context, docUri)
        if (doc == null) {
            errors += name
            return errors
        }
        val target = FileOps.uniqueChild(destDir, name)
        copySafDocToLocal(context, doc, target, report, cancelled, errors)
        return errors
    }

    private fun copySafDocToLocal(
        context: Context,
        doc: DocumentFile,
        dest: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>
    ) {
        if (cancelled.get()) return
        if (doc.isDirectory) {
            if (!WriteAccess.mkdirs(dest)) {
                errors += (doc.name ?: dest.name)
                return
            }
            for (child in doc.listFiles()) {
                if (cancelled.get()) break
                val childName = child.name ?: continue
                copySafDocToLocal(context, child, File(dest, childName), report, cancelled, errors)
            }
            return
        }
        val ok = runCatching {
            val input = context.contentResolver.openInputStream(doc.uri) ?: return@runCatching false
            input.use { src -> WriteAccess.open(dest).use { out -> src.copyTo(out, FileOps.DEFAULT_BUFFER) } }
            true
        }.getOrDefault(false)
        if (!ok) errors += (doc.name ?: dest.name) else report(dest.name, 1, 1)
    }

    fun copySafToSaf(
        context: Context,
        srcUri: Uri,
        name: String,
        destParentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean
    ): List<String> {
        val errors = ArrayList<String>()
        val srcDoc = DocumentFile.fromTreeUri(context, srcUri) ?: DocumentFile.fromSingleUri(context, srcUri)
        if (srcDoc == null) {
            errors += name
            return errors
        }
        val targetName = FileOps.uniqueName(existingNames(context, destParentUri), name)
        copySafDocToSaf(context, srcDoc, targetName, destParentUri, report, cancelled, errors)
        return errors
    }

    private fun copySafDocToSaf(
        context: Context,
        srcDoc: DocumentFile,
        targetName: String,
        destParentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>
    ) {
        if (cancelled.get()) return
        val destParent = DocumentFile.fromTreeUri(context, destParentUri)
        if (destParent == null) {
            errors += targetName
            return
        }
        if (srcDoc.isDirectory) {
            val newDir = destParent.createDirectory(targetName)
            if (newDir == null) {
                errors += targetName
                return
            }
            for (child in srcDoc.listFiles()) {
                if (cancelled.get()) break
                val childName = child.name ?: continue
                copySafDocToSaf(context, child, childName, newDir.uri, report, cancelled, errors)
            }
            return
        }
        val newFile = destParent.createFile(mimeForName(targetName), targetName)
        val ok = if (newFile == null) {
            false
        } else {
            runCatching {
                val input = context.contentResolver.openInputStream(srcDoc.uri) ?: return@runCatching false
                val out = openOutput(context, newFile.uri) ?: return@runCatching false
                input.use { s -> out.use { o -> s.copyTo(o, FileOps.DEFAULT_BUFFER) } }
                true
            }.getOrDefault(false)
        }
        if (!ok) errors += targetName else report(targetName, 1, 1)
    }

    fun copyToCache(context: Context, docUri: Uri, name: String): File? {
        val dir = File(context.cacheDir, "saf").apply { mkdirs() }
        val existing = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
        if (existing.size >= 10) {
            existing.drop(9).forEach { it.delete() }
        }
        val safeName = name.replace('/', '_').replace('\\', '_')
        val target = File(dir, "${System.currentTimeMillis()}-$safeName")
        return runCatching {
            val input = context.contentResolver.openInputStream(docUri) ?: return null
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
            target.takeIf { it.exists() }
        }.getOrNull()
    }
}
