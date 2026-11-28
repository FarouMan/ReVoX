package com.farouk.sys.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.farouk.sys.core.model.AppLanguage
import com.farouk.sys.core.model.DestinationType
import com.farouk.sys.data.local.prefs.BackupPreferences

@Composable
fun SettingsScreen(
    prefs: BackupPreferences,
    onUpdateSchedule: (enabled: Boolean, intervalHours: Long, wifi: Boolean, charging: Boolean) -> Unit,
    onSelectSafUri: (Uri, Boolean) -> Unit,
    onSaveDriveToken: (email: String, token: String) -> Unit,
    onUpdateSecurity: (encryptByDefault: Boolean, preferRoot: Boolean, includeRootAppData: Boolean) -> Unit,
    onUpdateLanguage: (AppLanguage) -> Unit,
    onSetDefaultDestination: (DestinationType) -> Unit
) {
    val context = LocalContext.current
    var schedEnabled by remember(prefs.scheduleEnabled) { mutableStateOf(prefs.scheduleEnabled) }
    var intervalHours by remember(prefs.scheduleIntervalHours) { mutableStateOf(prefs.scheduleIntervalHours) }
    var reqWifi by remember(prefs.requireWifi) { mutableStateOf(prefs.requireWifi) }
    var reqCharging by remember(prefs.requireCharging) { mutableStateOf(prefs.requireCharging) }

    var driveEmail by remember(prefs.driveAccountEmail) { mutableStateOf(prefs.driveAccountEmail.orEmpty()) }
    var driveToken by remember(prefs.driveAccessToken) { mutableStateOf(prefs.driveAccessToken.orEmpty()) }

    val localSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onSelectSafUri(uri, false)
        }
    }

    val usbSafLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            onSelectSafUri(uri, true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Réglages & Planification", style = MaterialTheme.typography.headlineMedium)
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Sauvegarde planifiée (WorkManager)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Activer les sauvegardes automatiques")
                        Switch(checked = schedEnabled, onCheckedChange = { schedEnabled = it })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = intervalHours == 24L,
                            onClick = { intervalHours = 24L },
                            label = { Text("Quotidienne (24h)") }
                        )
                        FilterChip(
                            selected = intervalHours == 168L,
                            onClick = { intervalHours = 168L },
                            label = { Text("Hebdo (7j)") }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Wi-Fi non mesuré requis")
                        Switch(checked = reqWifi, onCheckedChange = { reqWifi = it })
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Appareil en charge requis")
                        Switch(checked = reqCharging, onCheckedChange = { reqCharging = it })
                    }
                    Spacer(Modifier.height(6.dp))
                    Button(
                        onClick = { onUpdateSchedule(schedEnabled, intervalHours, reqWifi, reqCharging) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_schedule_button")
                    ) {
                        Text("Appliquer la planification")
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Destinations (SAF, SD/USB, Google Drive)", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DestinationType.entries.forEach { d ->
                            FilterChip(
                                selected = prefs.destinationType == d,
                                onClick = { onSetDefaultDestination(d) },
                                label = {
                                    Text(
                                        when (d) {
                                            DestinationType.LOCAL_SAF -> "Local"
                                            DestinationType.USB_SD_SAF -> "SD/USB"
                                            DestinationType.GOOGLE_DRIVE -> "Drive"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { localSafLauncher.launch(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Dossier Local (SAF) : ${prefs.safTreeLabel}")
                    }
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { usbSafLauncher.launch(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Carte SD / Clé USB (SAF) : ${prefs.usbTreeLabel}")
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = driveEmail,
                        onValueChange = { driveEmail = it },
                        label = { Text("Compte Google Drive (email)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = driveToken,
                        onValueChange = { driveToken = it },
                        label = { Text("Jeton OAuth2 Drive (drive.file)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = { onSaveDriveToken(driveEmail, driveToken) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Enregistrer Google Drive")
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Root & Sécurité", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Utiliser Root (su) si disponible")
                        Switch(
                            checked = prefs.preferRootWhenAvailable,
                            onCheckedChange = {
                                onUpdateSecurity(prefs.encryptByDefault, it, prefs.includeRootAppData)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Inclure /data/user/0 des apps (Root)")
                        Switch(
                            checked = prefs.includeRootAppData,
                            onCheckedChange = {
                                onUpdateSecurity(prefs.encryptByDefault, prefs.preferRootWhenAvailable, it)
                            }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Chiffrement AES-256-GCM par défaut")
                        Switch(
                            checked = prefs.encryptByDefault,
                            onCheckedChange = {
                                onUpdateSecurity(it, prefs.preferRootWhenAvailable, prefs.includeRootAppData)
                            }
                        )
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Langue / Language", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.SYSTEM,
                            onClick = { onUpdateLanguage(AppLanguage.SYSTEM) },
                            label = { Text("Système") }
                        )
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.FR,
                            onClick = { onUpdateLanguage(AppLanguage.FR) },
                            label = { Text("Français") }
                        )
                        FilterChip(
                            selected = prefs.appLanguage == AppLanguage.EN,
                            onClick = { onUpdateLanguage(AppLanguage.EN) },
                            label = { Text("English") }
                        )
                    }
                }
            }
        }
    }
}
