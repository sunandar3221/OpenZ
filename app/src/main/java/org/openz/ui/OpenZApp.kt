package org.openz.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Storage
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.openz.core.archive.ArchiveFormat
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.text.TextEditorApp
import java.io.File

sealed interface AppDialog {
    data object NewFolder : AppDialog
    data class Rename(val entry: FsEntry) : AppDialog
    data object DeleteConfirm : AppDialog
    data class Properties(val entry: FsEntry) : AppDialog
    data object Compress : AppDialog
    data object Extract : AppDialog
    data object Sort : AppDialog
    data object Storages : AppDialog
    data object Plugins : AppDialog
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OpenZApp(vm: BrowserViewModel) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val textView by vm.textView.collectAsStateWithLifecycle()
    val editor by vm.editor.collectAsStateWithLifecycle()
    val pluginList by vm.plugins.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val snackbarHost = remember { SnackbarHostState() }
    var settingsOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<AppDialog?>(null) }
    var searching by remember { mutableStateOf(false) }
    var allFiles by remember { mutableStateOf(FileOps.hasAllFilesAccess()) }

    val openFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.openUri(it) } }
    val saveCopyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> uri?.let { vm.exportSelection(it) } }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        allFiles = FileOps.hasAllFilesAccess()
        vm.refresh()
    }
    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { vm.refresh() }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbarHost.showSnackbar(it) }
    }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            legacyLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                )
            )
        }
    }

    val canGoBack = dialog != null || textView != null || settingsOpen || searching ||
        state.selected.isNotEmpty() || state.inArchive || File(state.dir).parentFile != null

    BackHandler(enabled = canGoBack) {
        when {
            dialog != null -> dialog = null
            textView != null -> vm.closeText()
            settingsOpen -> settingsOpen = false
            searching -> {
                searching = false
                vm.setQuery("")
            }
            state.selected.isNotEmpty() -> vm.clearSelection()
            else -> vm.up()
        }
    }

    editor?.let { file ->
        BackHandler { vm.closeEditor() }
        TextEditorApp(
            initialUri = Uri.fromFile(file),
            sharedText = null,
            onClose = vm::closeEditor,
            onSaved = vm::editorSaved
        )
        return
    }

    if (settingsOpen) {
        SettingsScreen(
            settings = state.settings,
            shizukuAvailable = state.shizukuAvailable,
            shizukuGranted = state.shizukuGranted,
            onBack = { settingsOpen = false },
            onShowHidden = vm::toggleShowHidden,
            onAmoled = vm::setAmoled,
            onConfirmDelete = vm::setConfirmDelete,
            onLevel = vm::setCompressionLevel,
            onRequestShizuku = vm::requestShizuku,
            onTestShizuku = vm::testShizuku
        )
        return
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            Column {
                if (state.selected.isEmpty()) {
                    BrowserTopBar(
                        state = state,
                        onSort = { dialog = AppDialog.Sort },
                        onSettings = {
                            vm.refreshPrivilege()
                            settingsOpen = true
                        },
                        onShowHidden = vm::toggleShowHidden,
                        onSelectAll = vm::selectAll,
                        onStorages = { dialog = AppDialog.Storages },
                        onExtractHere = { vm.extractHere() },
                        onRefresh = vm::refresh,
                        onPlugins = {
                            vm.refreshPlugins()
                            dialog = AppDialog.Plugins
                        },
                        onOpenFile = { openFileLauncher.launch(arrayOf("*/*")) },
                        onToggleSearch = {
                            if (searching) vm.setQuery("")
                            searching = !searching
                        }
                    )
                } else {
                    SelectionTopBar(
                        count = state.selected.size,
                        onClose = vm::clearSelection
                    )
                }
                if (searching && state.selected.isEmpty()) {
                    SearchBar(state.query, vm::setQuery)
                }
            }
        },
        bottomBar = {
            if (state.selected.isEmpty()) {
                BrowserBottomBar(
                    state = state,
                    onUp = vm::up,
                    onHome = { vm.openDir(FileOps.defaultDir().absolutePath) },
                    onRefresh = vm::refresh,
                    onNewFolder = { dialog = AppDialog.NewFolder },
                    onPaste = vm::paste,
                    onSelectAll = vm::selectAll,
                    onShowHidden = vm::toggleShowHidden,
                    onStorages = { dialog = AppDialog.Storages },
                    onExtract = { dialog = AppDialog.Extract },
                    onOpenFile = { openFileLauncher.launch(arrayOf("*/*")) },
                    onSettings = {
                        vm.refreshPrivilege()
                        settingsOpen = true
                    }
                )
            } else {
                SelectionBottomBar(
                    state = state,
                    onCopy = { vm.copySelection(false) },
                    onMove = { vm.copySelection(true) },
                    onDelete = {
                        if (state.settings.confirmDelete) dialog = AppDialog.DeleteConfirm
                        else vm.deleteSelection()
                    },
                    onRename = {
                        state.selection.firstOrNull()?.let { dialog = AppDialog.Rename(it) }
                    },
                    onCompress = { dialog = AppDialog.Compress },
                    onExtract = { dialog = AppDialog.Extract },
                    onSaveCopy = {
                        val single = state.selection.firstOrNull()
                        if (single != null) saveCopyLauncher.launch(single.name)
                    },
                    onText = {
                        state.selection.firstOrNull()?.let { vm.openText(it.toFile()) }
                    },
                    onProperties = {
                        state.selection.firstOrNull()?.let { dialog = AppDialog.Properties(it) }
                    }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            if (!allFiles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                PermissionBanner(
                    onGrant = { requestAllFiles(context, allFilesLauncher) },
                    onDismiss = { allFiles = true }
                )
            }
            PathBar(state = state, onOpenDir = vm::openDir, onArchivePath = vm::openArchivePath)
            state.clipboard?.let { ClipboardBar(it, onClear = vm::clearClipboard) }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

            if (state.entries.isEmpty() && state.loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(
                        items = state.visibleEntries,
                        key = { it.path },
                        contentType = { it.kind }
                    ) { entry ->
                        EntryRow(
                            entry = entry,
                            selected = entry.name in state.selected,
                            selecting = state.selected.isNotEmpty(),
                            inArchive = state.inArchive,
                            onClick = {
                                if (state.selected.isEmpty()) vm.click(entry) else vm.toggleSelect(entry.name)
                            },
                            onLongClick = { vm.toggleSelect(entry.name) }
                        )
                    }
                    if (state.entries.isEmpty()) {
                        item {
                            Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    "Empty folder",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontSize = 14.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    preview?.let { file ->
        ImageViewerDialog(file = file, name = file.name, onDismiss = vm::closePreview)
    }

    textView?.let { view ->
        TextViewerDialog(
            view = view,
            onDismiss = vm::closeText,
            onEdit = { vm.editText(view.file, view.origin) },
            onOpenWith = { vm.openTextExternally(view.file) }
        )
    }

    progress?.let { ProgressDialog(it, onCancel = vm::cancelTask) }

    state.passwordPrompt?.let { purpose ->
        PasswordDialog(
            purpose = purpose,
            onDismiss = { vm.submitPassword(null) },
            onConfirm = { vm.submitPassword(it) }
        )
    }

    when (val current = dialog) {
        null -> Unit
        AppDialog.NewFolder -> NewFolderDialog(
            onDismiss = { dialog = null },
            onConfirm = { name ->
                vm.newFolder(name)
                dialog = null
            }
        )
        is AppDialog.Rename -> RenameDialog(
            current = current.entry.name,
            onDismiss = { dialog = null },
            onConfirm = { name ->
                vm.rename(current.entry, name)
                dialog = null
            }
        )
        AppDialog.DeleteConfirm -> ConfirmDialog(
            title = "Delete",
            message = "Delete ${state.selected.size} item(s)? This cannot be undone.",
            confirmLabel = "Delete",
            onDismiss = { dialog = null },
            onConfirm = {
                vm.deleteSelection()
                dialog = null
            }
        )
        is AppDialog.Properties -> PropertiesDialog(
            entry = current.entry,
            state = state,
            onDismiss = { dialog = null }
        )
        AppDialog.Compress -> CompressDialog(
            defaultName = defaultArchiveName(state),
            defaultLevel = state.settings.compressionLevel,
            onDismiss = { dialog = null },
            onConfirm = { name, format, password, level ->
                vm.compress(name, format, password, level)
                dialog = null
            }
        )
        AppDialog.Extract -> ExtractDialog(
            defaultDest = defaultExtractDest(state),
            onDismiss = { dialog = null },
            onConfirm = { dest, password ->
                vm.extractTo(dest, password)
                dialog = null
            }
        )
        AppDialog.Sort -> SortDialog(
            current = state.settings.sortBy,
            ascending = state.settings.ascending,
            onDismiss = { dialog = null },
            onSelect = { by, asc ->
                vm.setSort(by, asc)
                dialog = null
            }
        )
        AppDialog.Storages -> StoragesDialog(
            roots = vm.storageRoots(),
            onDismiss = { dialog = null },
            onSelect = { root ->
                vm.openDir(root.absolutePath)
                dialog = null
            }
        )
        AppDialog.Plugins -> PluginsDialog(
            plugins = pluginList,
            target = state.selection.firstOrNull()?.name
                ?: File(state.dir).name.ifEmpty { "/" },
            onToggle = { info, enabled -> vm.setPluginEnabled(info, enabled) },
            onRun = { info, commandId ->
                vm.runPlugin(info, commandId)
                dialog = null
            },
            onDismiss = { dialog = null }
        )
    }
}

private fun defaultArchiveName(state: BrowserUiState): String {
    val single = state.selection.firstOrNull()
    return when {
        state.selection.size == 1 && single != null -> single.name
        state.dir.isNotEmpty() -> File(state.dir).name.ifEmpty { "archive" }
        else -> "archive"
    }
}

private fun defaultExtractDest(state: BrowserUiState): String {
    val archive = state.archive
    return if (archive != null) {
        val base = archive.sourceDir ?: File("/")
        File(base, archive.name.substringBeforeLast('.', archive.name)).absolutePath
    } else {
        state.dir
    }
}

private fun requestAllFiles(context: Context, launcher: ActivityResultLauncher<Intent>) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
    val specific = Intent(
        Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
        Uri.parse("package:${context.packageName}")
    )
    val result = runCatching { launcher.launch(specific) }
    if (result.isFailure) {
        runCatching { launcher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BrowserTopBar(
    state: BrowserUiState,
    onToggleSearch: () -> Unit,
    onSort: () -> Unit,
    onSettings: () -> Unit,
    onShowHidden: () -> Unit,
    onSelectAll: () -> Unit,
    onStorages: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onOpenFile: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val title = if (state.inArchive) state.archive?.name ?: "Archive" else File(state.dir).name.ifEmpty { "/" }
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.surface,
            titleContentColor = MaterialTheme.colorScheme.onSurface
        ),
        title = {
            Column {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 17.sp
                )
                Text(
                    text = if (state.inArchive) "${state.archive?.format?.label} archive" else "${state.entries.size} items",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        actions = {
            IconButton(onClick = onToggleSearch) {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            }
            IconButton(onClick = onSort) {
                Icon(Icons.Filled.Sort, contentDescription = "Sort")
            }
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Open file…") },
                    onClick = {
                        menu = false
                        onOpenFile()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Select all") },
                    onClick = {
                        menu = false
                        onSelectAll()
                    }
                )
                DropdownMenuItem(
                    text = { Text(if (state.settings.showHidden) "Hide hidden files" else "Show hidden files") },
                    onClick = {
                        menu = false
                        onShowHidden()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Extract archive here") },
                    onClick = {
                        menu = false
                        onExtractHere()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Storage") },
                    onClick = {
                        menu = false
                        onStorages()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Refresh") },
                    onClick = {
                        menu = false
                        onRefresh()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Plugins") },
                    onClick = {
                        menu = false
                        onPlugins()
                    }
                )
                DropdownMenuItem(
                    text = { Text("Settings") },
                    onClick = {
                        menu = false
                        onSettings()
                    }
                )
            }
        }
    )
}

@Composable
private fun SearchBar(query: String, onQuery: (String) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        androidx.compose.material3.OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            placeholder = { Text("Filter by name", fontSize = 13.sp) },
            singleLine = true,
            shape = RoundedCornerShape(6.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(count: Int, onClose: () -> Unit) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close selection", tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
        },
        title = { Text("$count selected", fontSize = 16.sp) }
    )
}

@Composable
private fun PathBar(
    state: BrowserUiState,
    onOpenDir: (String) -> Unit,
    onArchivePath: (String) -> Unit
) {
    val crumbs = remember(state.dir, state.archive?.name, state.archive?.innerPath) {
        val out = ArrayList<Pair<String, String>>()
        val archive = state.archive
        if (archive != null) {
            out += archive.name to ""
            var acc = ""
            for (part in archive.innerPath.split('/').filter { it.isNotEmpty() }) {
                acc += "$part/"
                out += part to acc
            }
        } else {
            out += "/" to "/"
            var acc = ""
            for (part in state.dir.split('/').filter { it.isNotEmpty() }) {
                acc += "/$part"
                out += part to acc
            }
        }
        out
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        crumbs.forEachIndexed { index, crumb ->
            if (index > 0) {
                Icon(
                    Icons.Filled.ChevronRight,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            val last = index == crumbs.lastIndex
            Text(
                text = crumb.first,
                fontSize = 12.5.sp,
                color = if (last) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                modifier = Modifier
                    .clickable {
                        if (state.inArchive) onArchivePath(crumb.second) else onOpenDir(crumb.second)
                    }
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun ClipboardBar(clipboard: Clipboard, onClear: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.ContentPaste,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "${clipboard.files.size} item(s) on clipboard — ${if (clipboard.move) "move" else "copy"}",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClear) { Text("Clear", fontSize = 12.sp) }
        }
    }
}

@Composable
private fun PermissionBanner(onGrant: () -> Unit, onDismiss: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.onPrimaryContainer
            )
            Spacer(Modifier.width(8.dp))
            Text(
                "Grant \"All files access\" to browse and modify every storage",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onGrant) { Text("Grant", fontSize = 12.sp) }
            TextButton(onClick = onDismiss) { Text("Later", fontSize = 12.sp) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: FsEntry,
    selected: Boolean,
    selecting: Boolean,
    inArchive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val background = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f) else Color.Transparent
    val context = LocalContext.current
    val subtitleText = remember(entry, inArchive) { subtitle(entry, inArchive) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier.size(38.dp),
            contentAlignment = Alignment.Center
        ) {
            if (!inArchive && entry.kind == EntryKind.IMAGE) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(entry.path))
                        .size(96, 96)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(5.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = iconFor(entry),
                    contentDescription = null,
                    modifier = Modifier.size(30.dp),
                    tint = tintFor(entry)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                fontSize = 14.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = subtitleText,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (entry.encrypted) {
            Icon(
                Icons.Filled.Lock,
                contentDescription = "Encrypted",
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(8.dp))
        }
        if (selecting) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
}

private fun iconFor(entry: FsEntry): ImageVector = when {
    entry.isDirectory -> Icons.Filled.Folder
    entry.kind == EntryKind.ARCHIVE -> Icons.Filled.Archive
    entry.kind == EntryKind.IMAGE -> Icons.Filled.Image
    entry.kind == EntryKind.VIDEO -> Icons.Filled.Movie
    entry.kind == EntryKind.TEXT -> Icons.Filled.Description
    else -> Icons.Filled.InsertDriveFile
}

private fun tintFor(entry: FsEntry): Color = when {
    entry.isDirectory -> Color(0xFFFFCA28)
    entry.kind == EntryKind.ARCHIVE -> Color(0xFF9CCC65)
    entry.kind == EntryKind.IMAGE -> Color(0xFF4FC3F7)
    entry.kind == EntryKind.VIDEO -> Color(0xFFBA68C8)
    entry.kind == EntryKind.AUDIO -> Color(0xFFFF8A65)
    entry.kind == EntryKind.TEXT -> Color(0xFF80CBC4)
    else -> Color(0xFF90A4AE)
}

private fun subtitle(entry: FsEntry, inArchive: Boolean): String {
    if (entry.isDirectory) return "Folder"
    val parts = ArrayList<String>()
    if (entry.size >= 0) parts += FileOps.humanSize(entry.size)
    if (inArchive && entry.packedSize > 0) parts += "packed ${FileOps.humanSize(entry.packedSize)}"
    if (entry.packedSize > 0 && entry.packedSize < entry.size && entry.size > 0) {
        val ratio = (entry.packedSize * 100 / entry.size).coerceIn(0, 100)
        parts += "$ratio%"
    }
    val date = FileOps.humanDate(entry.modified)
    if (date.isNotEmpty()) parts += date
    entry.format?.let { parts += it.label }
    return parts.joinToString("  ·  ")
}

@Composable
private fun BrowserBottomBar(
    state: BrowserUiState,
    onUp: () -> Unit,
    onHome: () -> Unit,
    onRefresh: () -> Unit,
    onNewFolder: () -> Unit,
    onPaste: () -> Unit,
    onSelectAll: () -> Unit,
    onShowHidden: () -> Unit,
    onStorages: () -> Unit,
    onExtract: () -> Unit,
    onOpenFile: () -> Unit,
    onSettings: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarButton(Icons.Filled.ArrowUpward, "Up", onClick = onUp)
            BarButton(Icons.Filled.Home, "Home", onClick = onHome)
            BarButton(Icons.Filled.Refresh, "Refresh", onClick = onRefresh)
            BarButton(Icons.Filled.CreateNewFolder, "New", onClick = onNewFolder)
            BarButton(
                Icons.Filled.ContentPaste,
                "Paste",
                enabled = state.clipboard != null && !state.inArchive,
                onClick = onPaste
            )
            Box {
                BarButton(Icons.Filled.MoreVert, "More", onClick = { menu = true })
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Open file…") },
                        onClick = {
                            menu = false
                            onOpenFile()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Select all") },
                        onClick = {
                            menu = false
                            onSelectAll()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text(if (state.settings.showHidden) "Hide hidden" else "Show hidden") },
                        onClick = {
                            menu = false
                            onShowHidden()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Extract archive to…") },
                        onClick = {
                            menu = false
                            onExtract()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Storage") },
                        onClick = {
                            menu = false
                            onStorages()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Settings") },
                        onClick = {
                            menu = false
                            onSettings()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionBottomBar(
    state: BrowserUiState,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onCompress: () -> Unit,
    onExtract: () -> Unit,
    onSaveCopy: () -> Unit,
    onText: () -> Unit,
    onProperties: () -> Unit
) {
    val single = state.selection.size == 1 && state.selection.firstOrNull()?.isDirectory == false
    Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 4.dp, horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarButton(Icons.Filled.ContentCopy, "Copy", enabled = !state.inArchive, onClick = onCopy)
            BarButton(Icons.Filled.DriveFileMove, "Move", enabled = !state.inArchive, onClick = onMove)
            BarButton(Icons.Filled.Delete, "Delete", enabled = !state.inArchive, onClick = onDelete)
            BarButton(Icons.Filled.Edit, "Rename", enabled = state.selected.size == 1 && !state.inArchive, onClick = onRename)
            BarButton(
                Icons.Filled.Archive,
                "Compress",
                enabled = !state.inArchive,
                onClick = onCompress
            )
            BarButton(
                Icons.Filled.Storage,
                "Extract",
                enabled = state.inArchive || state.selection.any { it.format != null },
                onClick = onExtract
            )
            BarButton(Icons.Filled.Description, "Text", enabled = single, onClick = onText)
            BarButton(Icons.Filled.Save, "Save", enabled = single, onClick = onSaveCopy)
            BarButton(Icons.Filled.Info, "Info", onClick = onProperties)
        }
    }
}

@Composable
private fun BarButton(
    icon: ImageVector,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val tint = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f)
    Column(
        modifier = Modifier
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        Text(label, fontSize = 10.sp, color = tint)
    }
}
