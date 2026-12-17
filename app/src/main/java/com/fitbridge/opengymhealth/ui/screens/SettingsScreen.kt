package com.fitbridge.opengymhealth.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.fitbridge.opengymhealth.BuildConfig
import com.fitbridge.opengymhealth.androiddata.HealthConnectRepository
import com.fitbridge.opengymhealth.data.InputSanitizer
import com.fitbridge.opengymhealth.model.AppSettings
import com.fitbridge.opengymhealth.ui.MainUiState
import com.fitbridge.opengymhealth.ui.theme.TealBright

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    onRequestHealthPermissions: () -> Unit,
    onPickOpenGymFolder: () -> Unit,
    onPickOpenGymFile: () -> Unit,
    onReloadOpenGymFolder: () -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestAndFetchModels: () -> Unit,
    onToggleDemoMode: (Boolean) -> Unit,
    onRunDiagnostic: () -> Unit,
    onTestCloudSync: () -> Unit,
    onSyncCloudNow: () -> Unit,
    onCheckUpdate: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    var showApiKey by remember { mutableStateOf(false) }
    var showSyncToken by remember { mutableStateOf(false) }

    var apiKeyDraft by remember(state.settings.apiKey) { mutableStateOf(state.settings.apiKey) }
    var baseUrlDraft by remember(state.settings.baseUrl) { mutableStateOf(state.settings.baseUrl) }
    var syncUrlDraft by remember(state.settings.syncUrl) { mutableStateOf(state.settings.syncUrl) }
    var syncTokenDraft by remember(state.settings.syncToken) { mutableStateOf(state.settings.syncToken) }
    var maxHrDraft by remember(state.settings.maxHr) { mutableStateOf(state.settings.maxHr.toString()) }
    var updateMirrorDraft by remember(state.settings.updateMirrorPrefix) { mutableStateOf(state.settings.updateMirrorPrefix) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Text(
                text = "数据源与 Gemini 配置",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        }

        // Demo mode card
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("演示模式（内置 14 天模拟数据）", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            "用于无数据时测试图表和 Gemini 提示词效果，关闭后恢复真实数据",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = state.settings.demoMode,
                        onCheckedChange = onToggleDemoMode
                    )
                }
            }
        }

        // 1. Health Connect Section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. OPPO 健康 → Health Connect", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "请确保在 OPPO 健康 App 内已打开「数据共享 → Health Connect」，并在此授予本 App 只读权限。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onRequestHealthPermissions, modifier = Modifier.weight(1f)) {
                            Text("请求/检查权限")
                        }
                        OutlinedButton(
                            onClick = { HealthConnectRepository.openHealthConnectSettings(context) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("系统设置面板")
                        }
                    }

                    Spacer(Modifier.height(4.dp))
                    HealthConnectRepository.PERMISSION_LABELS.forEach { (perm, label) ->
                        val granted = state.grantedPermissions.contains(perm)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (granted) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (granted) TealBright else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (granted) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = onRunDiagnostic,
                        enabled = !state.isRunningDiagnostic,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isRunningDiagnostic) {
                            CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在扫描近 7 天原始记录...")
                        } else {
                            Text("🔍 运行 7 天原始数据自检 (Diagnostic Dump)")
                        }
                    }

                    if (state.diagnosticDumpText.isNotBlank()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("7天真机自检结果", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    OutlinedButton(
                                        onClick = {
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            cm.setPrimaryClip(ClipData.newPlainText("DiagnosticDump", state.diagnosticDumpText))
                                            onShowMessage("已复制 7 天自检日志！")
                                        },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                                    ) {
                                        Text("复制自检日志", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text(
                                    text = state.diagnosticDumpText,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. openGym Backup Section
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. openGym 训练数据接入", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "推荐做法：在 openGym → 设置 → 数据与备份 中开启「自动备份文件夹」（例如 Documents/openGymBackup），然后在此一次性绑定该文件夹，以后每次打开即可自动读取最新训练日志。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.settings.openGymFolderLabel.isNotBlank()) {
                        Text(
                            text = "已绑定文件夹：${state.settings.openGymFolderLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = TealBright,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onPickOpenGymFolder, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("绑定备份目录")
                        }
                        if (state.settings.openGymFolderUri.isNotBlank()) {
                            OutlinedButton(onClick = onReloadOpenGymFolder, modifier = Modifier.weight(1f)) {
                                Text("重新扫描目录")
                            }
                        }
                    }
                    OutlinedButton(onClick = onPickOpenGymFile, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("单次导入备份文件 (.json / .zip / .csv)")
                    }
                }
            }
        }

        // 3. Gemini API Config
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("3. Gemini API 配置（可选，免 Key 也可复制提示词）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = {
                            val cleaned = InputSanitizer.sanitizeHeaderSecret(it)
                            apiKeyDraft = cleaned
                            onUpdateSettings { s -> s.copy(apiKey = cleaned) }
                        },
                        label = { Text("Gemini API Key") },
                        visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            OutlinedButton(
                                onClick = { showApiKey = !showApiKey },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (showApiKey) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = baseUrlDraft,
                        onValueChange = {
                            val cleanedDraft = it.filter { ch -> ch.code in 0x21..0x7E }
                            baseUrlDraft = cleanedDraft
                            onUpdateSettings { s -> s.copy(baseUrl = InputSanitizer.sanitizeUrl(cleanedDraft)) }
                        },
                        label = { Text("API Base URL（支持自定义代理/中转站）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("选择模型：", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.availableModels.take(8).forEach { modelId ->
                            FilterChip(
                                selected = state.settings.model == modelId,
                                onClick = { onUpdateSettings { s -> s.copy(model = modelId) } },
                                label = { Text(modelId) }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onTestAndFetchModels,
                        enabled = !state.isFetchingModels,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (state.isFetchingModels) {
                            CircularProgressIndicator(modifier = Modifier.width(18.dp).height(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("正在连接 Gemini 拉取模型列表...")
                        } else {
                            Text("测试连通性并拉取可用模型")
                        }
                    }
                }
            }
        }

        // 4. Cloud Auto-Sync (Cloudflare Private Cloud)
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("4. ☁️ 云端自动同步（Cloudflare 私有云）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "开启后每次刷新数据会自动加密上传至你的私有云端，在电脑对话里直接说“分析我最新训练”即可读取，无需再手动复制粘贴。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = syncUrlDraft,
                        onValueChange = {
                            val cleanedDraft = it.filter { ch -> ch.code in 0x21..0x7E }
                            syncUrlDraft = cleanedDraft
                            onUpdateSettings { s -> s.copy(syncUrl = InputSanitizer.sanitizeUrl(cleanedDraft)) }
                        },
                        label = { Text("云同步服务器地址 (例如 https://your-sync.example.com)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = syncTokenDraft,
                        onValueChange = {
                            val cleaned = InputSanitizer.sanitizeSyncToken(it)
                            syncTokenDraft = cleaned
                            onUpdateSettings { s -> s.copy(syncToken = cleaned) }
                            if (it.isNotBlank() && cleaned != it.trim()) {
                                onShowMessage("已自动清理密钥中多余的换行或文字")
                            }
                        },
                        label = { Text("私有同步密钥 Token") },
                        visualTransformation = if (showSyncToken) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            OutlinedButton(
                                onClick = { showSyncToken = !showSyncToken },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text(if (showSyncToken) "隐藏" else "显示", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("每次刷新数据后自动同步", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.settings.autoSyncOnRefresh,
                            onCheckedChange = { checked -> onUpdateSettings { s -> s.copy(autoSyncOnRefresh = checked) } }
                        )
                    }

                    if (state.lastSyncSummary.isNotBlank()) {
                        Text(
                            text = state.lastSyncSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = TealBright
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onTestCloudSync,
                            enabled = !state.isSyncingCloud,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("测试连接")
                        }
                        Button(
                            onClick = onSyncCloudNow,
                            enabled = !state.isSyncingCloud,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.isSyncingCloud) "同步中..." else "立即同步")
                        }
                    }
                }
            }
        }

        // 5. Athlete Profile
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("5. 生理参数（用于计算 Z1–Z5 心率区间）", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = maxHrDraft,
                        onValueChange = { raw ->
                            maxHrDraft = raw.filter { it.isDigit() }
                            val v = maxHrDraft.toIntOrNull()
                            if (v != null && v in 130..225) {
                                onUpdateSettings { s -> s.copy(maxHr = v) }
                            }
                        },
                        label = { Text("最大心率 Max HR (bpm，通常 220 - 年龄)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 6. App Version & In-App Self-Update
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("6. 应用版本与在线更新", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "当前版本：v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.updateStatusText.isNotBlank()) {
                        Text(
                            text = state.updateStatusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = TealBright
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("启动时自动检查 GitHub 新版本", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = state.settings.autoCheckUpdates,
                            onCheckedChange = { checked -> onUpdateSettings { s -> s.copy(autoCheckUpdates = checked) } }
                        )
                    }

                    OutlinedTextField(
                        value = updateMirrorDraft,
                        onValueChange = { raw ->
                            val cleanedDraft = raw.filter { ch -> ch.code in 0x21..0x7E }
                            updateMirrorDraft = cleanedDraft
                            onUpdateSettings { s -> s.copy(updateMirrorPrefix = InputSanitizer.sanitizeUrl(cleanedDraft)) }
                        },
                        label = { Text("GitHub 下载加速前缀（国内可选，留空直连）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onCheckUpdate,
                            enabled = !state.isCheckingUpdate,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (state.isCheckingUpdate) {
                                CircularProgressIndicator(modifier = Modifier.width(16.dp).height(16.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(6.dp))
                                Text("检查中...")
                            } else {
                                Text("检查更新")
                            }
                        }
                        if (state.availableUpdate != null) {
                            Button(
                                onClick = onOpenUpdateDialog,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("更新至 ${state.availableUpdate.tagName}")
                            }
                        }
                    }
                }
            }
        }
    }
}
