package org.openz.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardDoubleArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SdCard
import androidx.compose.material.icons.filled.SdStorage
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SortByAlpha
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.filled.ViewStream
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import org.openz.core.archive.ArchiveFormat
import org.openz.core.fs.FileOps
import org.openz.core.fs.SafStore
import org.openz.core.fs.SortBy
import org.openz.core.model.EntryKind
import org.openz.core.model.FsEntry
import org.openz.data.ViewMode
import org.openz.text.TextEditorApp
import org.openz.ui.i18n.LocalStrings
import org.openz.ui.i18n.stringsForCode
import java.io.File

sealed interface AppDialog {
    data object NewFolder : AppDialog
    data object NewFile : AppDialog
    data class Rename(val entry: FsEntry) : AppDialog
    data object DeleteConfirm : AppDialog
    data class DeleteSingle(val entry: FsEntry) : AppDialog
    data class Properties(val entry: FsEntry) : AppDialog
    data object Compress : AppDialog
    data object Storages : AppDialog
    data object Plugins : AppDialog
}

private enum class TopPopup { NONE, STORAGE, VIEW_SORT, OVERFLOW, SELECTION_MENU }

private enum class SelectionMode { NONE, ICON_ONLY, FULL_ROW }

private enum class SearchFilter(val label: String, val color: Color) {
    FOLDERS("Folders", Color(0xFFD9383A)),
    APK("APK", Color(0xFFD97838)),
    ARCHIVES("Archives", Color(0xFFE09F1F)),
    AUDIO("Audio", Color(0xFFA828C8)),
    DOCUMENTS("Documents", Color(0xFF2B7DE9))
}

@OptIn(ExperimentalMaterial3Api::class)
data class PickerConfig(
    val allowMultiple: Boolean,
    val onPickUris: (List<Uri>) -> Unit,
    val onCancel: () -> Unit
)

@Composable
fun OpenZApp(vm: BrowserViewModel, pickerConfig: PickerConfig? = null) {
    val state by vm.ui.collectAsStateWithLifecycle()
    val progress by vm.progress.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val textView by vm.textView.collectAsStateWithLifecycle()
    val editor by vm.editor.collectAsStateWithLifecycle()
    val pluginList by vm.plugins.collectAsStateWithLifecycle()
    val storageVolumes by vm.storageVolumes.collectAsStateWithLifecycle()
    val safMounts by vm.safMounts.collectAsStateWithLifecycle()
    val context = LocalContext.current

    CompositionLocalProvider(LocalStrings provides stringsForCode(state.settings.language)) {
        OpenZAppContent(
            vm = vm,
            state = state,
            progress = progress,
            preview = preview,
            textView = textView,
            editor = editor,
            pluginList = pluginList,
            storageVolumes = storageVolumes,
            safMounts = safMounts,
            context = context,
            pickerConfig = pickerConfig
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OpenZAppContent(
    vm: BrowserViewModel,
    state: BrowserUiState,
    progress: ProgressState?,
    preview: File?,
    textView: TextViewState?,
    editor: File?,
    pluginList: List<org.openz.core.plugin.PluginInfo>,
    storageVolumes: List<FileOps.StorageVolumeInfo>,
    safMounts: List<SafStore.SafMount>,
    context: Context,
    pickerConfig: PickerConfig? = null
) {

    val s = LocalStrings.current
    val snackbarHost = remember { SnackbarHostState() }
    var settingsOpen by remember { mutableStateOf(false) }
    var aboutOpen by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<AppDialog?>(null) }
    var searching by remember { mutableStateOf(false) }
    var activeFilter by remember { mutableStateOf<SearchFilter?>(null) }
    var activePopup by remember { mutableStateOf(TopPopup.NONE) }
    var selectionMode by remember { mutableStateOf(SelectionMode.NONE) }
    var selectionActionsOpen by remember { mutableStateOf(false) }
    var fabMenuOpen by remember { mutableStateOf(false) }
    var contextEntry by remember { mutableStateOf<FsEntry?>(null) }
    var tappedFile by remember { mutableStateOf<FsEntry?>(null) }
    var hasStorage by remember { mutableStateOf(hasStoragePermission(context)) }

    val inMultiSelect = !state.inExtractPicker && (selectionMode != SelectionMode.NONE || state.selected.isNotEmpty())

    val openFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.openUri(it) } }
    val saveCopyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> uri?.let { vm.exportSelection(it) } }
    val safTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { vm.addSafMount(it) } }
    val addToArchiveLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { vm.addFileToOpenArchive(it) } }

    val allFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hasStorage = hasStoragePermission(context)
        if (hasStorage) {
            vm.refresh()
            vm.refreshStorages()
        }
    }
    val legacyLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        hasStorage = hasStoragePermission(context)
        if (hasStorage) {
            vm.refresh()
            vm.refreshStorages()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val now = hasStoragePermission(context)
                if (now != hasStorage) {
                    hasStorage = now
                    if (now) {
                        vm.refresh()
                        vm.refreshStorages()
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        vm.messages.collect { snackbarHost.showSnackbar(it) }
    }
    LaunchedEffect(state.dir, state.archive, state.safStack) {
        selectionMode = SelectionMode.NONE
        activePopup = TopPopup.NONE
    }
    LaunchedEffect(state.selected.isEmpty(), selectionMode) {
        if (selectionMode == SelectionMode.ICON_ONLY && state.selected.isEmpty()) {
            selectionMode = SelectionMode.NONE
        }
    }

    if (pickerConfig == null && !state.settings.onboardingDone) {
        OnboardingScreen(onFinish = vm::completeOnboarding)
        return
    }

    if (!hasStorage) {
        MandatoryStoragePermissionScreen(
            onGrant = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    requestAllFiles(context, allFilesLauncher)
                } else {
                    legacyLauncher.launch(
                        arrayOf(
                            android.Manifest.permission.READ_EXTERNAL_STORAGE,
                            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
                        )
                    )
                }
            }
        )
        return
    }

    val canGoBack = dialog != null || contextEntry != null || tappedFile != null || selectionActionsOpen ||
        activePopup != TopPopup.NONE || fabMenuOpen || textView != null || settingsOpen || aboutOpen ||
        searching || inMultiSelect || state.inExtractPicker || state.inArchive || state.inSaf || File(state.dir).parentFile != null

    BackHandler(enabled = canGoBack) {
        when {
            dialog != null -> dialog = null
            contextEntry != null -> contextEntry = null
            tappedFile != null -> tappedFile = null
            selectionActionsOpen -> selectionActionsOpen = false
            activePopup != TopPopup.NONE -> activePopup = TopPopup.NONE
            fabMenuOpen -> fabMenuOpen = false
            textView != null -> vm.closeText()
            settingsOpen -> settingsOpen = false
            aboutOpen -> aboutOpen = false
            searching -> {
                searching = false
                activeFilter = null
                vm.setQuery("")
            }
            inMultiSelect -> {
                selectionMode = SelectionMode.NONE
                vm.clearSelection()
            }
            state.inExtractPicker -> {
                if (state.inSaf || File(state.dir).parentFile != null) vm.up()
                else vm.cancelExtractPicker()
            }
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

    if (aboutOpen) {
        AboutScreen(onBack = { aboutOpen = false })
        return
    }

    if (settingsOpen) {
        SettingsScreen(
            settings = state.settings,
            shizukuAvailable = state.shizukuAvailable,
            shizukuGranted = state.shizukuGranted,
            onBack = { settingsOpen = false },
            onShowHidden = vm::toggleShowHidden,
            onThemeMode = vm::setThemeMode,
            onConfirmDelete = vm::setConfirmDelete,
            onLevel = vm::setCompressionLevel,
            onLanguage = vm::setLanguage,
            onAddPassword = vm::addSavedPassword,
            onClearPasswords = vm::clearSavedPasswords,
            onClearCache = vm::clearCache,
            onAutoCleanCache = vm::setAutoCleanCache,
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

    val hasParent = state.inArchive || state.inSaf || File(state.dir).parentFile != null
    val selectedBytes = remember(state.selected, state.entries) {
        if (state.selected.isEmpty()) 0L
        else state.entries.sumOf { if (!it.isDirectory && it.name in state.selected) it.size.coerceAtLeast(0L) else 0L }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHost) },
        topBar = {
            Column(modifier = Modifier.background(if (inMultiSelect) Color(0xFF1A1A20) else MaterialTheme.colorScheme.surface)) {
                if (inMultiSelect) {
                    SelectionTopBar(
                        selectedCount = state.selected.size,
                        totalCount = filteredEntries.size,
                        selectedBytes = selectedBytes,
                        selectionMenuOpen = activePopup == TopPopup.SELECTION_MENU,
                        overflowOpen = activePopup == TopPopup.OVERFLOW,
                        inArchive = state.inArchive,
                        onBack = {
                            selectionMode = SelectionMode.NONE
                            activePopup = TopPopup.NONE
                            vm.clearSelection()
                        },
                        onToggleSelectionMenu = {
                            activePopup = if (activePopup == TopPopup.SELECTION_MENU) TopPopup.NONE else TopPopup.SELECTION_MENU
                        },
                        onDismissPopup = { activePopup = TopPopup.NONE },
                        onSelectAll = {
                            activePopup = TopPopup.NONE
                            vm.selectAll()
                        },
                        onInvertSelection = {
                            activePopup = TopPopup.NONE
                            vm.invertSelection(filteredEntries.map { it.name })
                        },
                        onDeselectAll = {
                            activePopup = TopPopup.NONE
                            vm.clearSelection()
                            if (selectionMode == SelectionMode.ICON_ONLY) {
                                selectionMode = SelectionMode.NONE
                            }
                        },
                        onBatchActions = {
                            activePopup = TopPopup.NONE
                            selectionActionsOpen = true
                        },
                        onToggleViewSort = {
                            activePopup = if (activePopup == TopPopup.VIEW_SORT) TopPopup.NONE else TopPopup.VIEW_SORT
                        },
                        onToggleOverflow = {
                            activePopup = if (activePopup == TopPopup.OVERFLOW) TopPopup.NONE else TopPopup.OVERFLOW
                        },
                        onNewFolder = { dialog = AppDialog.NewFolder },
                        onNewFile = { dialog = AppDialog.NewFile },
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
                        },
                        onAbout = { aboutOpen = true }
                    )
                } else if (pickerConfig != null) {
                    PickerTopBar(
                        title = if (pickerConfig.allowMultiple) s.selectFiles else s.selectFile,
                        subtitle = state.safStack.lastOrNull()?.first
                            ?: state.archive?.name
                            ?: File(state.dir).name.ifEmpty { "/" },
                        searching = searching,
                        query = state.query,
                        onQuery = vm::setQuery,
                        onCloseSearch = {
                            searching = false
                            vm.setQuery("")
                        },
                        onOpenSearch = { searching = true },
                        onCancel = pickerConfig.onCancel,
                        onToggleStorage = {
                            if (activePopup != TopPopup.STORAGE) vm.refreshStorages()
                            activePopup = if (activePopup == TopPopup.STORAGE) TopPopup.NONE else TopPopup.STORAGE
                        },
                        onToggleViewSort = {
                            activePopup = if (activePopup == TopPopup.VIEW_SORT) TopPopup.NONE else TopPopup.VIEW_SORT
                        }
                    )
                } else if (state.inExtractPicker) {
                    ExtractDestinationTopBar(
                        state = state,
                        overflowOpen = activePopup == TopPopup.OVERFLOW,
                        onDismissPopup = { activePopup = TopPopup.NONE },
                        onCancel = {
                            activePopup = TopPopup.NONE
                            vm.cancelExtractPicker()
                        },
                        onToggleStorageDropdown = {
                            if (activePopup != TopPopup.STORAGE) vm.refreshStorages()
                            activePopup = if (activePopup == TopPopup.STORAGE) TopPopup.NONE else TopPopup.STORAGE
                        },
                        onNewFolder = {
                            activePopup = TopPopup.NONE
                            dialog = AppDialog.NewFolder
                        },
                        onToggleViewSort = {
                            activePopup = if (activePopup == TopPopup.VIEW_SORT) TopPopup.NONE else TopPopup.VIEW_SORT
                        },
                        onToggleOverflow = {
                            activePopup = if (activePopup == TopPopup.OVERFLOW) TopPopup.NONE else TopPopup.OVERFLOW
                        },
                        onRefresh = vm::refresh,
                        onSettings = {
                            vm.refreshPrivilege()
                            settingsOpen = true
                        },
                        onAbout = { aboutOpen = true }
                    )
                } else if (searching) {
                    SearchTopBar(
                        query = state.query,
                        inArchive = state.inArchive,
                        onQuery = vm::setQuery,
                        onBack = {
                            searching = false
                            activeFilter = null
                            activePopup = TopPopup.NONE
                            vm.setQuery("")
                        },
                        overflowOpen = activePopup == TopPopup.OVERFLOW,
                        onDismissPopup = { activePopup = TopPopup.NONE },
                        onViewSort = {
                            activePopup = if (activePopup == TopPopup.VIEW_SORT) TopPopup.NONE else TopPopup.VIEW_SORT
                        },
                        onOverflow = {
                            activePopup = if (activePopup == TopPopup.OVERFLOW) TopPopup.NONE else TopPopup.OVERFLOW
                        },
                        onMultiSelect = {
                            vm.clearSelection()
                            selectionMode = SelectionMode.FULL_ROW
                        },
                        onNewFolder = { dialog = AppDialog.NewFolder },
                        onNewFile = { dialog = AppDialog.NewFile },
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
                        },
                        onAbout = { aboutOpen = true }
                    )
                    SearchFilterRow(
                        active = activeFilter,
                        onSelect = { activeFilter = if (activeFilter == it) null else it }
                    )
                } else {
                    BrowserTopBar(
                        state = state,
                        overflowOpen = activePopup == TopPopup.OVERFLOW,
                        onDismissPopup = { activePopup = TopPopup.NONE },
                        onBack = vm::up,
                        onToggleStorageDropdown = {
                            if (activePopup != TopPopup.STORAGE) vm.refreshStorages()
                            activePopup = if (activePopup == TopPopup.STORAGE) TopPopup.NONE else TopPopup.STORAGE
                        },
                        onToggleSearch = {
                            activePopup = TopPopup.NONE
                            searching = true
                        },
                        onToggleViewSort = {
                            activePopup = if (activePopup == TopPopup.VIEW_SORT) TopPopup.NONE else TopPopup.VIEW_SORT
                        },
                        onToggleOverflow = {
                            activePopup = if (activePopup == TopPopup.OVERFLOW) TopPopup.NONE else TopPopup.OVERFLOW
                        },
                        onMultiSelect = {
                            vm.clearSelection()
                            selectionMode = SelectionMode.FULL_ROW
                        },
                        onNewFolder = { dialog = AppDialog.NewFolder },
                        onNewFile = { dialog = AppDialog.NewFile },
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
                        },
                        onAbout = { aboutOpen = true }
                    )
                }
            }
        },
        floatingActionButton = {
            if (pickerConfig != null) {
                if (pickerConfig.allowMultiple && state.selected.isNotEmpty()) {
                    FloatingActionButton(
                        onClick = { vm.resolvePickUris(state.selection, pickerConfig.onPickUris) },
                        shape = CircleShape,
                        containerColor = Color(0xFF8C8CE0),
                        contentColor = Color.White,
                        elevation = FloatingActionButtonDefaults.elevation(6.dp)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = s.select)
                    }
                }
            } else if (state.inExtractPicker) {
                FloatingActionButton(
                    onClick = {
                        activePopup = TopPopup.NONE
                        vm.confirmExtractHere()
                    },
                    shape = CircleShape,
                    containerColor = Color(0xFF8C8CE0),
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(6.dp)
                ) {
                    Icon(
                        Icons.Filled.KeyboardDoubleArrowDown,
                        contentDescription = s.extractHere,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else if (inMultiSelect) {
                FloatingActionButton(
                    onClick = { selectionActionsOpen = true },
                    shape = CircleShape,
                    containerColor = Color(0xFF8C8CE0),
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(6.dp)
                ) {
                    Icon(Icons.Filled.Check, contentDescription = s.select)
                }
            } else if (state.archive?.format == ArchiveFormat.ZIP) {
                FloatingActionButton(
                    onClick = { addToArchiveLauncher.launch(arrayOf("*/*")) },
                    shape = CircleShape,
                    containerColor = Color(0xFF8C8CE0),
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(6.dp)
                ) {
                    Icon(Icons.Filled.Add, contentDescription = s.addFileToArchive)
                }
            } else if (!state.inArchive && state.clipboard != null) {
                FloatingActionButton(
                    onClick = vm::paste,
                    shape = CircleShape,
                    containerColor = Color(0xFF8C8CE0),
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(6.dp)
                ) {
                    Icon(Icons.Filled.ContentPaste, contentDescription = s.paste)
                }
            } else if (!state.inArchive) {
                val rotation by animateFloatAsState(
                    targetValue = if (fabMenuOpen) 45f else 0f,
                    animationSpec = tween(durationMillis = 200),
                    label = "fabRotation"
                )
                Column(horizontalAlignment = Alignment.End) {
                    AnimatedVisibility(
                        visible = fabMenuOpen,
                        enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 3 },
                        exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { it / 3 }
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            FabMenuCard(
                                onNewFolder = {
                                    fabMenuOpen = false
                                    dialog = AppDialog.NewFolder
                                },
                                onNewFile = {
                                    fabMenuOpen = false
                                    dialog = AppDialog.NewFile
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
                    }
                    FloatingActionButton(
                        onClick = { fabMenuOpen = !fabMenuOpen },
                        shape = CircleShape,
                        containerColor = Color(0xFF8C8CE0),
                        contentColor = Color.White,
                        elevation = FloatingActionButtonDefaults.elevation(6.dp)
                    ) {
                        Icon(
                            Icons.Filled.Add,
                            contentDescription = s.create,
                            modifier = Modifier.rotate(rotation)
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
            val pullState = rememberPullToRefreshState()
            var userRefreshing by remember { mutableStateOf(false) }
            LaunchedEffect(userRefreshing, state.loading) {
                if (userRefreshing && !state.loading) {
                    kotlinx.coroutines.delay(250L)
                    userRefreshing = false
                }
            }
            Column(modifier = Modifier.fillMaxSize()) {
                val showStorageStrip by remember(inMultiSelect, searching, state.inArchive, state.inSaf, userRefreshing) {
                    derivedStateOf {
                        !inMultiSelect && !searching && !state.inArchive && !state.inSaf && (pullState.distanceFraction > 0.15f || userRefreshing)
                    }
                }
                AnimatedVisibility(visible = showStorageStrip) {
                    StorageInfoStrip(
                        dir = File(state.dir),
                        itemCount = filteredEntries.size
                    )
                }
                if (!state.inExtractPicker) {
                    state.clipboard?.let { ClipboardBar(it, onClear = vm::clearClipboard) }
                }

                val onItemIconClick: (FsEntry) -> Unit = { entry ->
                    if (state.inExtractPicker) {
                        if (entry.isDirectory) vm.click(entry)
                    } else if (pickerConfig != null) {
                        if (entry.isDirectory) {
                            vm.click(entry)
                        } else if (pickerConfig.allowMultiple) {
                            if (selectionMode == SelectionMode.NONE) {
                                vm.toggleSelect(entry.name)
                                selectionMode = SelectionMode.ICON_ONLY
                            } else {
                                vm.toggleSelect(entry.name)
                            }
                        } else {
                            vm.resolvePickUris(listOf(entry), pickerConfig.onPickUris)
                        }
                    } else if (selectionMode == SelectionMode.NONE) {
                        vm.toggleSelect(entry.name)
                        selectionMode = SelectionMode.ICON_ONLY
                    } else if (selectionMode == SelectionMode.ICON_ONLY &&
                        state.selected.size == 1 &&
                        entry.name in state.selected
                    ) {
                        vm.toggleSelect(entry.name)
                        selectionMode = SelectionMode.NONE
                    } else {
                        vm.toggleSelect(entry.name)
                    }
                }
                val onItemRowClick: (FsEntry) -> Unit = { entry ->
                    if (state.inExtractPicker) {
                        if (entry.isDirectory) vm.click(entry)
                    } else if (pickerConfig != null) {
                        if (entry.isDirectory) {
                            if (selectionMode == SelectionMode.ICON_ONLY) {
                                selectionMode = SelectionMode.NONE
                                vm.clearSelection()
                            }
                            vm.click(entry)
                        } else if (pickerConfig.allowMultiple && inMultiSelect) {
                            vm.toggleSelect(entry.name)
                        } else {
                            vm.resolvePickUris(listOf(entry), pickerConfig.onPickUris)
                        }
                    } else when (selectionMode) {
                        SelectionMode.FULL_ROW -> vm.toggleSelect(entry.name)
                        SelectionMode.ICON_ONLY, SelectionMode.NONE -> {
                            if (entry.isDirectory) {
                                if (selectionMode == SelectionMode.ICON_ONLY) {
                                    selectionMode = SelectionMode.NONE
                                    vm.clearSelection()
                                }
                                vm.click(entry)
                            } else {
                                tappedFile = entry
                            }
                        }
                    }
                }
                val onItemLongClick: (FsEntry) -> Unit = { entry ->
                    if (state.inExtractPicker) {
                        // Ignore long-press while picking extract destination.
                    } else if (pickerConfig != null) {
                        if (pickerConfig.allowMultiple && !entry.isDirectory) {
                            if (selectionMode == SelectionMode.NONE) selectionMode = SelectionMode.ICON_ONLY
                            vm.toggleSelect(entry.name)
                        }
                    } else if (inMultiSelect) {
                        vm.toggleSelect(entry.name)
                    } else {
                        contextEntry = entry
                    }
                }

                PullToRefreshBox(
                    isRefreshing = userRefreshing,
                    onRefresh = {
                        userRefreshing = true
                        vm.refresh()
                    },
                    state = pullState,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    indicator = {
                        PullRefreshArcIndicator(
                            isRefreshing = userRefreshing,
                            fraction = pullState.distanceFraction,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 56.dp)
                        )
                    }
                ) {
                    if (state.entries.isEmpty() && state.loading) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(s.loading, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    } else if (state.settings.viewMode == ViewMode.GRID) {
                        val gridState = rememberLazyGridState()
                        LaunchedEffect(state.dir, state.archive?.innerPath, state.safStack.size) {
                            gridState.scrollToItem(0)
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyVerticalGrid(
                                state = gridState,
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
                                    key = { it.path },
                                    contentType = { it.kind }
                                ) { entry ->
                                    EntryGridItem(
                                        entry = entry,
                                        selected = entry.name in state.selected,
                                        inArchive = state.inArchive,
                                        archive = state.archive,
                                        onIconClick = onItemIconClick,
                                        onClick = onItemRowClick,
                                        onLongClick = onItemLongClick
                                    )
                                }
                            }
                            GridFastScrollbar(
                                gridState = gridState,
                                entries = filteredEntries,
                                hasParent = hasParent
                            )
                        }
                    } else {
                        val compact = state.settings.viewMode == ViewMode.COMPACT
                        val listState = rememberLazyListState()
                        LaunchedEffect(state.dir, state.archive?.innerPath, state.safStack.size) {
                            listState.scrollToItem(0)
                        }
                        Box(modifier = Modifier.fillMaxSize()) {
                            LazyColumn(
                                state = listState,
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
                                        inArchive = state.inArchive,
                                        archive = state.archive,
                                        compact = compact,
                                        onIconClick = onItemIconClick,
                                        onClick = onItemRowClick,
                                        onLongClick = onItemLongClick
                                    )
                                }
                                if (filteredEntries.isEmpty()) {
                                    item {
                                        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
                                            Text(
                                                s.emptyFolder,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                fontSize = 14.sp
                                            )
                                        }
                                    }
                                }
                            }
                            ListFastScrollbar(
                                listState = listState,
                                entries = filteredEntries,
                                hasParent = hasParent
                            )
                        }
                    }
                }
            }

            // Storage / Path dropdown panel (Screenshot 2)
            AnimatedVisibility(
                visible = activePopup == TopPopup.STORAGE,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(140)),
                modifier = Modifier.zIndex(10f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { activePopup = TopPopup.NONE }
                ) {
                    AnimatedVisibility(
                        visible = activePopup == TopPopup.STORAGE,
                        enter = slideInVertically(tween(200)) { -it },
                        exit = slideOutVertically(tween(160)) { -it }
                    ) {
                        StorageDropdownPanel(
                            volumes = storageVolumes,
                            favorites = state.settings.favorites,
                            safMounts = safMounts,
                            onSelectPath = { path ->
                                activePopup = TopPopup.NONE
                                vm.openDir(path)
                            },
                            onRemoveFavorite = vm::removeFavorite,
                            onSelectSaf = { mount ->
                                activePopup = TopPopup.NONE
                                vm.openSafMount(mount)
                            },
                            onRemoveSaf = vm::removeSafMount,
                            onAddSaf = {
                                activePopup = TopPopup.NONE
                                safTreeLauncher.launch(null)
                            },
                            onOpenSystemFiles = {
                                activePopup = TopPopup.NONE
                                vm.openSystemFiles()
                            }
                        )
                    }
                }
            }

            // View & Sort options popup (Screenshot 3)
            AnimatedVisibility(
                visible = activePopup == TopPopup.VIEW_SORT,
                enter = fadeIn(tween(160)),
                exit = fadeOut(tween(120)),
                modifier = Modifier.zIndex(10f)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { activePopup = TopPopup.NONE }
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

    // Selection Actions Bottom Sheet (opened by Checkmark FAB or Apps icon in multi-select)
    if (selectionActionsOpen) {
        SelectionActionsBottomSheet(
            state = state,
            onDismiss = { selectionActionsOpen = false },
            onCopy = {
                selectionActionsOpen = false
                vm.copySelection(false)
                selectionMode = SelectionMode.NONE
            },
            onMove = {
                selectionActionsOpen = false
                vm.copySelection(true)
                selectionMode = SelectionMode.NONE
            },
            onCompress = {
                selectionActionsOpen = false
                dialog = AppDialog.Compress
            },
            onExtract = {
                selectionActionsOpen = false
                selectionMode = SelectionMode.NONE
                if (vm.beginExtractPickerFromSelection()) {
                    Toast.makeText(context, s.chooseDestinationFolder, Toast.LENGTH_SHORT).show()
                }
            },
            onRename = {
                selectionActionsOpen = false
                state.selection.firstOrNull()?.let { dialog = AppDialog.Rename(it) }
            },
            onDelete = {
                selectionActionsOpen = false
                if (state.settings.confirmDelete) dialog = AppDialog.DeleteConfirm
                else {
                    vm.deleteSelection()
                    selectionMode = SelectionMode.NONE
                }
            },
            onText = {
                selectionActionsOpen = false
                state.selection.firstOrNull()?.let { vm.openEntryAsText(it) }
            },
            onSaveCopy = {
                selectionActionsOpen = false
                state.selection.firstOrNull()?.let { saveCopyLauncher.launch(it.name) }
            },
            onShare = {
                selectionActionsOpen = false
                selectionMode = SelectionMode.NONE
                vm.shareSelection(s.share)
            },
            onInfo = {
                selectionActionsOpen = false
                state.selection.firstOrNull()?.let { dialog = AppDialog.Properties(it) }
            }
        )
    }

    var lastTappedFile by remember { mutableStateOf<FsEntry?>(null) }
    if (tappedFile != null) lastTappedFile = tappedFile
    AnimatedVisibility(
        visible = tappedFile != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
        modifier = Modifier.zIndex(20f)
    ) {
        lastTappedFile?.let { entry ->
        FileTapBottomSheet(
            entry = entry,
            inArchive = state.inArchive,
            onDismiss = { tappedFile = null },
            onInstall = {
                tappedFile = null
                vm.installPackage(entry)
            },
            onViewOrOpen = {
                tappedFile = null
                vm.click(entry)
            },
            onOpenWith = {
                tappedFile = null
                vm.openWithEntry(entry)
            },
            onEditText = {
                tappedFile = null
                vm.editEntryAsText(entry)
            },
            onExtractHere = {
                tappedFile = null
                vm.extractEntryHere(entry)
            },
            onExtractToSubfolder = {
                tappedFile = null
                vm.extractEntryToSubfolder(entry)
            },
            onExtract = {
                tappedFile = null
                if (vm.beginExtractPicker(entry)) {
                    Toast.makeText(context, s.chooseDestinationFolder, Toast.LENGTH_SHORT).show()
                }
            },
            onCompressZip = {
                tappedFile = null
                vm.quickCompress(entry, ArchiveFormat.ZIP)
            },
            onCompress7z = {
                tappedFile = null
                vm.quickCompress(entry, ArchiveFormat.SEVEN_ZIP)
            },
            onCompress = {
                tappedFile = null
                vm.clearSelection()
                vm.toggleSelect(entry.name)
                dialog = AppDialog.Compress
            },
            onCopy = {
                tappedFile = null
                vm.copySingle(entry, move = false)
            },
            onShare = {
                tappedFile = null
                vm.shareEntry(entry, s.share)
            },
            onInfo = {
                tappedFile = null
                dialog = AppDialog.Properties(entry)
            }
        )
        }
    }

    var lastContextEntry by remember { mutableStateOf<FsEntry?>(null) }
    if (contextEntry != null) lastContextEntry = contextEntry
    AnimatedVisibility(
        visible = contextEntry != null,
        enter = fadeIn(tween(180)) + slideInVertically(tween(220)) { it / 2 },
        exit = fadeOut(tween(150)) + slideOutVertically(tween(180)) { it / 2 },
        modifier = Modifier.zIndex(20f)
    ) {
        lastContextEntry?.let { entry ->
        ItemContextBottomSheet(
            entry = entry,
            inArchive = state.inArchive,
            inSaf = state.inSaf,
            canDeleteInArchive = state.archive?.format == ArchiveFormat.ZIP,
            isFavorite = !state.inSaf && entry.isDirectory && entry.path in state.settings.favorites,
            onDismiss = { contextEntry = null },
            onOpen = {
                contextEntry = null
                vm.click(entry)
            },
            onOpenWith = {
                contextEntry = null
                vm.openWithEntry(entry)
            },
            onEditText = {
                contextEntry = null
                vm.editEntryAsText(entry)
            },
            onToggleFavorite = {
                contextEntry = null
                vm.toggleFavorite(entry.path)
            },
            onCompress = {
                contextEntry = null
                vm.clearSelection()
                vm.toggleSelect(entry.name)
                dialog = AppDialog.Compress
            },
            onShare = {
                contextEntry = null
                vm.shareEntry(entry, s.share)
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
    }

    preview?.let { file ->
        ImageViewerDialog(file = file, name = file.name, onDismiss = vm::closePreview)
    }

    textView?.let { view ->
        TextViewerDialog(
            view = view,
            onDismiss = vm::closeText,
            onEdit = { vm.editText(view.file, view.origin, view.archiveEntry, view.safUri) },
            onOpenWith = { vm.openTextExternally(view.file) }
        )
    }

    if (state.fileConflictPrompt == null) {
        progress?.let { ProgressDialog(it, onCancel = vm::cancelTask) }
    }

    state.passwordPrompt?.let { purpose ->
        PasswordDialog(
            purpose = purpose,
            savedPasswords = state.settings.savedPasswords.toList(),
            onDismiss = { vm.submitPassword(null, false) },
            onConfirm = { pw, save -> vm.submitPassword(pw, save) }
        )
    }

    state.fileConflictPrompt?.let { prompt ->
        FileConflictDialog(
            prompt = prompt,
            onResolve = vm::resolveFileConflict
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
        AppDialog.NewFile -> NewFileDialog(
            onDismiss = { dialog = null },
            onConfirm = { name ->
                vm.newFile(name)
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
            defaultDestDir = if (state.inSaf) state.safStack.last().second else state.dir,
            availableEntries = state.entries,
            initialSelectedPaths = state.selection.map { it.path }.toSet(),
            isSafDest = state.inSaf,
            onDismiss = { dialog = null },
            onConfirm = { name, format, password, level, deleteSource, sources, destDir ->
                selectionMode = SelectionMode.NONE
                vm.compress(name, format, password, level, deleteSource, sources, destDir)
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

private fun hasStoragePermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return FileOps.hasAllFilesAccess()
    }
    val read = ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    val write = ContextCompat.checkSelfPermission(context, android.Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    return read && write
}

@Composable
private fun MandatoryStoragePermissionScreen(onGrant: () -> Unit) {
    val s = LocalStrings.current
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF141418)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Filled.SdStorage,
                contentDescription = null,
                tint = Color(0xFF8C8CE0),
                modifier = Modifier.size(64.dp)
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = s.storagePermissionTitle,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFFF0F0F4),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = s.storagePermissionBody,
                fontSize = 14.sp,
                color = Color(0xFF9A9AA6),
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )
            Spacer(Modifier.height(24.dp))
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color(0xFF8C8CE0),
                modifier = Modifier.clickable(onClick = onGrant)
            ) {
                Text(
                    text = s.grantPermission,
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp)
                )
            }
        }
    }
}

private fun defaultArchiveName(state: BrowserUiState): String {
    val single = state.selection.firstOrNull()
    return when {
        state.selection.size == 1 && single != null -> single.name
        state.inSaf -> state.safStack.lastOrNull()?.first?.ifBlank { "archive" } ?: "archive"
        state.dir.isNotEmpty() -> File(state.dir).name.ifEmpty { "archive" }
        else -> "archive"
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
    overflowOpen: Boolean,
    onDismissPopup: () -> Unit,
    onBack: () -> Unit,
    onToggleStorageDropdown: () -> Unit,
    onToggleSearch: () -> Unit,
    onToggleViewSort: () -> Unit,
    onToggleOverflow: () -> Unit,
    onMultiSelect: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    val dirFile = File(state.dir)
    val title = when {
        state.inArchive -> state.archive?.name ?: "Archive"
        state.inSaf -> state.safStack.lastOrNull()?.first ?: "SAF"
        else -> dirFile.name.ifEmpty { "/" }
    }
    val subtitle = when {
        state.inArchive -> state.archive?.innerPath?.ifEmpty { "/" } ?: "/"
        state.inSaf -> {
            val parentPath = state.safStack.dropLast(1).joinToString("/") { it.first }
            if (parentPath.isEmpty()) "SAF" else "SAF/$parentPath"
        }
        else -> dirFile.parentFile?.absolutePath ?: "/"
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
                IconButton(onClick = onToggleOverflow) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More")
                }
                OverflowPopupMenu(
                    expanded = overflowOpen,
                    inArchive = state.inArchive,
                    onDismiss = onDismissPopup,
                    onMultiSelect = onMultiSelect,
                    onNewFolder = onNewFolder,
                    onNewFile = onNewFile,
                    onCompress = onCompress,
                    onOpenFile = onOpenFile,
                    onExtractHere = onExtractHere,
                    onRefresh = onRefresh,
                    onPlugins = onPlugins,
                    onSettings = onSettings,
                    onAbout = onAbout
                )
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ExtractDestinationTopBar(
    state: BrowserUiState,
    overflowOpen: Boolean,
    onDismissPopup: () -> Unit,
    onCancel: () -> Unit,
    onToggleStorageDropdown: () -> Unit,
    onNewFolder: () -> Unit,
    onToggleViewSort: () -> Unit,
    onToggleOverflow: () -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    val s = LocalStrings.current
    val dirFile = File(state.dir)
    val title = when {
        state.inSaf -> state.safStack.lastOrNull()?.first ?: "SAF"
        else -> dirFile.name.ifEmpty { "/" }
    }
    val subtitle = when {
        state.inSaf -> {
            val parentPath = state.safStack.dropLast(1).joinToString("/") { it.first }
            if (parentPath.isEmpty()) "SAF" else "SAF/$parentPath"
        }
        else -> dirFile.parentFile?.absolutePath ?: "/"
    }

    Column {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color(0xFF252635),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White
            ),
            navigationIcon = {
                IconButton(onClick = onCancel) {
                    Icon(Icons.Filled.Close, contentDescription = s.cancel)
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
                IconButton(onClick = onNewFolder) {
                    Icon(Icons.Filled.AddCircleOutline, contentDescription = s.newFolder)
                }
                IconButton(onClick = onToggleViewSort) {
                    Icon(Icons.Filled.ViewList, contentDescription = s.view)
                }
                Box {
                    IconButton(onClick = onToggleOverflow) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = onDismissPopup,
                        modifier = Modifier
                            .widthIn(min = 195.dp)
                            .background(Color(0xFF252635))
                    ) {
                        OverflowItem(Icons.Filled.CreateNewFolder, s.newFolder) {
                            onDismissPopup()
                            onNewFolder()
                        }
                        OverflowItem(Icons.Filled.Refresh, s.refresh) {
                            onDismissPopup()
                            onRefresh()
                        }
                        OverflowItem(Icons.Filled.Settings, s.settings) {
                            onDismissPopup()
                            onSettings()
                        }
                        OverflowItem(Icons.Filled.Info, s.about) {
                            onDismissPopup()
                            onAbout()
                        }
                    }
                }
            }
        )
        HorizontalDivider(thickness = 1.5.dp, color = Color(0xFF8C8CE0))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SearchTopBar(
    query: String,
    inArchive: Boolean,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    overflowOpen: Boolean,
    onDismissPopup: () -> Unit,
    onViewSort: () -> Unit,
    onOverflow: () -> Unit,
    onMultiSelect: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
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
                IconButton(onClick = onOverflow) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More")
                }
                OverflowPopupMenu(
                    expanded = overflowOpen,
                    inArchive = inArchive,
                    onDismiss = onDismissPopup,
                    onMultiSelect = onMultiSelect,
                    onNewFolder = onNewFolder,
                    onNewFile = onNewFile,
                    onCompress = onCompress,
                    onOpenFile = onOpenFile,
                    onExtractHere = onExtractHere,
                    onRefresh = onRefresh,
                    onPlugins = onPlugins,
                    onSettings = onSettings,
                    onAbout = onAbout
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
    onNewFile: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    val s = LocalStrings.current
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        modifier = Modifier
            .widthIn(min = 215.dp)
            .background(Color(0xFF252635))
    ) {
        OverflowItem(Icons.Filled.CheckBox, s.multiSelect) {
            onDismiss()
            onMultiSelect()
        }
        if (!inArchive) {
            OverflowItem(Icons.Filled.CreateNewFolder, s.newFolder) {
                onDismiss()
                onNewFolder()
            }
            OverflowItem(Icons.Filled.NoteAdd, s.newFile) {
                onDismiss()
                onNewFile()
            }
            OverflowItem(Icons.Filled.Archive, s.createArchive) {
                onDismiss()
                onCompress()
            }
        } else {
            OverflowItem(Icons.Filled.Storage, s.extractHere) {
                onDismiss()
                onExtractHere()
            }
        }
        OverflowItem(Icons.Filled.FileOpen, s.openFile) {
            onDismiss()
            onOpenFile()
        }
        OverflowItem(Icons.Filled.Refresh, s.refresh) {
            onDismiss()
            onRefresh()
        }
        OverflowItem(Icons.Filled.Extension, s.plugins) {
            onDismiss()
            onPlugins()
        }
        OverflowItem(Icons.Filled.Settings, s.settings) {
            onDismiss()
            onSettings()
        }
        OverflowItem(Icons.Filled.Info, s.about) {
            onDismiss()
            onAbout()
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
    volumes: List<FileOps.StorageVolumeInfo>,
    favorites: Set<String>,
    safMounts: List<SafStore.SafMount>,
    onSelectPath: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onSelectSaf: (SafStore.SafMount) -> Unit,
    onRemoveSaf: (String) -> Unit,
    onAddSaf: () -> Unit,
    onOpenSystemFiles: () -> Unit
) {
    val s = LocalStrings.current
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
            volumes.forEachIndexed { index, vol ->
                val isPrimary = index == 0 && !vol.isRemovable
                val stats = remember(vol.file.absolutePath) { FileOps.storageStats(vol.file) }
                val (icon, tint) = when {
                    vol.isUsb -> Icons.Filled.Usb to Color(0xFF4FC3F7)
                    vol.isRemovable -> Icons.Filled.SdCard to Color(0xFFF5A623)
                    isPrimary -> Icons.Filled.SdStorage to Color(0xFF4CAF50)
                    else -> Icons.Filled.Folder to Color(0xFFF5A623)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectPath(vol.file.absolutePath) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(vol.label, fontSize = 15.5.sp, color = Color(0xFFF0F0F4))
                        Text(vol.file.absolutePath, fontSize = 12.5.sp, color = Color(0xFF9A9AA6), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (stats != null) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(FileOps.humanSize(stats.first), fontSize = 12.5.sp, color = Color(0xFFC4C4D0))
                            Text(FileOps.humanSize(stats.second), fontSize = 12.5.sp, color = Color(0xFF9A9AA6))
                        }
                    }
                }
            }

            if (favorites.isNotEmpty()) {
                HorizontalDivider(color = Color(0xFF3A3A44), modifier = Modifier.padding(vertical = 4.dp))
                Text(
                    text = s.favorites,
                    fontSize = 11.5.sp,
                    color = Color(0xFF9A9AA6),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                favorites.sorted().forEach { favPath ->
                    val f = File(favPath)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectPath(favPath) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Star, contentDescription = null, tint = Color(0xFFF5A623), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(f.name.ifEmpty { favPath }, fontSize = 15.sp, color = Color(0xFFF0F0F4), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(favPath, fontSize = 12.sp, color = Color(0xFF9A9AA6), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onRemoveFavorite(favPath) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = s.removeFromFavorites, tint = Color(0xFF9A9AA6), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            HorizontalDivider(color = Color(0xFF3A3A44), modifier = Modifier.padding(vertical = 4.dp))
            if (safMounts.isNotEmpty()) {
                Text(
                    text = s.safMounts,
                    fontSize = 11.5.sp,
                    color = Color(0xFF9A9AA6),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                safMounts.forEach { mount ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectSaf(mount) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, tint = Color(0xFF8C8CE0), modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(14.dp))
                        Text(mount.label, fontSize = 15.sp, color = Color(0xFFF0F0F4), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        IconButton(onClick = { onRemoveSaf(mount.uriString) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Filled.Close, contentDescription = null, tint = Color(0xFF9A9AA6), modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAddSaf)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = Color(0xFFB5B0EB), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Text(s.addSafFolder, fontSize = 14.5.sp, color = Color(0xFFB5B0EB))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenSystemFiles)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.FileOpen, contentDescription = null, tint = Color(0xFFB5B0EB), modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
                Text(s.openSystemFiles, fontSize = 14.5.sp, color = Color(0xFFB5B0EB))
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
    onNewFile: () -> Unit,
    onCreateArchive: () -> Unit,
    onOpenFile: () -> Unit
) {
    val s = LocalStrings.current
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFF252635),
        shadowElevation = 8.dp
    ) {
        Column(modifier = Modifier.padding(vertical = 6.dp)) {
            FabMenuRow(Icons.Filled.CreateNewFolder, s.newFolder, onNewFolder)
            FabMenuRow(Icons.Filled.NoteAdd, s.newFile, onNewFile)
            FabMenuRow(Icons.Filled.Archive, s.createArchive, onCreateArchive)
            FabMenuRow(Icons.Filled.FileOpen, s.openFile, onOpenFile)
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
private fun FileTapBottomSheet(
    entry: FsEntry,
    inArchive: Boolean,
    onDismiss: () -> Unit,
    onInstall: () -> Unit,
    onViewOrOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onEditText: () -> Unit,
    onExtractHere: () -> Unit,
    onExtractToSubfolder: () -> Unit,
    onExtract: () -> Unit,
    onCompressZip: () -> Unit,
    onCompress7z: () -> Unit,
    onCompress: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit
) {
    val s = LocalStrings.current
    val ext = entry.name.substringAfterLast('.', "").lowercase()
    val isPackage = !inArchive && ext in setOf("apk", "xapk", "apks", "apkm")
    val isArchive = !inArchive && entry.format != null && !isPackage
    val baseName = ArchiveFormat.stripExtension(entry.name)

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
            shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
            color = Color(0xFF1E1E22)
        ) {
            Column(modifier = Modifier.padding(bottom = 12.dp)) {
                Text(
                    text = entry.name,
                    fontSize = 19.sp,
                    color = Color(0xFFF0F0F2),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF3A3A44))

                when {
                    isPackage -> {
                        SheetActionRow(Icons.Outlined.OpenInNew, s.install, onInstall)
                        SheetActionRow(Icons.Filled.Visibility, s.view, onViewOrOpen)
                        SheetActionRow(Icons.Filled.FileUpload, s.extractHere, onExtractHere)
                        SheetActionRow(Icons.Filled.FileUpload, s.extractToFolder(baseName), onExtractToSubfolder)
                        SheetActionRow(Icons.Filled.FileUpload, s.extract, onExtract)
                        if (!inArchive) {
                            SheetActionRow(Icons.Filled.Edit, s.editText, onEditText)
                        }
                        SheetActionRow(Icons.Filled.FileDownload, s.compressToZip, onCompressZip)
                        SheetActionRow(Icons.Filled.FileDownload, s.compressTo7z, onCompress7z)
                        SheetActionRow(Icons.Filled.FileDownload, s.compress, onCompress)
                        SheetActionRow(Icons.Filled.Share, s.share, onShare)
                    }
                    isArchive -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .clickable(onClick = onViewOrOpen)
                                .padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Visibility, contentDescription = null, tint = Color(0xFFF2F2F5), modifier = Modifier.size(24.dp))
                            Spacer(Modifier.width(20.dp))
                            Text(s.view, fontSize = 16.sp, color = Color(0xFFF0F0F2), modifier = Modifier.weight(1f))
                            Icon(Icons.Filled.NorthEast, contentDescription = null, tint = Color(0xFFF2F2F5), modifier = Modifier.size(22.dp))
                        }
                        SheetActionRow(Icons.Filled.FileUpload, s.extractHere, onExtractHere)
                        SheetActionRow(Icons.Filled.FileUpload, s.extractToFolder(baseName), onExtractToSubfolder)
                        SheetActionRow(Icons.Filled.FileUpload, s.extract, onExtract)
                        if (!inArchive) {
                            SheetActionRow(Icons.Filled.Edit, s.editText, onEditText)
                        }
                        SheetActionRow(Icons.Filled.FileDownload, s.compress, onCompress)
                        SheetActionRow(Icons.Filled.Share, s.share, onShare)
                    }
                    else -> {
                        SheetActionRow(Icons.Outlined.OpenInNew, s.open, onViewOrOpen)
                        if (!inArchive) {
                            SheetActionRow(Icons.Filled.FileOpen, s.openWith, onOpenWith)
                            SheetActionRow(Icons.Filled.Edit, s.editText, onEditText)
                        }
                        if (!inArchive) {
                            SheetActionRow(Icons.Filled.FileDownload, s.compressToZip, onCompressZip)
                            SheetActionRow(Icons.Filled.FileDownload, s.compressTo7z, onCompress7z)
                            SheetActionRow(Icons.Filled.FileDownload, s.compress, onCompress)
                        } else {
                            SheetActionRow(Icons.Filled.ContentCopy, s.copy, onCopy)
                        }
                        SheetActionRow(Icons.Filled.Share, s.share, onShare)
                        SheetActionRow(Icons.Filled.Info, s.information, onInfo)
                    }
                }
            }
        }
    }
}

@Composable
private fun ItemContextBottomSheet(
    entry: FsEntry,
    inArchive: Boolean,
    inSaf: Boolean,
    canDeleteInArchive: Boolean,
    isFavorite: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onOpenWith: () -> Unit,
    onEditText: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCompress: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit,
    onCopy: () -> Unit,
    onCut: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onSelect: () -> Unit
) {
    val s = LocalStrings.current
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
                SheetActionRow(Icons.Filled.FileOpen, s.open, onOpen)
                if (!entry.isDirectory && !inArchive) {
                    SheetActionRow(Icons.Outlined.OpenInNew, s.openWith, onOpenWith)
                    SheetActionRow(Icons.Filled.Edit, s.editText, onEditText)
                }
                if (entry.isDirectory && !inArchive && !inSaf) {
                    SheetActionRow(
                        if (isFavorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                        if (isFavorite) s.removeFromFavorites else s.addToFavorites,
                        onToggleFavorite
                    )
                }
                if (!inArchive) {
                    SheetActionRow(Icons.Filled.Archive, s.compress, onCompress)
                }
                if (!entry.isDirectory) {
                    SheetActionRow(Icons.Filled.Share, s.share, onShare)
                }
                SheetActionRow(Icons.Filled.Info, s.information, onInfo)
                SheetActionRow(Icons.Filled.ContentCopy, s.copy, onCopy)
                if (!inArchive) {
                    SheetActionRow(Icons.Filled.ContentCut, s.cut, onCut)
                    SheetActionRow(Icons.Filled.Delete, s.delete, onDelete)
                    SheetActionRow(Icons.Filled.Edit, s.rename, onRename)
                } else if (canDeleteInArchive) {
                    SheetActionRow(Icons.Filled.Delete, s.delete, onDelete)
                }
                SheetActionRow(Icons.Filled.CheckBox, s.select, onSelect)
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
private fun SelectionTopBar(
    selectedCount: Int,
    totalCount: Int,
    selectedBytes: Long,
    selectionMenuOpen: Boolean,
    overflowOpen: Boolean,
    inArchive: Boolean,
    onBack: () -> Unit,
    onToggleSelectionMenu: () -> Unit,
    onDismissPopup: () -> Unit,
    onSelectAll: () -> Unit,
    onInvertSelection: () -> Unit,
    onDeselectAll: () -> Unit,
    onBatchActions: () -> Unit,
    onToggleViewSort: () -> Unit,
    onToggleOverflow: () -> Unit,
    onNewFolder: () -> Unit,
    onNewFile: () -> Unit,
    onCompress: () -> Unit,
    onOpenFile: () -> Unit,
    onExtractHere: () -> Unit,
    onRefresh: () -> Unit,
    onPlugins: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit
) {
    val s = LocalStrings.current
    Column(modifier = Modifier.background(Color(0xFF1A1A20))) {
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color(0xFF1A1A20),
                titleContentColor = Color.White,
                navigationIconContentColor = Color.White,
                actionIconContentColor = Color.White
            ),
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Exit multi-select")
                }
            },
            title = {
                Column {
                    Text(
                        text = "$selectedCount / $totalCount",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                    Text(
                        text = FileOps.humanSize(selectedBytes).ifEmpty { "0 B" },
                        fontSize = 13.5.sp,
                        color = Color(0xFFBDBDC7)
                    )
                }
            },
            actions = {
                Box {
                    IconButton(onClick = onToggleSelectionMenu) {
                        Icon(Icons.Filled.DoneAll, contentDescription = s.select)
                    }
                    DropdownMenu(
                        expanded = selectionMenuOpen,
                        onDismissRequest = onDismissPopup,
                        modifier = Modifier
                            .widthIn(min = 220.dp)
                            .background(Color(0xFF262632))
                    ) {
                        OverflowItem(Icons.Outlined.CheckCircle, s.selectAll, onSelectAll)
                        OverflowItem(Icons.Filled.CheckCircle, s.invertSelection, onInvertSelection)
                        OverflowItem(Icons.Outlined.RadioButtonUnchecked, s.deselectAll, onDeselectAll)
                    }
                }
                IconButton(onClick = onBatchActions) {
                    Icon(Icons.Filled.Apps, contentDescription = "Actions")
                }
                IconButton(onClick = onToggleViewSort) {
                    Icon(Icons.Filled.ViewList, contentDescription = s.view)
                }
                Box {
                    IconButton(onClick = onToggleOverflow) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More")
                    }
                    OverflowPopupMenu(
                        expanded = overflowOpen,
                        inArchive = inArchive,
                        onDismiss = onDismissPopup,
                        onMultiSelect = onDeselectAll,
                        onNewFolder = onNewFolder,
                        onNewFile = onNewFile,
                        onCompress = onCompress,
                        onOpenFile = onOpenFile,
                        onExtractHere = onExtractHere,
                        onRefresh = onRefresh,
                        onPlugins = onPlugins,
                        onSettings = onSettings,
                        onAbout = onAbout
                    )
                }
            }
        )
        HorizontalDivider(thickness = 2.dp, color = Color(0xFF8C8CE0))
    }
}

@Composable
private fun StorageInfoStrip(dir: File, itemCount: Int) {
    val s = LocalStrings.current
    val stats = remember(dir.absolutePath) { FileOps.storageStats(dir) }
    val progress = remember(stats) {
        if (stats != null && stats.second > 0) (stats.first.toFloat() / stats.second.toFloat()).coerceIn(0f, 1f) else 0f
    }
    Column(modifier = Modifier.fillMaxWidth().background(Color(0xFF1A1A22))) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(s.items(itemCount), fontSize = 12.5.sp, color = Color(0xFFE6E6EB))
            if (stats != null) {
                Text(
                    "${FileOps.humanSize(stats.first)} / ${FileOps.humanSize(stats.second)}",
                    fontSize = 12.5.sp,
                    color = Color(0xFFE6E6EB)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .background(Color(0xFF3A3A48))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(3.dp)
                    .background(Color(0xFF8C8CE0))
            )
        }
    }
}

@Composable
private fun PullRefreshArcIndicator(
    isRefreshing: Boolean,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    val visible = isRefreshing || fraction > 0.05f
    if (!visible) return
    val infiniteTransition = rememberInfiniteTransition(label = "refreshSpin")
    val spin by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )
    val rotation = if (isRefreshing) spin else (fraction.coerceIn(0f, 1.5f) * 240f)
    val alpha = if (isRefreshing) 1f else fraction.coerceIn(0f, 1f)

    Canvas(
        modifier = modifier
            .size(26.dp)
            .rotate(rotation)
    ) {
        val strokePx = 2.5.dp.toPx()
        val arcColor = Color(0xFF8C8CE0).copy(alpha = alpha)
        val inset = strokePx / 2f
        val arcSize = Size(size.width - strokePx, size.height - strokePx)
        drawArc(
            color = arcColor,
            startAngle = -60f,
            sweepAngle = 285f,
            useCenter = false,
            topLeft = Offset(inset, inset),
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round)
        )
        // Clockwise arrowhead at tip (225 deg)
        val r = arcSize.width / 2f
        val cx = size.width / 2f
        val cy = size.height / 2f
        val tipAngle = Math.toRadians(225.0)
        val tx = (cx + r * kotlin.math.cos(tipAngle)).toFloat()
        val ty = (cy + r * kotlin.math.sin(tipAngle)).toFloat()
        val arrow = strokePx * 2.1f
        val path = Path().apply {
            moveTo(tx + arrow * 0.5f, ty - arrow * 0.6f)
            lineTo(tx - arrow * 0.7f, ty - arrow * 0.1f)
            lineTo(tx + arrow * 0.2f, ty + arrow * 0.7f)
            close()
        }
        drawPath(path, arcColor)
    }
}

@Composable
private fun SelectionActionsBottomSheet(
    state: BrowserUiState,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onCompress: () -> Unit,
    onExtract: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onText: () -> Unit,
    onSaveCopy: () -> Unit,
    onShare: () -> Unit,
    onInfo: () -> Unit
) {
    val s = LocalStrings.current
    val single = state.selection.size == 1 && state.selection.firstOrNull()?.isDirectory == false
    val hasFiles = state.selection.any { !it.isDirectory }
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
                    text = s.selectedCount(state.selected.size),
                    fontSize = 18.sp,
                    color = Color(0xFFF0F0F4),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp)
                )
                HorizontalDivider(thickness = 1.dp, color = Color(0xFF484858))
                SheetActionRow(Icons.Filled.ContentCopy, s.copy, onCopy)
                if (!state.inArchive) {
                    SheetActionRow(Icons.Filled.ContentCut, s.cut, onMove)
                    SheetActionRow(Icons.Filled.Archive, s.compress, onCompress)
                }
                if (state.inArchive || state.selection.any { it.format != null }) {
                    SheetActionRow(Icons.Filled.Storage, s.extract, onExtract)
                }
                if (state.selected.size == 1 && !state.inArchive) {
                    SheetActionRow(Icons.Filled.Edit, s.rename, onRename)
                }
                if (single) {
                    SheetActionRow(Icons.Filled.Description, s.text, onText)
                    SheetActionRow(Icons.Filled.Save, s.save, onSaveCopy)
                }
                if (hasFiles) {
                    SheetActionRow(Icons.Filled.Share, s.share, onShare)
                }
                if (!state.inArchive || state.archive?.format == ArchiveFormat.ZIP) {
                    SheetActionRow(Icons.Filled.Delete, s.delete, onDelete)
                }
                if (state.selected.size == 1) {
                    SheetActionRow(Icons.Filled.Info, s.information, onInfo)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerTopBar(
    title: String,
    subtitle: String,
    searching: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    onCloseSearch: () -> Unit,
    onOpenSearch: () -> Unit,
    onCancel: () -> Unit,
    onToggleStorage: () -> Unit,
    onToggleViewSort: () -> Unit
) {
    TopAppBar(
        colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF1A1A20)),
        navigationIcon = {
            IconButton(onClick = onCancel) {
                Icon(Icons.Filled.Close, contentDescription = null, tint = Color(0xFFF0F0F4))
            }
        },
        title = {
            if (searching) {
                BasicTextField(
                    value = query,
                    onValueChange = onQuery,
                    singleLine = true,
                    textStyle = TextStyle(color = Color(0xFFF0F0F4), fontSize = 16.sp),
                    cursorBrush = SolidColor(Color(0xFFB5B0EB)),
                    modifier = Modifier.fillMaxWidth()
                )
            } else {
                Column(modifier = Modifier.clickable(onClick = onToggleStorage)) {
                    Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFF0F0F4), maxLines = 1)
                    Text(subtitle, fontSize = 12.sp, color = Color(0xFF9A9AA6), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        },
        actions = {
            if (searching) {
                IconButton(onClick = onCloseSearch) {
                    Icon(Icons.Filled.Close, contentDescription = null, tint = Color(0xFFF0F0F4))
                }
            } else {
                IconButton(onClick = onOpenSearch) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Color(0xFFF0F0F4))
                }
            }
            IconButton(onClick = onToggleViewSort) {
                Icon(Icons.Filled.ViewList, contentDescription = null, tint = Color(0xFFF0F0F4))
            }
        }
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
                "${clipboard.totalCount} item(s) on clipboard — ${if (clipboard.move) "move" else "copy"}",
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(
    entry: FsEntry,
    selected: Boolean,
    inArchive: Boolean,
    archive: ArchiveState? = null,
    compact: Boolean,
    onIconClick: (FsEntry) -> Unit,
    onClick: (FsEntry) -> Unit,
    onLongClick: (FsEntry) -> Unit
) {
    val s = LocalStrings.current
    val background = if (selected) Color(0xFF58578A) else Color.Transparent
    val metaColor = if (selected) Color(0xFFD2D2E6) else Color(0xFF9A9AA6)
    val metaText = remember(entry.isDirectory, entry.childCount, entry.size, entry.packedSize, inArchive, s) {
        leftMeta(entry, inArchive, s)
    }
    val dateText = remember(entry.modified) { FileOps.shortDate(entry.modified) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .combinedClickable(onClick = { onClick(entry) }, onLongClick = { onLongClick(entry) })
            .padding(horizontal = 14.dp, vertical = if (compact) 6.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = { onIconClick(entry) })
        ) {
            EntryLeadingIcon(entry = entry, inArchive = inArchive, size = if (compact) 32.dp else 42.dp, archive = archive)
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                fontSize = if (compact) 14.5.sp else 16.sp,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                color = Color(0xFFF2F2F7)
            )
            if (!compact) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = metaText,
                        fontSize = 12.sp,
                        color = metaColor,
                        maxLines = 1
                    )
                    Text(
                        text = dateText,
                        fontSize = 12.sp,
                        color = metaColor,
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
                tint = metaColor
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
    archive: ArchiveState? = null,
    onIconClick: (FsEntry) -> Unit,
    onClick: (FsEntry) -> Unit,
    onLongClick: (FsEntry) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Color(0xFF58578A) else Color.Transparent)
            .combinedClickable(onClick = { onClick(entry) }, onLongClick = { onLongClick(entry) })
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = { onIconClick(entry) })
        ) {
            EntryLeadingIcon(entry = entry, inArchive = inArchive, size = 44.dp, archive = archive)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = entry.name,
            fontSize = 12.5.sp,
            color = Color(0xFFF2F2F7),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

private fun leftMeta(entry: FsEntry, inArchive: Boolean, s: org.openz.ui.i18n.Strings): String {
    if (entry.isDirectory) {
        return when {
            entry.childCount == 0 -> s.empty
            entry.childCount > 0 -> s.items(entry.childCount)
            else -> s.folder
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
