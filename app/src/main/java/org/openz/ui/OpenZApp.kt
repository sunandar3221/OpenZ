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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.openz.core.archive.ArchiveFormat
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.data.ViewMode
import org.openz.text.TextEditorApp
import java.io.File

sealed interface AppDialog {
    data object NewFolder : AppDialog
    data class Rename(val entry: FsEntry) : AppDialog
    data object DeleteConfirm : AppDialog
    data class DeleteSingle(val entry: FsEntry) : AppDialog
    data class Properties(val entry: FsEntry) : AppDialog
    data object Compress : AppDialog
    data object Extract : AppDialog
    data object Storages : AppDialog
    data object Plugins : AppDialog
}

private enum class SearchFilter(val label: String, val color: Color) {
    FOLDERS("Folders", Color(0xFFD9383A)),
    APK("APK", Color(0xFFD97838)),
    ARCHIVES("Archives", Color(0xFFE09F1F)),
    AUDIO("Audio", Color(0xFFA828C8)),
    DOCUMENTS("Documents", Color(0xFF2B7DE9))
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
    var activeFilter by remember { mutableStateOf<SearchFilter?>(null) }
    var storageDropdownOpen by remember { mutableStateOf(false) }
    var viewSortOpen by remember { mutableStateOf(false) }
    var fabMenuOpen by remember { mutableStateOf(false) }
    var contextEntry by remember { mutableStateOf<FsEntry?>(null) }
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

    val canGoBack = dialog != null || contextEntry != null || storageDropdownOpen || viewSortOpen ||
        fabMenuOpen || textView != null || settingsOpen || searching ||
        state.selected.isNotEmpty() || state.inArchive || File(state.dir).parentFile != null

    BackHandler(enabled = canGoBack) {
        when {
            dialog != null -> dialog = null
            contextEntry != null -> contextEntry = null
            storageDropdownOpen -> storageDropdownOpen = false
            viewSortOpen -> viewSortOpen = false
            fabMenuOpen -> fabMenuOpen = false
            textView != null -> vm.closeText()
            settingsOpen -> settingsOpen = false
            searching -> {
                searching = false
                activeFilter = null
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

    val filteredEntries = remember(state.visibleEntries, searching, activeFilter) {
        if (!searching || activeFilter == null) {
            state.visibleEntries
        } else {
            state.visibleEntries.filter { entry ->
                when (activeFilter) {
                    SearchFilter.FOLDERS -> entry.isDirectory
                    SearchFilter.APK -> !entry.isDirectory && entry.name.endsWith(".apk", ignoreCase = true)
                    SearchFilter.ARCHIVES -> entry.kind == EntryKind.ARCHIVE
                    SearchFilter.AUDIO -> entry.kind == EntryKind.AUDIO
                    SearchFilter.DOCUMENTS -> entry.kind == EntryKind.TEXT
                    null -> true
                }
            }
        }
    }

    val hasParent = state.inArchive || File(state.dir).parentFile != null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            Column(modifier = Modifier.background(MaterialTheme.colorScheme.surface)) {
                if (state.selected.isNotEmpty()) {
                    SelectionTopBar(
                        count = state.selected.size,
                        onClose = vm::clearSelection
                    )
                } else if (searching) {
                    SearchTopBar(
                        query = state.query,
                        onQuery = vm::setQuery,
                        onBack = {
                            searching = false
                            activeFilter = null
                            vm.setQuery("")
                        },
                        onViewSort = { viewSortOpen = !viewSortOpen },
                        onOverflow = {
                            storageDropdownOpen = false
                            viewSortOpen = false
                        },
                        onMultiSelect = vm::selectAll,
                        onNewFolder = { dialog = AppDialog.NewFolder },
                        onCompress = { dialog = AppDialog.Compress },
                        onOpenFile = { openFileLauncher.launch(arrayOf("*/*")) },
                        onPlugins = {
                            vm.refreshPlugins()
                            dialog = AppDialog.Plugins
                        },
                        onSettings = {
                            vm.refreshPrivilege()
                            settingsOpen = true
                        }
                    )
                    SearchFilterRow(
                        active = activeFilter,
                        onSelect = { activeFilter = if (activeFilter == it) null else it }
                    )
                } else {
                    BrowserTopBar(
                        state = state,
                        onBack = vm::up,
                        onToggleStorageDropdown = {
                            viewSortOpen = false
                            storageDropdownOpen = !storageDropdownOpen
                        },
                        onToggleSearch = {
                            storageDropdownOpen = false
                            viewSortOpen = false
                            searching = true
                        },
                        onToggleViewSort = {
                            storageDropdownOpen = false
                            viewSortOpen = !viewSortOpen
                        },
                        onMultiSelect = vm::selectAll,
                        onNewFolder = { dialog = AppDialog.NewFolder },
                        onCompress = { dialog = AppDialog.Compress },
                        onOpenFile = { openFileLauncher.launch(arrayOf("*/*")) },
                        onExtractHere = { vm.extractHere() },
                        onRefresh = vm::refresh,
                        onPlugins = {
                            vm.refreshPlugins()
                            dialog = AppDialog.Plugins
                        },
                        onSettings = {
                            vm.refreshPrivilege()
                            settingsOpen = true
                        }
                    )
                }
            }
        },
        bottomBar = {
            if (state.selected.isNotEmpty()) {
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
        },
        floatingActionButton = {
            if (state.selected.isEmpty() && !state.inArchive) {
                Column(horizontalAlignment = Alignment.End) {
                    if (fabMenuOpen) {
                        FabMenuCard(
                            onNewFolder = {
                                fabMenuOpen = false
                                dialog = AppDialog.NewFolder
                            },
                            onCreateArchive = {
                                fabMenuOpen = false
                                dialog = AppDialog.Compress
                            },
                            onOpenFile = {
                                fabMenuOpen = false
                                openFileLauncher.launch(arrayOf("*/*"))
                            }
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    if (state.clipboard != null) {
                        SmallFloatingActionButton(
                            onClick = vm::paste,
                            shape = CircleShape,
                            containerColor = Color(0xFF252635),
                            contentColor = Color(0xFFB5B0EB)
                        ) {
                            Icon(Icons.Filled.ContentPaste, contentDescription = "Paste")
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    FloatingActionButton(
                        onClick = { fabMenuOpen = !fabMenuOpen },
                        shape = CircleShape,
                        containerColor = Color(0xFF8C88C8),
                        contentColor = Color.White,
                        elevation = FloatingActionButtonDefaults.elevation(4.dp)
                    ) {
                        Icon(
                            if (fabMenuOpen) Icons.Filled.Close else Icons.Filled.Add,
                            contentDescription = "Create"
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (!allFiles && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    PermissionBanner(
                        onGrant = { requestAllFiles(context, allFilesLauncher) },
                        onDismiss = { allFiles = true }
                    )
                }
                state.clipboard?.let { ClipboardBar(it, onClear = vm::clearClipboard) }

                if (state.entries.isEmpty() && state.loading) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else if (state.settings.viewMode == ViewMode.GRID) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (hasParent) {
                            item(key = "..") {
                                ParentGridItem(onClick = vm::up)
                            }
                        }
                        gridItems(
                            items = filteredEntries,
                            key = { it.path }
                        ) { entry ->
                            EntryGridItem(
                                entry = entry,
                                selected = entry.name in state.selected,
                                inArchive = state.inArchive,
                                onClick = {
                                    if (state.selected.isEmpty()) vm.click(entry) else vm.toggleSelect(entry.name)
                                },
                                onLongClick = {
                                    if (state.selected.isEmpty()) contextEntry = entry else vm.toggleSelect(entry.name)
                                }
                            )
                        }
                    }
                } else {
                    val compact = state.settings.viewMode == ViewMode.COMPACT
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 84.dp)
                    ) {
                        if (hasParent) {
                            item(key = "..") {
                                ParentRow(compact = compact, onClick = vm::up)
                            }
                        }
                        items(
                            items = filteredEntries,
                            key = { it.path },
                            contentType = { it.kind }
                        ) { entry ->
                            EntryRow(
                                entry = entry,
                                selected = entry.name in state.selected,
                                selecting = state.selected.isNotEmpty(),
                                inArchive = state.inArchive,
                                compact = compact,
                                onClick = {
                                    if (state.selected.isEmpty()) vm.click(entry) else vm.toggleSelect(entry.name)
                                },
                                onLongClick = {
                                    if (state.selected.isEmpty()) contextEntry = entry else vm.toggleSelect(entry.name)
                                }
                            )
                        }
                        if (filteredEntries.isEmpty()) {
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

            // Storage / Path dropdown panel (Screenshot 2)
            if (storageDropdownOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { storageDropdownOpen = false }
                        .zIndex(10f)
                ) {
                    StorageDropdownPanel(
                        roots = vm.storageRoots(),
                        onSelect = { path ->
                            storageDropdownOpen = false
                            vm.openDir(path)
                        }
                    )
                }
            }

            // View & Sort options popup (Screenshot 3)
            if (viewSortOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { viewSortOpen = false }
                        .zIndex(10f)
                ) {
                    ViewSortPopup(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 4.dp, end = 8.dp),
                        viewMode = state.settings.viewMode,
                        showHidden = state.settings.showHidden,
                        sortBy = state.settings.sortBy,
                        ascending = state.settings.ascending,
                        onViewMode = { vm.setViewMode(it) },
                        onToggleHidden = vm::toggleShowHidden,
                        onSortBy = { vm.setSort(it, state.settings.ascending) },
                        onToggleDescending = { vm.setSort(state.settings.sortBy, !state.settings.ascending) }
                    )
                }
            }
        }
    }

    // Item Context Action Bottom Sheet (Screenshot 6)
    contextEntry?.let { entry ->
        ItemContextBottomSheet(
            entry = entry,
            inArchive = state.inArchive,
            onDismiss = { contextEntry = null },
            onOpen = {
                contextEntry = null
                vm.click(entry)
            },
            onCompress = {
                contextEntry = null
                vm.toggleSelect(entry.name)
                dialog = AppDialog.Compress
            },
            onInfo = {
                contextEntry = null
                dialog = AppDialog.Properties(entry)
            },
            onCopy = {
                contextEntry = null
                vm.copySingle(entry, move = false)
            },
            onCut = {
                contextEntry = null
                vm.copySingle(entry, move = true)
            },
            onDelete = {
                contextEntry = null
                if (state.settings.confirmDelete) dialog = AppDialog.DeleteSingle(entry)
                else vm.deleteSingle(entry)
            },
            onRename = {
                contextEntry = null
                dialog = AppDialog.Rename(entry)
            },
            onSelect = {
                contextEntry = null
                vm.toggleSelect(entry.name)
            }
        )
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
        is AppDialog.DeleteSingle -> ConfirmDialog(
            title = "Delete",
            message = "Delete ${current.entry.name}? This cannot be undone.",
            confirmLabel = "Delete",
            onDismiss = { dialog = null },
            onConfirm = {
                vm.deleteSingle(current.entry)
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
            onConfirm = { name, format, password, level, deleteSource ->
                vm.compress(name, format, password, level, deleteSource)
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
    onBack: () -> Unit,
    onToggleStorageDropdown: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleViewSort: () -> Unit,
    onMultiSelect: () -> Unit,
    onNewFolder: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val dirFile = File(state.dir)
    val title = if (state.inArchive) {
        state.archive?.name ?: "Archive"
    } else {
        dirFile.name.ifEmpty { "/" }
    }
    val subtitle = if (state.inArchive) {
        state.archive?.innerPath?.ifEmpty { "/" } ?: "/"
    } else {
        dirFile.parentFile?.absolutePath ?: "/"
    }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color(0xFF252635),
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White
        ),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
            }
        },
        title = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onToggleStorageDropdown() }
                    .padding(vertical = 4.dp)
            ) {
                Text(
                    text = title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = subtitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 13.sp,
                        color = Color(0xFFC4C4D0),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(Modifier.width(4.dp))
                    Canvas(modifier = Modifier.size(7.dp)) {
                        val path = Path().apply {
                            moveTo(size.width, 0f)
                            lineTo(size.width, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        drawPath(path, Color(0xFFC4C4D0))
                    }
                }
            }
        },
        actions = {
            IconButton(onClick = onToggleSearch) {
                Icon(Icons.Filled.Search, contentDescription = "Search")
            }
            IconButton(onClick = onToggleViewSort) {
                Icon(Icons.Filled.ViewList, contentDescription = "View & Sort")
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More")
                }
                OverflowPopupMenu(
                    expanded = menu,
                    inArchive = state.inArchive,
                    onDismiss = { menu = false },
                    onMultiSelect = onMultiSelect,
                    onNewFolder = onNewFolder,
                    onCompress = onCompress,
                    onOpenFile = onOpenFile,
                    onExtractHere = onExtractHere,
                    onRefresh = onRefresh,
                    onPlugins = onPlugins,
                    onSettings = onSettings
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    onViewSort: () -> Unit,
    onOverflow: () -> Unit,
    onMultiSelect: () -> Unit,
    onNewFolder: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color(0xFF252635),
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White
        ),
        navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Exit search")
            }
        },
        title = {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (query.isEmpty()) {
                    Text("Search", color = Color(0xFFA8A8B6), fontSize = 18.sp)
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = Color(0xFFF0F0F4), fontSize = 18.sp),
                    cursorBrush = SolidColor(Color(0xFFB5B0EB)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                )
            }
        },
        actions = {
            IconButton(onClick = { onQuery("") }) {
                Icon(
                    Icons.Filled.Close,
                    contentDescription = "Clear",
                    tint = if (query.isEmpty()) Color(0xFF787886) else Color.White
                )
            }
            IconButton(onClick = onViewSort) {
                Icon(Icons.Filled.ViewList, contentDescription = "View & Sort")
            }
            Box {
                IconButton(onClick = {
                    onOverflow()
                    menu = true
                }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More")
                }
                OverflowPopupMenu(
                    expanded = menu,
                    inArchive = false,
                    onDismiss = { menu = false },
                    onMultiSelect = onMultiSelect,
                    onNewFolder = onNewFolder,
                    onCompress = onCompress,
                    onOpenFile = onOpenFile,
                    onExtractHere = {},
                    onRefresh = {},
                    onPlugins = onPlugins,
                    onSettings = onSettings
                )
            }
        }
    )
}

@Composable
private fun SearchFilterRow(
    active: SearchFilter?,
    onSelect: (SearchFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF252635))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SearchFilter.entries.forEach { filter ->
            val selected = active == filter
            val icon = when (filter) {
                SearchFilter.FOLDERS -> Icons.Filled.Folder
                SearchFilter.APK -> Icons.Filled.Android
                SearchFilter.ARCHIVES -> Icons.Filled.Archive
                SearchFilter.AUDIO -> Icons.Filled.MusicNote
                SearchFilter.DOCUMENTS -> Icons.Filled.Description
            }
            Row(
                modifier = Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(if (selected) filter.color.copy(alpha = 0.22f) else Color(0xFF1C1D2A))
                    .border(1.5.dp, filter.color, CircleShape)
                    .clickable { onSelect(filter) }
                    .padding(horizontal = if (filter == SearchFilter.FOLDERS) 9.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(icon, contentDescription = filter.label, tint = filter.color, modifier = Modifier.size(16.dp))
                if (filter != SearchFilter.FOLDERS) {
                    Spacer(Modifier.width(6.dp))
                    Text(filter.label, color = Color(0xFFF0F0F4), fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun OverflowPopupMenu(
    expanded: Boolean,
    inArchive: Boolean,
    onDismiss: () -> Unit,
    onMultiSelect: () -> Unit,
    onNewFolder: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 215.dp)
            .background(Color(0xFF252635))
    ) {
        OverflowItem(Icons.Filled.CheckBox, "Multi-select") {
            onDismiss()
            onMultiSelect()
        }
        if (!inArchive) {
            OverflowItem(Icons.Filled.CreateNewFolder, "New folder") {
                onDismiss()
                onNewFolder()
            }
            OverflowItem(Icons.Filled.Archive, "Create archive") {
                onDismiss()
                onCompress()
            }
        } else {
            OverflowItem(Icons.Filled.Storage, "Extract archive here") {
                onDismiss()
                onExtractHere()
            }
        }
        OverflowItem(Icons.Filled.FileOpen, "Open file…") {
            onDismiss()
            onOpenFile()
        }
        OverflowItem(Icons.Filled.Refresh, "Refresh") {
            onDismiss()
            onRefresh()
        }
        OverflowItem(Icons.Filled.Extension, "Plugins") {
            onDismiss()
            onPlugins()
        }
        OverflowItem(Icons.Filled.Settings, "Settings") {
            onDismiss()
            onSettings()
        }
    }
}

@Composable
private fun OverflowItem(icon: ImageVector, label: String, onClick: () -> Unit) {
    DropdownMenuItem(
        leadingIcon = { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp)) },
        text = { Text(label, color = Color(0xFFF0F0F4), fontSize = 15.5.sp) },
        onClick = onClick
    )
}

@Composable
private fun StorageDropdownPanel(
    roots: List<File>,
    onSelect: (String) -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {},
        shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
        color = Color(0xFF1A1A20),
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 8.dp)) {
            roots.forEachIndexed { index, root ->
                val isPrimary = index == 0
                val stats = remember(root.absolutePath) { FileOps.storageStats(root) }
                val label = when {
                    isPrimary -> "Internal storage"
                    root.name.isEmpty() -> "Root"
                    else -> root.name
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(root.absolutePath) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isPrimary) Icons.Filled.SdStorage else Icons.Filled.Folder,
                        contentDescription = null,
                        tint = if (isPrimary) Color(0xFF4CAF50) else Color(0xFFF5A623),
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(label, fontSize = 15.5.sp, color = Color(0xFFF0F0F4))
                        Text(root.absolutePath, fontSize = 12.5.sp, color = Color(0xFF9A9AA6), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (stats != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(FileOps.humanSize(stats.first), fontSize = 12.5.sp, color = Color(0xFFC4C4D0))
                            Text(FileOps.humanSize(stats.second), fontSize = 12.5.sp, color = Color(0xFF9A9AA6))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewSortPopup(
    modifier: Modifier = Modifier,
    viewMode: ViewMode,
    showHidden: Boolean,
    sortBy: SortBy,
    ascending: Boolean,
    onViewMode: (ViewMode) -> Unit,
    onToggleHidden: () -> Unit,
    onSortBy: (SortBy) -> Unit,
    onToggleDescending: () -> Unit
) {
    Surface(
        modifier = modifier
            .fillMaxWidth(0.80f)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {},
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFF252635),
        shadowElevation = 10.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text("View", fontSize = 15.sp, color = Color(0xFFF0F0F4))
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ViewSortTile(Icons.Filled.ViewList, "Detailed", viewMode == ViewMode.DETAILED) { onViewMode(ViewMode.DETAILED) }
                ViewSortTile(Icons.Filled.ViewStream, "Compact", viewMode == ViewMode.COMPACT) { onViewMode(ViewMode.COMPACT) }
                ViewSortTile(Icons.Filled.GridView, "Grid", viewMode == ViewMode.GRID) { onViewMode(ViewMode.GRID) }
                Spacer(Modifier.width(8.dp))
                ViewSortTile(
                    if (showHidden) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                    "Hidden",
                    showHidden,
                    onClick = onToggleHidden
                )
            }

            Spacer(Modifier.height(16.dp))
            Text("Sort by", fontSize = 15.sp, color = Color(0xFFF0F0F4))
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ViewSortTile(Icons.Filled.SortByAlpha, "Name", sortBy == SortBy.NAME) { onSortBy(SortBy.NAME) }
                ViewSortTile(Icons.Filled.Storage, "Size", sortBy == SortBy.SIZE) { onSortBy(SortBy.SIZE) }
                ViewSortTile(Icons.Filled.Schedule, "Date", sortBy == SortBy.DATE) { onSortBy(SortBy.DATE) }
                ViewSortTile(Icons.Filled.InsertDriveFile, "Type", sortBy == SortBy.TYPE) { onSortBy(SortBy.TYPE) }
                ViewSortTile(Icons.Filled.ArrowDownward, "Descending", !ascending, onClick = onToggleDescending)
            }
        }
    }
}

@Composable
private fun ViewSortTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .width(26.dp)
                .height(3.dp)
                .background(if (active) Color(0xFF8C88C8) else Color.Transparent, RoundedCornerShape(2.dp))
        )
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.5.sp, color = Color(0xFFE0E0EA), maxLines = 1)
    }
}

@Composable
private fun FabMenuCard(
    onNewFolder: () -> Unit,
    onCreateArchive: () -> Unit,
    onOpenFile: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF252635),
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            FabMenuRow(Icons.Filled.CreateNewFolder, "New folder", onNewFolder)
            FabMenuRow(Icons.Filled.Archive, "Create archive", onCreateArchive)
            FabMenuRow(Icons.Filled.FileOpen, "Open file…", onOpenFile)
        }
    }
}

@Composable
private fun FabMenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, color = Color(0xFFF0F0F4), fontSize = 14.5.sp)
    }
}

@Composable
private fun ItemContextBottomSheet(
    entry: FsEntry,
    inArchive: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onCompress: () -> Unit,
    onInfo: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onSelect: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.6f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .zIndex(20f)
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {},
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = Color(0xFF1A1A20)
        ) {
            Column(modifier = Modifier.padding(bottom = 12.dp)) {
                Text(
                    text = entry.name,
                    fontSize = 18.sp,
                    color = Color(0xFFF0F0F4),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF484858))
                SheetActionRow(Icons.Filled.FileOpen, "Open", onOpen)
                if (!inArchive) {
                    SheetActionRow(Icons.Filled.Archive, "Compress", onCompress)
                }
                SheetActionRow(Icons.Filled.Info, "Information", onInfo)
                if (!inArchive) {
                    SheetActionRow(Icons.Filled.ContentCopy, "Copy", onCopy)
                    SheetActionRow(Icons.Filled.ContentCut, "Cut", onCut)
                    SheetActionRow(Icons.Filled.Delete, "Delete", onDelete)
                    SheetActionRow(Icons.Filled.Edit, "Rename", onRename)
                }
                SheetActionRow(Icons.Filled.CheckBox, "Select", onSelect)
            }
        }
    }
}

@Composable
private fun SheetActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(20.dp))
        Text(label, fontSize = 15.5.sp, color = Color(0xFFF0F0F4))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SelectionTopBar(count: Int, onClose: () -> Unit) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Color(0xFF252635),
            titleContentColor = Color.White,
            navigationIconContentColor = Color.White
        ),
        navigationIcon = {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close selection")
            }
        },
        title = { Text("$count selected", fontSize = 18.sp, fontWeight = FontWeight.Medium) }
    )
}

@Composable
private fun ClipboardBar(clipboard: Clipboard, onClear: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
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
                fontSize = 12.5.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClear) { Text("Clear", fontSize = 12.sp, color = Color(0xFFB5B0EB)) }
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
                "Grant \"All files access\" to browse every storage",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onGrant) { Text("Grant", fontSize = 12.sp, color = Color(0xFFB5B0EB)) }
            TextButton(onClick = onDismiss) { Text("Later", fontSize = 12.sp, color = Color(0xFF9A9AA6)) }
        }
    }
}

@Composable
private fun ParentRow(compact: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = if (compact) 6.dp else 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ParentFolderIcon(size = if (compact) 32.dp else 42.dp)
        Spacer(Modifier.width(14.dp))
        Text("..", fontSize = if (compact) 14.5.sp else 16.sp, color = Color(0xFFF0F0F4))
    }
}

@Composable
private fun ParentGridItem(onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ParentFolderIcon(size = 44.dp)
        Spacer(Modifier.height(6.dp))
        Text("..", fontSize = 13.sp, color = Color(0xFFF0F0F4))
    }
}

@Composable
private fun ParentFolderIcon(size: androidx.compose.ui.unit.Dp) {
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Filled.Folder,
            contentDescription = null,
            tint = Color(0xFFF5A623),
            modifier = Modifier.fillMaxSize()
        )
        Icon(
            Icons.Filled.ArrowUpward,
            contentDescription = null,
            tint = Color(0xFF6BBF3B),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .size(size * 0.5f)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: FsEntry,
    selected: Boolean,
    selecting: Boolean,
    inArchive: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val background = if (selected) Color(0xFF33314A) else Color.Transparent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        EntryLeadingIcon(entry = entry, inArchive = inArchive, size = if (compact) 32.dp else 42.dp)
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                fontSize = if (compact) 14.5.sp else 16.sp,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                color = Color(0xFFF0F0F4)
            )
            if (!compact) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = leftMeta(entry, inArchive),
                        fontSize = 12.sp,
                        color = Color(0xFF9A9AA6),
                        maxLines = 1
                    )
                    Text(
                        text = FileOps.shortDate(entry.modified),
                        fontSize = 12.sp,
                        color = Color(0xFF9A9AA6),
                        maxLines = 1
                    )
                }
            }
        }
        if (entry.encrypted) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Lock,
                contentDescription = "Encrypted",
                modifier = Modifier.size(14.dp),
                tint = Color(0xFF9A9AA6)
            )
        }
        if (selecting) {
            Spacer(Modifier.width(8.dp))
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) Color(0xFFB5B0EB) else Color(0xFF484858)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryGridItem(
    entry: FsEntry,
    selected: Boolean,
    inArchive: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF33314A) else Color.Transparent)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        EntryLeadingIcon(entry = entry, inArchive = inArchive, size = 44.dp)
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.name,
            fontSize = 12.5.sp,
            color = Color(0xFFF0F0F4),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EntryLeadingIcon(entry: FsEntry, inArchive: Boolean, size: androidx.compose.ui.unit.Dp) {
    val context = LocalContext.current
    Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
        when {
            !inArchive && entry.kind == EntryKind.IMAGE -> {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(entry.path))
                        .size(128, 128)
                        .crossfade(false)
                        .build(),
                    contentDescription = null,
                    modifier = Modifier
                        .size(size * 0.92f)
                        .clip(RoundedCornerShape(6.dp)),
                    contentScale = ContentScale.Crop
                )
            }
            entry.isDirectory -> {
                Icon(
                    Icons.Filled.Folder,
                    contentDescription = null,
                    tint = Color(0xFFF5A623),
                    modifier = Modifier.fillMaxSize()
                )
                folderBadge(entry.name)?.let { badge ->
                    Icon(
                        badge,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(3.dp)
                            .size(size * 0.4f)
                    )
                }
            }
            entry.kind == EntryKind.ARCHIVE -> {
                Box(
                    modifier = Modifier
                        .size(width = size * 0.82f, height = size * 0.95f)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xFFF59E0B)),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFFD97706))
                            .padding(vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = entry.format?.extension?.uppercase()?.take(4) ?: "ZIP",
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            else -> {
                val lower = entry.name.lowercase()
                val isWeb = lower.endsWith(".html") || lower.endsWith(".htm")
                Icon(
                    imageVector = when {
                        isWeb -> Icons.Filled.Public
                        entry.kind == EntryKind.VIDEO -> Icons.Filled.Movie
                        entry.kind == EntryKind.AUDIO -> Icons.Filled.MusicNote
                        entry.kind == EntryKind.TEXT -> Icons.Filled.Description
                        else -> Icons.Filled.InsertDriveFile
                    },
                    contentDescription = null,
                    tint = when {
                        isWeb -> Color(0xFF6B93B8)
                        entry.kind == EntryKind.VIDEO -> Color(0xFFBA68C8)
                        entry.kind == EntryKind.AUDIO -> Color(0xFFA828C8)
                        entry.kind == EntryKind.TEXT -> Color(0xFFC8CCD0)
                        else -> Color(0xFF90A4AE)
                    },
                    modifier = Modifier.size(size * 0.85f)
                )
            }
        }
    }
}

private fun folderBadge(name: String): ImageVector? = when (name.lowercase()) {
    "download", "downloads" -> Icons.Filled.Download
    "documents" -> Icons.Filled.Description
    "pictures", "dcim", "camera" -> Icons.Filled.PhotoLibrary
    "movies" -> Icons.Filled.Movie
    "music" -> Icons.Filled.MusicNote
    "android" -> Icons.Filled.Android
    else -> null
}

private fun leftMeta(entry: FsEntry, inArchive: Boolean): String {
    if (entry.isDirectory) {
        return when {
            entry.childCount == 0 -> "Empty"
            entry.childCount > 0 -> "${entry.childCount} items"
            else -> "Folder"
        }
    }
    val size = if (entry.size >= 0) FileOps.humanSize(entry.size) else ""
    if (inArchive && entry.packedSize > 0) {
        return "$size (${FileOps.humanSize(entry.packedSize)})"
    }
    return size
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
    Surface(color = Color(0xFF252635)) {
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
            BarButton(Icons.Filled.Archive, "Compress", enabled = !state.inArchive, onClick = onCompress)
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
    val tint = if (enabled) Color(0xFFF0F0F4) else Color(0xFFF0F0F4).copy(alpha = 0.3f)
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
