package org.openz.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openz.data.Settings
import org.openz.data.ThemeMode
import org.openz.ui.i18n.AppLanguage
import org.openz.ui.i18n.LocalStrings
import org.openz.ui.i18n.resolveLanguage
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    shizukuAvailable: Boolean,
    shizukuGranted: Boolean,
    onBack: () -> Unit,
    onShowHidden: () -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
    onConfirmDelete: (Boolean) -> Unit,
    onLevel: (Int) -> Unit,
    onLanguage: (String) -> Unit,
    onAddPassword: (String) -> Unit,
    onClearPasswords: () -> Unit,
    onClearCache: () -> Unit,
    onAutoCleanCache: (Boolean) -> Unit,
    onRequestShizuku: () -> Unit,
    onTestShizuku: () -> Unit
) {
    val s = LocalStrings.current
    var langMenu by remember { mutableStateOf(false) }
    var themeMenu by remember { mutableStateOf(false) }
    var addPwDialog by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text(s.settings, fontSize = 17.sp) }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingSwitch(
                title = s.showHiddenTitle,
                subtitle = s.showHiddenSub,
                checked = settings.showHidden,
                onChecked = { onShowHidden() }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { themeMenu = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val themeLabel = when (settings.themeMode) {
                    ThemeMode.SYSTEM -> s.themeSystem
                    ThemeMode.LIGHT -> s.themeLight
                    ThemeMode.DARK -> s.themeDark
                    ThemeMode.AMOLED -> s.themeAmoled
                }
                Column {
                    Text(s.themeTitle, fontSize = 15.sp)
                    Text(themeLabel, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                DropdownMenu(expanded = themeMenu, onDismissRequest = { themeMenu = false }) {
                    listOf(
                        ThemeMode.SYSTEM to s.themeSystem,
                        ThemeMode.LIGHT to s.themeLight,
                        ThemeMode.DARK to s.themeDark,
                        ThemeMode.AMOLED to s.themeAmoled
                    ).forEach { (mode, label) ->
                        DropdownMenuItem(
                            text = { Text(label) },
                            onClick = {
                                themeMenu = false
                                onThemeMode(mode)
                            }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            SettingSwitch(
                title = s.confirmDeleteTitle,
                subtitle = s.confirmDeleteSub,
                checked = settings.confirmDelete,
                onChecked = onConfirmDelete
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { langMenu = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                val selectedLang = AppLanguage.entries.firstOrNull { it.code == settings.language } ?: AppLanguage.AUTO
                val resolved = resolveLanguage(settings.language)
                Column {
                    Text(s.languageTitle, fontSize = 15.sp)
                    Text(
                        if (selectedLang == AppLanguage.AUTO) "${selectedLang.displayName} → ${resolved.displayName}"
                        else selectedLang.displayName,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                    AppLanguage.entries.forEach { lang ->
                        DropdownMenuItem(
                            text = { Text(lang.displayName) },
                            onClick = {
                                langMenu = false
                                onLanguage(lang.code)
                            }
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                var level by remember(settings.compressionLevel) {
                    mutableStateOf(settings.compressionLevel.toFloat())
                }
                Text(s.defaultLevelTitle, fontSize = 15.sp)
                Text(
                    s.currentLevel(level.roundToInt()),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = level,
                    onValueChange = { level = it },
                    onValueChangeFinished = { onLevel(level.roundToInt()) },
                    valueRange = 0f..9f,
                    steps = 8
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Shizuku (optional)", fontSize = 15.sp)
                Text(
                    when {
                        !shizukuAvailable ->
                            "Shizuku is not running. Install or start Shizuku, then grant access. Android 11+ requires it to open Android/data and Android/obb."
                        shizukuGranted ->
                            "Access granted. Protected paths like Android/data, Android/obb and /data are listed through the shell."
                        else ->
                            "Shizuku is running. Grant the API permission to browse protected paths."
                    },
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (shizukuAvailable && !shizukuGranted) {
                    TextButton(onClick = onRequestShizuku) { Text("Grant Shizuku access") }
                }
                if (shizukuGranted) {
                    TextButton(onClick = onTestShizuku) { Text("Test shell access") }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text("Plugins (third party)", fontSize = 15.sp)
                Text(
                    "Plugin adalah APK dari developer lain dan berjalan dengan kode mereka sendiri. " +
                        "OpenZ tidak memverifikasi, mengaudit, atau menjamin plugin apa pun: plugin bisa " +
                        "membaca berkas yang Anda buka, mengirim data keluar, atau berisi malware. " +
                        "Memasang dan memakai plugin sepenuhnya tanggung jawab Anda, tanpa pengecualian. " +
                        "Kelola plugin di menu ⋮ → Plugins.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(s.savedPasswordsTitle, fontSize = 15.sp)
                Text(
                    s.savedPasswordsSub(settings.savedPasswords.size),
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                var showPwListDialog by remember { mutableStateOf(false) }
                Row {
                    TextButton(onClick = { addPwDialog = true }) { Text(s.addPassword) }
                    if (settings.savedPasswords.isNotEmpty()) {
                        TextButton(onClick = { showPwListDialog = true }) { Text(s.showPassword) }
                        TextButton(onClick = onClearPasswords) { Text(s.clearAll) }
                    }
                }
                if (showPwListDialog) {
                    AlertDialog(
                        onDismissRequest = { showPwListDialog = false },
                        title = { Text(s.savedPasswordsTitle) },
                        text = {
                            Column {
                                settings.savedPasswords.forEachIndexed { idx, pw ->
                                    Text("${idx + 1}. $pw", fontSize = 14.sp, modifier = Modifier.padding(vertical = 2.dp))
                                }
                            }
                        },
                        confirmButton = {
                            TextButton(onClick = { showPwListDialog = false }) { Text(s.ok) }
                        }
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            val ctx = androidx.compose.ui.platform.LocalContext.current
            var cacheBytes by remember { mutableStateOf(org.openz.core.fs.CacheCleaner.cacheSizeBytes(ctx)) }
            SettingSwitch(
                title = s.autoCleanCacheTitle,
                subtitle = s.autoCleanCacheSub,
                checked = settings.autoCleanCache,
                onChecked = { enabled ->
                    onAutoCleanCache(enabled)
                    if (enabled) cacheBytes = org.openz.core.fs.CacheCleaner.cacheSizeBytes(ctx)
                }
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(s.clearCache, fontSize = 15.sp)
                    Text(
                        org.openz.core.fs.FileOps.humanSize(cacheBytes),
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = {
                    onClearCache()
                    cacheBytes = 0L
                }) { Text(s.clearCache) }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
            Column(modifier = Modifier.padding(16.dp)) {
                Text("OpenZ 2.3.0", fontSize = 15.sp)
                Spacer(Modifier.width(4.dp))
                Text(
                    "Open source archiver. ZIP, 7Z, TAR, GZ, BZ2, XZ, ZST, LZ4 creation & extraction · RAR extraction · AES-256 ZIP/7Z encryption.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Licensed under the GNU General Public License v3.0.",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
    if (addPwDialog) {
        var pw by remember { mutableStateOf("") }
        var showPw by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { addPwDialog = false },
            title = { Text(s.addPassword) },
            text = {
                OutlinedTextField(
                    value = pw,
                    onValueChange = { pw = it },
                    singleLine = true,
                    label = { Text("Password") },
                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPw = !showPw }) {
                            Icon(
                                imageVector = if (showPw) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = s.showPassword
                            )
                        }
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (pw.isNotEmpty()) onAddPassword(pw)
                        addPwDialog = false
                    },
                    enabled = pw.isNotEmpty()
                ) { Text(s.ok) }
            },
            dismissButton = {
                TextButton(onClick = { addPwDialog = false }) { Text(s.cancel) }
            }
        )
    }
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChecked)
    }
}
