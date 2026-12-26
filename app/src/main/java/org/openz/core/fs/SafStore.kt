package org.openz.core.fs

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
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

    data class SafChild(val name: String, val uri: Uri, val isDirectory: Boolean)

    data class CopyResult(val errors: List<String>, val skipped: Boolean = false)

    private val LIST_PROJECTION = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE,
        Document.COLUMN_SIZE,
        Document.COLUMN_LAST_MODIFIED
    )

    private val CHILD_PROJECTION = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_DISPLAY_NAME,
        Document.COLUMN_MIME_TYPE
    )

    private val META_PROJECTION = arrayOf(
        Document.COLUMN_DOCUMENT_ID,
        Document.COLUMN_MIME_TYPE
    )

    private fun docIdOf(context: Context, uri: Uri): String? = runCatching {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.getDocumentId(uri)
        } else {
            DocumentsContract.getTreeDocumentId(uri)
        }
    }.getOrNull()

    private fun toDocumentUri(context: Context, uri: Uri): Uri =
        if (DocumentsContract.isDocumentUri(context, uri)) {
            uri
        } else {
            runCatching {
                DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            }.getOrDefault(uri)
        }

    private fun childDocumentsUri(context: Context, dirUri: Uri): Uri {
        val parentDocId = if (DocumentsContract.isDocumentUri(context, dirUri)) {
            DocumentsContract.getDocumentId(dirUri)
        } else {
            DocumentsContract.getTreeDocumentId(dirUri)
        }
        return DocumentsContract.buildChildDocumentsUriUsingTree(dirUri, parentDocId)
    }

    fun exists(context: Context, docUri: Uri): Boolean {
        val queried = runCatching {
            val target = toDocumentUri(context, docUri)
            context.contentResolver.query(target, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null)?.use { c ->
                c.moveToFirst()
            }
        }.getOrNull()
        if (queried != null) return queried
        return runCatching {
            DocumentFile.fromSingleUri(context, toDocumentUri(context, docUri))?.exists() == true
        }.getOrDefault(false)
    }

    fun isDirectory(context: Context, docUri: Uri): Boolean {
        val mime = runCatching {
            val target = toDocumentUri(context, docUri)
            context.contentResolver.query(target, META_PROJECTION, null, null, null)?.use { c ->
                val mimeIdx = c.getColumnIndex(Document.COLUMN_MIME_TYPE)
                if (c.moveToFirst() && mimeIdx >= 0) c.getString(mimeIdx) else null
            }
        }.getOrNull()
        if (mime != null) return mime == Document.MIME_TYPE_DIR
        return runCatching {
            DocumentFile.fromTreeUri(context, docUri)?.isDirectory == true ||
                DocumentFile.fromSingleUri(context, docUri)?.isDirectory == true
        }.getOrDefault(false)
    }

    fun listChildren(context: Context, parentUri: Uri): List<SafChild> {
        val fast = runCatching {
            val childrenUri = childDocumentsUri(context, parentUri)
            context.contentResolver.query(childrenUri, CHILD_PROJECTION, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(Document.COLUMN_MIME_TYPE)
                val seen = HashSet<String>(c.count.coerceAtLeast(16))
                val out = ArrayList<SafChild>(c.count.coerceAtLeast(16))
                while (c.moveToNext()) {
                    val docId = if (idIdx >= 0) c.getString(idIdx) else null
                    val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                    if (docId.isNullOrEmpty() || name.isNullOrEmpty()) continue
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(parentUri, docId)
                    if (!seen.add(childUri.toString())) continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    out += SafChild(name, childUri, mime == Document.MIME_TYPE_DIR)
                }
                out
            }
        }.getOrNull()
        if (fast != null) return fast
        val parent = DocumentFile.fromTreeUri(context, parentUri) ?: return emptyList()
        return parent.listFiles().mapNotNull { child ->
            val name = child.name ?: return@mapNotNull null
            SafChild(name, child.uri, child.isDirectory)
        }.distinctBy { it.uri.toString() }
    }

    fun list(
        context: Context,
        docUri: Uri,
        showHidden: Boolean,
        sortBy: SortBy,
        ascending: Boolean
    ): List<FsEntry>? {
        val fast = runCatching {
            val childrenUri = childDocumentsUri(context, docUri)
            context.contentResolver.query(childrenUri, LIST_PROJECTION, null, null, null)?.use { c ->
                val idIdx = c.getColumnIndex(Document.COLUMN_DOCUMENT_ID)
                val nameIdx = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = c.getColumnIndex(Document.COLUMN_MIME_TYPE)
                val sizeIdx = c.getColumnIndex(Document.COLUMN_SIZE)
                val modIdx = c.getColumnIndex(Document.COLUMN_LAST_MODIFIED)
                val seen = HashSet<String>(c.count.coerceAtLeast(16))
                val entries = ArrayList<FsEntry>(c.count.coerceAtLeast(16))
                while (c.moveToNext()) {
                    val docId = if (idIdx >= 0) c.getString(idIdx) else null
                    val name = if (nameIdx >= 0) c.getString(nameIdx) else null
                    if (docId.isNullOrEmpty() || name.isNullOrEmpty()) continue
                    if (name.startsWith(".") && !showHidden) continue
                    val childUri = DocumentsContract.buildDocumentUriUsingTree(docUri, docId)
                    val path = childUri.toString()
                    if (!seen.add(path)) continue
                    val mime = if (mimeIdx >= 0) c.getString(mimeIdx) else null
                    val isDir = mime == Document.MIME_TYPE_DIR
                    val size = if (!isDir && sizeIdx >= 0 && !c.isNull(sizeIdx)) c.getLong(sizeIdx) else 0L
                    val modified = if (modIdx >= 0 && !c.isNull(modIdx)) c.getLong(modIdx) else 0L
                    entries += FsEntry(
                        name = name,
                        path = path,
                        isDirectory = isDir,
                        size = size,
                        modified = modified,
                        kind = EntryKind.of(name, isDir),
                        format = if (isDir) null else ArchiveFormat.detect(name)
                    )
                }
                FileOps.order(entries, sortBy, ascending)
            }
        }.getOrNull()
        if (fast != null) return fast

        val dir = DocumentFile.fromTreeUri(context, docUri) ?: return null
        val children = dir.listFiles()
        val seen = HashSet<String>(children.size)
        val entries = ArrayList<FsEntry>(children.size)
        for (child in children) {
            val name = child.name ?: continue
            if (name.startsWith(".") && !showHidden) continue
            val path = child.uri.toString()
            if (!seen.add(path)) continue
            val isDir = child.isDirectory
            entries += FsEntry(
                name = name,
                path = path,
                isDirectory = isDir,
                size = if (isDir) 0L else child.length(),
                modified = child.lastModified(),
                kind = EntryKind.of(name, isDir),
                format = if (isDir) null else ArchiveFormat.detect(name)
            )
        }
        return FileOps.order(entries, sortBy, ascending)
    }

    fun countChildren(context: Context, dirUri: Uri, showHidden: Boolean): Int = runCatching {
        val childrenUri = childDocumentsUri(context, dirUri)
        val projection = arrayOf(Document.COLUMN_DISPLAY_NAME)
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
            if (showHidden) return@use c.count
            val nameIdx = c.getColumnIndex(Document.COLUMN_DISPLAY_NAME)
            var count = 0
            while (c.moveToNext()) {
                val n = if (nameIdx >= 0) c.getString(nameIdx) else null
                if (!n.isNullOrEmpty() && !n.startsWith(".")) count++
            }
            count
        } ?: -1
    }.getOrDefault(-1)

    private fun mimeForName(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    fun findChild(context: Context, parentUri: Uri, name: String): DocumentFile? {
        val match = listChildren(context, parentUri).firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?: return null
        return DocumentFile.fromSingleUri(context, match.uri)
    }

    fun findChildInfo(context: Context, parentUri: Uri, name: String): SafChild? =
        listChildren(context, parentUri).firstOrNull { it.name.equals(name, ignoreCase = true) }

    fun existingNames(context: Context, parentUri: Uri): Set<String> =
        listChildren(context, parentUri).mapTo(HashSet()) { it.name }

    private fun createDirUri(context: Context, parentUri: Uri, name: String): Uri? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val docParent = toDocumentUri(context, parentUri)
        val direct = runCatching {
            DocumentsContract.createDocument(context.contentResolver, docParent, Document.MIME_TYPE_DIR, trimmed)
        }.getOrNull()
        if (direct != null) return direct
        return DocumentFile.fromTreeUri(context, docParent)?.createDirectory(trimmed)?.uri
            ?: DocumentFile.fromTreeUri(context, parentUri)?.createDirectory(trimmed)?.uri
    }

    private fun createFileDocument(context: Context, parentUri: Uri, name: String): Uri? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val docParent = toDocumentUri(context, parentUri)
        val mime = mimeForName(trimmed)
        val direct = runCatching {
            DocumentsContract.createDocument(context.contentResolver, docParent, mime, trimmed)
        }.getOrNull()
        if (direct != null) return direct
        return DocumentFile.fromTreeUri(context, docParent)?.createFile(mime, trimmed)?.uri
            ?: DocumentFile.fromTreeUri(context, parentUri)?.createFile(mime, trimmed)?.uri
    }

    fun createDir(context: Context, parentUri: Uri, name: String): Boolean =
        createDirUri(context, parentUri, name) != null

    fun createDirReturningUri(context: Context, parentUri: Uri, name: String): Uri? =
        createDirUri(context, parentUri, name)

    fun createFile(context: Context, parentUri: Uri, name: String, overwrite: Boolean = false): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        if (overwrite) {
            val existing = findChildInfo(context, parentUri, trimmed)
            if (existing != null) {
                if (existing.isDirectory) {
                    delete(context, existing.uri, parentUri)
                } else {
                    if (overwriteStream(context, parentUri, existing.uri, trimmed) { true }) {
                        return existing.name
                    }
                    delete(context, existing.uri, parentUri)
                }
            }
        }
        val createdUri = createFileDocument(context, parentUri, trimmed) ?: return null
        val display = runCatching {
            context.contentResolver.query(createdUri, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return display?.takeIf { it.isNotBlank() } ?: trimmed
    }

    fun delete(context: Context, docUri: Uri, parentUri: Uri? = null): Boolean {
        val target = toDocumentUri(context, docUri)
        val cr = context.contentResolver
        if (runCatching { DocumentsContract.deleteDocument(cr, target) }.getOrDefault(false)) {
            return true
        }
        if (isDirectory(context, target)) {
            val children = listChildren(context, target)
            for (child in children) {
                delete(context, child.uri, target)
            }
            if (runCatching { DocumentsContract.deleteDocument(cr, target) }.getOrDefault(false)) {
                return true
            }
        }
        if (parentUri != null) {
            val parentDoc = toDocumentUri(context, parentUri)
            if (runCatching { DocumentsContract.removeDocument(cr, target, parentDoc) }.getOrDefault(false)) {
                return true
            }
        }
        if (runCatching { DocumentFile.fromTreeUri(context, docUri)?.delete() == true }.getOrDefault(false)) {
            return true
        }
        if (runCatching { DocumentFile.fromSingleUri(context, target)?.delete() == true }.getOrDefault(false)) {
            return true
        }
        return !exists(context, target)
    }

    fun rename(context: Context, docUri: Uri, newName: String): Boolean {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return false
        val target = toDocumentUri(context, docUri)
        if (runCatching { DocumentsContract.renameDocument(context.contentResolver, target, trimmed) != null }.getOrDefault(false)) {
            return true
        }
        if (runCatching { DocumentFile.fromTreeUri(context, docUri)?.renameTo(trimmed) == true }.getOrDefault(false)) {
            return true
        }
        return runCatching { DocumentFile.fromSingleUri(context, target)?.renameTo(trimmed) == true }.getOrDefault(false)
    }

    fun openTruncatingOutput(context: Context, docUri: Uri): OutputStream? {
        val target = toDocumentUri(context, docUri)
        for (mode in arrayOf("wt", "rwt")) {
            val out = runCatching { context.contentResolver.openOutputStream(target, mode) }.getOrNull()
            if (out != null) return out
        }
        return null
    }

    fun openOutput(context: Context, docUri: Uri): OutputStream? {
        val target = toDocumentUri(context, docUri)
        for (mode in arrayOf("wt", "rwt", "w")) {
            val out = runCatching { context.contentResolver.openOutputStream(target, mode) }.getOrNull()
            if (out != null) return out
        }
        return null
    }

    fun overwriteStream(
        context: Context,
        parentUri: Uri,
        existingUri: Uri,
        name: String,
        writer: (OutputStream) -> Boolean
    ): Boolean {
        val truncOut = openTruncatingOutput(context, existingUri)
        if (truncOut != null) {
            return runCatching { truncOut.use(writer) }.getOrDefault(false)
        }
        if (!delete(context, existingUri, parentUri)) return false
        val fresh = createFileDocument(context, parentUri, name) ?: return false
        val freshOut = openOutput(context, fresh) ?: return false
        return runCatching { freshOut.use(writer) }.getOrDefault(false)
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
        cancelled: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.KEEP_BOTH }
    ): CopyResult {
        val errors = ArrayList<String>()
        val skipped = AtomicBoolean(false)
        copyLocalNodeToSaf(context, src, src.name, parentUri, report, cancelled, errors, skipped, onConflict)
        return CopyResult(errors, skipped.get())
    }

    private fun copyLocalNodeToSaf(
        context: Context,
        src: File,
        desiredName: String,
        parentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>,
        skipped: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction
    ) {
        if (cancelled.get()) return
        val isDir = ReadAccess.isDirectory(src)
        val children = listChildren(context, parentUri)
        val existing = children.firstOrNull { it.name.equals(desiredName, ignoreCase = true) }

        var targetName = desiredName
        var overwriteExisting: SafChild? = null
        if (existing != null) {
            when (onConflict(desiredName, isDir)) {
                FileConflictAction.CANCEL -> {
                    cancelled.set(true)
                    return
                }
                FileConflictAction.SKIP -> {
                    skipped.set(true)
                    return
                }
                FileConflictAction.KEEP_BOTH -> {
                    targetName = FileOps.uniqueName(children.mapTo(HashSet()) { it.name }, desiredName)
                }
                FileConflictAction.OVERWRITE -> {
                    overwriteExisting = existing
                }
            }
        }

        if (isDir) {
            val dirUri: Uri = if (overwriteExisting != null && overwriteExisting.isDirectory) {
                overwriteExisting.uri
            } else {
                if (overwriteExisting != null) {
                    delete(context, overwriteExisting.uri, parentUri)
                }
                createDirUri(context, parentUri, targetName) ?: run {
                    errors += src.name
                    return
                }
            }
            ReadAccess.list(src)?.forEach { child ->
                if (!cancelled.get()) {
                    copyLocalNodeToSaf(context, child.file, child.file.name, dirUri, report, cancelled, errors, skipped, onConflict)
                }
            }
            return
        }

        val ok = if (overwriteExisting != null && !overwriteExisting.isDirectory) {
            overwriteStream(context, parentUri, overwriteExisting.uri, targetName) { out ->
                ReadAccess.open(src).use { input -> input.copyTo(out, FileOps.DEFAULT_BUFFER) }
                true
            }
        } else {
            if (overwriteExisting != null) {
                delete(context, overwriteExisting.uri, parentUri)
            }
            val docUri = createFileDocument(context, parentUri, targetName)
            if (docUri == null) {
                false
            } else {
                runCatching {
                    val out = openOutput(context, docUri) ?: return@runCatching false
                    ReadAccess.open(src).use { input -> out.use { input.copyTo(it, FileOps.DEFAULT_BUFFER) } }
                    true
                }.getOrDefault(false)
            }
        }
        if (!ok) {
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
        cancelled: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.KEEP_BOTH }
    ): CopyResult {
        val errors = ArrayList<String>()
        val skipped = AtomicBoolean(false)
        copySafDocToLocal(context, docUri, name, destDir, report, cancelled, errors, skipped, onConflict)
        return CopyResult(errors, skipped.get())
    }

    private fun copySafDocToLocal(
        context: Context,
        docUri: Uri,
        desiredName: String,
        destParentDir: File,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>,
        skipped: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction
    ) {
        if (cancelled.get()) return
        val isDir = isDirectory(context, docUri)
        val candidate = File(destParentDir, desiredName)
        val dest: File = if (WriteAccess.exists(candidate)) {
            when (onConflict(desiredName, isDir)) {
                FileConflictAction.CANCEL -> {
                    cancelled.set(true)
                    return
                }
                FileConflictAction.SKIP -> {
                    skipped.set(true)
                    return
                }
                FileConflictAction.KEEP_BOTH -> FileOps.uniqueChild(destParentDir, desiredName)
                FileConflictAction.OVERWRITE -> {
                    val destIsDir = ReadAccess.isDirectory(candidate)
                    if (isDir && !destIsDir) {
                        WriteAccess.delete(candidate)
                    } else if (!isDir && destIsDir) {
                        WriteAccess.deleteRecursively(candidate)
                    }
                    candidate
                }
            }
        } else {
            candidate
        }

        if (isDir) {
            if (!WriteAccess.mkdirs(dest)) {
                errors += desiredName
                return
            }
            for (child in listChildren(context, docUri)) {
                if (cancelled.get()) break
                copySafDocToLocal(context, child.uri, child.name, dest, report, cancelled, errors, skipped, onConflict)
            }
            return
        }
        val ok = runCatching {
            val input = context.contentResolver.openInputStream(toDocumentUri(context, docUri)) ?: return@runCatching false
            input.use { src -> WriteAccess.open(dest).use { out -> src.copyTo(out, FileOps.DEFAULT_BUFFER) } }
            true
        }.getOrDefault(false)
        if (!ok) errors += desiredName else report(dest.name, 1, 1)
    }

    fun copySafTreeToLocal(
        context: Context,
        docUri: Uri,
        dest: File,
        cancelled: AtomicBoolean
    ): Boolean {
        if (cancelled.get()) return false
        if (isDirectory(context, docUri)) {
            if (!dest.isDirectory && !dest.mkdirs()) return false
            for (child in listChildren(context, docUri)) {
                if (cancelled.get()) return false
                if (!copySafTreeToLocal(context, child.uri, File(dest, child.name), cancelled)) return false
            }
            return true
        }
        dest.parentFile?.mkdirs()
        return runCatching {
            val input = context.contentResolver.openInputStream(toDocumentUri(context, docUri)) ?: return@runCatching false
            input.use { src -> dest.outputStream().use { out -> src.copyTo(out, FileOps.DEFAULT_BUFFER) } }
            true
        }.getOrDefault(false)
    }

    fun copySafToSaf(
        context: Context,
        srcUri: Uri,
        name: String,
        destParentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction = { _, _ -> FileConflictAction.KEEP_BOTH }
    ): CopyResult {
        val errors = ArrayList<String>()
        val skipped = AtomicBoolean(false)
        val srcId = docIdOf(context, srcUri)
        val destId = docIdOf(context, destParentUri)
        if (srcUri.authority != null && srcUri.authority == destParentUri.authority &&
            srcId != null && destId != null &&
            (destId == srcId || destId.startsWith("$srcId/"))
        ) {
            errors += "$name: Cannot copy folder into itself"
            return CopyResult(errors, false)
        }
        copySafDocToSaf(context, srcUri, name, destParentUri, report, cancelled, errors, skipped, onConflict)
        return CopyResult(errors, skipped.get())
    }

    private fun copySafDocToSaf(
        context: Context,
        srcUri: Uri,
        desiredName: String,
        destParentUri: Uri,
        report: Reporter,
        cancelled: AtomicBoolean,
        errors: MutableList<String>,
        skipped: AtomicBoolean,
        onConflict: (name: String, isDir: Boolean) -> FileConflictAction
    ) {
        if (cancelled.get()) return
        val isDir = isDirectory(context, srcUri)
        val srcDocUri = toDocumentUri(context, srcUri)
        val children = listChildren(context, destParentUri)
        val existing = children.firstOrNull { it.name.equals(desiredName, ignoreCase = true) }

        var targetName = desiredName
        var overwriteExisting: SafChild? = null
        if (existing != null) {
            val isSelf = toDocumentUri(context, existing.uri) == srcDocUri
            if (isSelf) {
                targetName = FileOps.uniqueName(children.mapTo(HashSet()) { it.name }, desiredName)
            } else {
                when (onConflict(desiredName, isDir)) {
                    FileConflictAction.CANCEL -> {
                        cancelled.set(true)
                        return
                    }
                    FileConflictAction.SKIP -> {
                        skipped.set(true)
                        return
                    }
                    FileConflictAction.KEEP_BOTH -> {
                        targetName = FileOps.uniqueName(children.mapTo(HashSet()) { it.name }, desiredName)
                    }
                    FileConflictAction.OVERWRITE -> {
                        overwriteExisting = existing
                    }
                }
            }
        }

        if (isDir) {
            val newDirUri: Uri = if (overwriteExisting != null && overwriteExisting.isDirectory) {
                overwriteExisting.uri
            } else {
                if (overwriteExisting != null) {
                    delete(context, overwriteExisting.uri, destParentUri)
                }
                createDirUri(context, destParentUri, targetName) ?: run {
                    errors += targetName
                    return
                }
            }
            for (child in listChildren(context, srcUri)) {
                if (cancelled.get()) break
                copySafDocToSaf(context, child.uri, child.name, newDirUri, report, cancelled, errors, skipped, onConflict)
            }
            return
        }

        val ok = if (overwriteExisting != null && !overwriteExisting.isDirectory) {
            overwriteStream(context, destParentUri, overwriteExisting.uri, targetName) { out ->
                val input = context.contentResolver.openInputStream(srcDocUri) ?: return@overwriteStream false
                input.use { s -> s.copyTo(out, FileOps.DEFAULT_BUFFER) }
                true
            }
        } else {
            if (overwriteExisting != null) {
                delete(context, overwriteExisting.uri, destParentUri)
            }
            val newFileUri = createFileDocument(context, destParentUri, targetName)
            if (newFileUri == null) {
                false
            } else {
                runCatching {
                    val input = context.contentResolver.openInputStream(srcDocUri) ?: return@runCatching false
                    val out = openOutput(context, newFileUri) ?: return@runCatching false
                    input.use { s -> out.use { o -> s.copyTo(o, FileOps.DEFAULT_BUFFER) } }
                    true
                }.getOrDefault(false)
            }
        }
        if (!ok) errors += targetName else report(targetName, 1, 1)
    }

    fun copyToCache(
        context: Context,
        docUri: Uri,
        name: String,
        onBytes: ((Long) -> Unit)? = null,
        cancelled: AtomicBoolean? = null
    ): File? {
        val dir = File(context.cacheDir, "saf").apply { mkdirs() }
        val existing = dir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        if (existing.size >= 10) {
            existing.drop(9).forEach { it.deleteRecursively() }
        }
        val safeName = name.replace('/', '_').replace('\\', '_').ifEmpty { "file" }
        val slot = File(dir, System.currentTimeMillis().toString()).apply { mkdirs() }
        val target = File(slot, safeName)
        return runCatching {
            val input = context.contentResolver.openInputStream(toDocumentUri(context, docUri)) ?: run {
                slot.deleteRecursively()
                return null
            }
            val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
            var total = 0L
            var lastReported = 0L
            input.use { src ->
                target.outputStream().use { dst ->
                    while (true) {
                        if (cancelled?.get() == true) {
                            slot.deleteRecursively()
                            return null
                        }
                        val n = src.read(buffer)
                        if (n <= 0) break
                        dst.write(buffer, 0, n)
                        total += n
                        if (onBytes != null && total - lastReported >= 256 * 1024L) {
                            lastReported = total
                            onBytes(total)
                        }
                    }
                    onBytes?.invoke(total)
                }
            }
            target.takeIf { it.exists() }
        }.onFailure { slot.deleteRecursively() }.getOrNull()
    }
}
