package com.fitbridge.opengymhealth

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.fitbridge.opengymhealth.androiddata.HealthConnectAvailability
import com.fitbridge.opengymhealth.androiddata.HealthConnectRepository
import com.fitbridge.opengymhealth.data.AppReleaseInfo
import com.fitbridge.opengymhealth.ui.MainUiState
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
                                icon = {
                                    BadgedBox(badge = { if (state.availableUpdate != null) Badge() }) {
                                        Icon(Icons.Rounded.Settings, contentDescription = null)
                                    }
                                },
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
                                onCheckUpdate = { vm.checkForUpdates(manual = true) },
                                onOpenUpdateDialog = vm::openUpdateDialog,
                                onShowMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }
                    }

                    val release = state.availableUpdate
                    if (state.showUpdateDialog && release != null) {
                        AppUpdateDialog(
                            release = release,
                            state = state,
                            onDownload = vm::startDownloadUpdate,
                            onCancelDownload = vm::cancelDownloadUpdate,
                            onInstall = vm::installDownloadedApk,
                            onOpenBrowser = {
                                runCatching {
                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)))
                                }
                            },
                            onIgnore = vm::ignoreAvailableUpdate,
                            onDismiss = vm::dismissUpdateDialog
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AppUpdateDialog(
    release: AppReleaseInfo,
    state: MainUiState,
    onDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onInstall: () -> Unit,
    onOpenBrowser: () -> Unit,
    onIgnore: () -> Unit,
    onDismiss: () -> Unit
) {
    val sizeLabel = if (release.assetSizeBytes > 0L) {
        String.format(" · 安装包约 %.1f MB", release.assetSizeBytes / (1024.0 * 1024.0))
    } else ""

    AlertDialog(
        onDismissRequest = { if (!state.isDownloadingUpdate) onDismiss() },
        title = {
            Text(
                text = "发现新版本 ${release.tagName}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "当前版本 v${BuildConfig.VERSION_NAME}$sizeLabel",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (release.releaseNotes.isNotBlank()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                if (state.isDownloadingUpdate) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (state.updateTotalBytes > 0L) {
                            LinearProgressIndicator(
                                progress = { state.updateDownloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            val dlMb = state.updateDownloadedBytes / (1024.0 * 1024.0)
                            val totMb = state.updateTotalBytes / (1024.0 * 1024.0)
                            val pct = (state.updateDownloadProgress * 100f).toInt().coerceIn(0, 100)
                            Text(
                                text = String.format("正在下载：%.1f / %.1f MB (%d%%)", dlMb, totMb, pct),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            val dlMb = state.updateDownloadedBytes / (1024.0 * 1024.0)
                            Text(
                                text = String.format("正在下载：%.1f MB...", dlMb),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                } else if (state.updateStatusText.isNotBlank() && state.downloadedApkPath == null) {
                    Text(
                        text = state.updateStatusText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (state.needsInstallPermission) {
                    Text(
                        text = "提示：请在系统设置开启「允许安装未知应用」后返回此处点击「立即安装」。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            when {
                state.isDownloadingUpdate -> {
                    OutlinedButton(onClick = onCancelDownload) {
                        Text("取消下载")
                    }
                }
                state.downloadedApkPath != null -> {
                    Button(onClick = onInstall) {
                        Text("立即安装")
                    }
                }
                else -> {
                    Button(
                        onClick = onDownload,
                        enabled = release.downloadUrl.isNotBlank()
                    ) {
                        Text("立即下载更新")
                    }
                }
            }
        },
        dismissButton = {
            if (!state.isDownloadingUpdate) {
                if (state.downloadedApkPath != null) {
                    TextButton(onClick = onDismiss) {
                        Text("稍后")
                    }
                } else {
                    Column {
                        OutlinedButton(onClick = onOpenBrowser) {
                            Text("浏览器打开")
                        }
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = onIgnore) {
                            Text("忽略此版本")
                        }
                        TextButton(onClick = onDismiss) {
                            Text("稍后")
                        }
                    }
                }
            }
        }
    )
}
