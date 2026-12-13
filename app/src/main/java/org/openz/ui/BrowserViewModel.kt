package org.openz.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openz.core.archive.ArchiveFormat
import org.openz.core.archive.ArchiveService
import org.openz.core.archive.PasswordRequiredException
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.ArchiveNode
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.core.priv.ShizukuShell
import org.openz.data.Settings
import rikka.shizuku.Shizuku
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

@Immutable
data class ArchiveState(
    /** Readable file: the real path, or a cache copy when it was opened through Shizuku. */
    val file: File,
    val displayName: String,
    val format: ArchiveFormat,
    val password: String?,
    val nodes: List<ArchiveNode>,
    val innerPath: String = "",
    /** Folder that held the archive, used as the default extraction target. */
    val sourceDir: File? = null
) {
    val name: String get() = displayName
}

@Immutable
data class Clipboard(val files: List<File>, val move: Boolean, val sourceDir: String)

@Immutable
data class ProgressState(
    val title: String,
    val detail: String = "",
    val current: Int = 0,
    val total: Int = 0,
    val indeterminate: Boolean = true,
    val done: Boolean = false
) {
    val fraction: Float get() = if (total <= 0) 0f else current.toFloat() / total
}

@Immutable
data class BrowserUiState(
    val dir: String,
    val entries: List<FsEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val settings: Settings = Settings(),
    val archive: ArchiveState? = null,
    val loading: Boolean = false,
    val query: String = "",
    val clipboard: Clipboard? = null,
    val passwordPrompt: String? = null,
    val shizukuAvailable: Boolean = false,
    val shizukuGranted: Boolean = false
) {
    val inArchive: Boolean get() = archive != null
    val visibleEntries: List<FsEntry>
        get() {
            val q = query.trim()
            if (q.isEmpty()) return entries
            return entries.filter { it.name.contains(q, ignoreCase = true) }
        }
    val selection: List<FsEntry> get() = entries.filter { it.name in selected }
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Context = app
    private val prefs = app.getSharedPreferences("openz", Context.MODE_PRIVATE)

    private val _ui = MutableStateFlow(
        BrowserUiState(
            dir = FileOps.defaultDir().absolutePath,
            settings = Settings.read(prefs)
        )
    )
    val ui = _ui.asStateFlow()

    private val _progress = MutableStateFlow<ProgressState?>(null)
    val progress = _progress.asStateFlow()

    private val _preview = MutableStateFlow<File?>(null)
    val preview = _preview.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val messages = _messages.asSharedFlow()

    private var currentTask: Task? = null
    private var pendingPasswordAction: ((String) -> Unit)? = null
    private var loadJob: Job? = null

    init {
        refreshPrivilege()
        load()
        // Shizuku delivers the grant/deny result asynchronously.
        runCatching {
            Shizuku.addRequestPermissionResultListener { _, _ ->
                refreshPrivilege()
                if (_ui.value.shizukuGranted) load()
            }
        }
    }

    // ------------------------------------------------------------------ loading

    fun refresh() = load()

    private fun load() {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            _ui.update { it.copy(entries = archiveEntries(archive), loading = false) }
            return
        }
        val dir = File(state.dir)
        val settings = state.settings
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val entries = withContext(Dispatchers.IO) {
                runCatching {
                    FileOps.list(dir, settings.showHidden, settings.sortBy, settings.ascending)
                }.getOrNull()
                    ?: ShizukuShell.list(context, dir, settings.showHidden, settings.sortBy, settings.ascending)
            }
            _ui.update { it.copy(entries = entries ?: emptyList(), loading = false) }
            if (entries == null) {
                message(
                    if (ShizukuShell.granted()) "Cannot list ${dir.absolutePath}"
                    else "Access denied — grant Shizuku to browse ${dir.absolutePath}"
                )
            }
        }
    }

    fun openDir(path: String) {
        _ui.update {
            it.copy(dir = path, selected = emptySet(), archive = null, query = "")
        }
        load()
    }

    fun up() {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (archive.innerPath.isNotEmpty()) {
                val trimmed = archive.innerPath.trimEnd('/')
                val parent = trimmed.substringBeforeLast('/', "")
                _ui.update { it.copy(archive = archive.copy(innerPath = if (parent.isEmpty()) "" else "$parent/"), selected = emptySet()) }
                load()
            } else {
                closeArchive()
            }
            return
        }
        val dir = File(state.dir)
        val parent = dir.parentFile ?: return
        if (parent.absolutePath == dir.absolutePath) return
        openDir(parent.absolutePath)
    }

    fun click(entry: FsEntry) {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (entry.isDirectory) {
                _ui.update { it.copy(archive = archive.copy(innerPath = entry.path.trimEnd('/') + "/"), selected = emptySet()) }
                load()
            } else {
                when (EntryKind.of(entry.name, false)) {
                    EntryKind.IMAGE -> previewArchiveEntry(archive, entry)
                    EntryKind.TEXT -> openArchiveEntryAsText(archive, entry)
                    else -> openArchiveEntry(archive, entry)
                }
            }
            return
        }
        when {
            entry.isDirectory -> openDir(entry.path)
            entry.format != null -> openArchive(entry)
            entry.kind == EntryKind.IMAGE -> _preview.value = entry.toFile()
            entry.kind == EntryKind.TEXT -> openText(entry.toFile())
            else -> openExternal(entry.toFile())
        }
    }

    fun openArchive(entry: FsEntry) {
        val format = entry.format ?: return
        val source = entry.toFile()
        if (source.canRead()) {
            openArchiveInternal(entry.name, source, format, null, source.parentFile)
            return
        }
        // A privileged path: copy it out of the shell process before any engine touches it.
        viewModelScope.launch {
            val readable = withContext(Dispatchers.IO) { ShizukuShell.localCopy(context, source) }
            if (readable == null) {
                message("Cannot read ${entry.name} — grant Shizuku access")
            } else {
                openArchiveInternal(entry.name, readable, format, null, source.parentFile)
            }
        }
    }

    private fun openArchiveInternal(
        displayName: String,
        file: File,
        format: ArchiveFormat,
        password: String?,
        sourceDir: File?
    ) {
        startTask("Opening $displayName", indeterminate = true) { task ->
            val nodes = try {
                withContext(Dispatchers.IO) {
                    ArchiveService.open(file, format, password, { d, c, t -> task.report(d, c, t) }, task.cancelled)
                }
            } catch (e: PasswordRequiredException) {
                pendingPasswordAction = { pw -> openArchiveInternal(displayName, file, format, pw, sourceDir) }
                _ui.update { it.copy(passwordPrompt = "Password for $displayName") }
                return@startTask
            }
            val archive = ArchiveState(file, displayName, format, password, nodes, "", sourceDir)
            _ui.update {
                it.copy(
                    archive = archive,
                    entries = archiveEntries(archive),
                    selected = emptySet(),
                    query = ""
                )
            }
        }
    }

    fun closeArchive() {
        _ui.update { it.copy(archive = null, selected = emptySet()) }
        load()
    }

    fun openArchivePath(path: String) {
        val archive = _ui.value.archive ?: return
        _ui.update { it.copy(archive = archive.copy(innerPath = path), selected = emptySet()) }
        load()
    }

    fun closePreview() {
        _preview.value = null
    }

    private fun previewArchiveEntry(archive: ArchiveState, entry: FsEntry) {
        val target = File(cacheDir("preview", archive.name), entry.name)
        startTask("Opening ${entry.name}", indeterminate = true) { _ ->
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ArchiveService.extractEntry(archive.file, archive.format, archive.password, entry.path, target)
                }.getOrDefault(false)
            }
            if (ok && target.exists()) _preview.value = target else message("Cannot extract ${entry.name}")
        }
    }

    private fun openArchiveEntryAsText(archive: ArchiveState, entry: FsEntry) {
        val target = File(cacheDir("opened", archive.name), entry.name)
        startTask("Opening ${entry.name}", indeterminate = true) { _ ->
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ArchiveService.extractEntry(archive.file, archive.format, archive.password, entry.path, target)
                }.getOrDefault(false)
            }
            if (ok && target.exists()) openText(target) else message("Cannot extract ${entry.name}")
        }
    }

    private fun openArchiveEntry(archive: ArchiveState, entry: FsEntry) {
        val target = File(cacheDir("opened", archive.name), entry.name)
        startTask("Extracting ${entry.name}", indeterminate = true) { _ ->
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    ArchiveService.extractEntry(archive.file, archive.format, archive.password, entry.path, target)
                }.getOrDefault(false)
            }
            if (ok && target.exists()) openExternal(target) else message("Cannot extract ${entry.name}")
        }
    }

    private fun cacheDir(kind: String, archiveName: String): File {
        val safe = archiveName.substringBeforeLast('.').ifEmpty { "archive" }.hashCode().toUInt().toString(16)
        return File(File(context.cacheDir, kind), safe).apply { mkdirs() }
    }

    /** Opens a local text file with OpenZ Teks when installed. */
    fun openText(file: File) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrNull()
        if (uri == null) {
            openExternal(file)
            return
        }
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "text/plain")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            setPackage("org.openz.text")
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            openExternal(file)
        }
    }

    fun openExternal(file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = mimeOf(file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            message("No app opens ${file.name}")
        }
    }

    // ------------------------------------------------------------------ incoming files (SAF, "open with")

    fun openUri(uri: Uri) {
        if (uri.scheme == "file") {
            uri.path?.let { dispatchFile(File(it)) }
            return
        }
        viewModelScope.launch {
            val dest = withContext(Dispatchers.IO) { copyUriToCache(uri) }
            if (dest == null) {
                message("Cannot read this file")
                return@launch
            }
            dispatchFile(dest)
        }
    }

    private fun dispatchFile(file: File) {
        val format = ArchiveFormat.detect(file.name)
        when {
            format != null -> openArchiveInternal(file.name, file, format, null, file.parentFile)
            EntryKind.of(file.name, false) == EntryKind.IMAGE -> _preview.value = file
            EntryKind.of(file.name, false) == EntryKind.TEXT -> openText(file)
            else -> openExternal(file)
        }
    }

    private fun copyUriToCache(uri: Uri): File? {
        val name = queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import.bin"
        val dir = File(context.cacheDir, "import").apply { mkdirs() }
        val target = File(dir, "${System.currentTimeMillis()}-$name")
        return runCatching {
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { src -> target.outputStream().use { src.copyTo(it) } }
            target.takeIf { it.length() > 0 }
        }.getOrNull()
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Saves the selected file to a SAF destination. */
    fun exportSelection(uri: Uri) {
        val file = _ui.value.selection.firstOrNull()?.toFile() ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        file.inputStream().use { it.copyTo(out) }
                    } ?: error("No output stream")
                }.isSuccess
            }
            message(if (ok) "Saved ${file.name}" else "Save failed")
        }
    }

    // ------------------------------------------------------------------ selection

    fun toggleSelect(name: String) {
        _ui.update {
            val sel = if (name in it.selected) it.selected - name else it.selected + name
            it.copy(selected = sel)
        }
    }

    fun selectAll() {
        _ui.update { state -> state.copy(selected = state.visibleEntries.map { it.name }.toSet()) }
    }

    fun clearSelection() {
        _ui.update { it.copy(selected = emptySet()) }
    }

    // ------------------------------------------------------------------ file actions

    fun newFolder(name: String) {
        val dir = File(_ui.value.dir)
        startTask("Creating folder", indeterminate = true) { _ ->
            val created = withContext(Dispatchers.IO) { FileOps.createDir(dir, name) }
            message("Folder ${created.name} created")
        }
    }

    fun rename(entry: FsEntry, newName: String) {
        startTask("Renaming", indeterminate = true) { _ ->
            withContext(Dispatchers.IO) { FileOps.rename(entry.toFile(), newName) }
            _ui.update { it.copy(selected = emptySet()) }
            message("Renamed to $newName")
        }
    }

    fun deleteSelection() {
        val state = _ui.value
        if (state.inArchive) {
            message("Entries inside an archive are read-only")
            return
        }
        val files = state.selection.map { it.toFile() }
        if (files.isEmpty()) return
        startTask("Deleting ${files.size} item(s)") { task ->
            val errors = withContext(Dispatchers.IO) {
                FileOps.delete(files, { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            _ui.update { it.copy(selected = emptySet()) }
            if (errors.isEmpty()) message("Deleted") else message("${errors.size} item(s) failed")
        }
    }

    fun copySelection(move: Boolean) {
        val state = _ui.value
        if (state.inArchive) {
            message("Entries inside an archive are read-only")
            return
        }
        val files = state.selection.map { it.toFile() }
        if (files.isEmpty()) return
        _ui.update {
            it.copy(clipboard = Clipboard(files, move, state.dir), selected = emptySet())
        }
        message(if (move) "Ready to move ${files.size} item(s)" else "Copied ${files.size} item(s)")
    }

    fun paste() {
        val state = _ui.value
        val clip = state.clipboard ?: return
        if (state.inArchive) {
            message("Cannot paste inside an archive")
            return
        }
        val dest = File(state.dir)
        startTask(if (clip.move) "Moving" else "Copying") { task ->
            val errors = withContext(Dispatchers.IO) {
                FileOps.copyOrMove(clip.files, dest, clip.move, { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            if (errors.isEmpty()) {
                _ui.update { it.copy(clipboard = if (clip.move) null else it.clipboard) }
                message(if (clip.move) "Moved" else "Copied")
            } else {
                message("${errors.size} item(s) failed")
            }
        }
    }

    fun clearClipboard() {
        _ui.update { it.copy(clipboard = null) }
    }

    // ------------------------------------------------------------------ settings

    fun toggleShowHidden() {
        applySettings(_ui.value.settings.copy(showHidden = !_ui.value.settings.showHidden), reload = true)
    }

    fun setSort(sortBy: SortBy, ascending: Boolean) {
        val settings = _ui.value.settings.copy(sortBy = sortBy, ascending = ascending)
        settings.write(prefs)
        // Re-sort the list already in memory instead of hitting the disk again.
        _ui.update {
            it.copy(settings = settings, entries = FileOps.order(it.entries, sortBy, ascending))
        }
    }

    fun setAmoled(amoled: Boolean) = applySettings(_ui.value.settings.copy(amoled = amoled), reload = false)

    fun setConfirmDelete(value: Boolean) = applySettings(_ui.value.settings.copy(confirmDelete = value), reload = false)

    fun setCompressionLevel(level: Int) = applySettings(_ui.value.settings.copy(compressionLevel = level), reload = false)

    private fun applySettings(settings: Settings, reload: Boolean) {
        if (_ui.value.settings == settings) return
        settings.write(prefs)
        _ui.update { it.copy(settings = settings) }
        if (reload) load()
    }

    fun setQuery(query: String) {
        _ui.update { it.copy(query = query) }
    }

    // ------------------------------------------------------------------ compress / extract

    fun compress(name: String, format: ArchiveFormat, password: String?, level: Int) {
        val state = _ui.value
        if (state.inArchive) {
            message("Cannot compress inside an archive")
            return
        }
        val dir = File(state.dir)
        val sources = state.selection.map { it.toFile() }.ifEmpty { listOf(dir) }
        val fileName = if (name.contains('.')) name else ArchiveFormat.suggestedName(format, name)
        val dest = File(dir, fileName)
        if (dest.exists()) {
            message("$fileName already exists")
            return
        }
        startTask("Compressing to $fileName") { task ->
            withContext(Dispatchers.IO) {
                ArchiveService.create(sources, dest, format, password, level,
                    { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            _ui.update { it.copy(selected = emptySet()) }
            message("Created $fileName")
        }
    }

    fun extractTo(destDir: File, password: String?) {
        val state = _ui.value
        val archiveState = state.archive
        val targets: List<File> = if (archiveState != null) {
            listOf(archiveState.file)
        } else {
            state.selection.filter { it.format != null }.map { it.toFile() }
        }
        if (targets.isEmpty()) {
            message("Select an archive first")
            return
        }
        startTask("Extracting") { task ->
            val errors = ArrayList<String>()
            for (archive in targets) {
                val format = ArchiveFormat.detect(archive.name) ?: continue
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        ArchiveService.extract(archive, format, password ?: archiveState?.password, destDir,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled)
                    }
                }
                result.onSuccess { errors += it }.onFailure { e ->
                    if (e is PasswordRequiredException) {
                        pendingPasswordAction = { pw -> extractTo(destDir, pw) }
                        _ui.update { it.copy(passwordPrompt = "Password for ${archive.name}") }
                        return@startTask
                    }
                    errors += "${archive.name}: ${e.message}"
                }
            }
            _ui.update { it.copy(selected = emptySet()) }
            message(if (errors.isEmpty()) "Extracted to ${destDir.absolutePath}" else "${errors.size} error(s)")
        }
    }

    fun extractHere(password: String? = null) {
        val state = _ui.value
        val archive = state.archive
        val dest = if (archive != null) {
            val base = archive.sourceDir ?: File("/")
            File(base, archive.name.substringBeforeLast('.', archive.name))
        } else {
            File(state.dir)
        }
        extractTo(dest, password)
    }

    fun submitPassword(password: String?) {
        val action = pendingPasswordAction
        pendingPasswordAction = null
        _ui.update { it.copy(passwordPrompt = null) }
        if (action != null && password != null) action(password)
    }

    // ------------------------------------------------------------------ shizuku

    fun refreshPrivilege() {
        val available = ShizukuShell.available()
        val granted = available && ShizukuShell.granted()
        if (_ui.value.shizukuAvailable != available || _ui.value.shizukuGranted != granted) {
            _ui.update { it.copy(shizukuAvailable = available, shizukuGranted = granted) }
        }
    }

    fun requestShizuku() {
        ShizukuShell.requestPermission()
    }

    // ------------------------------------------------------------------ extras

    fun storageRoots(): List<File> = FileOps.storageRoots(context, _ui.value.shizukuGranted)

    fun message(text: String) {
        _messages.tryEmit(text)
    }

    fun cancelTask() {
        currentTask?.cancelled?.set(true)
    }

    // ------------------------------------------------------------------ task plumbing

    private fun startTask(title: String, indeterminate: Boolean = false, block: suspend (Task) -> Unit) {
        if (currentTask != null) {
            message("Another operation is running")
            return
        }
        val task = Task(title)
        currentTask = task
        _progress.value = ProgressState(title = title, indeterminate = indeterminate)
        viewModelScope.launch {
            try {
                block(task)
            } catch (e: PasswordRequiredException) {
                message("Password required")
                _ui.update { it.copy(passwordPrompt = title) }
            } catch (e: Exception) {
                message(e.message ?: e.javaClass.simpleName)
            } finally {
                currentTask = null
                _progress.value = null
                load()
            }
        }
    }

    inner class Task(val title: String) {
        val cancelled = AtomicBoolean(false)
        fun report(detail: String, current: Int, total: Int) {
            _progress.value = ProgressState(
                title = title,
                detail = detail,
                current = current,
                total = total,
                indeterminate = total <= 0 || current < 0
            )
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun archiveEntries(archive: ArchiveState): List<FsEntry> {
        val prefix = archive.innerPath
        val dirs = LinkedHashMap<String, FsEntry>()
        val files = ArrayList<FsEntry>()
        for (node in archive.nodes) {
            val full = node.fullName.replace('\\', '/').trimStart('/')
            if (!full.startsWith(prefix)) continue
            val rel = full.substring(prefix.length)
            if (rel.isEmpty()) continue
            val parts = rel.split('/').filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            if (parts.size > 1) {
                val dirName = parts[0]
                dirs.getOrPut(dirName) { directoryEntry(prefix, dirName) }
            } else if (node.isDirectory || rel.endsWith("/")) {
                dirs.getOrPut(parts[0]) { directoryEntry(prefix, parts[0]) }
            } else {
                files += FsEntry(
                    name = parts[0],
                    path = prefix + parts[0],
                    isDirectory = false,
                    size = node.size,
                    modified = node.modified,
                    kind = EntryKind.of(parts[0], false),
                    packedSize = node.packedSize,
                    encrypted = node.encrypted
                )
            }
        }
        val collator = String.CASE_INSENSITIVE_ORDER
        return dirs.values.sortedWith(compareBy(collator) { it.name }) +
            files.sortedWith(compareBy(collator) { it.name })
    }

    private fun directoryEntry(prefix: String, name: String) = FsEntry(
        name = name,
        path = prefix + name + "/",
        isDirectory = true,
        size = 0,
        modified = 0,
        kind = EntryKind.FOLDER
    )

    private fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        val known = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return known ?: "*/*"
    }
}
