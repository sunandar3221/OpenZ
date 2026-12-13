package org.openz.text

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.openz.core.priv.ShizukuShell
import java.io.File
import java.nio.charset.Charset

private val OPEN_MIME = arrayOf("text/*", "application/json", "application/xml", "application/javascript")

private data class OpenDoc(
    val name: String,
    val file: File?,
    val uri: Uri?,
    val charset: Charset,
    val bom: Boolean,
    val readOnly: Boolean,
    val truncated: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TextEditorApp(
    initialUri: Uri?,
    sharedText: String?,
    onClose: () -> Unit,
    /** Called after a successful save to a plain file, so the caller can push it back. */
    onSaved: ((File) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }
    val density = LocalDensity.current

    var doc by remember { mutableStateOf<OpenDoc?>(null) }
    var value by remember { mutableStateOf(TextFieldValue("")) }
    var dirty by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var wrap by remember { mutableStateOf(true) }
    var fontSize by remember { mutableStateOf(13.5f) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var matchIndex by remember { mutableStateOf(-1) }
    var menu by remember { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }

    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()
    val lineHeightPx = with(density) { (fontSize * 1.4f).sp.toPx() }

    fun notify(text: String) {
        scope.launch { snackbar.showSnackbar(text) }
    }

    fun openLoaded(name: String, loaded: TextFiles.Loaded, file: File?, uri: Uri?, readOnly: Boolean) {
        doc = OpenDoc(name, file, uri, loaded.charset, loaded.bom, readOnly || loaded.truncated, loaded.truncated)
        value = TextFieldValue(loaded.text)
        dirty = false
        searching = false
        query = ""
        matchIndex = -1
        if (loaded.truncated) {
            notify("Large file: only the first ${TextFiles.humanSize(TextFiles.MAX_BYTES.toLong())} shown (read-only)")
        }
    }

    suspend fun writeTo(uri: Uri) {
        val d = doc ?: return
        val ok = withContext(Dispatchers.IO) { TextFiles.write(context, uri, value.text, d.charset, d.bom) }
        if (ok) {
            doc = d.copy(file = null, uri = uri, readOnly = false)
            dirty = false
            notify("Saved ${d.name}")
        } else {
            notify("Save failed")
        }
    }

    suspend fun writeToFile(file: File) {
        val d = doc ?: return
        val ok = withContext(Dispatchers.IO) { TextFiles.write(file, value.text, d.charset, d.bom) }
        if (ok) {
            dirty = false
            onSaved?.invoke(file)
            notify("Saved ${d.name}")
        } else {
            notify("Save failed")
        }
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                loading = true
                val loaded = withContext(Dispatchers.IO) { TextFiles.load(context, uri) }
                loading = false
                if (loaded != null) {
                    openLoaded(loaded.name, loaded, null, uri, false)
                } else {
                    notify("Cannot open this file")
                }
            }
        }
    }

    val saveAsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) scope.launch { writeTo(uri) }
    }

    fun save() {
        val d = doc ?: return
        when {
            d.readOnly || d.truncated -> notify("Read-only — use Save as")
            d.uri != null -> scope.launch { writeTo(d.uri) }
            d.file != null -> scope.launch { writeToFile(d.file) }
            else -> saveAsLauncher.launch(d.name)
        }
    }

    LaunchedEffect(initialUri, sharedText) {
        when {
            initialUri != null -> {
                loading = true
                val loaded = withContext(Dispatchers.IO) { TextFiles.load(context, initialUri) }
                loading = false
                if (loaded != null) {
                    val file = if (initialUri.scheme == "file") initialUri.path?.let { File(it) } else null
                    val readOnly = file != null && !file.canWrite() && !ShizukuShell.granted()
                    openLoaded(loaded.name, loaded, file, if (file == null) initialUri else null, readOnly)
                } else {
                    notify("Cannot open this file")
                }
            }
            sharedText != null -> {
                val loaded = TextFiles.Loaded("shared.txt", sharedText, Charsets.UTF_8, false, false)
                openLoaded("shared.txt", loaded, null, null, false)
            }
        }
    }

    val matches = remember(value.text, query) {
        val text = value.text
        if (query.isEmpty()) {
            emptyList()
        } else {
            buildList {
                var index = text.indexOf(query, ignoreCase = true)
                while (index >= 0 && size < 2000) {
                    add(index)
                    index = text.indexOf(query, index + 1, ignoreCase = true)
                }
            }
        }
    }

    LaunchedEffect(matches.size) {
        if (matchIndex >= matches.size) matchIndex = -1
    }

    fun nextMatch() {
        if (matches.isEmpty()) return
        val next = (matchIndex + 1) % matches.size
        matchIndex = next
        val start = matches[next]
        val line = value.text.take(start).count { it == '\n' }
        value = value.copy(selection = TextRange(start, start + query.length))
        scope.launch { vScroll.animateScrollTo((line * lineHeightPx).toInt()) }
    }

    BackHandler(enabled = dirty) { confirmDiscard = true }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface
                ),
                navigationIcon = {
                    IconButton(onClick = { if (dirty) confirmDiscard = true else onClose() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = {
                    Column {
                        Text(
                            text = doc?.name ?: "Text",
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when {
                                doc == null -> "No file open"
                                dirty -> "Edited · ${value.text.length} characters"
                                else -> "${doc?.charset?.name() ?: "UTF-8"} · ${value.text.length} characters"
                            },
                            fontSize = 10.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                },
                actions = {
                    if (doc != null) {
                        TextButton(onClick = { save() }) { Text("Save") }
                    }
                    IconButton(onClick = { searching = !searching }) {
                        Icon(Icons.Filled.Search, contentDescription = "Find")
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "More")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(if (wrap) "Unwrap long lines" else "Wrap long lines") },
                                onClick = { menu = false; wrap = !wrap }
                            )
                            DropdownMenuItem(
                                text = { Text("Bigger text") },
                                onClick = { menu = false; fontSize = (fontSize + 1f).coerceAtMost(24f) }
                            )
                            DropdownMenuItem(
                                text = { Text("Smaller text") },
                                onClick = { menu = false; fontSize = (fontSize - 1f).coerceAtLeast(9f) }
                            )
                            DropdownMenuItem(
                                text = { Text("Open file…") },
                                onClick = { menu = false; openLauncher.launch(OPEN_MIME) }
                            )
                            DropdownMenuItem(
                                text = { Text("Save as…") },
                                onClick = { menu = false; saveAsLauncher.launch(doc?.name ?: "document.txt") }
                            )
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            doc?.takeIf { it.readOnly }?.let {
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Text(
                        text = if (it.truncated) {
                            "Read-only: file truncated for display — use Save as…"
                        } else {
                            "Read-only: no write access — use Save as…"
                        },
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }

            if (searching && doc != null) {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; matchIndex = -1 },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            placeholder = { Text("Find in file", fontSize = 12.sp) }
                        )
                        Text(
                            text = if (matches.isEmpty()) "0/0" else "${matchIndex + 1}/${matches.size}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(onClick = { nextMatch() }, enabled = matches.isNotEmpty()) {
                            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Next match")
                        }
                        IconButton(onClick = { searching = false; query = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Close find")
                        }
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

            val current = doc
            if (current == null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (loading) {
                        Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text("No file open", fontSize = 16.sp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Open a text file, or pick one from OpenZ.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(16.dp))
                        OutlinedButton(onClick = { openLauncher.launch(OPEN_MIME) }) {
                            Text("Open file")
                        }
                    }
                }
            } else {
                val base = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 6.dp)
                    .verticalScroll(vScroll)
                BasicTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        dirty = true
                    },
                    modifier = if (wrap) base else base.horizontalScroll(hScroll),
                    textStyle = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = fontSize.sp,
                        lineHeight = (fontSize * 1.4f).sp,
                        color = MaterialTheme.colorScheme.onBackground
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("Discard changes?") },
            text = { Text("This file has unsaved edits.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) { Text("Keep editing") }
            }
        )
    }
}
