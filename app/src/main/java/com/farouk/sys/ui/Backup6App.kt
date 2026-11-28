package com.farouk.sys.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.farouk.sys.ui.screens.BackupWizardScreen
import com.farouk.sys.ui.screens.HomeScreen
import com.farouk.sys.ui.screens.PermissionsScreen
import com.farouk.sys.ui.screens.RestoreWizardScreen
import com.farouk.sys.ui.screens.SettingsScreen
import com.farouk.sys.ui.theme.Backup6Theme
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute
@Serializable data object BackupRoute
@Serializable data object RestoreRoute
@Serializable data object PermissionsRoute
@Serializable data object SettingsRoute

private data class NavTab(
    val route: Any,
    val labelRes: Int,
    val icon: ImageVector
)

@Composable
fun Backup6App(viewModel: Backup6ViewModel = hiltViewModel()) {
    val cards by viewModel.dashboardCards.collectAsStateWithLifecycle()
    val privilege by viewModel.privilegeState.collectAsStateWithLifecycle()
    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val jobProgress by viewModel.jobProgress.collectAsStateWithLifecycle()
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val runs by viewModel.backupRuns.collectAsStateWithLifecycle()
    val archives by viewModel.archives.collectAsStateWithLifecycle()
    val inspected by viewModel.inspectedArchive.collectAsStateWithLifecycle()
    val checkpoints by viewModel.restoreCheckpoints.collectAsStateWithLifecycle()
    val restoreResults by viewModel.restoreResults.collectAsStateWithLifecycle()
    val bannerMessage by viewModel.bannerMessage.collectAsStateWithLifecycle()

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(bannerMessage) {
        val msg = bannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            viewModel.clearBanner()
        }
    }

    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentDest = backStack?.destination

    val tabs = remember {
        listOf(
            NavTab(HomeRoute, R.string.nav_home, Icons.Filled.Home),
            NavTab(BackupRoute, R.string.nav_backup, Icons.Filled.Backup),
            NavTab(RestoreRoute, R.string.nav_restore, Icons.Filled.Restore),
            NavTab(PermissionsRoute, R.string.nav_permissions, Icons.Filled.Security),
            NavTab(SettingsRoute, R.string.nav_settings, Icons.Filled.Settings)
        )
    }

    fun navigateSingleTop(route: Any) {
        navController.navigate(route) {
            popUpTo<HomeRoute> { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Backup6Theme {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            tabs.forEach { tab ->
                                val selected = currentDest?.hasRoute(tab.route::class) == true
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateSingleTop(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail {
                            tabs.forEach { tab ->
                                val selected = currentDest?.hasRoute(tab.route::class) == true
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { navigateSingleTop(tab.route) },
                                    icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                                    label = { Text(stringResource(tab.labelRes)) }
                                )
                            }
                        }
                    }

                    NavHost(
                        navController = navController,
                        startDestination = HomeRoute,
                        modifier = Modifier.weight(1f)
                    ) {
                        composable<HomeRoute> {
                            HomeScreen(
                                cards = cards,
                                privilege = privilege,
                                jobProgress = jobProgress,
                                recentRuns = runs,
                                onGoBackup = { navigateSingleTop(BackupRoute) },
                                onGoRestore = { navigateSingleTop(RestoreRoute) },
                                onGoPermissions = { navigateSingleTop(PermissionsRoute) },
                                onCancelJob = viewModel::cancelActiveJob
                            )
                        }
                        composable<BackupRoute> {
                            BackupWizardScreen(
                                prefs = prefs,
                                privilege = privilege,
                                jobProgress = jobProgress,
                                onStartBackup = viewModel::startBackup,
                                onCancelJob = viewModel::cancelActiveJob
                            )
                        }
                        composable<RestoreRoute> {
                            RestoreWizardScreen(
                                archives = archives,
                                inspected = inspected,
                                checkpoints = checkpoints,
                                restoreResults = restoreResults,
                                privilege = privilege,
                                jobProgress = jobProgress,
                                onLoadArchives = viewModel::loadArchives,
                                onInspectArchive = viewModel::inspectRemoteArchive,
                                onInspectLocalUri = viewModel::inspectLocalUri,
                                onStartRestore = viewModel::startRestore,
                                onCancelJob = viewModel::cancelActiveJob
                            )
                        }
                        composable<PermissionsRoute> {
                            PermissionsScreen(
                                privilege = privilege,
                                capabilities = capabilities,
                                onRefreshRoot = { viewModel.refreshPrivilegesAndCapabilities(forceRootPrompt = true) },
                                onGrantAllViaRoot = viewModel::grantAllRuntimePermissionsViaRoot
                            )
                        }
                        composable<SettingsRoute> {
                            SettingsScreen(
                                prefs = prefs,
                                onUpdateSchedule = viewModel::updateSchedule,
                                onSelectSafUri = viewModel::saveSafTreeUri,
                                onSaveDriveToken = viewModel::saveDriveToken,
                                onUpdateSecurity = viewModel::updateSecurityPrefs,
                                onUpdateLanguage = viewModel::updateLanguage,
                                onSetDefaultDestination = viewModel::setDestinationType
                            )
                        }
                    }
                }
            }
        }
    }
}
