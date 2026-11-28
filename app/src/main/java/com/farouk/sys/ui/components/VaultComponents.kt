package com.farouk.sys.ui.components

import android.text.format.Formatter
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleDashboardState
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.model.SnapshotStatus
import com.farouk.sys.ui.theme.StatusAmber
import com.farouk.sys.ui.theme.StatusCrimson
import com.farouk.sys.ui.theme.StatusEmerald
import com.farouk.sys.ui.theme.StatusViolet
import java.text.DateFormat
import java.util.Date

fun BackupModuleType.icon(): ImageVector = when (this) {
    BackupModuleType.MEDIA -> Icons.Filled.PhotoLibrary
    BackupModuleType.APPS -> Icons.Filled.Apps
    BackupModuleType.CALL_LOG -> Icons.Filled.Call
    BackupModuleType.CONTACTS -> Icons.Filled.Contacts
    BackupModuleType.SETTINGS -> Icons.Filled.Settings
    BackupModuleType.SMS -> Icons.Filled.Sms
}

@Composable
fun BackupModuleType.titleRes(): String = when (this) {
    BackupModuleType.MEDIA -> stringResource(R.string.module_media_title)
    BackupModuleType.APPS -> stringResource(R.string.module_apps_title)
    BackupModuleType.CALL_LOG -> stringResource(R.string.module_calllog_title)
    BackupModuleType.CONTACTS -> stringResource(R.string.module_contacts_title)
    BackupModuleType.SETTINGS -> stringResource(R.string.module_settings_title)
    BackupModuleType.SMS -> stringResource(R.string.module_sms_title)
}

@Composable
fun BackupModuleType.subtitleRes(): String = when (this) {
    BackupModuleType.MEDIA -> stringResource(R.string.module_media_subtitle)
    BackupModuleType.APPS -> stringResource(R.string.module_apps_subtitle)
    BackupModuleType.CALL_LOG -> stringResource(R.string.module_calllog_subtitle)
    BackupModuleType.CONTACTS -> stringResource(R.string.module_contacts_subtitle)
    BackupModuleType.SETTINGS -> stringResource(R.string.module_settings_subtitle)
    BackupModuleType.SMS -> stringResource(R.string.module_sms_subtitle)
}

@Composable
fun PrivilegeBadge(mode: PrivilegeMode) {
    val (label, tint) = when (mode) {
        PrivilegeMode.ROOT_SU -> "ROOT SU" to StatusEmerald
        PrivilegeMode.ADB_ELEVATED -> "ADB SECURE" to StatusViolet
        PrivilegeMode.STANDARD -> "STANDARD" to StatusAmber
    }
    Surface(
        color = tint.copy(alpha = 0.14f),
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Shield,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = tint)
        }
    }
}

@Composable
fun ModuleStatusCard(
    state: ModuleDashboardState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val (statusLabel, statusColor, statusIcon) = when (state.status) {
        SnapshotStatus.OK -> Triple(stringResource(R.string.status_ok), StatusEmerald, Icons.Filled.CheckCircle)
        SnapshotStatus.PARTIAL -> Triple(stringResource(R.string.status_partial), StatusAmber, Icons.Filled.Warning)
        SnapshotStatus.ERROR -> Triple(stringResource(R.string.status_error), StatusCrimson, Icons.Filled.Error)
        SnapshotStatus.IDLE -> Triple(stringResource(R.string.status_idle), MaterialTheme.colorScheme.secondary, Icons.Filled.HourglassTop)
    }

    val dateText = state.lastBackupEpochMs?.let {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it))
    } ?: stringResource(R.string.never_backed_up)

    val sizeText = if (state.lastSizeBytes > 0L) {
        Formatter.formatShortFileSize(context, state.lastSizeBytes)
    } else "—"

    val missingCount = state.capability.missingRuntimePermissions.size + state.capability.specialAccessMissing.size

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("module_card_${state.type.id}")
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = MaterialTheme.shapes.small
                    ) {
                        Icon(
                            imageVector = state.type.icon(),
                            contentDescription = state.type.titleRes(),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(10.dp)
                                .size(22.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = state.type.titleRes(),
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = state.type.subtitleRes(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
                StatusPill(label = statusLabel, color = statusColor, icon = statusIcon)
            }

            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricTag("DERNIÈRE", dateText)
                MetricTag("TAILLE", sizeText)
                MetricTag("ÉLÉMENTS", if (state.itemCount > 0) "${state.itemCount}" else "—")
            }

            if (missingCount > 0) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "$missingCount accès requis • Toucher pour configurer",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusAmber
                )
            } else if (!state.lastError.isNullOrBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.lastError,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color, icon: ImageVector) {
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = MaterialTheme.shapes.small
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = color)
        }
    }
}

@Composable
private fun MetricTag(title: String, value: String) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
fun LiveProgressBanner(
    progress: BackupJobProgress,
    onCancel: () -> Unit
) {
    AnimatedVisibility(visible = progress.isRunning) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (progress.isRestore) "Restauration en cours" else "Sauvegarde en cours",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    TextButton(onClick = onCancel) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
                Text(
                    text = progress.statusMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(Modifier.height(8.dp))
                val mod = progress.moduleProgress
                if (mod != null && mod.totalItems > 0) {
                    LinearProgressIndicator(
                        progress = { (mod.processedItems.toFloat() / mod.totalItems).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}
