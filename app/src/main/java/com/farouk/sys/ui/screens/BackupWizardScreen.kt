package com.farouk.sys.ui.screens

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
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.root.DevicePrivilegeSnapshot
import com.farouk.sys.data.local.prefs.BackupPreferences
import com.farouk.sys.ui.components.LiveProgressBanner
import com.farouk.sys.ui.components.icon
import com.farouk.sys.ui.components.subtitleRes
import com.farouk.sys.ui.components.titleRes

@Composable
fun BackupWizardScreen(
    prefs: BackupPreferences,
    privilege: DevicePrivilegeSnapshot,
    jobProgress: BackupJobProgress,
    onStartBackup: (
        modules: Set<BackupModuleType>,
        destination: DestinationType,
        password: String,
        saveInKeystore: Boolean,
        includeRootData: Boolean
    ) -> Unit,
    onCancelJob: () -> Unit
) {
    var selectedModules by remember { mutableStateOf(BackupModuleType.entries.toSet()) }
    var destination by remember(prefs.destinationType) { mutableStateOf(prefs.destinationType) }
    var encryptEnabled by remember(prefs.encryptByDefault) { mutableStateOf(prefs.encryptByDefault) }
    var password by remember { mutableStateOf("") }
    var saveInKeystore by remember { mutableStateOf(false) }
    var includeRootData by remember(prefs.includeRootAppData) {
        mutableStateOf(prefs.includeRootAppData && privilege.effectiveMode == PrivilegeMode.ROOT_SU)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Nouvelle sauvegarde", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Archive ZIP unique avec manifest.json et chiffrement AES-256-GCM.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (jobProgress.isRunning) {
            item { LiveProgressBanner(progress = jobProgress, onCancel = onCancelJob) }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("1. Destination", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = destination == DestinationType.LOCAL_SAF,
                            onClick = { destination = DestinationType.LOCAL_SAF },
                            label = { Text("Local") },
                            leadingIcon = { Icon(Icons.Filled.Folder, null) }
                        )
                        FilterChip(
                            selected = destination == DestinationType.USB_SD_SAF,
                            onClick = { destination = DestinationType.USB_SD_SAF },
                            label = { Text("SD / USB") },
                            leadingIcon = { Icon(Icons.Filled.Usb, null) }
                        )
                        FilterChip(
                            selected = destination == DestinationType.GOOGLE_DRIVE,
                            onClick = { destination = DestinationType.GOOGLE_DRIVE },
                            label = { Text("Drive") },
                            leadingIcon = { Icon(Icons.Filled.CloudUpload, null) }
                        )
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Lock, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("2. Chiffrement AES-256-GCM", style = MaterialTheme.typography.titleMedium)
                        }
                        Switch(checked = encryptEnabled, onCheckedChange = { encryptEnabled = it })
                    }
                    if (encryptEnabled) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Mot de passe de l'archive") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("backup_password_input")
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Sceller pour tâches auto (Android Keystore)",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = saveInKeystore, onCheckedChange = { saveInKeystore = it })
                        }
                    }

                    if (privilege.effectiveMode == PrivilegeMode.ROOT_SU) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Inclure données privées d'apps (/data/user/0) & Wi-Fi via Root",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = includeRootData, onCheckedChange = { includeRootData = it })
                        }
                    }
                }
            }
        }

        item {
            Text("3. Modules à inclure (${selectedModules.size}/6)", style = MaterialTheme.typography.titleMedium)
        }

        items(BackupModuleType.entries) { mod ->
            val checked = mod in selectedModules
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        selectedModules = if (checked) selectedModules - mod else selectedModules + mod
                    },
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { isChecked ->
                            selectedModules = if (isChecked) selectedModules + mod else selectedModules - mod
                        }
                    )
                    Icon(mod.icon(), contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(mod.titleRes(), style = MaterialTheme.typography.titleMedium)
                        Text(
                            mod.subtitleRes(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Button(
                onClick = {
                    onStartBackup(
                        selectedModules,
                        destination,
                        if (encryptEnabled) password else "",
                        saveInKeystore,
                        includeRootData
                    )
                },
                enabled = !jobProgress.isRunning && selectedModules.isNotEmpty() && (!encryptEnabled || password.isNotBlank()),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("start_backup_button")
            ) {
                Text("Lancer la sauvegarde ZIP")
            }
        }
    }
}
