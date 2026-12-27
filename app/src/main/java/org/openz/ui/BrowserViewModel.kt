package org.openz.ui

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageInstaller
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.os.FileObserver
import android.provider.OpenableColumns
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.openz.core.archive.ArchiveFormat
import org.openz.core.archive.ArchiveService
import org.openz.core.archive.PasswordRequiredException
import org.openz.core.archive.WrongPasswordException
import org.openz.core.fs.FileConflictAction
import org.openz.core.fs.FileOps
import org.openz.core.fs.ReadAccess
import org.openz.core.fs.SafStore
import org.openz.core.fs.SortBy
import org.openz.core.fs.WriteAccess
import org.openz.core.model.ArchiveNode
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.core.plugin.PluginInfo
import org.openz.core.plugin.PluginManager
import org.openz.core.priv.ShizukuShell
import org.openz.data.Settings
import org.openz.data.ThemeMode
import org.openz.data.ViewMode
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
    val sourceDir: File? = null,
    val sourceSafParentUri: String? = null,
    val sourceSafDocUri: String? = null,
    val sourceOriginalFile: File? = null
) {
    val name: String get() = displayName
}

@Immutable
data class ArchiveCopySource(
    val archiveFile: File,
    val archiveName: String,
    val format: ArchiveFormat,
    val password: String?,
    val innerBase: String,
    val entries: List<Pair<String, Boolean>>
)

data class Clipboard(
    val files: List<File>,
    val move: Boolean,
    val sourceDir: String,
    val safItems: List<Pair<String, Uri>> = emptyList(),
    val archiveSource: ArchiveCopySource? = null
) {
    val totalCount: Int get() = files.size + safItems.size + (archiveSource?.entries?.size ?: 0)
}

@Immutable
data class ConflictPromptState(
    val name: String,
    val isDirectory: Boolean = false,
    val allowApplyAll: Boolean = true,
    val allowSkip: Boolean = true
)

data class ConflictChoice(
    val action: FileConflictAction,
    val applyToAll: Boolean = false
)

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
data class PendingExtract(
    val archives: List<FsEntry> = emptyList(),
    val archiveSource: ArchiveCopySource? = null,
    val openArchiveFile: File? = null,
    val openArchiveName: String? = null,
    val openArchiveFormat: ArchiveFormat? = null,
    val openArchivePassword: String? = null
)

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
    val shizukuGranted: Boolean = false,
    val safStack: List<Pair<String, String>> = emptyList(),
    val fileConflictPrompt: ConflictPromptState? = null,
    val pendingExtract: PendingExtract? = null
) {
    val inArchive: Boolean get() = archive != null
    val inSaf: Boolean get() = safStack.isNotEmpty() && archive == null
    val inExtractPicker: Boolean get() = pendingExtract != null && archive == null
    val visibleEntries: List<FsEntry>
        get() {
            val q = query.trim()
            if (q.isEmpty()) return entries
            return entries.filter { it.name.contains(q, ignoreCase = true) }
        }
    val selection: List<FsEntry>
        get() = if (selected.isEmpty()) emptyList() else entries.filter { it.name in selected }
}

private const val MAX_TEXT_BYTES = 2 * 1024 * 1024

/** Content shown by the built-in text viewer. */
@Immutable
data class TextViewState(
    val file: File,
    val name: String,
    val content: String,
    val truncated: Boolean,
    /** Set when [file] is a cache copy of a protected file; saves are pushed back here. */
    val origin: File? = null,
    /** Set when [file] was extracted from a writable ZIP archive; saves update the archive. */
    val archiveEntry: Pair<ArchiveState, String>? = null,
    /** Set when [file] was opened from a SAF mount; saves write back to this URI. */
    val safUri: Uri? = null
)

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

    private val _textView = MutableStateFlow<TextViewState?>(null)
    val textView = _textView.asStateFlow()

    private val _editor = MutableStateFlow<File?>(null)
    val editor = _editor.asStateFlow()

    /** Original path when [editor] holds a cache copy of a protected file. */
    private var editorOrigin: File? = null
    /** Open ZIP archive + entry path when editing a file inside an archive. */
    private var editorArchiveTarget: Pair<ArchiveState, String>? = null
    /** SAF document URI when editing a file inside a SAF mount. */
    private var editorSafUri: Uri? = null

    private val _plugins = MutableStateFlow<List<PluginInfo>>(emptyList())
    val plugins = _plugins.asStateFlow()

    private val _storageVolumes = MutableStateFlow<List<FileOps.StorageVolumeInfo>>(emptyList())
    val storageVolumes = _storageVolumes.asStateFlow()

    private val _safMounts = MutableStateFlow(SafStore.loadMounts(prefs))
    val safMounts = _safMounts.asStateFlow()

    private val storageReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            refreshStorages()
            when (intent.action) {
                Intent.ACTION_MEDIA_MOUNTED, UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    viewModelScope.launch {
                        delay(800)
                        refreshStorages()
                        delay(1000)
                        refreshStorages()
                    }
                    if (intent.action == Intent.ACTION_MEDIA_MOUNTED) message("Storage mounted")
                }
                Intent.ACTION_MEDIA_UNMOUNTED, Intent.ACTION_MEDIA_REMOVED, Intent.ACTION_MEDIA_EJECT,
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    if (intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED) message("Storage removed")
                }
            }
        }
    }

    private val pluginCallback = object : PluginManager.Callback {
        override fun toast(message: String) {
            this@BrowserViewModel.message(message)
        }

        override fun openPath(path: String) {
            viewModelScope.launch { openFromPlugin(path) }
        }

        override fun cacheDir(): File =
            File(context.cacheDir, "plugin").apply { mkdirs() }
    }

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 32)
    val messages = _messages.asSharedFlow()

    private var currentTask: Task? = null
    private var pendingPasswordAction: ((String) -> Unit)? = null
    @Volatile
    private var pendingPasswordCachePath: String? = null
    @Volatile
    private var pendingPasswordOwnsCache: Boolean = false
    @Volatile
    private var pendingConflictDeferred: CompletableDeferred<ConflictChoice>? = null
    private var loadJob: Job? = null
    private val pendingCleanupFiles = java.util.Collections.synchronizedSet(HashSet<String>())
    @Volatile
    private var activeImportPath: String? = null
    private var dirObserver: FileObserver? = null
    private var observedDirPath: String? = null
    private var observerDebounceJob: Job? = null
    private var isAppForeground: Boolean = true

    init {
        ShizukuShell.install(context)
        if (_ui.value.settings.autoCleanCache) {
            val keep = activeCachePaths()
            viewModelScope.launch(Dispatchers.IO) {
                org.openz.core.fs.CacheCleaner.pruneOnStartup(context, keep)
            }
        }
        refreshPrivilege()
        refreshStorages()
        registerStorageReceiver()
        load()
        refreshPlugins(bindEnabled = false)
        // The Shizuku binder arrives asynchronously, usually a moment after the activity starts.
        runCatching {
            Shizuku.addBinderReceivedListener {
                refreshPrivilege()
                warmUpShell()
            }
        }
        // The shell process dies when Shizuku restarts, so drop the stale binder.
        runCatching {
            Shizuku.addBinderDeadListener {
                ShizukuShell.invalidate()
                refreshPrivilege()
            }
        }
        // Shizuku delivers the grant/deny result asynchronously.
        runCatching {
            Shizuku.addRequestPermissionResultListener { _, _ ->
                refreshPrivilege()
                warmUpShell()
            }
        }
        warmUpShell()
    }

    /**
     * Starts the Shizuku user service early. Its process takes seconds to boot the first time,
     * and doing it here means the first tap on `Android/data` does not wait for it.
     */
    private fun warmUpShell() {
        if (!_ui.value.shizukuGranted) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { ShizukuShell.warmUp(context) }
            load()
        }
    }

    // ------------------------------------------------------------------ loading

    fun refresh() = load(silent = false)

    private fun load(silent: Boolean = false) {
        updateDirObserver()
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            _ui.update { it.copy(entries = archiveEntries(archive), loading = false) }
            return
        }
        if (state.inSaf) {
            val currentUri = Uri.parse(state.safStack.last().second)
            val settings = state.settings
            loadJob?.cancel()
            loadJob = viewModelScope.launch {
                if (!silent) _ui.update { it.copy(loading = true) }
                try {
                    val entries = withContext(Dispatchers.IO) {
                        SafStore.list(context, currentUri, settings.showHidden, settings.sortBy, settings.ascending)
                    }
                    _ui.update { current ->
                        if (!current.inSaf || current.archive != null || current.safStack.lastOrNull()?.second != currentUri.toString()) {
                            current.copy(loading = false)
                        } else {
                            current.copy(entries = entries ?: emptyList(), loading = false)
                        }
                    }
                    if (entries != null && entries.isNotEmpty()) {
                        val missingDirCounts = entries.filter { it.isDirectory && it.childCount < 0 }
                        if (missingDirCounts.isNotEmpty()) {
                            coroutineScope {
                                launch(Dispatchers.IO) {
                                    val batch = HashMap<String, Int>()
                                    for (entry in missingDirCounts) {
                                        ensureActive()
                                        val count = SafStore.countChildren(context, Uri.parse(entry.path), settings.showHidden)
                                        if (count >= 0) {
                                            batch[entry.path] = count
                                        }
                                        if (batch.size >= 20) {
                                            val snapshot = HashMap(batch)
                                            batch.clear()
                                            _ui.update { current ->
                                                if (!current.inSaf || current.safStack.lastOrNull()?.second != currentUri.toString()) {
                                                    current
                                                } else {
                                                    current.copy(
                                                        entries = current.entries.map { item ->
                                                            val cnt = snapshot[item.path]
                                                            if (cnt != null) item.copy(childCount = cnt) else item
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (batch.isNotEmpty()) {
                                        _ui.update { current ->
                                            if (!current.inSaf || current.safStack.lastOrNull()?.second != currentUri.toString()) {
                                                current
                                            } else {
                                                current.copy(
                                                    entries = current.entries.map { item ->
                                                        val cnt = batch[item.path]
                                                        if (cnt != null) item.copy(childCount = cnt) else item
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } finally {
                    _ui.update { it.copy(loading = false) }
                }
            }
            return
        }
        val dir = File(state.dir)
        val settings = state.settings
        val privileged = state.shizukuGranted
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            if (!silent) _ui.update { it.copy(loading = true) }
            try {
                val entries = withContext(Dispatchers.IO) { listDir(dir, settings, privileged) }
                _ui.update { current ->
                    if (current.archive != null || current.inSaf || current.dir != dir.absolutePath) {
                        current.copy(loading = false)
                    } else {
                        current.copy(entries = entries ?: emptyList(), loading = false)
                    }
                }
            if (entries != null && entries.isNotEmpty()) {
                coroutineScope {
                    val missingDirCounts = entries.filter { it.isDirectory && it.childCount < 0 }
                    if (missingDirCounts.isNotEmpty()) {
                        launch(Dispatchers.IO) {
                            val useShell = privileged && (isProtected(dir) || dir.absolutePath.startsWith("/data") || !dir.canRead())
                            if (useShell) {
                                val counts = ShizukuShell.countChildren(dir)
                                if (!counts.isNullOrEmpty()) {
                                    _ui.update { current ->
                                        if (current.dir != dir.absolutePath || current.archive != null || current.inSaf) {
                                            current
                                        } else {
                                            current.copy(
                                                entries = current.entries.map { entry ->
                                                    if (entry.isDirectory && entry.childCount < 0) {
                                                        entry.copy(childCount = counts[entry.name] ?: 0)
                                                    } else {
                                                        entry
                                                    }
                                                }
                                            )
                                        }
                                    }
                                }
                            } else {
                                val batch = HashMap<String, Int>()
                                for (entry in missingDirCounts) {
                                    ensureActive()
                                    batch[entry.path] = File(entry.path).list()?.size ?: 0
                                    if (batch.size >= 60) {
                                        val snapshot = HashMap(batch)
                                        batch.clear()
                                        _ui.update { current ->
                                            if (current.dir != dir.absolutePath || current.archive != null || current.inSaf) {
                                                current
                                            } else {
                                                current.copy(
                                                    entries = current.entries.map { item ->
                                                        val cnt = snapshot[item.path]
                                                        if (cnt != null) item.copy(childCount = cnt) else item
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                                if (batch.isNotEmpty()) {
                                    _ui.update { current ->
                                        if (current.dir != dir.absolutePath || current.archive != null || current.inSaf) {
                                            current
                                        } else {
                                            current.copy(
                                                entries = current.entries.map { item ->
                                                    val cnt = batch[item.path]
                                                    if (cnt != null) item.copy(childCount = cnt) else item
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val probeArchives = entries.filter {
                        !it.isDirectory && it.format != null && !it.encrypted &&
                            ArchiveService.shouldProbeEncryption(it.name)
                    }
                    if (probeArchives.isNotEmpty()) {
                        launch(Dispatchers.IO) {
                            val encryptedPaths = HashSet<String>()
                            for (entry in probeArchives) {
                                ensureActive()
                                val fmt = entry.format ?: continue
                                if (ArchiveService.isEncrypted(File(entry.path), fmt)) {
                                    encryptedPaths += entry.path
                                    if (encryptedPaths.size >= 25) {
                                        val snapshot = HashSet(encryptedPaths)
                                        encryptedPaths.clear()
                                        _ui.update { current ->
                                            if (current.dir != dir.absolutePath || current.archive != null || current.inSaf) {
                                                current
                                            } else {
                                                current.copy(
                                                    entries = current.entries.map { item ->
                                                        if (item.path in snapshot) item.copy(encrypted = true) else item
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            if (encryptedPaths.isNotEmpty()) {
                                _ui.update { current ->
                                    if (current.dir != dir.absolutePath || current.archive != null || current.inSaf) {
                                        current
                                    } else {
                                        current.copy(
                                            entries = current.entries.map { item ->
                                                if (item.path in encryptedPaths) item.copy(encrypted = true) else item
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (entries == null) {
                message(
                    when {
                        ShizukuShell.available() && !ShizukuShell.granted() ->
                            "Android 11+ blocks this folder — grant Shizuku access"
                        ShizukuShell.granted() ->
                            "Shell cannot list ${dir.absolutePath}: ${ShizukuShell.lastError ?: "unknown error"}"
                        else ->
                            "Access denied — grant Shizuku to browse ${dir.absolutePath}"
                    }
                )
            }
            } finally {
                _ui.update { it.copy(loading = false) }
            }
        }
    }

    /**
     * Android 11+ hides `Android/data` and `Android/obb` from the app process but not from the
     * Shizuku shell, and it may even hand back entries the app cannot stat. So with a granted
     * shell the shell listing wins; app-private trees the shell cannot read fall through to the
     * normal listing.
     */
    private fun listDir(dir: File, settings: Settings, privileged: Boolean): List<FsEntry>? {
        if (privileged && (isProtected(dir) || dir.absolutePath.startsWith("/data"))) {
            ShizukuShell.list(context, dir, settings.showHidden, settings.sortBy, settings.ascending)
                ?.let { return it }
        }
        runCatching {
            FileOps.list(dir, settings.showHidden, settings.sortBy, settings.ascending)
        }.getOrNull()?.let { return it }
        if (privileged) {
            ShizukuShell.list(context, dir, settings.showHidden, settings.sortBy, settings.ascending)
                ?.let { return it }
        }
        return null
    }

    fun openDir(path: String) {
        _ui.update {
            it.copy(dir = path, selected = emptySet(), archive = null, safStack = emptyList(), query = "")
        }
        val dir = File(path)
        if (!_ui.value.shizukuGranted && isProtected(dir) && ShizukuShell.available()) {
            message("Android 11+ needs Shizuku to open ${dir.name}")
            ShizukuShell.requestPermission()
        }
        load()
    }

    fun addSafMount(uri: Uri) {
        viewModelScope.launch {
            val mount = withContext(Dispatchers.IO) { SafStore.addMount(context, prefs, uri) }
            _safMounts.value = SafStore.loadMounts(prefs)
            if (mount != null) openSafMount(mount) else message("Cannot mount folder")
        }
    }

    fun removeSafMount(uriString: String) {
        SafStore.removeMount(context, prefs, uriString)
        _safMounts.value = SafStore.loadMounts(prefs)
        if (_ui.value.safStack.firstOrNull()?.second == uriString) {
            openDir(FileOps.defaultDir().absolutePath)
        }
    }

    fun openSafMount(mount: SafStore.SafMount) {
        _ui.update {
            it.copy(selected = emptySet(), archive = null, safStack = listOf(mount.label to mount.uriString), query = "")
        }
        load()
    }

    /** `Android/data` and `Android/obb` are hidden from the app process on Android 11+. */
    private fun isProtected(dir: File): Boolean {
        val path = dir.absolutePath
        return path.contains("/Android/data") || path.contains("/Android/obb")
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
        if (state.inSaf) {
            if (state.safStack.size > 1) {
                _ui.update { it.copy(safStack = it.safStack.dropLast(1), selected = emptySet(), query = "") }
                load()
            } else {
                openDir(state.dir)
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
        if (state.inSaf) {
            if (entry.isDirectory) {
                _ui.update { it.copy(safStack = it.safStack + (entry.name to entry.path), selected = emptySet(), query = "") }
                load()
            } else {
                startTask("Opening ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                    val safUri = Uri.parse(entry.path)
                    val cached = copySafEntryToCache(entry, task)
                    if (task.cancelled.get()) return@startTask
                    if (cached == null) {
                        message("Cannot read ${entry.name}")
                        return@startTask
                    }
                    val kind = EntryKind.of(entry.name, false)
                    val format = entry.format ?: ArchiveFormat.detect(entry.name) ?: ArchiveFormat.detectByMagic(cached)
                    when {
                        kind == EntryKind.TEXT -> openText(cached, safUri = safUri)
                        format != null -> openArchiveInTask(
                            task = task,
                            displayName = entry.name,
                            file = cached,
                            format = format,
                            password = null,
                            sourceDir = File(_ui.value.dir),
                            sourceSafParentUri = state.safStack.lastOrNull()?.second,
                            sourceSafDocUri = entry.path
                        )
                        kind == EntryKind.IMAGE -> _preview.value = cached
                        else -> {
                            pendingCleanupFiles.add(cached.absolutePath)
                            openExternal(cached)
                        }
                    }
                }
            }
            return
        }
        when {
            entry.isDirectory -> openDir(entry.path)
            entry.format != null -> openArchive(entry)
            entry.kind == EntryKind.IMAGE -> withReadable(entry.toFile()) { _preview.value = it }
            entry.kind == EntryKind.TEXT -> openText(entry.toFile())
            else -> withReadable(entry.toFile()) { openExternal(it) }
        }
    }

    /**
     * Runs [action] with a readable local file. Files inside `Android/data`, `Android/obb` or
     * `/data` are copied out of the Shizuku shell first, because no engine and no other app can
     * open those paths directly.
     */
    private fun withReadable(file: File, action: (File) -> Unit) {
        if (file.canRead()) {
            action(file)
            return
        }
        viewModelScope.launch {
            val copy = withContext(Dispatchers.IO) { ShizukuShell.localCopy(context, file) }
            if (copy == null) {
                message("Cannot read ${file.name} — grant Shizuku access")
            } else {
                action(copy)
            }
        }
    }

    private fun isSafEntry(entry: FsEntry): Boolean = entry.path.startsWith("content://")

    private suspend fun copySafEntryToCache(entry: FsEntry, task: Task): File? =
        withContext(Dispatchers.IO) {
            val totalSize = entry.size
            SafStore.copyToCache(
                context = context,
                docUri = Uri.parse(entry.path),
                name = entry.name,
                onBytes = { copied ->
                    if (totalSize > 0L) {
                        val pct = ((copied * 100L) / totalSize).toInt().coerceIn(0, 100)
                        task.report(entry.name, pct, 100)
                    }
                },
                cancelled = task.cancelled
            )
        }

    fun openArchive(entry: FsEntry) {
        val format = entry.format ?: return
        if (isSafEntry(entry)) {
            val safParent = _ui.value.safStack.lastOrNull()?.second
            startTask("Opening ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                val cached = copySafEntryToCache(entry, task)
                if (task.cancelled.get()) return@startTask
                if (cached == null) {
                    message("Cannot read ${entry.name}")
                } else {
                    openArchiveInTask(
                        task = task,
                        displayName = entry.name,
                        file = cached,
                        format = format,
                        password = null,
                        sourceDir = File(_ui.value.dir),
                        sourceSafParentUri = safParent,
                        sourceSafDocUri = entry.path
                    )
                }
            }
            return
        }
        val source = entry.toFile()
        withReadable(source) { readable ->
            openArchiveInternal(
                displayName = entry.name,
                file = readable,
                format = format,
                password = null,
                sourceDir = source.parentFile,
                sourceOriginalFile = if (readable != source) source else null
            )
        }
    }

    private fun openArchiveInternal(
        displayName: String,
        file: File,
        format: ArchiveFormat,
        password: String?,
        sourceDir: File?,
        sourceSafParentUri: String? = null,
        sourceSafDocUri: String? = null,
        sourceOriginalFile: File? = null
    ) {
        startTask("Opening $displayName", indeterminate = true) { task ->
            openArchiveInTask(
                task = task,
                displayName = displayName,
                file = file,
                format = format,
                password = password,
                sourceDir = sourceDir,
                sourceSafParentUri = sourceSafParentUri,
                sourceSafDocUri = sourceSafDocUri,
                sourceOriginalFile = sourceOriginalFile
            )
        }
    }

    private suspend fun openArchiveInTask(
        task: Task,
        displayName: String,
        file: File,
        format: ArchiveFormat,
        password: String?,
        sourceDir: File?,
        sourceSafParentUri: String? = null,
        sourceSafDocUri: String? = null,
        sourceOriginalFile: File? = null
    ) {
        val usedPassword = password
        val nodes = try {
            withContext(Dispatchers.IO) {
                ArchiveService.open(file, format, password, { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
        } catch (e: Exception) {
            if (e !is PasswordRequiredException && e !is WrongPasswordException) throw e
            if (e is WrongPasswordException) message("Wrong password")
            pendingPasswordCachePath = file.absolutePath
            pendingPasswordOwnsCache = sourceSafDocUri != null || sourceOriginalFile != null
            pendingPasswordAction = { pw ->
                openArchiveInternal(
                    displayName = displayName,
                    file = file,
                    format = format,
                    password = pw,
                    sourceDir = sourceDir,
                    sourceSafParentUri = sourceSafParentUri,
                    sourceSafDocUri = sourceSafDocUri,
                    sourceOriginalFile = sourceOriginalFile
                )
            }
            val prompt = if (e is WrongPasswordException) {
                "Wrong password — try again for $displayName"
            } else {
                "Password for $displayName"
            }
            _ui.update { it.copy(passwordPrompt = prompt) }
            return
        }
        loadJob?.cancel()
        val archive = ArchiveState(
            file = file,
            displayName = displayName,
            format = format,
            password = usedPassword,
            nodes = nodes,
            innerPath = "",
            sourceDir = sourceDir,
            sourceSafParentUri = sourceSafParentUri,
            sourceSafDocUri = sourceSafDocUri,
            sourceOriginalFile = sourceOriginalFile
        )
        _ui.update {
            it.copy(
                archive = archive,
                entries = archiveEntries(archive),
                selected = emptySet(),
                query = ""
            )
        }
    }

    fun closeArchive() {
        _ui.update { it.copy(archive = null, selected = emptySet()) }
        if (_ui.value.settings.autoCleanCache) {
            viewModelScope.launch(Dispatchers.IO) {
                org.openz.core.fs.CacheCleaner.pruneOpenedAndTemp(context, activeCachePaths())
            }
        }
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

    private fun extractArchiveEntryWithPassword(
        archive: ArchiveState,
        entry: FsEntry,
        cacheKind: String,
        taskLabel: String,
        explicitPassword: String? = null,
        onReady: (File, ArchiveState) -> Unit
    ) {
        val pathKey = entry.path.hashCode().toUInt().toString(16)
        val target = File(File(cacheDir(cacheKind, archive.name), pathKey).apply { mkdirs() }, entry.name)
        startTask("$taskLabel ${entry.name}", indeterminate = true) { _ ->
            val usedPassword = explicitPassword ?: archive.password
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    target.delete()
                    ArchiveService.extractEntry(archive.file, archive.format, usedPassword, entry.path, target)
                }
            }
            val err = result.exceptionOrNull()
            if (err is PasswordRequiredException || err is WrongPasswordException) {
                if (err is WrongPasswordException) message("Wrong password")
                pendingPasswordCachePath = archive.file.absolutePath
                pendingPasswordOwnsCache = false
                pendingPasswordAction = { pw ->
                    extractArchiveEntryWithPassword(archive, entry, cacheKind, taskLabel, pw, onReady)
                }
                val prompt = if (err is WrongPasswordException) {
                    "Wrong password — try again for ${entry.name}"
                } else {
                    "Password for ${entry.name}"
                }
                _ui.update { it.copy(passwordPrompt = prompt) }
                return@startTask
            } else if (err != null) {
                message(err.message ?: "Cannot extract ${entry.name}")
                return@startTask
            }
            val ok = result.getOrDefault(false) && target.exists()
            if (ok) {
                val updatedArchive = if (usedPassword != null && usedPassword != archive.password) {
                    val next = archive.copy(password = usedPassword)
                    _ui.update { state ->
                        if (state.archive?.file == archive.file) state.copy(archive = next) else state
                    }
                    next
                } else {
                    archive
                }
                onReady(target, updatedArchive)
            } else {
                message("Cannot extract ${entry.name}")
            }
        }
    }

    private fun previewArchiveEntry(archive: ArchiveState, entry: FsEntry) {
        extractArchiveEntryWithPassword(archive, entry, "preview", "Opening") { target, _ ->
            _preview.value = target
        }
    }

    private fun openArchiveEntryAsText(archive: ArchiveState, entry: FsEntry) {
        extractArchiveEntryWithPassword(archive, entry, "opened", "Opening") { target, updatedArchive ->
            openText(target, if (updatedArchive.format == ArchiveFormat.ZIP) updatedArchive to entry.path else null)
        }
    }

    private fun openArchiveEntry(archive: ArchiveState, entry: FsEntry) {
        extractArchiveEntryWithPassword(archive, entry, "opened", "Extracting") { target, _ ->
            pendingCleanupFiles.add(target.absolutePath)
            openExternal(target)
        }
    }

    private fun cacheDir(kind: String, archiveName: String): File {
        val safe = archiveName.substringBeforeLast('.').ifEmpty { "archive" }.hashCode().toUInt().toString(16)
        return File(File(context.cacheDir, kind), safe).apply { mkdirs() }
    }

    /**
     * Opens a text file in the built-in viewer. The editor and external apps stay one tap away,
     * so viewing text never depends on another APK being installed.
     */
    fun openText(
        file: File,
        archiveEntry: Pair<ArchiveState, String>? = null,
        safUri: Uri? = null
    ) {
        withReadable(file) { readable ->
            viewModelScope.launch {
                val view = withContext(Dispatchers.IO) { readText(readable) }
                if (view == null) {
                    message("${readable.name} is not a text file")
                    openTextExternally(readable)
                } else {
                    _textView.value = view.copy(
                        origin = if (readable == file) null else file,
                        archiveEntry = archiveEntry,
                        safUri = safUri
                    )
                }
            }
        }
    }

    fun closeText() {
        _textView.value = null
    }

    /**
     * Opens a text entry from local storage, SAF, or an open archive.
     */
    fun openEntryAsText(entry: FsEntry) {
        if (entry.isDirectory) return
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            openArchiveEntryAsText(archive, entry)
            return
        }
        if (isSafEntry(entry) || state.inSaf) {
            startTask("Opening ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                val safUri = Uri.parse(entry.path)
                val cached = copySafEntryToCache(entry, task)
                if (task.cancelled.get()) return@startTask
                if (cached == null) {
                    message("Cannot read ${entry.name}")
                } else {
                    openText(cached, safUri = safUri)
                }
            }
            return
        }
        openText(entry.toFile())
    }

    /**
     * Opens the built-in editor for [entry]. [origin] is the real path when [file] is only a cache
     * copy, so a successful save can be written back through the shell.
     */
    fun editEntryAsText(entry: FsEntry) {
        if (entry.isDirectory) return
        if (_ui.value.inSaf) {
            viewModelScope.launch {
                val safUri = Uri.parse(entry.path)
                val cached = withContext(Dispatchers.IO) { SafStore.copyToCache(context, safUri, entry.name) }
                if (cached == null) {
                    message("Cannot read ${entry.name}")
                } else {
                    editText(cached, safUri = safUri)
                }
            }
            return
        }
        val file = entry.toFile()
        withReadable(file) { readable ->
            editText(readable, origin = if (readable == file) null else file)
        }
    }

    fun editText(
        file: File,
        origin: File? = null,
        archiveEntry: Pair<ArchiveState, String>? = null,
        safUri: Uri? = null
    ) {
        _textView.value = null
        editorOrigin = origin
        editorArchiveTarget = archiveEntry
        editorSafUri = safUri
        _editor.value = file
    }

    fun closeEditor() {
        _editor.value = null
        editorOrigin = null
        editorArchiveTarget = null
        editorSafUri = null
    }

    /** The editor saved [saved]; copy it over the original protected file or update the open ZIP. */
    fun editorSaved(saved: File) {
        val safUri = editorSafUri
        if (safUri != null) {
            viewModelScope.launch {
                val ok = withContext(Dispatchers.IO) { SafStore.writeFile(context, safUri, saved) }
                if (ok) {
                    load()
                    message("Saved ${saved.name}")
                } else {
                    message("Cannot write ${saved.name}")
                }
            }
            return
        }
        val archiveTarget = editorArchiveTarget
        if (archiveTarget != null) {
            val (archive, entryPath) = archiveTarget
            viewModelScope.launch {
                val outcome = withContext(Dispatchers.IO) {
                    val updated = runCatching {
                        ArchiveService.updateZipEntry(archive.file, entryPath, saved, archive.password)
                    }.isSuccess
                    if (!updated) return@withContext null
                    syncModifiedArchive(archive)
                }
                when (outcome) {
                    true -> {
                        reloadOpenArchive()
                        message("Updated ${saved.name} in ${archive.name}")
                    }
                    false -> {
                        reloadOpenArchive()
                        message("Updated locally, failed to sync ${archive.name}")
                    }
                    null -> message("Cannot update ${archive.name}")
                }
            }
            return
        }
        val origin = editorOrigin ?: return
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { FileOps.writeBackTo(saved, origin) }
            message(
                if (ok) "Saved ${origin.name}"
                else "Cannot write ${origin.name} — grant Shizuku access"
            )
        }
    }

    private suspend fun reloadOpenArchive() {
        val archive = _ui.value.archive ?: return
        val nodes = withContext(Dispatchers.IO) {
            runCatching {
                ArchiveService.open(archive.file, archive.format, archive.password, { _, _, _ -> }, AtomicBoolean(false))
            }.getOrNull()
        } ?: return
        val updated = archive.copy(nodes = nodes)
        _ui.update { it.copy(archive = updated, entries = archiveEntries(updated)) }
    }

    /** "Open with" from the built-in viewer: any editor the user has installed. */
    fun openTextExternally(file: File) {
        withReadable(file) { readable ->
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", readable)
            }.getOrNull()
            if (uri == null) {
                message("Cannot share ${readable.name}")
                return@withReadable
            }
            val mime = mimeOf(readable).let { if (it == "*/*") "text/plain" else it }
            val base = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(base, "Open with")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (startSafely(chooser)) return@withReadable
            message("No app opens ${readable.name}")
        }
    }

    private fun readText(file: File): TextViewState? {
        val buffer = ByteArray(MAX_TEXT_BYTES + 1)
        val read = runCatching {
            file.inputStream().use { input ->
                var off = 0
                while (off < buffer.size) {
                    val n = input.read(buffer, off, buffer.size - off)
                    if (n < 0) break
                    off += n
                }
                off
            }
        }.getOrNull() ?: return null
        // A NUL byte in the sample means binary data, not text.
        if (buffer.copyOf(minOf(read, 512)).any { it == 0.toByte() }) return null
        val truncated = read > MAX_TEXT_BYTES
        val bytes = buffer.copyOf(if (truncated) MAX_TEXT_BYTES else read)
        val offset = if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() &&
            bytes[2] == 0xBF.toByte()
        ) 3 else 0
        val content = String(bytes, offset, bytes.size - offset, Charsets.UTF_8)
        return TextViewState(file = file, name = file.name, content = content, truncated = truncated)
    }

    private fun startSafely(intent: Intent): Boolean =
        runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)

    fun openWithEntry(entry: FsEntry) {
        if (isSafEntry(entry)) {
            startTask("Opening ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                val cached = copySafEntryToCache(entry, task)
                if (task.cancelled.get()) return@startTask
                if (cached == null) {
                    message("Cannot read ${entry.name}")
                } else {
                    pendingCleanupFiles.add(cached.absolutePath)
                    openWithChooser(cached)
                }
            }
        } else {
            openWithChooser(entry.toFile())
        }
    }

    fun openWithChooser(file: File) {
        withReadable(file) { readable ->
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", readable)
            }.getOrNull()
            if (uri == null) {
                message("Cannot share ${readable.name}")
                return@withReadable
            }
            val mime = mimeOf(readable)
            val base = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(base, "Open with")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (!startSafely(chooser)) {
                message("No app opens ${readable.name}")
            }
        }
    }

    fun shareEntry(entry: FsEntry, chooserTitle: String = "Share") {
        if (entry.isDirectory) {
            message("Select a file to share")
            return
        }
        val archive = _ui.value.archive
        if (archive != null) {
            extractArchiveEntryWithPassword(archive, entry, "opened", "Preparing") { target, _ ->
                pendingCleanupFiles.add(target.absolutePath)
                launchShareFiles(listOf(target), chooserTitle)
            }
            return
        }
        shareEntries(listOf(entry), chooserTitle)
    }

    fun shareSelection(chooserTitle: String = "Share") {
        val state = _ui.value
        val filesOnly = state.selection.filterNot { it.isDirectory }
        if (filesOnly.isEmpty()) {
            message("Select a file to share")
            return
        }
        val archive = state.archive
        if (archive != null) {
            if (filesOnly.size > 1) {
                startTask("Preparing ${filesOnly.size} file(s)") { task ->
                    val outDir = File(cacheDir("opened", archive.name), "share-${System.nanoTime()}").apply { mkdirs() }
                    val extracted = withContext(Dispatchers.IO) {
                        val errs = runCatching {
                            ArchiveService.extractSelected(
                                archive.file,
                                archive.format,
                                archive.password,
                                archive.innerPath,
                                filesOnly.map { it.path to false },
                                outDir,
                                { d, c, t -> task.report(d, c, t) },
                                task.cancelled
                            )
                        }
                        if (errs.isFailure) {
                            outDir.deleteRecursively()
                            return@withContext emptyList<File>() to errs.exceptionOrNull()
                        }
                        outDir.walkTopDown().filter { it.isFile }.toList() to null
                    }
                    val err = extracted.second
                    if (err is PasswordRequiredException || err is WrongPasswordException) {
                        if (err is WrongPasswordException) message("Wrong password")
                        pendingPasswordCachePath = archive.file.absolutePath
                        pendingPasswordOwnsCache = false
                        pendingPasswordAction = { _ -> shareSelection(chooserTitle) }
                        _ui.update {
                            it.copy(
                                passwordPrompt = if (err is WrongPasswordException) {
                                    "Wrong password — try again for ${archive.name}"
                                } else {
                                    "Password for ${archive.name}"
                                }
                            )
                        }
                        return@startTask
                    }
                    if (err != null) {
                        message(err.message ?: "Cannot share files")
                        return@startTask
                    }
                    if (task.cancelled.get()) {
                        outDir.deleteRecursively()
                        return@startTask
                    }
                    if (extracted.first.isEmpty()) {
                        outDir.deleteRecursively()
                        message("Cannot share files")
                    } else {
                        extracted.first.forEach { pendingCleanupFiles.add(it.absolutePath) }
                        launchShareFiles(extracted.first, chooserTitle)
                    }
                }
            } else {
                shareEntry(filesOnly.first(), chooserTitle)
            }
            return
        }
        shareEntries(filesOnly, chooserTitle)
    }

    private fun shareEntries(entries: List<FsEntry>, chooserTitle: String) {
        val hasSaf = entries.any { isSafEntry(it) }
        val hasUnreadable = entries.any { !isSafEntry(it) && !it.toFile().canRead() }
        if (!hasSaf && !hasUnreadable) {
            launchShareFiles(entries.map { it.toFile() }, chooserTitle)
            return
        }
        startTask("Preparing ${entries.size} file(s)", indeterminate = true) { task ->
            val files = withContext(Dispatchers.IO) {
                entries.mapNotNull { entry ->
                    if (task.cancelled.get()) return@mapNotNull null
                    if (isSafEntry(entry)) {
                        copySafEntryToCache(entry, task)?.also { pendingCleanupFiles.add(it.absolutePath) }
                    } else {
                        val f = entry.toFile()
                        if (f.canRead()) f else ShizukuShell.localCopy(context, f)?.also {
                            pendingCleanupFiles.add(it.absolutePath)
                        }
                    }
                }
            }
            if (task.cancelled.get()) return@startTask
            if (files.isEmpty()) {
                message("Cannot share selected file(s)")
            } else {
                launchShareFiles(files, chooserTitle)
            }
        }
    }

    private fun launchShareFiles(files: List<File>, chooserTitle: String) {
        val uris = ArrayList<Uri>(files.size)
        val mimes = LinkedHashSet<String>()
        for (file in files) {
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }.getOrNull() ?: continue
            uris += uri
            mimes += mimeOf(file)
        }
        if (uris.isEmpty()) {
            message("Cannot share selected file(s)")
            return
        }
        val commonMime = if (mimes.size == 1) mimes.first() else "*/*"
        val base = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = commonMime
                putExtra(Intent.EXTRA_STREAM, uris.first())
                clipData = android.content.ClipData.newRawUri(files.first().name, uris.first())
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        } else {
            val clip = android.content.ClipData.newRawUri(files.first().name, uris.first())
            for (i in 1 until uris.size) {
                clip.addItem(android.content.ClipData.Item(uris[i]))
            }
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = commonMime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                clipData = clip
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        val chooser = Intent.createChooser(base, chooserTitle)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!startSafely(chooser)) {
            message("No app can handle sharing")
        }
    }

    // ------------------------------------------------------------------ incoming files (SAF, "open with")

    fun openUri(uri: Uri) {
        if (!_ui.value.settings.onboardingDone) {
            completeOnboarding()
        }
        loadJob?.cancel()
        if (uri.scheme == "file") {
            val path = uri.path ?: return
            val f = File(path)
            if (f.canRead()) {
                dispatchFile(f, f.name, sourceDir = f.parentFile ?: FileOps.defaultDir())
            } else {
                withReadable(f) { readable ->
                    dispatchFile(readable, f.name, sourceDir = f.parentFile ?: FileOps.defaultDir())
                }
            }
            return
        }
        startTask("Opening file", indeterminate = true) { task ->
            val displayName = withContext(Dispatchers.IO) {
                val raw = queryDisplayName(uri)
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "import.bin"
                if (raw.contains('.')) {
                    raw
                } else {
                    val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                    val ext = mime?.let { android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
                    if (!ext.isNullOrBlank()) "$raw.$ext" else raw
                }
            }
            val dest = withContext(Dispatchers.IO) {
                copyUriToCache(uri, displayName, task)
            }
            if (task.cancelled.get()) {
                dest?.delete()
                return@startTask
            }
            if (dest == null) {
                message("Cannot read $displayName")
                return@startTask
            }
            dispatchFileInTask(task, dest, displayName, sourceUri = uri)
        }
    }

    fun resolvePickUris(entries: List<FsEntry>, onReady: (List<Uri>) -> Unit) {
        val state = _ui.value
        val filesOnly = entries.filterNot { it.isDirectory }
        if (filesOnly.isEmpty()) return
        viewModelScope.launch {
            val uris = withContext(Dispatchers.IO) {
                filesOnly.mapNotNull { entry ->
                    if (state.inSaf) {
                        Uri.parse(entry.path)
                    } else {
                        val file = entry.toFile()
                        val readable = if (file.canRead()) file else ShizukuShell.localCopy(context, file)
                        if (readable != null) {
                            runCatching {
                                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", readable)
                            }.getOrNull()
                        } else {
                            null
                        }
                    }
                }
            }
            if (uris.isEmpty()) {
                message("Cannot read selected file(s)")
            } else {
                onReady(uris)
            }
        }
    }

    fun openSystemFiles() {
        val pm = context.packageManager
        val candidates = listOf(
            pm.getLaunchIntentForPackage("com.google.android.documentsui"),
            pm.getLaunchIntentForPackage("com.android.documentsui"),
            Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(
                    Uri.parse("content://com.android.externalstorage.documents/root/primary"),
                    "vnd.android.document/root"
                )
            },
            Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS)
        )
        for (intent in candidates) {
            if (intent == null) continue
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { context.startActivity(intent) }.isSuccess) return
        }
        message("Cannot open system Files app")
    }

    private fun openExternal(file: File) = openWithChooser(file)

    private fun dispatchFile(
        file: File,
        displayName: String = file.name,
        sourceUri: Uri? = null,
        sourceDir: File = FileOps.defaultDir()
    ) {
        val format = ArchiveFormat.detect(displayName) ?: ArchiveFormat.detectByMagic(file)
        when {
            format != null -> openArchiveInternal(displayName, file, format, null, sourceDir)
            EntryKind.of(displayName, false) == EntryKind.IMAGE -> _preview.value = file
            EntryKind.of(displayName, false) == EntryKind.TEXT -> openText(file, safUri = sourceUri)
            else -> openText(file, safUri = sourceUri)
        }
    }

    private suspend fun dispatchFileInTask(
        task: Task,
        file: File,
        displayName: String = file.name,
        sourceUri: Uri? = null,
        sourceDir: File = FileOps.defaultDir()
    ) {
        val format = ArchiveFormat.detect(displayName) ?: ArchiveFormat.detectByMagic(file)
        when {
            format != null -> openArchiveInTask(task, displayName, file, format, null, sourceDir)
            EntryKind.of(displayName, false) == EntryKind.IMAGE -> _preview.value = file
            EntryKind.of(displayName, false) == EntryKind.TEXT -> openText(file, safUri = sourceUri)
            else -> openText(file, safUri = sourceUri)
        }
    }

    private fun copyUriToCache(uri: Uri, rawName: String? = null, task: Task? = null): File? {
        val name = (rawName ?: queryDisplayName(uri) ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import.bin")
            .replace('/', '_')
            .replace('\\', '_')
        val dir = File(context.cacheDir, "import").apply { mkdirs() }
        val target = File(dir, "${System.currentTimeMillis()}-$name")
        activeImportPath = target.absolutePath
        return try {
            runCatching {
                val input = context.contentResolver.openInputStream(uri) ?: return null
                val buffer = ByteArray(FileOps.DEFAULT_BUFFER)
                var total = 0L
                var lastReported = 0L
                input.use { src ->
                    target.outputStream().use { dst ->
                        while (true) {
                            if (task?.cancelled?.get() == true) {
                                target.delete()
                                return null
                            }
                            val n = src.read(buffer)
                            if (n <= 0) break
                            dst.write(buffer, 0, n)
                            total += n
                            if (task != null && total - lastReported >= 256 * 1024L) {
                                lastReported = total
                                task.report(name, -1, 0)
                            }
                        }
                    }
                }
                target.takeIf { it.exists() }
            }.onFailure { target.delete() }.getOrNull()
        } finally {
            if (activeImportPath == target.absolutePath) {
                activeImportPath = null
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** Saves the selected file to a SAF destination. */
    fun exportSelection(uri: Uri) {
        val state = _ui.value
        val entry = state.selection.firstOrNull() ?: return
        if (entry.isDirectory) {
            message("Select a file to export")
            return
        }
        val archive = state.archive
        if (archive != null) {
            extractArchiveEntryWithPassword(archive, entry, "opened", "Exporting") { extracted, _ ->
                viewModelScope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            context.contentResolver.openOutputStream(uri)?.use { out ->
                                extracted.inputStream().use { it.copyTo(out, FileOps.DEFAULT_BUFFER) }
                            } ?: error("No output stream")
                        }.isSuccess
                    }
                    message(if (ok) "Saved ${entry.name}" else "Save failed")
                }
            }
            return
        }
        if (isSafEntry(entry) || state.inSaf) {
            viewModelScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        val input = context.contentResolver.openInputStream(Uri.parse(entry.path)) ?: error("No input stream")
                        val out = context.contentResolver.openOutputStream(uri) ?: error("No output stream")
                        input.use { src -> out.use { dst -> src.copyTo(dst, FileOps.DEFAULT_BUFFER) } }
                    }.isSuccess
                }
                message(if (ok) "Saved ${entry.name}" else "Save failed")
            }
            return
        }
        val file = entry.toFile()
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        ReadAccess.open(file).use { it.copyTo(out, FileOps.DEFAULT_BUFFER) }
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

    fun invertSelection(visibleNames: List<String>) {
        _ui.update { state -> state.copy(selected = visibleNames.filterNot { it in state.selected }.toSet()) }
    }

    fun clearSelection() {
        _ui.update { it.copy(selected = emptySet()) }
    }

    // ------------------------------------------------------------------ file actions

    fun newFolder(name: String) {
        val state = _ui.value
        if (state.inSaf) {
            val parentUri = Uri.parse(state.safStack.last().second)
            startTask("Creating folder", indeterminate = true) { _ ->
                val ok = withContext(Dispatchers.IO) { SafStore.createDir(context, parentUri, name) }
                message(if (ok) "Folder $name created" else "Cannot create folder")
            }
            return
        }
        val dir = File(state.dir)
        startTask("Creating folder", indeterminate = true) { _ ->
            val created = withContext(Dispatchers.IO) { FileOps.createDir(dir, name) }
            message("Folder ${created.name} created")
        }
    }

    private inner class ConflictSession(private val task: Task) {
        @Volatile
        private var applyAllAction: FileConflictAction? = null

        suspend fun prompt(
            name: String,
            isDirectory: Boolean = false,
            allowApplyAll: Boolean = true,
            allowSkip: Boolean = true
        ): FileConflictAction {
            if (task.cancelled.get()) return FileConflictAction.CANCEL
            if (allowApplyAll) {
                applyAllAction?.let { return it }
            }
            val deferred = CompletableDeferred<ConflictChoice>()
            pendingConflictDeferred = deferred
            _ui.update {
                it.copy(
                    fileConflictPrompt = ConflictPromptState(
                        name = name,
                        isDirectory = isDirectory,
                        allowApplyAll = allowApplyAll,
                        allowSkip = allowSkip
                    )
                )
            }
            if (task.cancelled.get()) {
                pendingConflictDeferred = null
                _ui.update { it.copy(fileConflictPrompt = null) }
                return FileConflictAction.CANCEL
            }
            val choice = try {
                deferred.await()
            } finally {
                if (pendingConflictDeferred === deferred) {
                    pendingConflictDeferred = null
                }
                _ui.update { it.copy(fileConflictPrompt = null) }
            }
            if (choice.action == FileConflictAction.CANCEL) {
                task.cancelled.set(true)
            } else if (choice.applyToAll && allowApplyAll) {
                applyAllAction = choice.action
            }
            return choice.action
        }

        fun resolveBlocking(name: String, isDirectory: Boolean): FileConflictAction =
            runBlocking { prompt(name, isDirectory = isDirectory, allowApplyAll = true, allowSkip = true) }
    }

    fun newFile(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed.contains('/')) {
            message("Invalid file name")
            return
        }
        val state = _ui.value
        if (state.inSaf) {
            val parentUri = Uri.parse(state.safStack.last().second)
            startTask("Creating file", indeterminate = true) { task ->
                val conflict = ConflictSession(task)
                val existing = withContext(Dispatchers.IO) { SafStore.findChildInfo(context, parentUri, trimmed) }
                val created = if (existing != null) {
                    when (conflict.prompt(trimmed, isDirectory = existing.isDirectory, allowApplyAll = false, allowSkip = false)) {
                        FileConflictAction.CANCEL -> {
                            message("Cancelled")
                            return@startTask
                        }
                        FileConflictAction.OVERWRITE -> withContext(Dispatchers.IO) {
                            SafStore.createFile(context, parentUri, trimmed, overwrite = true)
                        }
                        FileConflictAction.KEEP_BOTH -> withContext(Dispatchers.IO) {
                            val unique = FileOps.uniqueName(SafStore.existingNames(context, parentUri), trimmed)
                            SafStore.createFile(context, parentUri, unique, overwrite = false)
                        }
                        FileConflictAction.SKIP -> return@startTask
                    }
                } else {
                    withContext(Dispatchers.IO) { SafStore.createFile(context, parentUri, trimmed) }
                }
                message(if (created != null) "File $created created" else "Cannot create file")
            }
            return
        }
        val dir = File(state.dir)
        startTask("Creating file", indeterminate = true) { task ->
            val conflict = ConflictSession(task)
            val target = File(dir, trimmed)
            val exists = withContext(Dispatchers.IO) { WriteAccess.exists(target) }
            val created = if (exists) {
                val isDir = withContext(Dispatchers.IO) { ReadAccess.isDirectory(target) }
                when (conflict.prompt(trimmed, isDirectory = isDir, allowApplyAll = false, allowSkip = false)) {
                    FileConflictAction.CANCEL -> {
                        message("Cancelled")
                        return@startTask
                    }
                    FileConflictAction.OVERWRITE -> withContext(Dispatchers.IO) {
                        if (isDir) WriteAccess.deleteRecursively(target)
                        FileOps.createFile(dir, trimmed, overwrite = true)
                    }
                    FileConflictAction.KEEP_BOTH -> withContext(Dispatchers.IO) {
                        val unique = FileOps.uniqueChild(dir, trimmed)
                        FileOps.createFile(dir, unique.name, overwrite = false)
                    }
                    FileConflictAction.SKIP -> return@startTask
                }
            } else {
                withContext(Dispatchers.IO) { FileOps.createFile(dir, trimmed) }
            }
            message("File ${created.name} created")
        }
    }

    fun resolveFileConflict(action: FileConflictAction, applyToAll: Boolean = false) {
        val deferred = pendingConflictDeferred
        _ui.update { it.copy(fileConflictPrompt = null) }
        deferred?.complete(ConflictChoice(action, applyToAll))
    }

    fun rename(entry: FsEntry, newName: String) {
        if (_ui.value.inSaf) {
            startTask("Renaming", indeterminate = true) { _ ->
                val ok = withContext(Dispatchers.IO) { SafStore.rename(context, Uri.parse(entry.path), newName) }
                _ui.update { it.copy(selected = emptySet()) }
                message(if (ok) "Renamed to $newName" else "Rename failed")
            }
            return
        }
        startTask("Renaming", indeterminate = true) { _ ->
            withContext(Dispatchers.IO) { FileOps.rename(entry.toFile(), newName) }
            _ui.update { it.copy(selected = emptySet()) }
            message("Renamed to $newName")
        }
    }

    fun deleteSelection() {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (archive.format != ArchiveFormat.ZIP) {
                message("Only ZIP archives can be modified")
                return
            }
            val paths = state.selection.map { it.path }
            if (paths.isEmpty()) return
            startTask("Deleting ${paths.size} item(s)", indeterminate = true) { _ ->
                val synced = withContext(Dispatchers.IO) {
                    ArchiveService.deleteZipEntries(archive.file, paths, archive.password)
                    syncModifiedArchive(archive)
                }
                _ui.update { it.copy(selected = emptySet()) }
                reloadOpenArchive()
                message(if (synced) "Deleted from ${archive.name}" else "Deleted locally, failed to sync ${archive.name}")
            }
            return
        }
        if (state.inSaf) {
            val items = state.selection
            if (items.isEmpty()) return
            val parentUri = state.safStack.lastOrNull()?.second?.let(Uri::parse)
            startTask("Deleting ${items.size} item(s)") { task ->
                var failed = 0
                withContext(Dispatchers.IO) {
                    items.forEachIndexed { idx, item ->
                        if (task.cancelled.get()) return@forEachIndexed
                        task.report(item.name, idx + 1, items.size)
                        if (!SafStore.delete(context, Uri.parse(item.path), parentUri)) failed++
                    }
                }
                _ui.update { it.copy(selected = emptySet()) }
                message(
                    when {
                        task.cancelled.get() -> "Cancelled"
                        failed == 0 -> "Deleted"
                        else -> "$failed item(s) failed"
                    }
                )
            }
            return
        }
        val files = state.selection.map { it.toFile() }
        if (files.isEmpty()) return
        startTask("Deleting ${files.size} item(s)") { task ->
            val errors = withContext(Dispatchers.IO) {
                FileOps.delete(files, { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            _ui.update { it.copy(selected = emptySet()) }
            message(
                when {
                    task.cancelled.get() -> "Cancelled"
                    errors.isEmpty() -> "Deleted"
                    else -> "${errors.size} item(s) failed"
                }
            )
        }
    }

    fun copySelection(move: Boolean) {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (move) {
                message("Entries inside an archive can only be copied")
                return
            }
            val sel = state.selection.map { it.path to it.isDirectory }
            if (sel.isEmpty()) return
            val src = ArchiveCopySource(
                archiveFile = archive.file,
                archiveName = archive.name,
                format = archive.format,
                password = archive.password,
                innerBase = archive.innerPath,
                entries = sel
            )
            _ui.update {
                it.copy(
                    clipboard = Clipboard(emptyList(), false, archive.file.absolutePath, archiveSource = src),
                    selected = emptySet()
                )
            }
            message("Copied ${sel.size} item(s) from ${archive.name}")
            return
        }
        if (state.inSaf) {
            val safItems = state.selection.map { it.name to Uri.parse(it.path) }
            if (safItems.isEmpty()) return
            _ui.update {
                it.copy(
                    clipboard = Clipboard(emptyList(), move, state.safStack.last().second, safItems),
                    selected = emptySet()
                )
            }
            message(if (move) "Ready to move ${safItems.size} item(s)" else "Copied ${safItems.size} item(s)")
            return
        }
        val files = state.selection.map { it.toFile() }
        if (files.isEmpty()) return
        _ui.update {
            it.copy(clipboard = Clipboard(files, move, state.dir), selected = emptySet())
        }
        message(if (move) "Ready to move ${files.size} item(s)" else "Copied ${files.size} item(s)")
    }

    fun paste(passwordOverride: String? = null) {
        val state = _ui.value
        val clip = state.clipboard ?: return
        if (state.inArchive) {
            message("Cannot paste inside an archive")
            return
        }
        val archSrc = clip.archiveSource
        if (archSrc != null) {
            val usePw = passwordOverride ?: archSrc.password
            if (state.inSaf) {
                val destUri = Uri.parse(state.safStack.last().second)
                startTask("Copying from ${archSrc.archiveName}") { task ->
                    val conflict = ConflictSession(task)
                    val tempDir = File(context.cacheDir, "archcopy/${System.nanoTime()}").apply { mkdirs() }
                    try {
                        val extractErr = withContext(Dispatchers.IO) {
                            runCatching {
                                ArchiveService.extractSelected(
                                    archSrc.archiveFile, archSrc.format, usePw,
                                    archSrc.innerBase, archSrc.entries, tempDir,
                                    { d, c, t -> task.report(d, c, t) }, task.cancelled
                                )
                            }
                        }
                        val err = extractErr.exceptionOrNull()
                        if (err is PasswordRequiredException || err is WrongPasswordException) {
                            if (err is WrongPasswordException) message("Wrong password")
                            pendingPasswordCachePath = archSrc.archiveFile.absolutePath
                            pendingPasswordOwnsCache = false
                            pendingPasswordAction = { pw -> paste(pw) }
                            val prompt = if (err is WrongPasswordException) {
                                "Wrong password — try again for ${archSrc.archiveName}"
                            } else {
                                "Password for ${archSrc.archiveName}"
                            }
                            _ui.update { it.copy(passwordPrompt = prompt) }
                            return@startTask
                        }
                        val errors = ArrayList<String>(extractErr.getOrDefault(emptyList()))
                        if (err != null) errors += (err.message ?: "Extract failed")
                        if (errors.isEmpty() && !task.cancelled.get()) {
                            withContext(Dispatchers.IO) {
                                tempDir.listFiles()?.forEach { child ->
                                    if (!task.cancelled.get()) {
                                        val res = SafStore.copyLocalToSaf(
                                            context, child, destUri,
                                            { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                            onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                                        )
                                        errors += res.errors
                                    }
                                }
                            }
                        }
                        when {
                            task.cancelled.get() -> message("Cancelled")
                            errors.isEmpty() -> {
                                _ui.update { it.copy(clipboard = null) }
                                message("Copied")
                            }
                            else -> message("${errors.size} item(s) failed")
                        }
                    } finally {
                        tempDir.deleteRecursively()
                    }
                }
            } else {
                val dest = File(state.dir)
                startTask("Copying from ${archSrc.archiveName}") { task ->
                    val conflict = ConflictSession(task)
                    val extractErr = withContext(Dispatchers.IO) {
                        runCatching {
                            ArchiveService.extractSelected(
                                archSrc.archiveFile, archSrc.format, usePw,
                                archSrc.innerBase, archSrc.entries, dest,
                                { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                            )
                        }
                    }
                    val err = extractErr.exceptionOrNull()
                    if (err is PasswordRequiredException || err is WrongPasswordException) {
                        if (err is WrongPasswordException) message("Wrong password")
                        pendingPasswordCachePath = archSrc.archiveFile.absolutePath
                        pendingPasswordOwnsCache = false
                        pendingPasswordAction = { pw -> paste(pw) }
                        val prompt = if (err is WrongPasswordException) {
                            "Wrong password — try again for ${archSrc.archiveName}"
                        } else {
                            "Password for ${archSrc.archiveName}"
                        }
                        _ui.update { it.copy(passwordPrompt = prompt) }
                        return@startTask
                    }
                    val errors = extractErr.getOrNull()
                    when {
                        task.cancelled.get() -> message("Cancelled")
                        errors == null -> message(err?.message ?: "Copy failed")
                        errors.isEmpty() -> {
                            _ui.update { it.copy(clipboard = null) }
                            message("Copied")
                        }
                        else -> message("${errors.size} item(s) failed")
                    }
                }
            }
            return
        }
        val srcSafParentUri = clip.sourceDir.takeIf { it.startsWith("content://") }?.let(Uri::parse)
        if (state.inSaf) {
            val destUriStr = state.safStack.last().second
            val destUri = Uri.parse(destUriStr)
            startTask(if (clip.move) "Moving" else "Copying") { task ->
                val conflict = ConflictSession(task)
                val errors = ArrayList<String>()
                withContext(Dispatchers.IO) {
                    for ((name, srcUri) in clip.safItems) {
                        if (task.cancelled.get()) break
                        if (clip.move && clip.sourceDir == destUriStr) continue
                        val res = SafStore.copySafToSaf(
                            context, srcUri, name, destUri,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled,
                            onConflict = { n, isDir -> conflict.resolveBlocking(n, isDir) }
                        )
                        errors += res.errors
                        if (clip.move && !task.cancelled.get() && !res.skipped && res.errors.isEmpty()) {
                            if (!SafStore.delete(context, srcUri, srcSafParentUri)) errors += name
                        }
                    }
                    for (src in clip.files) {
                        if (task.cancelled.get()) break
                        val res = SafStore.copyLocalToSaf(
                            context, src, destUri,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled,
                            onConflict = { n, isDir -> conflict.resolveBlocking(n, isDir) }
                        )
                        errors += res.errors
                        if (clip.move && !task.cancelled.get() && !res.skipped && res.errors.isEmpty()) {
                            if (!WriteAccess.deleteRecursively(src)) errors += src.name
                        }
                    }
                }
                when {
                    task.cancelled.get() -> message("Cancelled")
                    errors.isEmpty() -> {
                        _ui.update { it.copy(clipboard = null) }
                        message(if (clip.move) "Moved" else "Copied")
                    }
                    else -> message("${errors.size} item(s) failed")
                }
            }
            return
        }
        val dest = File(state.dir)
        startTask(if (clip.move) "Moving" else "Copying") { task ->
            val conflict = ConflictSession(task)
            val errors = ArrayList<String>()
            withContext(Dispatchers.IO) {
                if (clip.files.isNotEmpty()) {
                    errors += FileOps.copyOrMove(
                        clip.files, dest, clip.move,
                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                        onConflict = { n, isDir -> conflict.resolveBlocking(n, isDir) }
                    )
                }
                for ((name, srcUri) in clip.safItems) {
                    if (task.cancelled.get()) break
                    val res = SafStore.copySafToLocal(
                        context, srcUri, name, dest,
                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                        onConflict = { n, isDir -> conflict.resolveBlocking(n, isDir) }
                    )
                    errors += res.errors
                    if (clip.move && !task.cancelled.get() && !res.skipped && res.errors.isEmpty()) {
                        if (!SafStore.delete(context, srcUri, srcSafParentUri)) errors += name
                    }
                }
            }
            when {
                task.cancelled.get() -> message("Cancelled")
                errors.isEmpty() -> {
                    _ui.update { it.copy(clipboard = null) }
                    message(if (clip.move) "Moved" else "Copied")
                }
                else -> message("${errors.size} item(s) failed")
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

    fun setAmoled(amoled: Boolean) = setThemeMode(if (amoled) ThemeMode.AMOLED else ThemeMode.DARK)

    fun setThemeMode(mode: ThemeMode) = applySettings(
        _ui.value.settings.copy(themeMode = mode, amoled = mode == ThemeMode.AMOLED),
        reload = false
    )

    fun completeOnboarding() {
        applySettings(_ui.value.settings.copy(onboardingDone = true), reload = false)
    }

    fun addSavedPassword(pw: String) {
        if (pw.isEmpty()) return
        val updated = _ui.value.settings.savedPasswords + pw
        applySettings(_ui.value.settings.copy(savedPasswords = updated), reload = false)
    }

    fun setAutoCleanCache(enabled: Boolean) {
        applySettings(_ui.value.settings.copy(autoCleanCache = enabled), reload = false)
        if (enabled) {
            viewModelScope.launch(Dispatchers.IO) {
                org.openz.core.fs.CacheCleaner.pruneOpenedAndTemp(context, activeCachePaths())
            }
        }
    }

    fun onAppPaused() {
        isAppForeground = false
        stopDirObserver()
    }

    fun onAppResumed() {
        isAppForeground = true
        if (_ui.value.settings.autoCleanCache &&
            currentTask == null &&
            _ui.value.passwordPrompt == null &&
            _ui.value.fileConflictPrompt == null &&
            _ui.value.pendingExtract == null
        ) {
            val pending = synchronized(pendingCleanupFiles) {
                if (pendingCleanupFiles.isEmpty()) emptyList()
                else pendingCleanupFiles.toList().also { pendingCleanupFiles.clear() }
            }
            val keep = activeCachePaths()
            viewModelScope.launch(Dispatchers.IO) {
                for (path in pending) {
                    if (path !in keep) {
                        runCatching { File(path).delete() }
                    }
                }
                org.openz.core.fs.CacheCleaner.pruneOpenedAndTemp(context, keep)
            }
        }
        updateDirObserver()
        if (!_ui.value.inArchive && currentTask == null) {
            load(silent = true)
        }
    }

    private fun stopDirObserver() {
        observerDebounceJob?.cancel()
        observerDebounceJob = null
        runCatching { dirObserver?.stopWatching() }
        dirObserver = null
        observedDirPath = null
    }

    private fun updateDirObserver() {
        val state = _ui.value
        if (!isAppForeground || state.inArchive || state.inSaf) {
            stopDirObserver()
            return
        }
        val dir = File(state.dir)
        val path = dir.absolutePath
        if (observedDirPath == path && dirObserver != null) return
        stopDirObserver()
        if (!dir.isDirectory || !dir.canRead()) return
        val mask = FileObserver.CREATE or
            FileObserver.DELETE or
            FileObserver.MOVED_FROM or
            FileObserver.MOVED_TO or
            FileObserver.CLOSE_WRITE
        val onFsEvent: () -> Unit = {
            if (isAppForeground && currentTask == null) {
                observerDebounceJob?.cancel()
                observerDebounceJob = viewModelScope.launch {
                    delay(350L)
                    val cur = _ui.value
                    if (isAppForeground && currentTask == null && !cur.inArchive && !cur.inSaf && cur.dir == path) {
                        load(silent = true)
                    }
                }
            }
        }
        val observer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            object : FileObserver(dir, mask) {
                override fun onEvent(event: Int, child: String?) {
                    onFsEvent()
                }
            }
        } else {
            @Suppress("DEPRECATION")
            object : FileObserver(path, mask) {
                override fun onEvent(event: Int, child: String?) {
                    onFsEvent()
                }
            }
        }
        runCatching {
            observer.startWatching()
            dirObserver = observer
            observedDirPath = path
        }
    }

    private fun activeCachePaths(): Set<String> {
        val paths = HashSet<String>()
        _ui.value.archive?.file?.absolutePath?.let(paths::add)
        _textView.value?.file?.absolutePath?.let(paths::add)
        _editor.value?.absolutePath?.let(paths::add)
        _preview.value?.absolutePath?.let(paths::add)
        _ui.value.clipboard?.archiveSource?.archiveFile?.absolutePath?.let(paths::add)
        _ui.value.pendingExtract?.archiveSource?.archiveFile?.absolutePath?.let(paths::add)
        _ui.value.pendingExtract?.openArchiveFile?.absolutePath?.let(paths::add)
        activeImportPath?.let(paths::add)
        pendingPasswordCachePath?.let(paths::add)
        return paths
    }

    fun clearCache() {
        viewModelScope.launch {
            val freed = withContext(Dispatchers.IO) { org.openz.core.fs.CacheCleaner.clearAll(context) }
            message("Cleared ${FileOps.humanSize(freed)} cache")
        }
    }

    fun clearSavedPasswords() {
        applySettings(_ui.value.settings.copy(savedPasswords = emptySet()), reload = false)
    }

    private suspend fun syncModifiedArchive(archive: ArchiveState): Boolean = withContext(Dispatchers.IO) {
        val safDocStr = archive.sourceSafDocUri
        if (safDocStr != null) {
            val docUri = Uri.parse(safDocStr)
            val parentUri = archive.sourceSafParentUri?.let(Uri::parse)
            return@withContext if (parentUri != null) {
                SafStore.overwriteStream(context, parentUri, docUri, archive.displayName) { out ->
                    archive.file.inputStream().use { it.copyTo(out, FileOps.DEFAULT_BUFFER) }
                    true
                }
            } else {
                SafStore.writeFile(context, docUri, archive.file)
            }
        }
        val original = archive.sourceOriginalFile
        if (original != null) {
            return@withContext WriteAccess.copyOver(archive.file, original)
        }
        true
    }

    fun addFileToOpenArchive(uri: Uri) {
        val archive = _ui.value.archive ?: return
        if (archive.format != ArchiveFormat.ZIP) {
            message("Only ZIP archives can be modified")
            return
        }
        startTask("Adding to ${archive.name}", indeterminate = true) { _ ->
            val cached = withContext(Dispatchers.IO) { copyUriToCache(uri) }
            if (cached == null) {
                message("Cannot read file")
                return@startTask
            }
            val displayName = cached.name.substringAfter('-', cached.name)
            val entryPath = archive.innerPath + displayName
            val synced = withContext(Dispatchers.IO) {
                try {
                    ArchiveService.addFileToZip(
                        archive.file,
                        cached,
                        entryPath,
                        archive.password,
                        _ui.value.settings.compressionLevel
                    )
                } finally {
                    cached.delete()
                }
                syncModifiedArchive(archive)
            }
            reloadOpenArchive()
            message(if (synced) "Added $displayName" else "Added locally, failed to sync ${archive.name}")
        }
    }

    fun setConfirmDelete(value: Boolean) = applySettings(_ui.value.settings.copy(confirmDelete = value), reload = false)

    fun setCompressionLevel(level: Int) = applySettings(_ui.value.settings.copy(compressionLevel = level), reload = false)

    fun setViewMode(mode: ViewMode) = applySettings(_ui.value.settings.copy(viewMode = mode), reload = false)

    fun setLanguage(code: String) = applySettings(_ui.value.settings.copy(language = code), reload = false)

    fun toggleFavorite(path: String) {
        val current = _ui.value.settings.favorites
        val updated = if (path in current) current - path else current + path
        applySettings(_ui.value.settings.copy(favorites = updated), reload = false)
        message(if (path in updated) "Added to favorites" else "Removed from favorites")
    }

    fun removeFavorite(path: String) {
        val current = _ui.value.settings.favorites
        if (path in current) {
            applySettings(_ui.value.settings.copy(favorites = current - path), reload = false)
        }
    }

    fun copySingle(entry: FsEntry, move: Boolean) {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (move) {
                message("Entries inside an archive can only be copied")
                return
            }
            val src = ArchiveCopySource(
                archiveFile = archive.file,
                archiveName = archive.name,
                format = archive.format,
                password = archive.password,
                innerBase = archive.innerPath,
                entries = listOf(entry.path to entry.isDirectory)
            )
            _ui.update {
                it.copy(clipboard = Clipboard(emptyList(), false, archive.file.absolutePath, archiveSource = src))
            }
            message("Copied ${entry.name} from ${archive.name}")
            return
        }
        if (isSafEntry(entry) || state.inSaf) {
            val sourceDir = state.safStack.lastOrNull()?.second ?: ""
            _ui.update {
                it.copy(clipboard = Clipboard(emptyList(), move, sourceDir, safItems = listOf(entry.name to Uri.parse(entry.path))))
            }
            message(if (move) "Ready to move ${entry.name}" else "Copied ${entry.name}")
            return
        }
        val file = entry.toFile()
        _ui.update { it.copy(clipboard = Clipboard(listOf(file), move, state.dir)) }
        message(if (move) "Ready to move ${entry.name}" else "Copied ${entry.name}")
    }

    fun deleteSingle(entry: FsEntry) {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            if (archive.format != ArchiveFormat.ZIP) {
                message("Only ZIP archives can be modified")
                return
            }
            startTask("Deleting ${entry.name}", indeterminate = true) { _ ->
                val synced = withContext(Dispatchers.IO) {
                    ArchiveService.deleteZipEntries(archive.file, listOf(entry.path), archive.password)
                    syncModifiedArchive(archive)
                }
                reloadOpenArchive()
                message(if (synced) "Deleted ${entry.name}" else "Deleted locally, failed to sync ${archive.name}")
            }
            return
        }
        if (isSafEntry(entry) || state.inSaf) {
            val parentUri = state.safStack.lastOrNull()?.second?.let(Uri::parse)
            startTask("Deleting ${entry.name}", indeterminate = true) { _ ->
                val ok = withContext(Dispatchers.IO) {
                    SafStore.delete(context, Uri.parse(entry.path), parentUri)
                }
                message(if (ok) "Deleted ${entry.name}" else "Delete failed")
            }
            return
        }
        val file = entry.toFile()
        startTask("Deleting ${entry.name}") { task ->
            val errors = withContext(Dispatchers.IO) {
                FileOps.delete(listOf(file), { d, c, t -> task.report(d, c, t) }, task.cancelled)
            }
            message(if (errors.isEmpty()) "Deleted ${entry.name}" else "Delete failed")
        }
    }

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

    fun compress(
        name: String,
        format: ArchiveFormat,
        password: String?,
        level: Int,
        deleteSource: Boolean = false,
        customSourcePaths: List<String>? = null,
        customDestDir: String? = null
    ) {
        val state = _ui.value
        if (state.inArchive) {
            message("Cannot compress inside an archive")
            return
        }
        val destDirStr = customDestDir?.takeIf { it.isNotBlank() }
            ?: if (state.inSaf) state.safStack.last().second else state.dir
        val rawPaths = customSourcePaths ?: state.selection.map { it.path }
        if (rawPaths.isEmpty()) {
            message("Select at least one file or folder")
            return
        }
        val isSafDest = destDirStr.startsWith("content://")
        val safParentForDelete = if (state.inSaf) state.safStack.lastOrNull()?.second else null
        val knownNames = state.entries.associate { it.path to it.name }
        val fileName = if (name.contains('.')) name else ArchiveFormat.suggestedName(format, name)

        startTask("Compressing to $fileName") { task ->
            val conflict = ConflictSession(task)
            val stageDir = File(context.cacheDir, "compress-stage/${System.nanoTime()}")
            val scratchDir = File(context.cacheDir, "compress/${System.nanoTime()}")
            var createdName = fileName
            try {
                val stagedFiles = ArrayList<File>(rawPaths.size)
                val safSources = ArrayList<Uri>()
                val localSources = ArrayList<File>()
                val missing = withContext(Dispatchers.IO) {
                    var fail = false
                    for ((idx, p) in rawPaths.withIndex()) {
                        if (task.cancelled.get()) break
                        if (p.startsWith("content://")) {
                            val uri = Uri.parse(p)
                            val entryName = knownNames[p]
                                ?: queryDisplayName(uri)
                                ?: uri.lastPathSegment?.substringAfterLast('/')
                                ?: "item_$idx"
                            val staged = File(File(stageDir, idx.toString()).apply { mkdirs() }, entryName)
                            if (!SafStore.copySafTreeToLocal(context, uri, staged, task.cancelled)) {
                                fail = true
                                break
                            }
                            stagedFiles += staged
                            safSources += uri
                        } else {
                            val f = File(p)
                            if (WriteAccess.exists(f)) {
                                stagedFiles += f
                                localSources += f
                            }
                        }
                    }
                    fail
                }
                if (task.cancelled.get()) {
                    message("Cancelled")
                    return@startTask
                }
                if (missing || stagedFiles.isEmpty()) {
                    message("Select at least one readable file or folder")
                    return@startTask
                }

                if (isSafDest) {
                    val destUri = Uri.parse(destDirStr)
                    val existing = withContext(Dispatchers.IO) { SafStore.findChildInfo(context, destUri, fileName) }
                    var overwriteExisting: SafStore.SafChild? = null
                    if (existing != null) {
                        val choice = conflict.prompt(fileName, isDirectory = existing.isDirectory, allowApplyAll = false, allowSkip = false)
                        when (choice) {
                            FileConflictAction.CANCEL -> {
                                message("Cancelled")
                                return@startTask
                            }
                            FileConflictAction.KEEP_BOTH -> {
                                createdName = withContext(Dispatchers.IO) {
                                    FileOps.uniqueName(SafStore.existingNames(context, destUri), fileName)
                                }
                            }
                            FileConflictAction.OVERWRITE -> overwriteExisting = existing
                            FileConflictAction.SKIP -> {
                                message("Skipped")
                                return@startTask
                            }
                        }
                    }
                    scratchDir.mkdirs()
                    val tempArchive = File(scratchDir, createdName)
                    withContext(Dispatchers.IO) {
                        ArchiveService.create(
                            stagedFiles, tempArchive, format, password, level,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled,
                            scratchDir = scratchDir
                        )
                    }
                    if (task.cancelled.get()) {
                        message("Cancelled")
                        return@startTask
                    }
                    val writeOk = withContext(Dispatchers.IO) {
                        val targetExisting = overwriteExisting
                        if (targetExisting != null && !targetExisting.isDirectory) {
                            SafStore.overwriteStream(context, destUri, targetExisting.uri, createdName) { out ->
                                tempArchive.inputStream().use { it.copyTo(out, FileOps.DEFAULT_BUFFER) }
                                true
                            }
                        } else {
                            if (targetExisting != null) {
                                SafStore.delete(context, targetExisting.uri, destUri)
                            }
                            val res = SafStore.copyLocalToSaf(
                                context, tempArchive, destUri,
                                { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                onConflict = { _, _ -> FileConflictAction.OVERWRITE }
                            )
                            res.errors.isEmpty()
                        }
                    }
                    if (!writeOk) {
                        message("Cannot write $createdName")
                        return@startTask
                    }
                } else {
                    val destDir = File(destDirStr)
                    var dest = File(destDir, createdName)
                    val exists = withContext(Dispatchers.IO) { WriteAccess.exists(dest) }
                    if (exists) {
                        val isDir = withContext(Dispatchers.IO) { ReadAccess.isDirectory(dest) }
                        when (conflict.prompt(createdName, isDirectory = isDir, allowApplyAll = false, allowSkip = false)) {
                            FileConflictAction.CANCEL -> {
                                message("Cancelled")
                                return@startTask
                            }
                            FileConflictAction.KEEP_BOTH -> {
                                dest = withContext(Dispatchers.IO) { FileOps.uniqueChild(destDir, createdName) }
                                createdName = dest.name
                            }
                            FileConflictAction.OVERWRITE -> {
                                if (isDir) {
                                    withContext(Dispatchers.IO) { WriteAccess.deleteRecursively(dest) }
                                }
                            }
                            FileConflictAction.SKIP -> {
                                message("Skipped")
                                return@startTask
                            }
                        }
                    }
                    withContext(Dispatchers.IO) {
                        ArchiveService.create(
                            stagedFiles, dest, format, password, level,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled,
                            scratchDir = scratchDir
                        )
                    }
                }

                if (deleteSource && !task.cancelled.get()) {
                    withContext(Dispatchers.IO) {
                        val parentUri = safParentForDelete?.let(Uri::parse)
                        for (uri in safSources) {
                            if (task.cancelled.get()) break
                            SafStore.delete(context, uri, parentUri)
                        }
                        if (localSources.isNotEmpty() && !task.cancelled.get()) {
                            FileOps.delete(localSources, { d, c, t -> task.report(d, c, t) }, task.cancelled)
                        }
                    }
                }
                _ui.update { it.copy(selected = emptySet()) }
                message(if (task.cancelled.get()) "Cancelled" else "Created $createdName")
            } finally {
                stageDir.deleteRecursively()
                scratchDir.deleteRecursively()
            }
        }
    }

    private data class ExtractTarget(
        val label: String,
        val format: ArchiveFormat,
        val localFile: File?,
        val safEntry: FsEntry?
    )

    fun beginExtractPicker(entry: FsEntry): Boolean {
        val fmt = entry.format ?: ArchiveFormat.detect(entry.name) ?: return false
        _ui.update {
            it.copy(
                pendingExtract = PendingExtract(archives = listOf(entry.copy(format = fmt))),
                selected = emptySet(),
                query = ""
            )
        }
        return true
    }

    fun beginExtractPickerFromSelection(): Boolean {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            val pending = if (state.selection.isNotEmpty()) {
                PendingExtract(
                    archiveSource = ArchiveCopySource(
                        archiveFile = archive.file,
                        archiveName = archive.displayName,
                        format = archive.format,
                        password = archive.password,
                        innerBase = archive.innerPath,
                        entries = state.selection.map { it.path to it.isDirectory }
                    )
                )
            } else {
                PendingExtract(
                    openArchiveFile = archive.file,
                    openArchiveName = archive.displayName,
                    openArchiveFormat = archive.format,
                    openArchivePassword = archive.password
                )
            }
            _ui.update {
                it.copy(
                    archive = null,
                    pendingExtract = pending,
                    selected = emptySet(),
                    query = "",
                    dir = if (it.safStack.isEmpty()) {
                        archive.sourceDir?.takeIf { d -> d.isDirectory }?.absolutePath ?: it.dir
                    } else {
                        it.dir
                    }
                )
            }
            load()
            return true
        }
        val archives = state.selection.mapNotNull { entry ->
            val fmt = entry.format ?: ArchiveFormat.detect(entry.name) ?: return@mapNotNull null
            entry.copy(format = fmt)
        }
        if (archives.isEmpty()) {
            message("Select an archive first")
            return false
        }
        _ui.update {
            it.copy(
                pendingExtract = PendingExtract(archives = archives),
                selected = emptySet(),
                query = ""
            )
        }
        return true
    }

    fun cancelExtractPicker() {
        _ui.update { it.copy(pendingExtract = null) }
        if (_ui.value.settings.autoCleanCache) {
            viewModelScope.launch(Dispatchers.IO) {
                org.openz.core.fs.CacheCleaner.pruneOpenedAndTemp(context, activeCachePaths())
            }
        }
    }

    fun confirmExtractHere() {
        val state = _ui.value
        val pending = state.pendingExtract ?: return
        _ui.update { it.copy(pendingExtract = null) }
        val inSaf = state.inSaf
        val safDestUri = if (inSaf) state.safStack.last().second else null
        val localDestDir = File(state.dir)

        val archSrc = pending.archiveSource
        if (archSrc != null) {
            extractArchiveSourceToDestination(
                archSrc = archSrc,
                destDir = if (inSaf) null else localDestDir,
                destSafUriStr = safDestUri,
                passwordOverride = null
            )
            return
        }

        val openFile = pending.openArchiveFile
        val openFormat = pending.openArchiveFormat
        if (openFile != null && openFormat != null) {
            val openName = pending.openArchiveName ?: openFile.name
            if (safDestUri != null) {
                val dummyEntry = FsEntry(
                    name = openName,
                    path = "",
                    isDirectory = false,
                    size = openFile.length(),
                    modified = openFile.lastModified(),
                    kind = EntryKind.ARCHIVE,
                    format = openFormat
                )
                extractSafArchiveToParent(
                    entry = dummyEntry,
                    format = openFormat,
                    parentUriStr = safDestUri,
                    subFolderName = null,
                    password = pending.openArchivePassword,
                    existingCache = openFile,
                    ownsCache = false
                )
            } else {
                extractTargetsToLocal(
                    targets = listOf(ExtractTarget(openName, openFormat, openFile, null)),
                    destDir = localDestDir,
                    password = pending.openArchivePassword,
                    fallbackPassword = pending.openArchivePassword,
                    cachedSaf = emptyMap()
                )
            }
            return
        }

        if (pending.archives.isEmpty()) return
        if (safDestUri != null) {
            extractArchivesToSaf(pending.archives, safDestUri)
        } else {
            val targets = pending.archives.mapNotNull { entry ->
                val fmt = entry.format ?: ArchiveFormat.detect(entry.name) ?: return@mapNotNull null
                if (isSafEntry(entry)) ExtractTarget(entry.name, fmt, null, entry)
                else ExtractTarget(entry.name, fmt, entry.toFile(), null)
            }
            if (targets.isEmpty()) {
                message("Select an archive first")
                return
            }
            extractTargetsToLocal(targets, localDestDir, password = null, fallbackPassword = null, cachedSaf = emptyMap())
        }
    }

    private fun extractArchiveSourceToDestination(
        archSrc: ArchiveCopySource,
        destDir: File?,
        destSafUriStr: String?,
        passwordOverride: String?
    ) {
        val usePw = passwordOverride ?: archSrc.password
        if (destSafUriStr != null) {
            val destUri = Uri.parse(destSafUriStr)
            startTask("Extracting from ${archSrc.archiveName}") { task ->
                val conflict = ConflictSession(task)
                val tempDir = File(context.cacheDir, "saf-extract/${System.nanoTime()}").apply { mkdirs() }
                try {
                    val extractErr = withContext(Dispatchers.IO) {
                        runCatching {
                            ArchiveService.extractSelected(
                                archSrc.archiveFile, archSrc.format, usePw,
                                archSrc.innerBase, archSrc.entries, tempDir,
                                { d, c, t -> task.report(d, c, t) }, task.cancelled
                            )
                        }
                    }
                    val err = extractErr.exceptionOrNull()
                    if (err is PasswordRequiredException || err is WrongPasswordException) {
                        if (err is WrongPasswordException) message("Wrong password")
                        pendingPasswordCachePath = archSrc.archiveFile.absolutePath
                        pendingPasswordOwnsCache = false
                        pendingPasswordAction = { pw ->
                            extractArchiveSourceToDestination(archSrc, null, destSafUriStr, pw)
                        }
                        val prompt = if (err is WrongPasswordException) {
                            "Wrong password — try again for ${archSrc.archiveName}"
                        } else {
                            "Password for ${archSrc.archiveName}"
                        }
                        _ui.update { it.copy(passwordPrompt = prompt) }
                        return@startTask
                    }
                    val errors = ArrayList<String>(extractErr.getOrDefault(emptyList()))
                    if (err != null) errors += (err.message ?: "Extract failed")
                    if (errors.isEmpty() && !task.cancelled.get()) {
                        withContext(Dispatchers.IO) {
                            tempDir.listFiles()?.forEach { child ->
                                if (!task.cancelled.get()) {
                                    val res = SafStore.copyLocalToSaf(
                                        context, child, destUri,
                                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                        onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                                    )
                                    errors += res.errors
                                }
                            }
                        }
                    }
                    when {
                        task.cancelled.get() -> message("Cancelled")
                        errors.isEmpty() -> message("Extracted from ${archSrc.archiveName}")
                        else -> message("${errors.size} error(s)")
                    }
                } finally {
                    tempDir.deleteRecursively()
                }
            }
            return
        }
        val targetDir = destDir ?: return
        startTask("Extracting from ${archSrc.archiveName}") { task ->
            val conflict = ConflictSession(task)
            val extractErr = withContext(Dispatchers.IO) {
                runCatching {
                    ArchiveService.extractSelected(
                        archSrc.archiveFile, archSrc.format, usePw,
                        archSrc.innerBase, archSrc.entries, targetDir,
                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                        onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                    )
                }
            }
            val err = extractErr.exceptionOrNull()
            if (err is PasswordRequiredException || err is WrongPasswordException) {
                if (err is WrongPasswordException) message("Wrong password")
                pendingPasswordCachePath = archSrc.archiveFile.absolutePath
                pendingPasswordOwnsCache = false
                pendingPasswordAction = { pw ->
                    extractArchiveSourceToDestination(archSrc, targetDir, null, pw)
                }
                val prompt = if (err is WrongPasswordException) {
                    "Wrong password — try again for ${archSrc.archiveName}"
                } else {
                    "Password for ${archSrc.archiveName}"
                }
                _ui.update { it.copy(passwordPrompt = prompt) }
                return@startTask
            }
            val errors = extractErr.getOrNull()
            when {
                task.cancelled.get() -> message("Cancelled")
                errors == null -> message(err?.message ?: "Extract failed")
                errors.isEmpty() -> message("Extracted to ${targetDir.absolutePath}")
                else -> message("${errors.size} error(s)")
            }
        }
    }

    private fun extractArchivesToSaf(
        entries: List<FsEntry>,
        destSafUriStr: String,
        password: String? = null,
        cachedSaf: Map<String, File> = emptyMap()
    ) {
        if (entries.isEmpty()) return
        startTask("Extracting") { task ->
            val conflict = ConflictSession(task)
            val destUri = Uri.parse(destSafUriStr)
            val errors = ArrayList<String>()
            val createdCaches = HashMap<String, File>(cachedSaf)
            var keepCachesForRetry = false
            try {
                for ((idx, entry) in entries.withIndex()) {
                    if (task.cancelled.get()) break
                    val fmt = entry.format ?: ArchiveFormat.detect(entry.name) ?: continue
                    val isSaf = isSafEntry(entry)
                    val archive: File = if (isSaf) {
                        val existing = createdCaches[entry.path]
                        if (existing != null && existing.exists()) {
                            existing
                        } else {
                            val copied = copySafEntryToCache(entry, task)
                            if (task.cancelled.get()) break
                            if (copied == null) {
                                errors += "${entry.name}: cannot read"
                                continue
                            }
                            createdCaches[entry.path] = copied
                            copied
                        }
                    } else {
                        val f = entry.toFile()
                        val readable = if (f.canRead()) {
                            f
                        } else {
                            withContext(Dispatchers.IO) { ShizukuShell.localCopy(context, f) }
                        }
                        if (readable == null) {
                            errors += "${entry.name}: cannot read"
                            continue
                        }
                        readable
                    }

                    val tempDir = File(context.cacheDir, "saf-extract/${System.nanoTime()}").apply { mkdirs() }
                    try {
                        val result = withContext(Dispatchers.IO) {
                            runCatching {
                                ArchiveService.extract(
                                    archive, fmt, password, tempDir,
                                    { d, c, t -> task.report(d, c, t) }, task.cancelled
                                )
                            }
                        }
                        val err = result.exceptionOrNull()
                        if (err is PasswordRequiredException || err is WrongPasswordException) {
                            keepCachesForRetry = true
                            if (err is WrongPasswordException) message("Wrong password")
                            val remaining = entries.drop(idx)
                            val cacheSnapshot = HashMap(createdCaches)
                            pendingPasswordCachePath = if (isSaf) archive.absolutePath else null
                            pendingPasswordOwnsCache = isSaf
                            pendingPasswordAction = { pw ->
                                extractArchivesToSaf(remaining, destSafUriStr, pw, cacheSnapshot)
                            }
                            val prompt = if (err is WrongPasswordException) {
                                "Wrong password — try again for ${entry.name}"
                            } else {
                                "Password for ${entry.name}"
                            }
                            _ui.update { it.copy(passwordPrompt = prompt) }
                            return@startTask
                        }
                        if (err != null) {
                            errors += "${entry.name}: ${err.message}"
                            continue
                        }
                        errors += result.getOrNull().orEmpty()
                        if (task.cancelled.get()) break
                        withContext(Dispatchers.IO) {
                            tempDir.listFiles()?.forEach { child ->
                                if (!task.cancelled.get()) {
                                    val res = SafStore.copyLocalToSaf(
                                        context, child, destUri,
                                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                        onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                                    )
                                    errors += res.errors
                                }
                            }
                        }
                    } finally {
                        tempDir.deleteRecursively()
                    }
                }
                if (task.cancelled.get()) {
                    message("Cancelled")
                } else {
                    _ui.update { it.copy(selected = emptySet()) }
                    message(if (errors.isEmpty()) "Extracted" else "${errors.size} error(s)")
                }
            } finally {
                if (!keepCachesForRetry) {
                    for ((path, f) in createdCaches) {
                        if (path.startsWith("content://")) deleteSafCacheFile(f)
                    }
                }
            }
        }
    }

    private fun extractTargetsToLocal(
        targets: List<ExtractTarget>,
        destDir: File,
        password: String?,
        fallbackPassword: String?,
        cachedSaf: Map<String, File>
    ) {
        if (targets.isEmpty()) {
            message("Select an archive first")
            return
        }
        startTask("Extracting") { task ->
            val conflict = ConflictSession(task)
            val errors = ArrayList<String>()
            val createdCaches = HashMap<String, File>(cachedSaf)
            var keepCachesForRetry = false
            try {
                for ((idx, target) in targets.withIndex()) {
                    if (task.cancelled.get()) break
                    val archive: File = if (target.safEntry != null) {
                        val existing = createdCaches[target.safEntry.path]
                        if (existing != null && existing.exists()) {
                            existing
                        } else {
                            val copied = copySafEntryToCache(target.safEntry, task)
                            if (task.cancelled.get()) break
                            if (copied == null) {
                                errors += "${target.label}: cannot read"
                                continue
                            }
                            createdCaches[target.safEntry.path] = copied
                            copied
                        }
                    } else {
                        val f = target.localFile ?: continue
                        val readable = if (f.canRead()) {
                            f
                        } else {
                            withContext(Dispatchers.IO) { ShizukuShell.localCopy(context, f) }
                        }
                        if (readable == null) {
                            errors += "${target.label}: cannot read"
                            continue
                        }
                        readable
                    }
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            ArchiveService.extract(
                                archive,
                                target.format,
                                password ?: fallbackPassword,
                                destDir,
                                { d, c, t -> task.report(d, c, t) },
                                task.cancelled,
                                onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                            )
                        }
                    }
                    result.onSuccess { errors += it }.onFailure { e ->
                        if (e is PasswordRequiredException || e is WrongPasswordException) {
                            keepCachesForRetry = true
                            if (e is WrongPasswordException) message("Wrong password")
                            val remaining = targets.drop(idx)
                            val cacheSnapshot = HashMap(createdCaches)
                            pendingPasswordCachePath = if (target.safEntry != null) archive.absolutePath else null
                            pendingPasswordOwnsCache = target.safEntry != null
                            pendingPasswordAction = { pw ->
                                extractTargetsToLocal(remaining, destDir, pw, fallbackPassword, cacheSnapshot)
                            }
                            val prompt = if (e is WrongPasswordException) {
                                "Wrong password — try again for ${target.label}"
                            } else {
                                "Password for ${target.label}"
                            }
                            _ui.update { it.copy(passwordPrompt = prompt) }
                            return@startTask
                        }
                        errors += "${target.label}: ${e.message}"
                    }
                }
                if (task.cancelled.get()) {
                    message("Cancelled")
                } else {
                    _ui.update { it.copy(selected = emptySet()) }
                    message(if (errors.isEmpty()) "Extracted to ${destDir.absolutePath}" else "${errors.size} error(s)")
                }
            } finally {
                if (!keepCachesForRetry) {
                    for ((path, f) in createdCaches) {
                        if (path.startsWith("content://")) deleteSafCacheFile(f)
                    }
                }
            }
        }
    }

    fun extractTo(destDir: File, password: String?, cachedSaf: Map<String, File> = emptyMap()) {
        val state = _ui.value
        val archiveState = state.archive
        val targets: List<ExtractTarget> = if (archiveState != null) {
            listOf(ExtractTarget(archiveState.displayName, archiveState.format, archiveState.file, null))
        } else {
            state.selection.mapNotNull { entry ->
                val fmt = entry.format ?: return@mapNotNull null
                if (isSafEntry(entry)) ExtractTarget(entry.name, fmt, cachedSaf[entry.path], entry)
                else ExtractTarget(entry.name, fmt, entry.toFile(), null)
            }
        }
        extractTargetsToLocal(targets, destDir, password, archiveState?.password, cachedSaf)
    }

    fun extractHere(password: String? = null) {
        val state = _ui.value
        val archive = state.archive
        if (archive != null) {
            val safParent = archive.sourceSafParentUri
            if (safParent != null) {
                val subName = ArchiveFormat.stripExtension(archive.name)
                val dummyEntry = FsEntry(
                    name = archive.displayName,
                    path = archive.sourceSafDocUri ?: "",
                    isDirectory = false,
                    size = archive.file.length(),
                    modified = archive.file.lastModified(),
                    kind = EntryKind.ARCHIVE,
                    format = archive.format
                )
                extractSafArchiveToParent(
                    entry = dummyEntry,
                    format = archive.format,
                    parentUriStr = safParent,
                    subFolderName = subName,
                    password = password ?: archive.password,
                    existingCache = archive.file,
                    ownsCache = false
                )
                return
            }
            val base = archive.sourceDir ?: File("/")
            extractTo(File(base, ArchiveFormat.stripExtension(archive.name)), password)
            return
        }
        if (state.inSaf) {
            val selectedArchive = state.selection.firstOrNull { it.format != null }
            if (selectedArchive == null) {
                message("Select an archive first")
                return
            }
            extractSafArchive(selectedArchive, selectedArchive.format!!, toSubfolder = false, password = password)
            return
        }
        extractTo(File(state.dir), password)
    }

    fun extractEntryHere(entry: FsEntry) {
        val format = entry.format ?: return
        if (isSafEntry(entry) || _ui.value.inSaf) {
            extractSafArchive(entry, format, toSubfolder = false)
            return
        }
        val destDir = File(_ui.value.dir)
        extractSingleArchive(entry.toFile(), format, destDir)
    }

    fun extractEntryToSubfolder(entry: FsEntry) {
        val format = entry.format ?: return
        if (isSafEntry(entry) || _ui.value.inSaf) {
            extractSafArchive(entry, format, toSubfolder = true)
            return
        }
        val base = File(_ui.value.dir)
        val destDir = File(base, ArchiveFormat.stripExtension(entry.name))
        extractSingleArchive(entry.toFile(), format, destDir)
    }

    private fun deleteSafCacheFile(file: File) {
        val parent = file.parentFile
        if (parent != null && parent.parentFile?.name == "saf") {
            parent.deleteRecursively()
        } else {
            file.delete()
        }
    }

    private fun extractSafArchive(
        entry: FsEntry,
        format: ArchiveFormat,
        toSubfolder: Boolean,
        password: String? = null,
        existingCache: File? = null
    ) {
        val parentUriStr = _ui.value.safStack.lastOrNull()?.second ?: return
        val subName = if (toSubfolder) ArchiveFormat.stripExtension(entry.name) else null
        extractSafArchiveToParent(entry, format, parentUriStr, subName, password, existingCache, ownsCache = true)
    }

    private fun extractSafArchiveToParent(
        entry: FsEntry,
        format: ArchiveFormat,
        parentUriStr: String,
        subFolderName: String?,
        password: String?,
        existingCache: File?,
        ownsCache: Boolean
    ) {
        startTask("Extracting ${entry.name}") { task ->
            val conflict = ConflictSession(task)
            val cached = if (existingCache != null && existingCache.exists()) {
                existingCache
            } else {
                copySafEntryToCache(entry, task)
            }
            if (task.cancelled.get()) {
                if (ownsCache && cached != null) deleteSafCacheFile(cached)
                message("Cancelled")
                return@startTask
            }
            if (cached == null) {
                message("${entry.name}: cannot read")
                return@startTask
            }
            var keepCacheForRetry = false
            val tempDir = File(context.cacheDir, "saf-extract/${System.nanoTime()}").apply { mkdirs() }
            try {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        ArchiveService.extract(
                            cached, format, password, tempDir,
                            { d, c, t -> task.report(d, c, t) }, task.cancelled
                        )
                    }
                }
                result.onFailure { e ->
                    if (e is PasswordRequiredException || e is WrongPasswordException) {
                        keepCacheForRetry = true
                        if (e is WrongPasswordException) message("Wrong password")
                        pendingPasswordCachePath = cached.absolutePath
                        pendingPasswordOwnsCache = ownsCache
                        pendingPasswordAction = { pw ->
                            extractSafArchiveToParent(entry, format, parentUriStr, subFolderName, pw, cached, ownsCache)
                        }
                        val prompt = if (e is WrongPasswordException) {
                            "Wrong password — try again for ${entry.name}"
                        } else {
                            "Password for ${entry.name}"
                        }
                        _ui.update { it.copy(passwordPrompt = prompt) }
                        return@startTask
                    }
                    message("${entry.name}: ${e.message}")
                    return@startTask
                }
                val extractErrors = result.getOrNull().orEmpty()
                if (task.cancelled.get()) {
                    message("Cancelled")
                    return@startTask
                }
                val writeErrors = withContext(Dispatchers.IO) {
                    val parentUri = Uri.parse(parentUriStr)
                    val targetUri = if (subFolderName != null) {
                        val existingSub = SafStore.findChildInfo(context, parentUri, subFolderName)
                        if (existingSub != null) {
                            when (conflict.resolveBlocking(subFolderName, existingSub.isDirectory)) {
                                FileConflictAction.CANCEL -> {
                                    task.cancelled.set(true)
                                    return@withContext emptyList<String>()
                                }
                                FileConflictAction.SKIP -> return@withContext emptyList<String>()
                                FileConflictAction.KEEP_BOTH -> {
                                    val unique = FileOps.uniqueName(SafStore.existingNames(context, parentUri), subFolderName)
                                    SafStore.createDirReturningUri(context, parentUri, unique) ?: return@withContext listOf(unique)
                                }
                                FileConflictAction.OVERWRITE -> {
                                    if (existingSub.isDirectory) {
                                        existingSub.uri
                                    } else {
                                        SafStore.delete(context, existingSub.uri, parentUri)
                                        SafStore.createDirReturningUri(context, parentUri, subFolderName) ?: return@withContext listOf(subFolderName)
                                    }
                                }
                            }
                        } else {
                            SafStore.createDirReturningUri(context, parentUri, subFolderName) ?: parentUri
                        }
                    } else {
                        parentUri
                    }
                    val errs = ArrayList<String>()
                    tempDir.listFiles()?.forEach { child ->
                        if (!task.cancelled.get()) {
                            val res = SafStore.copyLocalToSaf(
                                context, child, targetUri,
                                { d, c, t -> task.report(d, c, t) }, task.cancelled,
                                onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                            )
                            errs += res.errors
                        }
                    }
                    errs
                }
                if (task.cancelled.get()) {
                    message("Cancelled")
                } else {
                    val totalErrors = extractErrors.size + writeErrors.size
                    message(if (totalErrors == 0) "Extracted ${entry.name}" else "$totalErrors error(s)")
                }
            } finally {
                tempDir.deleteRecursively()
                if (ownsCache && !keepCacheForRetry) {
                    deleteSafCacheFile(cached)
                }
            }
        }
    }

    private fun extractSingleArchive(target: File, format: ArchiveFormat, destDir: File, password: String? = null) {
        startTask("Extracting ${target.name}") { task ->
            val conflict = ConflictSession(task)
            val archive = if (target.canRead()) {
                target
            } else {
                withContext(Dispatchers.IO) { ShizukuShell.localCopy(context, target) }
            }
            if (archive == null) {
                message("${target.name}: cannot read")
                return@startTask
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    ArchiveService.extract(
                        archive, format, password, destDir,
                        { d, c, t -> task.report(d, c, t) }, task.cancelled,
                        onConflict = { name, isDir -> conflict.resolveBlocking(name, isDir) }
                    )
                }
            }
            result.onSuccess { errors ->
                if (task.cancelled.get()) {
                    message("Cancelled")
                } else {
                    message(if (errors.isEmpty()) "Extracted to ${destDir.absolutePath}" else "${errors.size} error(s)")
                }
            }.onFailure { e ->
                if (e is PasswordRequiredException || e is WrongPasswordException) {
                    if (e is WrongPasswordException) message("Wrong password")
                    pendingPasswordCachePath = null
                    pendingPasswordOwnsCache = false
                    pendingPasswordAction = { pw -> extractSingleArchive(target, format, destDir, pw) }
                    val prompt = if (e is WrongPasswordException) {
                        "Wrong password — try again for ${target.name}"
                    } else {
                        "Password for ${target.name}"
                    }
                    _ui.update { it.copy(passwordPrompt = prompt) }
                    return@startTask
                }
                message("${target.name}: ${e.message}")
            }
        }
    }

    fun quickCompress(entry: FsEntry, format: ArchiveFormat) {
        val state = _ui.value
        val base = ArchiveFormat.stripExtension(entry.name)
        val fileName = ArchiveFormat.suggestedName(format, base)
        val destDirStr = if (state.inSaf) state.safStack.last().second else state.dir
        compress(
            name = fileName,
            format = format,
            password = null,
            level = state.settings.compressionLevel,
            deleteSource = false,
            customSourcePaths = listOf(entry.path),
            customDestDir = destDirStr
        )
    }

    fun installPackage(entry: FsEntry) {
        val ext = entry.name.substringAfterLast('.', "").lowercase()
        if (isSafEntry(entry)) {
            if (ext == "apk") {
                startTask("Preparing ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                    val cached = copySafEntryToCache(entry, task)
                    if (task.cancelled.get()) return@startTask
                    if (cached == null) {
                        message("Cannot read ${entry.name}")
                        return@startTask
                    }
                    val uri = runCatching {
                        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cached)
                    }.getOrNull()
                    if (uri == null) {
                        message("Cannot share ${cached.name}")
                        return@startTask
                    }
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    pendingCleanupFiles.add(cached.absolutePath)
                    if (!startSafely(intent)) {
                        pendingCleanupFiles.remove(cached.absolutePath)
                        cached.delete()
                        message("Cannot launch package installer")
                    }
                }
                return
            }
            startTask("Installing ${entry.name}", indeterminate = entry.size <= 0L) { task ->
                val cached = copySafEntryToCache(entry, task)
                if (task.cancelled.get()) return@startTask
                if (cached == null) {
                    message("Cannot read ${entry.name}")
                    return@startTask
                }
                val err = withContext(Dispatchers.IO) {
                    try {
                        installSplitBundle(cached)
                    } finally {
                        deleteSafCacheFile(cached)
                    }
                }
                if (err != null) message(err)
            }
            return
        }
        if (ext == "apk") {
            withReadable(entry.toFile()) { readable ->
                val uri = runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", readable)
                }.getOrNull()
                if (uri == null) {
                    message("Cannot share ${readable.name}")
                    return@withReadable
                }
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                if (!startSafely(intent)) {
                    message("Cannot launch package installer")
                }
            }
            return
        }
        startTask("Installing ${entry.name}", indeterminate = true) { _ ->
            val err = withContext(Dispatchers.IO) {
                val file = entry.toFile()
                val readable = if (file.canRead()) file else ShizukuShell.localCopy(context, file)
                if (readable == null) "Cannot read ${file.name} — grant Shizuku access"
                else installSplitBundle(readable)
            }
            if (err != null) message(err)
        }
    }

    private fun installSplitBundle(bundle: File): String? {
        val tempDir = File(context.cacheDir, "install/${System.nanoTime()}").apply { mkdirs() }
        var registeredReceiver: BroadcastReceiver? = null
        return try {
            val errors = ArchiveService.extract(
                bundle, ArchiveFormat.ZIP, null, tempDir,
                { _, _, _ -> }, AtomicBoolean(false)
            )
            if (errors.isNotEmpty()) return errors.first()
            val apks = tempDir.walkTopDown().filter { it.isFile && it.extension.equals("apk", true) }.toList()
            if (apks.isEmpty()) return "No APK found inside ${bundle.name}"

            // Copy any OBBs if present
            val obbRoot = File(tempDir, "Android/obb")
            if (obbRoot.isDirectory) {
                val targetObb = File(FileOps.defaultDir(), "Android/obb")
                obbRoot.listFiles()?.forEach { pkgDir ->
                    if (pkgDir.isDirectory) {
                        FileOps.copyOrMove(listOf(pkgDir), targetObb, false, { _, _, _ -> }, AtomicBoolean(false))
                    }
                }
            }

            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            val sessionId = installer.createSession(params)
            val session = installer.openSession(sessionId)
            session.use { s ->
                apks.forEachIndexed { idx, apk ->
                    s.openWrite("split_$idx.apk", 0, apk.length()).use { out ->
                        apk.inputStream().use { it.copyTo(out) }
                        s.fsync(out)
                    }
                }
                val action = "org.openz.INSTALL_RESULT_${System.nanoTime()}"
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
                        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                            @Suppress("DEPRECATION")
                            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            if (confirm != null) startSafely(confirm)
                            return
                        }
                        runCatching { context.unregisterReceiver(this) }
                        if (status == PackageInstaller.STATUS_SUCCESS) {
                            message("Installed ${bundle.name}")
                        } else {
                            val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Install failed"
                            message(msg)
                        }
                    }
                }
                val filter = IntentFilter(action)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    context.registerReceiver(receiver, filter)
                }
                registeredReceiver = receiver
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val pi = PendingIntent.getBroadcast(context, sessionId, Intent(action), flags)
                s.commit(pi.intentSender)
            }
            null
        } catch (e: Exception) {
            registeredReceiver?.let { runCatching { context.unregisterReceiver(it) } }
            e.message ?: "Install failed"
        } finally {
            tempDir.deleteRecursively()
        }
    }

    fun submitPassword(password: String?, save: Boolean = false) {
        val action = pendingPasswordAction
        val cachePath = pendingPasswordCachePath
        val ownsCache = pendingPasswordOwnsCache
        pendingPasswordAction = null
        pendingPasswordCachePath = null
        pendingPasswordOwnsCache = false
        _ui.update { it.copy(passwordPrompt = null) }
        if (save && !password.isNullOrEmpty()) addSavedPassword(password)
        if (action != null && password != null) {
            action(password)
        } else if (password == null && ownsCache && cachePath != null && cachePath !in activeCachePaths()) {
            viewModelScope.launch(Dispatchers.IO) {
                deleteSafCacheFile(File(cachePath))
            }
        }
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

    /** Diagnostics for the Settings screen: does the shell actually see the protected dirs? */
    fun testShizuku() {
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { ShizukuShell.probe(context) }
            message(result)
            refreshPrivilege()
            load()
        }
    }

    // ------------------------------------------------------------------ plugins

    /** Discovered plugins; enabled ones are bound so their commands can be shown. */
    fun refreshPlugins(bindEnabled: Boolean = true) {
        viewModelScope.launch {
            _plugins.value = withContext(Dispatchers.IO) {
                PluginManager.load(context, pluginCallback, bindEnabled)
            }
        }
    }

    fun setPluginEnabled(info: PluginInfo, enabled: Boolean) {
        PluginManager.setEnabled(context, info.packageName, enabled)
        refreshPlugins()
    }

    /** Runs [commandId] on the selected entry, or on the current folder. */
    fun runPlugin(info: PluginInfo, commandId: String) {
        val target = _ui.value.selection.firstOrNull()?.path ?: _ui.value.dir
        viewModelScope.launch {
            val error = withContext(Dispatchers.IO) {
                PluginManager.run(context, pluginCallback, info, commandId, target)
            }
            if (error != null) message(error)
        }
    }

    /** A plugin asked OpenZ to open [path]; reuse the normal tap behaviour. */
    private fun openFromPlugin(path: String) {
        val file = File(path)
        if (!file.exists() && !file.isDirectory) {
            message("Plugin asked for a missing path: $path")
            return
        }
        if (file.isDirectory) {
            openDir(file.absolutePath)
            return
        }
        click(
            FsEntry(
                name = file.name,
                path = file.absolutePath,
                isDirectory = false,
                size = file.length(),
                modified = file.lastModified(),
                kind = EntryKind.of(file.name, false),
                format = ArchiveFormat.detect(file.name)
            )
        )
    }

    // ------------------------------------------------------------------ extras

    fun storageRoots(): List<File> = FileOps.storageRoots(context, _ui.value.shizukuGranted)

    fun refreshStorages() {
        _storageVolumes.value = FileOps.storageVolumes(context, _ui.value.shizukuGranted)
    }

    private fun registerStorageReceiver() {
        val mediaFilter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        val usbFilter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(storageReceiver, mediaFilter, Context.RECEIVER_EXPORTED)
                context.registerReceiver(storageReceiver, usbFilter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(storageReceiver, mediaFilter)
                context.registerReceiver(storageReceiver, usbFilter)
            }
        }
    }

    fun message(text: String) {
        _messages.tryEmit(text)
    }

    fun cancelTask() {
        currentTask?.cancelled?.set(true)
        pendingConflictDeferred?.complete(ConflictChoice(FileConflictAction.CANCEL, false))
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
            } catch (e: WrongPasswordException) {
                message(e.message ?: "Wrong password")
                _ui.update { it.copy(passwordPrompt = "Wrong password — try again") }
            } catch (e: PasswordRequiredException) {
                message("Password required")
                _ui.update { it.copy(passwordPrompt = title) }
            } catch (e: Exception) {
                message(e.message ?: e.javaClass.simpleName)
            } finally {
                pendingConflictDeferred = null
                _ui.update { it.copy(fileConflictPrompt = null) }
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
        val files = LinkedHashMap<String, FsEntry>()
        for (node in archive.nodes) {
            var full = node.fullName.replace('\\', '/').trimStart('/')
            while (full.startsWith("./")) full = full.removePrefix("./")
            if (full == "." || full.isEmpty()) continue
            if (!full.startsWith(prefix)) continue
            val rel = full.substring(prefix.length)
            if (rel.isEmpty()) continue
            val parts = rel.split('/').filter { it.isNotEmpty() && it != "." }
            if (parts.isEmpty()) continue
            if (parts.size > 1) {
                val dirName = parts[0]
                val existing = dirs[dirName]
                if (existing == null) {
                    dirs[dirName] = directoryEntry(prefix, dirName, node.encrypted)
                } else if (node.encrypted && !existing.encrypted) {
                    dirs[dirName] = existing.copy(encrypted = true)
                }
            } else if (node.isDirectory || rel.endsWith("/")) {
                val existing = dirs[parts[0]]
                if (existing == null) {
                    dirs[parts[0]] = directoryEntry(prefix, parts[0], node.encrypted)
                } else if (node.encrypted && !existing.encrypted) {
                    dirs[parts[0]] = existing.copy(encrypted = true)
                }
            } else {
                val path = prefix + parts[0]
                files[path] = FsEntry(
                    name = parts[0],
                    path = path,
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
            files.values.sortedWith(compareBy(collator) { it.name })
    }

    private fun directoryEntry(prefix: String, name: String, encrypted: Boolean = false) = FsEntry(
        name = name,
        path = prefix + name + "/",
        isDirectory = true,
        size = 0,
        modified = 0,
        kind = EntryKind.FOLDER,
        encrypted = encrypted
    )

    private fun mimeOf(file: File): String {
        val ext = file.extension.lowercase()
        val known = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
        return known ?: "*/*"
    }

    override fun onCleared() {
        pendingConflictDeferred?.complete(ConflictChoice(FileConflictAction.CANCEL, false))
        pendingConflictDeferred = null
        stopDirObserver()
        runCatching { context.unregisterReceiver(storageReceiver) }
        PluginManager.closeAll(context)
        super.onCleared()
    }
}
