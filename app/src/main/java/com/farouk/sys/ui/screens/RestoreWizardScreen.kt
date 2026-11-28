package com.farouk.sys.ui.screens

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.ModuleRestoreResult
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.RestoreConflictStrategy
import com.farouk.sys.core.root.DevicePrivilegeSnapshot
import com.farouk.sys.data.destination.RemoteArchiveFile
import com.farouk.sys.data.local.db.RestoreCheckpointEntity
import com.farouk.sys.ui.InspectedArchiveState
import com.farouk.sys.ui.components.LiveProgressBanner
import com.farouk.sys.ui.components.titleRes
import java.text.DateFormat
import java.util.Date

@Composable
fun RestoreWizardScreen(
    archives: List<RemoteArchiveFile>,
    inspected: InspectedArchiveState?,
    checkpoints: List<RestoreCheckpointEntity>,
    restoreResults: List<ModuleRestoreResult>,
    privilege: DevicePrivilegeSnapshot,
    jobProgress: BackupJobProgress,
    onLoadArchives: (DestinationType) -> Unit,
    onInspectArchive: (RemoteArchiveFile) -> Unit,
    onInspectLocalUri: (Uri) -> Unit,
    onStartRestore: (
        modules: Set<BackupModuleType>,
        strategy: RestoreConflictStrategy,
        password: String,
        restoreRootData: Boolean,
        resumeFromCheckpoints: Boolean
    ) -> Unit,
    onCancelJob: () -> Unit
) {
    val context = LocalContext.current
    var dest by remember { mutableStateOf(DestinationType.LOCAL_SAF) }
    var selectedModules by remember(inspected) {
        mutableStateOf(inspected?.manifest?.modules?.map { it.type }?.toSet() ?: emptySet())
    }
    var strategy by remember { mutableStateOf(RestoreConflictStrategy.SKIP_DUPLICATES) }
    var password by remember { mutableStateOf("") }
    var restoreRootData by remember(privilege.effectiveMode) {
        mutableStateOf(privilege.effectiveMode == PrivilegeMode.ROOT_SU)
    }
    var resumeCheckpoints by remember { mutableStateOf(true) }

    val openZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onInspectLocalUri(uri)
    }

    LaunchedEffect(dest) { onLoadArchives(dest) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Restauration sélective", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Sélectionnez une archive ZIP, inspectez manifest.json et restaurez module par module.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (jobProgress.isRunning) {
            item { LiveProgressBanner(progress = jobProgress, onCancel = onCancelJob) }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DestinationType.entries.forEach { d ->
                    FilterChip(
                        selected = dest == d,
                        onClick = { dest = d },
                        label = {
                            Text(
                                when (d) {
                                    DestinationType.LOCAL_SAF -> "Local"
                                    DestinationType.USB_SD_SAF -> "SD / USB"
                                    DestinationType.GOOGLE_DRIVE -> "Drive"
                                }
                            )
                        }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onLoadArchives(dest) }) {
                    Icon(Icons.Filled.Refresh, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Actualiser")
                }
                OutlinedButton(onClick = { openZipLauncher.launch(arrayOf("application/zip", "*/*")) }) {
                    Icon(Icons.Filled.FileOpen, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Ouvrir .zip")
                }
            }
        }

        if (archives.isEmpty() && inspected == null) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Text(
                        "Aucune archive trouvée pour cette destination. Créez une sauvegarde ou ouvrez un fichier .zip.",
                        modifier = Modifier.padding(16.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }

        items(archives, key = { it.id }) { arch ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onInspectArchive(arch) },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(arch.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            Formatter.formatShortFileSize(context, arch.sizeBytes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text("Inspecter", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        if (inspected != null) {
            val manifest = inspected.manifest
            val matchingCheckpoints = checkpoints.filter { it.backupId == manifest.backupId }

            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Manifeste : ${inspected.displayName}", style = MaterialTheme.typography.titleMedium)
                        val dt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(manifest.createdAtEpochMs))
                        Text(
                            "Appareil : ${manifest.device.manufacturer} ${manifest.device.model} (Android ${manifest.device.androidVersion})",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text("Date : $dt • Mode : ${manifest.privilegeModeUsed.name}", style = MaterialTheme.typography.labelSmall)

                        if (manifest.encryption.enabled) {
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = password,
                                onValueChange = { password = it },
                                label = { Text("Mot de passe de déchiffrement AES-256-GCM") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("restore_password_input")
                            )
                        }

                        if (matchingCheckpoints.isNotEmpty()) {
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Reprise après interruption détectée (${matchingCheckpoints.size} module(s))",
                                    style = MaterialTheme.typography.bodyMedium,
                                    modifier = Modifier.weight(1f)
                                )
                                Switch(checked = resumeCheckpoints, onCheckedChange = { resumeCheckpoints = it })
                            }
                        }
                    }
                }
            }

            item {
                Text("Stratégie de dédoublonnage", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = strategy == RestoreConflictStrategy.SKIP_DUPLICATES,
                        onClick = { strategy = RestoreConflictStrategy.SKIP_DUPLICATES },
                        label = { Text("Ignorer doublons") }
                    )
                    FilterChip(
                        selected = strategy == RestoreConflictStrategy.MERGE,
                        onClick = { strategy = RestoreConflictStrategy.MERGE },
                        label = { Text("Fusionner") }
                    )
                }
            }

            items(manifest.modules) { entry ->
                val checked = entry.type in selectedModules
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            selectedModules = if (checked) selectedModules - entry.type else selectedModules + entry.type
                        },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                selectedModules = if (isChecked) selectedModules + entry.type else selectedModules - entry.type
                            }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(entry.type.titleRes(), style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${entry.itemCount} éléments • ${Formatter.formatShortFileSize(context, entry.totalBytes)}" +
                                    if (entry.includesRootData) " • Données Root incluses" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (privilege.effectiveMode == PrivilegeMode.ROOT_SU) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Restaurer données privées (/data/user/0) & Wi-Fi via Root", modifier = Modifier.weight(1f))
                        Switch(checked = restoreRootData, onCheckedChange = { restoreRootData = it })
                    }
                }
            }

            item {
                Button(
                    onClick = {
                        onStartRestore(
                            selectedModules,
                            strategy,
                            password,
                            restoreRootData,
                            resumeCheckpoints
                        )
                    },
                    enabled = !jobProgress.isRunning && selectedModules.isNotEmpty() &&
                        (!manifest.encryption.enabled || password.isNotBlank()),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("start_restore_button")
                ) {
                    Text("Restaurer la sélection")
                }
            }
        }

        if (restoreResults.isNotEmpty()) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Bilan de restauration", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        restoreResults.forEach { res ->
                            Text(
                                "• ${res.moduleType.name} : ${res.restoredCount} restaurés, ${res.skippedDuplicates} doublons ignorés, ${res.failedCount} échecs",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            res.warnings.forEach { warn ->
                                Text("  ⚠ $warn", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
    }
}
