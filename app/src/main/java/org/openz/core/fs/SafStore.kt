package org.openz.core.fs

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.openz.core.archive.ArchiveFormat
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import java.io.File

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

    fun createDir(context: Context, parentUri: Uri, name: String): Boolean =
        DocumentFile.fromTreeUri(context, parentUri)?.createDirectory(name.trim()) != null

    fun createFile(context: Context, parentUri: Uri, name: String): Boolean =
        DocumentFile.fromTreeUri(context, parentUri)?.createFile("application/octet-stream", name.trim()) != null

    fun delete(context: Context, docUri: Uri): Boolean =
        DocumentFile.fromSingleUri(context, docUri)?.delete()
            ?: DocumentFile.fromTreeUri(context, docUri)?.delete()
            ?: false

    fun rename(context: Context, docUri: Uri, newName: String): Boolean =
        DocumentFile.fromTreeUri(context, docUri)?.renameTo(newName.trim())
            ?: DocumentFile.fromSingleUri(context, docUri)?.renameTo(newName.trim())
            ?: false

    fun copyToCache(context: Context, docUri: Uri, name: String): File? {
        val dir = File(context.cacheDir, "saf").apply { mkdirs() }
        val safeName = name.replace('/', '_').replace('\\', '_')
        val target = File(dir, "${System.currentTimeMillis()}-$safeName")
        return runCatching {
            val input = context.contentResolver.openInputStream(docUri) ?: return null
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
            target.takeIf { it.exists() }
        }.getOrNull()
    }
}
