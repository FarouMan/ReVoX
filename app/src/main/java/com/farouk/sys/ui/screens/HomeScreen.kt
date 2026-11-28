package com.farouk.sys.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.farouk.sys.core.model.BackupJobProgress
import com.farouk.sys.core.model.BackupModuleType
import com.farouk.sys.core.model.ModuleDashboardState
import com.farouk.sys.core.model.PrivilegeMode
import com.farouk.sys.core.root.DevicePrivilegeSnapshot
import com.farouk.sys.data.local.db.BackupRunEntity
import com.farouk.sys.ui.components.LiveProgressBanner
import com.farouk.sys.ui.components.ModuleStatusCard
import com.farouk.sys.ui.components.PrivilegeBadge
import java.text.DateFormat
import java.util.Date

@Composable
fun HomeScreen(
    cards: List<ModuleDashboardState>,
    privilege: DevicePrivilegeSnapshot,
    jobProgress: BackupJobProgress,
    recentRuns: List<BackupRunEntity>,
    onGoBackup: () -> Unit,
    onGoRestore: () -> Unit,
    onGoPermissions: (BackupModuleType?) -> Unit,
    onCancelJob: () -> Unit
) {
    val context = LocalContext.current
    val totalBackedUp = cards.sumOf { it.lastSizeBytes }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns = if (maxWidth >= 720.dp) 2 else 1

        LazyVerticalGrid(
            columns = GridCells.Fixed(columns),
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("home_grid")
        ) {
            item(span = { GridItemSpan(columns) }) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.headlineMedium
                                )
                                Text(
                                    text = stringResource(R.string.tagline),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            PrivilegeBadge(privilege.effectiveMode)
                        }

                        Spacer(Modifier.height(12.dp))
                        val modeSubtitle = when (privilege.effectiveMode) {
                            PrivilegeMode.ROOT_SU -> "Root actif (su) : données privées d'apps, Wi-Fi & écriture système débloqués."
                            PrivilegeMode.ADB_ELEVATED -> "Mode ADB : Settings Global/Secure activés. Root absent pour /data/data."
                            PrivilegeMode.STANDARD -> "Mode standard : activez Root (su) ou accordez les accès par module."
                        }
                        Text(
                            text = modeSubtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (totalBackedUp > 0L) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Volume total indexé : ${Formatter.formatShortFileSize(context, totalBackedUp)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = onGoBackup,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("home_backup_button")
                            ) {
                                Icon(Icons.Filled.Backup, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_backup_now))
                            }
                            OutlinedButton(
                                onClick = onGoRestore,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("home_restore_button")
                            ) {
                                Icon(Icons.Filled.Restore, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text(stringResource(R.string.action_restore))
                            }
                        }

                        if (privilege.effectiveMode != PrivilegeMode.ROOT_SU) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { onGoPermissions(null) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Filled.Security, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("Configurer Root / Permissions")
                            }
                        }
                    }
                }
            }

            if (jobProgress.isRunning) {
                item(span = { GridItemSpan(columns) }) {
                    LiveProgressBanner(progress = jobProgress, onCancel = onCancelJob)
                }
            }

            items(cards, key = { it.type.name }) { card ->
                ModuleStatusCard(
                    state = card,
                    onClick = { onGoPermissions(card.type) }
                )
            }

            if (recentRuns.isNotEmpty()) {
                item(span = { GridItemSpan(columns) }) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Text("Archives récentes", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(8.dp))
                            recentRuns.take(3).forEach { run ->
                                val dt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                    .format(Date(run.createdAtEpochMs))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = run.destinationLabel,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "$dt • ${Formatter.formatShortFileSize(context, run.totalBytes)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
