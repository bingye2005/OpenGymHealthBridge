package com.fitbridge.opengymhealth

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitbridge.opengymhealth.androiddata.HealthConnectAvailability
import com.fitbridge.opengymhealth.androiddata.HealthConnectRepository
import com.fitbridge.opengymhealth.ui.MainViewModel
import com.fitbridge.opengymhealth.ui.screens.DashboardScreen
import com.fitbridge.opengymhealth.ui.screens.GeminiScreen
import com.fitbridge.opengymhealth.ui.screens.SettingsScreen
import com.fitbridge.opengymhealth.ui.screens.WorkoutsScreen
import com.fitbridge.opengymhealth.ui.theme.OpenGymHealthTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            OpenGymHealthTheme {
                val vm: MainViewModel = viewModel()
                val state by vm.uiState.collectAsState()
                val snackbarHostState = remember { SnackbarHostState() }
                val scope = rememberCoroutineScope()
                var currentTab by remember { mutableIntStateOf(0) }

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = PermissionController.createRequestPermissionResultContract()
                ) { granted ->
                    vm.onPermissionsResult(granted)
                }

                val folderPickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocumentTree()
                ) { uri ->
                    if (uri != null) vm.onOpenGymFolderPicked(uri)
                }

                val filePickerLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) vm.onOpenGymFilePicked(uri)
                }

                val triggerHealthPermissions = {
                    if (state.hcAvailability == HealthConnectAvailability.AVAILABLE) {
                        permissionLauncher.launch(state.requestedPermissions)
                    } else {
                        HealthConnectRepository.openHealthConnectSettings(this@MainActivity)
                        scope.launch {
                            snackbarHostState.showSnackbar("当前设备 Health Connect 未就绪，已尝试跳转系统设置")
                        }
                    }
                }

                LaunchedEffect(state.statusBanner) {
                    val msg = state.statusBanner
                    if (!msg.isNullOrBlank()) {
                        snackbarHostState.showSnackbar(msg)
                        vm.clearBanner()
                    }
                }

                Scaffold(
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentTab == 0,
                                onClick = { currentTab = 0 },
                                icon = { Icon(Icons.Rounded.Dashboard, contentDescription = null) },
                                label = { Text("总览") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 1,
                                onClick = { currentTab = 1 },
                                icon = { Icon(Icons.Rounded.FitnessCenter, contentDescription = null) },
                                label = { Text("训练") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 2,
                                onClick = { currentTab = 2 },
                                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                                label = { Text("AI分析") }
                            )
                            NavigationBarItem(
                                selected = currentTab == 3,
                                onClick = { currentTab = 3 },
                                icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                label = { Text("设置") }
                            )
                        }
                    }
                ) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentTab) {
                            0 -> DashboardScreen(
                                state = state,
                                onSelectRangeDays = vm::setRangeDays,
                                onRequestHealthPermissions = { triggerHealthPermissions() },
                                onPickOpenGymFolder = { folderPickerLauncher.launch(null) },
                                onRefreshAll = vm::refreshAll,
                                onSyncCloudNow = { vm.syncToCloud(includeDiagnostic = true, silent = false) },
                                onEnableDemo = { vm.setDemoMode(true) },
                                onNavigateToGemini = { currentTab = 2 }
                            )
                            1 -> WorkoutsScreen(state = state)
                            2 -> GeminiScreen(
                                state = state,
                                onSelectPreset = vm::selectPreset,
                                onCustomQuestionChange = vm::updateCustomQuestion,
                                onRunGemini = vm::runGeminiAnalysis,
                                onBuildCopyPayload = vm::buildFullPromptForCopy,
                                onLoadSavedReport = vm::loadSavedReport,
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                            3 -> SettingsScreen(
                                state = state,
                                onRequestHealthPermissions = { triggerHealthPermissions() },
                                onPickOpenGymFolder = { folderPickerLauncher.launch(null) },
                                onPickOpenGymFile = {
                                    filePickerLauncher.launch(
                                        arrayOf("application/json", "application/zip", "text/csv", "text/comma-separated-values", "*/*")
                                    )
                                },
                                onReloadOpenGymFolder = { vm.reloadOpenGymFolder(silent = false) },
                                onUpdateSettings = vm::updateSettings,
                                onTestAndFetchModels = vm::testAndFetchModels,
                                onToggleDemoMode = vm::setDemoMode,
                                onRunDiagnostic = vm::runDiagnosticDump,
                                onTestCloudSync = vm::testCloudSync,
                                onSyncCloudNow = { vm.syncToCloud(includeDiagnostic = true, silent = false) },
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
