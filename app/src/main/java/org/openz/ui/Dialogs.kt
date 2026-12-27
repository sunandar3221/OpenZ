package org.openz.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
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
import org.openz.ui.i18n.LocalStrings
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
        containerColor = Color(0xFF1E1E24),
        shape = RoundedCornerShape(24.dp),
        title = { Text("New folder", color = Color(0xFFF0F0F4)) },
        text = { DialogField(name, "Folder name", { name = it }) },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) {
                Text("Create", color = Color(0xFFB5B0EB))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFFB5B0EB)) } }
    )
}

@Composable
fun NewFileDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E24),
        shape = RoundedCornerShape(24.dp),
        title = { Text("New file", color = Color(0xFFF0F0F4)) },
        text = { DialogField(name, "File name", { name = it }) },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) {
                Text("Create", color = Color(0xFFB5B0EB))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = Color(0xFFB5B0EB)) } }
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
    defaultDestDir: String,
    availableEntries: List<FsEntry>,
    initialSelectedPaths: Set<String>,
    isSafDest: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (String, ArchiveFormat, String?, Int, Boolean, List<String>, String) -> Unit
) {
    val s = LocalStrings.current
    var name by remember { mutableStateOf(ArchiveFormat.suggestedName(ArchiveFormat.ZIP, defaultName)) }
    var format by remember { mutableStateOf(ArchiveFormat.ZIP) }
    var useEncryption by remember { mutableStateOf(true) }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf(defaultLevel.coerceIn(0, 9)) }
    var deleteSource by remember { mutableStateOf(false) }
    var destDir by remember { mutableStateOf(defaultDestDir) }
    var showDestField by remember { mutableStateOf(false) }
    var showFilePicker by remember { mutableStateOf(false) }
    val selectedPaths = remember {
        mutableStateOf(initialSelectedPaths)
    }

    var formatMenu by remember { mutableStateOf(false) }
    var levelMenu by remember { mutableStateOf(false) }
    var encMenu by remember { mutableStateOf(false) }

    val labelColor = Color(0xFF9A9AA6)
    val textColor = Color(0xFFF0F0F4)
    val accentLight = Color(0xFFB5B0EB)
    val activeUnderline = Color(0xFF9994D6)
    val idleUnderline = Color(0xFF8A8A96)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.88f),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF1E1E24),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(22.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        s.createArchive,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = textColor,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { showFilePicker = !showFilePicker }) {
                        Icon(
                            Icons.Filled.MoreVert,
                            contentDescription = s.addFiles,
                            tint = Color.White,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                // Selected files status / inline picker
                Text(
                    text = if (selectedPaths.value.isEmpty()) s.selectAtLeastOneFile else s.filesSelected(selectedPaths.value.size),
                    fontSize = 12.sp,
                    color = if (selectedPaths.value.isEmpty()) Color(0xFFEF5350) else accentLight
                )

                if (showFilePicker) {
                    Surface(
                        color = Color(0xFF252635),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .heightIn(max = 200.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = {
                                    selectedPaths.value = availableEntries.map { it.path }.toSet()
                                }) { Text(s.selectAll, color = accentLight, fontSize = 12.sp) }
                                TextButton(onClick = {
                                    selectedPaths.value = emptySet()
                                }) { Text(s.clear, color = labelColor, fontSize = 12.sp) }
                            }
                            availableEntries.forEach { entry ->
                                val checked = entry.path in selectedPaths.value
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedPaths.value = if (checked) {
                                                selectedPaths.value - entry.path
                                            } else {
                                                selectedPaths.value + entry.path
                                            }
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .border(2.dp, if (checked) accentLight else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                                            .background(if (checked) accentLight else Color.Transparent, RoundedCornerShape(2.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (checked) {
                                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(13.dp))
                                        }
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        entry.name,
                                        color = textColor,
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. Archive name + ... button (toggles destination folder)
                Column {
                    Text(s.archiveName, fontSize = 12.5.sp, color = labelColor)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicTextField(
                                value = name,
                                onValueChange = { name = it },
                                singleLine = true,
                                textStyle = TextStyle(color = textColor, fontSize = 16.5.sp),
                                cursorBrush = SolidColor(accentLight),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                            )
                            HorizontalDivider(thickness = 2.dp, color = activeUnderline)
                        }
                        if (!isSafDest) {
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .size(width = 44.dp, height = 36.dp)
                                    .background(Color(0xFF5C5C66), RoundedCornerShape(6.dp))
                                    .clickable { showDestField = !showDestField },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("...", color = textColor, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }

                if (!isSafDest && showDestField) {
                    Column {
                        Text(s.destinationPath, fontSize = 12.5.sp, color = labelColor)
                        Spacer(Modifier.height(4.dp))
                        BasicTextField(
                            value = destDir,
                            onValueChange = { destDir = it },
                            singleLine = true,
                            textStyle = TextStyle(color = textColor, fontSize = 14.sp),
                            cursorBrush = SolidColor(accentLight),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                        )
                        HorizontalDivider(thickness = 1.dp, color = idleUnderline)
                    }
                }

                // 2. 2-column dropdowns: Archive format & Compression level
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { formatMenu = true }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(s.archiveFormat, fontSize = 12.5.sp, color = labelColor)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(format.label, fontSize = 16.sp, color = textColor, modifier = Modifier.weight(1f))
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Color(0xFFB0B0BC))
                            }
                        }
                        DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                            ArchiveFormat.createFormats.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(option.label) },
                                    onClick = {
                                        formatMenu = false
                                        val base = ArchiveFormat.stripExtension(name)
                                        name = ArchiveFormat.suggestedName(option, base)
                                        format = option
                                        if (!option.encryptable) useEncryption = false
                                    }
                                )
                            }
                        }
                    }

                    Box(modifier = Modifier.weight(1f)) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { levelMenu = true }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(s.compressionLevel, fontSize = 12.5.sp, color = labelColor)
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    when (level) {
                                        0 -> "${s.store} (0)"
                                        in 1..3 -> "${s.fast} ($level)"
                                        in 4..6 -> "${s.normal} ($level)"
                                        else -> "${s.ultra} ($level)"
                                    },
                                    fontSize = 16.sp,
                                    color = textColor,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Color(0xFFB0B0BC))
                            }
                        }
                        DropdownMenu(expanded = levelMenu, onDismissRequest = { levelMenu = false }) {
                            listOf(
                                0 to "${s.store} (0)",
                                1 to "${s.fast} (1)",
                                3 to "${s.fast} (3)",
                                5 to "${s.normal} (5)",
                                6 to "${s.normal} (6)",
                                9 to "${s.ultra} (9)"
                            ).forEach { (lvl, lbl) ->
                                DropdownMenuItem(
                                    text = { Text(lbl) },
                                    onClick = {
                                        levelMenu = false
                                        level = lvl
                                    }
                                )
                            }
                        }
                    }
                }

                // 3. Encryption dropdown
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (format.encryptable) encMenu = true }
                            .padding(vertical = 2.dp)
                    ) {
                        Text(s.encryption, fontSize = 12.5.sp, color = labelColor)
                        Spacer(Modifier.height(4.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                when {
                                    !format.encryptable -> s.noneUnsupported
                                    useEncryption -> "AES-256"
                                    else -> "None"
                                },
                                fontSize = 16.sp,
                                color = if (format.encryptable) textColor else labelColor,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(Icons.Filled.ArrowDropDown, contentDescription = null, tint = Color(0xFFB0B0BC))
                        }
                    }
                    DropdownMenu(expanded = encMenu, onDismissRequest = { encMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("AES-256") },
                            onClick = {
                                encMenu = false
                                useEncryption = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("None") },
                            onClick = {
                                encMenu = false
                                useEncryption = false
                                password = ""
                            }
                        )
                    }
                }

                // 4. Password input
                if (format.encryptable && useEncryption) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                if (password.isEmpty()) {
                                    Text(s.passwordOptional, color = labelColor, fontSize = 15.5.sp)
                                }
                                BasicTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    textStyle = TextStyle(color = textColor, fontSize = 16.sp),
                                    cursorBrush = SolidColor(accentLight),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                )
                            }
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = "Toggle password",
                                tint = accentLight,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clickable { showPassword = !showPassword }
                            )
                        }
                        HorizontalDivider(thickness = 1.dp, color = idleUnderline)
                    }
                }

                // 5. Checkbox: Delete source files after compression
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(38.dp)
                        .clickable { deleteSource = !deleteSource },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(19.dp)
                            .border(2.dp, if (deleteSource) accentLight else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                            .background(if (deleteSource) accentLight else Color.Transparent, RoundedCornerShape(2.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (deleteSource) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(14.dp))
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(s.deleteSourceAfterCompress, fontSize = 14.5.sp, color = textColor)
                }

                // 6. Footer buttons
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text(s.cancel, color = accentLight, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Spacer(Modifier.width(12.dp))
                    TextButton(
                        onClick = {
                            val sources = selectedPaths.value.toList()
                            val chosenDest = if (isSafDest) defaultDestDir else destDir.trim().ifEmpty { defaultDestDir }
                            onConfirm(
                                name,
                                format,
                                if (format.encryptable && useEncryption) password.ifEmpty { null } else null,
                                level,
                                deleteSource,
                                sources,
                                chosenDest
                            )
                        },
                        enabled = name.isNotBlank() && selectedPaths.value.isNotEmpty()
                    ) {
                        Text(s.ok, color = accentLight, fontSize = 14.5.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val s = LocalStrings.current
    val context = LocalContext.current
    val accentLight = Color(0xFFB5B0EB)
    val labelColor = Color(0xFF9A9AA6)
    val textColor = Color(0xFFF0F0F4)
    val repoUrl = "https://github.com/sunandar3221/OpenZ"

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E24),
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("OpenZ 2.3.3", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = textColor)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(s.developer, fontSize = 13.sp, color = labelColor, modifier = Modifier.width(108.dp))
                    Text("sunandar3221", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = textColor)
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(s.repository, fontSize = 13.sp, color = labelColor, modifier = Modifier.width(108.dp))
                    Text(
                        text = repoUrl,
                        fontSize = 13.sp,
                        color = accentLight,
                        textDecoration = TextDecoration.Underline,
                        modifier = Modifier.clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(repoUrl))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(s.license, fontSize = 13.sp, color = labelColor, modifier = Modifier.width(108.dp))
                    Text("GPL-3.0", fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = textColor)
                }
                HorizontalDivider(color = Color(0xFF3A3A44))
                Text(s.licenseExplanation, fontSize = 12.5.sp, color = labelColor, lineHeight = 18.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(s.close, color = accentLight)
            }
        }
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
fun PasswordDialog(
    purpose: String,
    savedPasswords: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (String, Boolean) -> Unit
) {
    val s = LocalStrings.current
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var save by remember { mutableStateOf(false) }
    var savedMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF1E1E24),
        shape = RoundedCornerShape(24.dp),
        title = { Text("Password", color = Color(0xFFF0F0F4)) },
        text = {
            Column {
                Text(purpose, fontSize = 12.sp, color = Color(0xFF9A9AA6))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password", fontSize = 12.sp) },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = s.showPassword,
                                tint = Color(0xFFB5B0EB)
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
                Spacer(Modifier.height(6.dp))
                if (savedPasswords.isNotEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { savedMenu = true }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.selectSavedPassword,
                                fontSize = 13.5.sp,
                                color = Color(0xFFB5B0EB),
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Filled.ArrowDropDown,
                                contentDescription = null,
                                tint = Color(0xFFB5B0EB)
                            )
                        }
                        DropdownMenu(expanded = savedMenu, onDismissRequest = { savedMenu = false }) {
                            savedPasswords.forEach { savedPw ->
                                DropdownMenuItem(
                                    text = { Text(savedPw) },
                                    onClick = {
                                        password = savedPw
                                        savedMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPassword = !showPassword }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .border(2.dp, if (showPassword) Color(0xFFB5B0EB) else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                            .background(if (showPassword) Color(0xFFB5B0EB) else Color.Transparent, RoundedCornerShape(2.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (showPassword) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(13.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(s.showPassword, fontSize = 13.5.sp, color = Color(0xFFF0F0F4))
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { save = !save }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .border(2.dp, if (save) Color(0xFFB5B0EB) else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                            .background(if (save) Color(0xFFB5B0EB) else Color.Transparent, RoundedCornerShape(2.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (save) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(13.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(s.savePassword, fontSize = 13.5.sp, color = Color(0xFFF0F0F4))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(password, save) }, enabled = password.isNotEmpty()) {
                Text("Unlock", color = Color(0xFFB5B0EB))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel, color = Color(0xFFB5B0EB)) }
        }
    )
}

@Composable
fun FileConflictDialog(
    prompt: ConflictPromptState,
    onResolve: (org.openz.core.fs.FileConflictAction, Boolean) -> Unit
) {
    val s = LocalStrings.current
    var applyToAll by remember(prompt) { mutableStateOf(false) }
    val textColor = Color(0xFFF0F0F4)
    val labelColor = Color(0xFF9A9AA6)
    val accentLight = Color(0xFFB5B0EB)
    Dialog(onDismissRequest = { onResolve(org.openz.core.fs.FileConflictAction.CANCEL, false) }) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF1E1E24),
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = if (prompt.isDirectory) s.folderExistsTitle else s.fileExistsTitle,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = textColor
                )
                Text(
                    text = s.fileExistsMessage(prompt.name),
                    color = labelColor,
                    fontSize = 13.5.sp
                )
                if (prompt.allowApplyAll) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { applyToAll = !applyToAll }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .border(2.dp, if (applyToAll) accentLight else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                                .background(if (applyToAll) accentLight else Color.Transparent, RoundedCornerShape(2.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            if (applyToAll) {
                                Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(13.dp))
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(s.applyToAll, fontSize = 13.5.sp, color = textColor)
                    }
                }
                Spacer(Modifier.height(2.dp))
                TextButton(
                    onClick = { onResolve(org.openz.core.fs.FileConflictAction.OVERWRITE, applyToAll) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = if (prompt.isDirectory) s.merge else s.overwrite,
                        color = Color(0xFFFF8A80),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (prompt.allowSkip) {
                    TextButton(
                        onClick = { onResolve(org.openz.core.fs.FileConflictAction.SKIP, applyToAll) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(s.skip, color = textColor, modifier = Modifier.fillMaxWidth())
                    }
                }
                TextButton(
                    onClick = { onResolve(org.openz.core.fs.FileConflictAction.KEEP_BOTH, applyToAll) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(s.keepBoth, color = accentLight, modifier = Modifier.fillMaxWidth())
                }
                TextButton(
                    onClick = { onResolve(org.openz.core.fs.FileConflictAction.CANCEL, false) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(s.cancel, color = labelColor, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
fun ProgressDialog(progress: ProgressState, onCancel: () -> Unit) {
    val s = LocalStrings.current
    val view = androidx.compose.ui.platform.LocalView.current
    var keepScreenOn by remember { mutableStateOf(false) }
    androidx.compose.runtime.DisposableEffect(keepScreenOn) {
        val window = (view.context as? android.app.Activity)?.window
        view.keepScreenOn = keepScreenOn
        if (keepScreenOn) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = false
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    AlertDialog(
        onDismissRequest = { },
        containerColor = Color(0xFF1E1E24),
        shape = RoundedCornerShape(24.dp),
        title = { Text(progress.title, fontSize = 17.sp, color = Color(0xFFF0F0F4)) },
        text = {
            Column {
                if (progress.indeterminate) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = Color(0xFF8C8CE0),
                        trackColor = Color(0xFF3A3A48)
                    )
                } else {
                    LinearProgressIndicator(
                        progress = { progress.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp),
                        color = Color(0xFF8C8CE0),
                        trackColor = Color(0xFF3A3A48)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        progress.detail,
                        fontSize = 12.sp,
                        color = Color(0xFF9A9AA6),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (!progress.indeterminate && progress.total > 0) {
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${(progress.fraction * 100).roundToInt().coerceIn(0, 100)}%",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFB5B0EB)
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { keepScreenOn = !keepScreenOn }
                        .padding(top = 10.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(18.dp)
                            .border(2.dp, if (keepScreenOn) Color(0xFFB5B0EB) else Color(0xFFC8C8D4), RoundedCornerShape(2.dp))
                            .background(if (keepScreenOn) Color(0xFFB5B0EB) else Color.Transparent, RoundedCornerShape(2.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (keepScreenOn) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = Color(0xFF1E1E24), modifier = Modifier.size(13.dp))
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(s.keepScreenOn, fontSize = 13.sp, color = Color(0xFFF0F0F4))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", color = Color(0xFFB5B0EB))
            }
        },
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
