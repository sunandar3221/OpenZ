package org.openz.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.openz.core.plugin.PluginInfo

/**
 * Plugin manager. Every entry is disabled until the user turns it on, and the warning stays
 * visible at all times: OpenZ does not audit third-party plugin APKs.
 */
@Composable
fun PluginsDialog(
    plugins: List<PluginInfo>,
    target: String,
    onToggle: (PluginInfo, Boolean) -> Unit,
    onRun: (PluginInfo, String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Plugins") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "Plugin adalah kode pihak ketiga. OpenZ tidak memverifikasi, " +
                            "mengaudit, atau menjamin isinya. Plugin bisa membaca berkas yang " +
                            "Anda buka, mengirim data keluar, atau berisi malware. Memasang dan " +
                            "memakai plugin sepenuhnya tanggung jawab Anda, tanpa pengecualian.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(10.dp)
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Commands run on: $target",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (plugins.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "No plugins installed. Plugin API and docs: " +
                            "github.com/sunandar3221/OpenZ-Api",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                for (plugin in plugins) {
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 8.dp),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = plugin.label,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${plugin.packageName} · v${plugin.versionName} · " +
                                    "API ${plugin.apiVersion}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (plugin.description.isNotBlank()) {
                                Text(
                                    text = plugin.description,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            plugin.error?.let {
                                Text(
                                    text = it,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                        Switch(
                            checked = plugin.enabled,
                            onCheckedChange = { onToggle(plugin, it) }
                        )
                    }
                    if (plugin.enabled) {
                        if (plugin.commands.isEmpty()) {
                            Text(
                                text = "No commands published",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        for (command in plugin.commands) {
                            TextButton(onClick = { onRun(plugin, command.id) }) {
                                Text(command.label, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
