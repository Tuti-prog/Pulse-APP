package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.pc.PcWebServerState
import com.example.ui.theme.AmberDeep
import com.example.ui.theme.AmberWarm
import com.example.ui.theme.CoralAlert
import com.example.ui.theme.EmeraldDeep
import com.example.ui.theme.EmeraldPulse
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.SkyCalendar
import com.example.ui.theme.SkyDeep

@Composable
fun PcManagementDialog(
    hasWorkspacePcScopes: Boolean,
    hasTasksScope: Boolean,
    hasSheetsScope: Boolean,
    isPcSyncing: Boolean,
    pcSheetUrl: String?,
    pcServerState: PcWebServerState,
    disabledGoogleApis: Map<String, String>,
    onDismiss: () -> Unit,
    onAuthorizeWorkspace: () -> Unit,
    onRetryWorkspace: () -> Unit,
    onToggleLocalServer: (Boolean) -> Unit,
    onCopyServerAccess: (String, String) -> Unit,
    onShareUrlToPc: (String, String) -> Unit,
    onSyncGoogleTasks: () -> Unit,
    onSyncGoogleSheets: () -> Unit,
    onLinkExistingSheet: (String) -> Boolean,
    onOpenUrl: (String) -> Unit,
    onExportCsv: () -> Unit,
) {
    var sheetInput by remember { mutableStateOf("") }
    var showLinkSheetInput by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.Computer,
                    contentDescription = null,
                    tint = SkyCalendar,
                    modifier = Modifier.size(22.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Gestión desde PC")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 1. Panel Web Local Wi-Fi (instant in any PC browser)
                Surface(
                    color = if (pcServerState.running) EmeraldDeep.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(
                            1.dp,
                            if (pcServerState.running) EmeraldPulse.copy(alpha = 0.5f) else HairlineBorder,
                            RoundedCornerShape(16.dp),
                        ),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = EmeraldPulse,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "Panel Web en Navegador PC",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        text = "Gestiona en vivo desde Chrome/Edge por Wi-Fi",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Switch(
                                checked = pcServerState.running,
                                onCheckedChange = onToggleLocalServer,
                                modifier = Modifier.testTag("pc_local_server_switch"),
                            )
                        }

                        if (pcServerState.error != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = pcServerState.error,
                                style = MaterialTheme.typography.bodySmall,
                                color = CoralAlert,
                            )
                        }

                        if (pcServerState.running && pcServerState.url.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "Dirección: ${pcServerState.url}",
                                style = MaterialTheme.typography.labelLarge,
                                color = EmeraldPulse,
                            )
                            Text(
                                text = "PIN de acceso: ${pcServerState.pin}",
                                style = MaterialTheme.typography.titleMedium,
                                color = AmberWarm,
                                fontWeight = FontWeight.Bold,
                            )
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onCopyServerAccess(pcServerState.url, pcServerState.pin) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .testTag("pc_copy_server_button"),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copiar")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onShareUrlToPc(
                                            "Panel Pulso PC",
                                            "Abre en tu PC: ${pcServerState.url}\nPIN: ${pcServerState.pin}",
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Enviar")
                                }
                            }
                        }
                    }
                }

                // 2. Google Workspace PC (Calendar + Tasks + Sheets)
                Surface(
                    color = SkyDeep.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, SkyCalendar.copy(alpha = 0.35f), RoundedCornerShape(16.dp)),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (hasWorkspacePcScopes) Icons.Rounded.CheckCircle else Icons.Rounded.Sync,
                                contentDescription = null,
                                tint = if (hasWorkspacePcScopes) EmeraldPulse else SkyCalendar,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when {
                                    hasTasksScope && hasSheetsScope -> "Google Workspace PC activo"
                                    hasTasksScope -> "Google Tasks activo (falta Sheets)"
                                    hasSheetsScope -> "Google Sheets activo (falta Tasks)"
                                    else -> "Conectar Google Tasks y Sheets"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        if (disabledGoogleApis.isNotEmpty()) {
                            Surface(
                                color = AmberDeep.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, AmberWarm.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = "Google Cloud bloqueó una API (403). Actívala una sola vez en tu proyecto y toca Reintentar:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    disabledGoogleApis.forEach { (apiKey, url) ->
                                        OutlinedButton(
                                            onClick = { onOpenUrl(url) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .heightIn(min = 48.dp)
                                                .testTag("pc_enable_api_${apiKey.lowercase()}"),
                                        ) {
                                            Icon(
                                                Icons.AutoMirrored.Rounded.OpenInNew,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                                tint = AmberWarm,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text("Activar Google $apiKey API", color = AmberWarm)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = onRetryWorkspace,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                            .testTag("pc_retry_workspace_button"),
                                    ) {
                                        Text("Reintentar conexión Google", color = EmeraldPulse)
                                    }
                                }
                            }
                        }

                        if (!hasTasksScope || !hasSheetsScope) {
                            Text(
                                text = "Autoriza Tasks y Sheets para editar tus tareas y planilla de gastos directamente desde Google en tu PC.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Button(
                                onClick = onAuthorizeWorkspace,
                                colors = ButtonDefaults.buttonColors(containerColor = SkyCalendar, contentColor = ObsidianBackground),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("pc_authorize_workspace_button"),
                            ) {
                                Text("Autorizar Google para PC", fontWeight = FontWeight.Bold)
                            }
                        }
                        if (hasTasksScope || hasSheetsScope) {
                            Button(
                                onClick = onSyncGoogleTasks,
                                enabled = !isPcSyncing,
                                colors = ButtonDefaults.buttonColors(containerColor = SkyCalendar, contentColor = ObsidianBackground),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("pc_sync_gtasks_button"),
                            ) {
                                if (isPcSyncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianBackground)
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Rounded.TaskAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = if (hasTasksScope) "Sincronizar Google Tasks" else "Conectar y sincronizar Tasks",
                                    fontWeight = FontWeight.Bold,
                                )
                            }

                            Button(
                                onClick = onSyncGoogleSheets,
                                enabled = !isPcSyncing,
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPulse, contentColor = ObsidianBackground),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("pc_sync_gsheets_button"),
                            ) {
                                if (isPcSyncing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = ObsidianBackground)
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Rounded.TableChart, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    text = when {
                                        !hasSheetsScope -> "Conectar y sincronizar Sheet"
                                        pcSheetUrl == null -> "Crear y sincronizar Google Sheet"
                                        else -> "Sincronizar Google Sheet"
                                    },
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }

                        if (!pcSheetUrl.isNullOrBlank()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenUrl(pcSheetUrl) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Abrir Sheet")
                                }
                                OutlinedButton(
                                    onClick = {
                                        onShareUrlToPc("Pulso Google Sheet (PC)", pcSheetUrl)
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Enviar a PC")
                                }
                            }
                        }

                        TextButton(
                            onClick = { showLinkSheetInput = !showLinkSheetInput },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = if (showLinkSheetInput) "Ocultar enlace manual" else "Vincular un Google Sheet existente",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (showLinkSheetInput) {
                            OutlinedTextField(
                                value = sheetInput,
                                onValueChange = { sheetInput = it },
                                label = { Text("URL o ID del Google Sheet") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            OutlinedButton(
                                onClick = {
                                    if (onLinkExistingSheet(sheetInput)) {
                                        sheetInput = ""
                                        showLinkSheetInput = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Guardar Sheet")
                            }
                        }
                    }
                }

                // 3. Direct PC Web portals
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Accesos web en tu PC",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { onOpenUrl("https://calendar.google.com") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text("Calendar Web")
                        }
                        OutlinedButton(
                            onClick = { onOpenUrl("https://tasks.google.com") },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp),
                        ) {
                            Text("Tasks Web")
                        }
                    }
                    OutlinedButton(
                        onClick = onExportCsv,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("pc_export_csv_button"),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Exportar CSV para Excel / Sheets")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Cerrar", fontWeight = FontWeight.Bold)
            }
        },
    )
}
