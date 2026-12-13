package org.openz.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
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
import org.openz.data.Settings
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

data class ArchiveState(
    val file: File,
    val format: ArchiveFormat,
    val password: String?,
    val nodes: List<ArchiveNode>,
    val innerPath: String = ""
) {
    val name: String get() = file.name
}

data class Clipboard(val files: List<File>, val move: Boolean, val sourceDir: String)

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

data class BrowserUiState(
    val dir: String,
    val entries: List<FsEntry> = emptyList(),
    val selected: Set<String> = emptySet(),
    val settings: Settings = Settings(),
    val archive: ArchiveState? = null,
    val loading: Boolean = false,
    val query: String = "",
    val clipboard: Clipboard? = null,
    val passwordPrompt: String? = null
) {
    val inArchive: Boolean get() = archive != null
    val visibleEntries: List<FsEntry>
        get() {
            val q = query.trim()
            if (q.isEmpty()) return entries
            return entries.filter { it.name.contains(q, ignoreCase = true) }
        }
    val selection: List<FsEntry> get() = entries.filter { it.name in selected }
    val level: String get() = archive?.format?.label ?: "Files"
}

class BrowserViewModel(app: Application) : AndroidViewModel(app) {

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

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val messages = _messages.asSharedFlow()

    private var currentTask: Task? = null
    private var pendingPasswordAction: ((String) -> Unit)? = null

    init {
        load()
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
        viewModelScope.launch {
            _ui.update { it.copy(loading = true) }
            val entries = withContext(Dispatchers.IO) {
                runCatching {
                    FileOps.list(dir, state.settings.showHidden, state.settings.sortBy, state.settings.ascending)
                }.getOrElse {
                    message("Cannot open ${dir.absolutePath}")
                    emptyList()
                }
            }
            _ui.update { it.copy(entries = entries, loading = false) }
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
                openArchiveEntry(archive, entry)
            }
            return
        }
        when {
            entry.isDirectory -> openDir(entry.path)
            entry.format != null -> openArchive(entry)
            else -> openExternal(entry.toFile())
        }
    }

    fun openArchive(entry: FsEntry) {
        val format = entry.format ?: return
        val file = entry.toFile()
        openArchiveInternal(entry, file, format, null)
    }

    private fun openArchiveInternal(entry: FsEntry, file: File, format: ArchiveFormat, password: String?) {
        startTask("Opening ${file.name}", indeterminate = true) { task ->
            val nodes = try {
                withContext(Dispatchers.IO) {
                    ArchiveService.open(file, format, password, { d, c, t -> task.report(d, c, t) }, task.cancelled)
                }
            } catch (e: PasswordRequiredException) {
                pendingPasswordAction = { pw -> openArchiveInternal(entry, file, format, pw) }
                _ui.update { it.copy(passwordPrompt = "Password for ${file.name}") }
                return@startTask
            }
            val archive = ArchiveState(file, format, password, nodes, "")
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

    private fun openArchiveEntry(archive: ArchiveState, entry: FsEntry) {
        val cacheDir = File(getApplication<Application>().cacheDir, "opened/${archive.file.nameWithoutExtension}")
        startTask("Extracting ${entry.name}", indeterminate = true) { task ->
            withContext(Dispatchers.IO) {
                ArchiveService.extract(archive.file, archive.format, archive.password, cacheDir,
                    { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            val target = File(cacheDir, entry.path)
            if (target.exists()) {
                openExternal(target)
            } else {
                message("Cannot extract ${entry.name}")
            }
        }
    }

    fun openExternal(file: File) {
        val context: Context = getApplication<Application>()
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

    fun toggleShowHidden() {
        val settings = _ui.value.settings.copy(showHidden = !_ui.value.settings.showHidden)
        applySettings(settings)
    }

    fun setSort(sortBy: SortBy, ascending: Boolean) {
        applySettings(_ui.value.settings.copy(sortBy = sortBy, ascending = ascending))
    }

    fun setAmoled(amoled: Boolean) = applySettings(_ui.value.settings.copy(amoled = amoled))

    fun setConfirmDelete(value: Boolean) = applySettings(_ui.value.settings.copy(confirmDelete = value))

    fun setCompressionLevel(level: Int) = applySettings(_ui.value.settings.copy(compressionLevel = level))

    private fun applySettings(settings: Settings) {
        settings.write(prefs)
        _ui.update { it.copy(settings = settings) }
        load()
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
        val targets: List<File> = if (state.inArchive) {
            listOf(state.archive!!.file)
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
                        ArchiveService.extract(archive, format, password ?: state.archive?.password, destDir,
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
        val dest = if (state.inArchive) {
            File(state.archive!!.file.parentFile ?: File("/"), state.archive!!.file.nameWithoutExtension)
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

    // ------------------------------------------------------------------ extras

    fun storageRoots(): List<File> = FileOps.storageRoots(getApplication<Application>())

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
                dirs.getOrPut(dirName) {
                    FsEntry(
                        name = dirName,
                        path = prefix + dirName + "/",
                        isDirectory = true,
                        size = 0,
                        modified = 0,
                        kind = EntryKind.FOLDER
                    )
                }
            } else if (node.isDirectory || rel.endsWith("/")) {
                dirs.getOrPut(parts[0]) {
                    FsEntry(
                        name = parts[0],
                        path = prefix + parts[0] + "/",
                        isDirectory = true,
                        size = 0,
                        modified = 0,
                        kind = EntryKind.FOLDER
                    )
                }
            } else {
                files += FsEntry(
                    name = parts[0],
                    path = prefix + parts[0],
                    isDirectory = false,
                    size = node.size,
                    modified = node.modified,
                    kind = EntryKind.FILE,
                    packedSize = node.packedSize,
                    encrypted = node.encrypted
                )
            }
        }
        val collator = String.CASE_INSENSITIVE_ORDER
        return dirs.values.sortedWith(compareBy(collator) { it.name }) +
            files.sortedWith(compareBy(collator) { it.name })
    }

    private fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        val known = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return known ?: "*/*"
    }
}
