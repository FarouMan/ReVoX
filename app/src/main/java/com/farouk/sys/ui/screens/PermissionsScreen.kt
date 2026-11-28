package com.farouk.sys.ui.screens

import android.app.role.RoleManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleCapabilityReport
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.root.DevicePrivilegeSnapshot
import com.farouk.sys.ui.components.PrivilegeBadge
import com.farouk.sys.ui.components.icon
import com.farouk.sys.ui.components.titleRes
import com.farouk.sys.ui.theme.StatusAmber
import com.farouk.sys.ui.theme.StatusEmerald

@Composable
fun PermissionsScreen(
    privilege: DevicePrivilegeSnapshot,
    capabilities: Map<BackupModuleType, ModuleCapabilityReport>,
    onRefreshRoot: () -> Unit,
    onGrantAllViaRoot: () -> Unit
) {
    val context = LocalContext.current

    val runtimeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        onRefreshRoot()
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshRoot()
    }

    val adbCommand = "adb shell pm grant com.farouk.sys android.permission.WRITE_SECURE_SETTINGS"

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Accès, Root & Contraintes", style = MaterialTheme.typography.headlineMedium)
            Text(
                "Explication détaillée des permissions runtime, privilèges Root/ADB et limites Google Play.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.AdminPanelSettings, null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("Moteur Root (su)", style = MaterialTheme.typography.titleMedium)
                        }
                        PrivilegeBadge(privilege.effectiveMode)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (privilege.rootGranted) {
                            "Binaire su détecté et uid=0 accordé. Backup6 peut sauvegarder /data/user/0, WifiConfigStore.xml et accorder toutes les permissions."
                        } else if (privilege.suBinaryFound) {
                            "Binaire su détecté, mais autorisation root non accordée à Backup6 dans Magisk/KernelSU."
                        } else {
                            "Aucun binaire su détecté : fonctionnement en mode Android standard (ou ADB WRITE_SECURE_SETTINGS)."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRefreshRoot,
                            modifier = Modifier.testTag("test_root_button")
                        ) {
                            Text("Tester Root (su)")
                        }
                        if (privilege.effectiveMode == PrivilegeMode.ROOT_SU) {
                            OutlinedButton(
                                onClick = onGrantAllViaRoot,
                                modifier = Modifier.testTag("grant_all_root_button")
                            ) {
                                Text("Tout accorder (pm grant)")
                            }
                        }
                    }
                }
            }
        }

        items(BackupModuleType.entries) { mod ->
            val cap = capabilities[mod]
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(mod.icon(), contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(mod.titleRes(), style = MaterialTheme.typography.titleMedium)
                        }
                        val ready = cap?.canBackup == true && cap.missingRuntimePermissions.isEmpty()
                        Icon(
                            imageVector = if (ready) Icons.Filled.CheckCircle else Icons.Filled.Security,
                            contentDescription = null,
                            tint = if (ready) StatusEmerald else StatusAmber
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    if (cap != null) {
                        if (cap.missingRuntimePermissions.isNotEmpty()) {
                            Text(
                                "Permissions manquantes : ${cap.missingRuntimePermissions.joinToString { it.substringAfterLast('.') }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusAmber
                            )
                            Spacer(Modifier.height(6.dp))
                            OutlinedButton(onClick = {
                                runtimeLauncher.launch(cap.missingRuntimePermissions.toTypedArray())
                            }) {
                                Text("Autoriser maintenant")
                            }
                        }

                        cap.rootEnhancements.forEach { enh ->
                            Text("✓ Root : $enh", style = MaterialTheme.typography.bodyMedium, color = StatusEmerald)
                        }
                        cap.limitations.forEach { lim ->
                            Text("• Limite : $lim", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    if (mod == BackupModuleType.SETTINGS && privilege.effectiveMode != PrivilegeMode.ROOT_SU) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!privilege.hasWriteSettings) {
                                OutlinedButton(onClick = {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                }) {
                                    Text("WRITE_SETTINGS")
                                }
                            }
                            if (!privilege.hasWriteSecureSettings) {
                                OutlinedButton(onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("adb", adbCommand))
                                }) {
                                    Icon(Icons.Filled.ContentCopy, null)
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copier cmd ADB")
                                }
                            }
                        }
                    }

                    if (mod == BackupModuleType.SMS && !privilege.isDefaultSmsApp && privilege.effectiveMode != PrivilegeMode.ROOT_SU) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                val rm = context.getSystemService(RoleManager::class.java)
                                roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_SMS))
                            } else {
                                val intent = Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                                intent.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, context.packageName)
                                roleLauncher.launch(intent)
                            }
                        }) {
                            Text("Définir comme app SMS par défaut")
                        }
                    }

                    if (mod == BackupModuleType.APPS && !privilege.canInstallPackages && privilege.effectiveMode != PrivilegeMode.ROOT_SU) {
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        }) {
                            Text("Autoriser installation APK")
                        }
                    }
                }
            }
        }
    }
}
