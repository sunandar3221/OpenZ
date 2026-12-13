package org.openz.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.Folder
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import org.openz.core.archive.ArchiveFormat
import org.openz.core.fs.FileOps
import org.openz.core.fs.SortBy
import org.openz.core.model.FsEntry
import java.io.File
import kotlin.math.roundToInt

@Composable
private fun DialogField(
    value: String,
    label: String,
    onValue: (String) -> Unit,
    isPassword: Boolean = false
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label, fontSize = 12.sp) },
        singleLine = true,
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    )
}

@Composable
fun NewFolderDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New folder") },
        text = { DialogField(name, "Folder name", { name = it }) },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) {
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun RenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename") },
        text = { DialogField(name, "New name", { name = it }) },
        confirmButton = {
            TextButton(
                onClick = { if (name.isNotBlank() && name != current) onConfirm(name) },
                enabled = name.isNotBlank()
            ) { Text("Rename") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun PropertyRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Text(
            label,
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(96.dp)
        )
        Text(value, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
fun PropertiesDialog(entry: FsEntry, state: BrowserUiState, onDismiss: () -> Unit) {
    val archive = state.archive
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Properties", fontSize = 17.sp) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Icon(
                    imageVector = if (entry.isDirectory) Icons.Filled.Folder else Icons.Filled.Archive,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .padding(bottom = 6.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                PropertyRow("Name", entry.name)
                PropertyRow("Path", entry.path)
                if (!entry.isDirectory) PropertyRow("Size", FileOps.humanSize(entry.size))
                if (entry.packedSize > 0) PropertyRow("Packed", FileOps.humanSize(entry.packedSize))
                if (entry.modified > 0) PropertyRow("Modified", FileOps.humanDate(entry.modified))
                PropertyRow("Type", if (entry.isDirectory) "Folder" else entry.format?.label ?: "File")
                if (entry.encrypted) PropertyRow("Encrypted", "Yes")
                if (archive != null) {
                    PropertyRow("Archive", archive.file.name)
                    PropertyRow("Format", archive.format.label)
                    PropertyRow("Entries", archive.nodes.size.toString())
                    PropertyRow("Archive size", FileOps.humanSize(archive.file.length()))
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun CompressDialog(
    defaultName: String,
    defaultLevel: Int,
    onDismiss: () -> Unit,
    onConfirm: (String, ArchiveFormat, String?, Int) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var password by remember { mutableStateOf("") }
    var level by remember { mutableStateOf(defaultLevel.coerceIn(0, 9).toFloat()) }
    var formatMenu by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create archive") },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                DialogField(name, "Archive name", { name = it })
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { formatMenu = true }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Format", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
                    Text(format.label, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text("change", fontSize = 11.sp, color = MaterialTheme.colorScheme.primary)
                    DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                        ArchiveFormat.createFormats.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                onClick = {
                                    formatMenu = false
                                    val base = name.substringBeforeLast('.', name)
                                    name = ArchiveFormat.suggestedName(option, base)
                                    format = option
                                }
                            )
                        }
                    }
                }
                Text(
                    "RAR/RAR5 can be opened and extracted, but not created. 7Z is written without encryption.",
                    fontSize = 10.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                if (format.encryptable) {
                    DialogField(password, "Password (optional)", { password = it }, isPassword = true)
                }
                Text(
                    "Compression level: ${level.roundToInt()}",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = level,
                    onValueChange = { level = it },
                    valueRange = 0f..9f,
                    steps = 8
                )
                if (format == ArchiveFormat.ZIP && password.isNotEmpty()) {
                    Text(
                        "ZIP uses AES-256 encryption (Pro feature).",
                        fontSize = 10.5.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        name,
                        format,
                        if (format.encryptable) password.ifEmpty { null } else null,
                        level.roundToInt()
                    )
                },
                enabled = name.isNotBlank()
            ) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ExtractDialog(
    defaultDest: String,
    onDismiss: () -> Unit,
    onConfirm: (File, String?) -> Unit
) {
    var dest by remember { mutableStateOf(defaultDest) }
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extract archive") },
        text = {
            Column {
                DialogField(dest, "Destination folder", { dest = it })
                DialogField(password, "Password (optional)", { password = it }, isPassword = true)
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(File(dest.trim()), password.ifEmpty { null }) },
                enabled = dest.isNotBlank()
            ) { Text("Extract") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun SortDialog(
    current: SortBy,
    ascending: Boolean,
    onDismiss: () -> Unit,
    onSelect: (SortBy, Boolean) -> Unit
) {
    var sort by remember { mutableStateOf(current) }
    var asc by remember { mutableStateOf(ascending) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sort by") },
        text = {
            Column {
                listOf(
                    SortBy.NAME to "Name",
                    SortBy.SIZE to "Size",
                    SortBy.DATE to "Date",
                    SortBy.TYPE to "Type"
                ).forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { sort = value }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = sort == value, onClick = { sort = value })
                        Text(label, fontSize = 14.sp)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Ascending", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(checked = asc, onCheckedChange = { asc = it })
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSelect(sort, asc) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun StoragesDialog(roots: List<File>, onDismiss: () -> Unit, onSelect: (File) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Storage") },
        text = {
            Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                roots.forEach { root ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(root) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Filled.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(root.name.ifEmpty { "/" }, fontSize = 14.sp)
                            Text(
                                root.absolutePath,
                                fontSize = 10.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

@Composable
fun PasswordDialog(purpose: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Password") },
        text = {
            Column {
                Text(purpose, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                DialogField(password, "Password", { password = it }, isPassword = true)
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password) }, enabled = password.isNotEmpty()) { Text("Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
fun ProgressDialog(progress: ProgressState, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = { },
        title = { Text(progress.title, fontSize = 16.sp) },
        text = {
            Column {
                if (progress.indeterminate) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    LinearProgressIndicator(
                        progress = { progress.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    progress.detail,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (progress.total > 0) {
                    Text(
                        "${progress.current} / ${progress.total}",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        dismissButton = null
    )
}

/** Full-screen image viewer for files on disk and entries extracted from an archive. */
@Composable
fun ImageViewerDialog(file: File, name: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        androidx.compose.material3.Surface(color = Color.Black, modifier = Modifier.fillMaxSize()) {
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = file,
                    contentDescription = name,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(12.dp),
                    contentScale = ContentScale.Fit
                )
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                ) {
                    TextButton(onClick = onDismiss) { Text("Close", color = Color.White) }
                }
                Text(
                    text = name,
                    color = Color.White,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/** Built-in text viewer so a .txt opens without a second APK; editing lives in OpenZ Teks. */
@Composable
fun TextViewerDialog(
    view: TextViewState,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onOpenWith: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(view.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            if (view.truncated) "Showing the first 2 MB" else "${view.content.length} characters",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(onClick = onEdit) { Text("Edit") }
                    TextButton(onClick = onOpenWith) { Text("Open with") }
                    TextButton(onClick = onDismiss) { Text("Close") }
                }
                HorizontalDivider()
                SelectionContainer(modifier = Modifier.weight(1f)) {
                    Text(
                        text = view.content,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        lineHeight = 16.sp
                    )
                }
            }
        }
    }
}
