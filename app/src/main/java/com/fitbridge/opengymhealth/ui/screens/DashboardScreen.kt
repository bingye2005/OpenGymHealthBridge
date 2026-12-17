package com.fitbridge.opengymhealth.ui.screens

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitbridge.opengymhealth.androiddata.HealthConnectAvailability
import com.fitbridge.opengymhealth.ui.MainUiState
import com.fitbridge.opengymhealth.ui.components.MuscleDistributionBars
import com.fitbridge.opengymhealth.ui.components.SleepVsVolumeChart
import com.fitbridge.opengymhealth.ui.theme.AmberWarn
import com.fitbridge.opengymhealth.ui.theme.CoralHr
import com.fitbridge.opengymhealth.ui.theme.IndigoSleep
import com.fitbridge.opengymhealth.ui.theme.TealBright
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DashboardScreen(
    state: MainUiState,
    onSelectRangeDays: (Int) -> Unit,
    onRequestHealthPermissions: () -> Unit,
    onPickOpenGymFolder: () -> Unit,
    onRefreshAll: () -> Unit,
    onSyncCloudNow: () -> Unit,
    onEnableDemo: () -> Unit,
    onNavigateToGemini: () -> Unit
) {
    val report = state.fusionReport

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "练表联动总览",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    val subtitle = when {
                        state.settings.demoMode -> "当前为内置 14 天演示数据"
                        state.lastSyncSummary.isNotBlank() -> state.lastSyncSummary
                        state.settings.syncToken.isNotBlank() -> "OPPO Watch S × openGym · 云端自动同步已启用"
                        else -> "OPPO Watch S × openGym"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.isSyncingCloud) {
                        CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.dp)
                    } else if (!state.settings.demoMode && state.settings.syncToken.isNotBlank()) {
                        IconButton(onClick = onSyncCloudNow) {
                            Icon(
                                imageVector = if (state.lastSyncSummary.startsWith("已同步")) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                                contentDescription = "立即同步到云端",
                                tint = TealBright
                            )
                        }
                    }
                    if (state.isLoadingHc || state.isLoadingOpenGym) {
                        CircularProgressIndicator(modifier = Modifier.width(24.dp).height(24.dp), strokeWidth = 2.5.dp)
                    } else {
                        IconButton(onClick = onRefreshAll) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新全部数据")
                        }
                    }
                }
            }
        }

        // Date Range Chips
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(7, 14, 30, 90).forEach { days ->
                    FilterChip(
                        selected = state.rangeDays == days,
                        onClick = { onSelectRangeDays(days) },
                        label = { Text("近 $days 天") }
                    )
                }
                if (!state.settings.demoMode && state.openGymDataset.workouts.isEmpty() && state.grantedPermissions.isEmpty()) {
                    AssistChip(
                        onClick = onEnableDemo,
                        label = { Text("加载演示数据体验") }
                    )
                }
            }
        }

        // Dual Connection Status Cards
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Watch, contentDescription = null, tint = CoralHr)
                            Spacer(Modifier.width(6.dp))
                            Text("Health Connect", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        val hcStatusText = when {
                            state.settings.demoMode -> "模拟手表数据已载入"
                            state.hcAvailability != HealthConnectAvailability.AVAILABLE -> "服务不可用/需更新"
                            state.grantedPermissions.isEmpty() -> "未授权读取权限"
                            else -> "已授权 ${state.grantedPermissions.size} 项 · ${state.hcSnapshot.heartRatePoints.size} 心率点"
                        }
                        Text(hcStatusText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!state.settings.demoMode && state.grantedPermissions.isEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onRequestHealthPermissions,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("去授权", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }

                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.FitnessCenter, contentDescription = null, tint = TealBright)
                            Spacer(Modifier.width(6.dp))
                            Text("openGym", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.height(6.dp))
                        val ogText = when {
                            state.openGymDataset.workouts.isNotEmpty() ->
                                "${state.openGymDataset.workouts.size} 次训练 · ${state.openGymDataset.sourceLabel.take(18)}"
                            state.settings.openGymFolderUri.isNotBlank() -> "已绑文件夹，暂无记录"
                            else -> "未绑定备份目录"
                        }
                        Text(ogText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!state.settings.demoMode && state.openGymDataset.workouts.isEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = onPickOpenGymFolder,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text("绑定目录", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            }
        }

        // KPI Bento Grid
        if (report != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KpiCard(
                            title = "力量训练 / 组数",
                            value = "${report.totalWorkouts} 次",
                            sub = "有效 ${report.totalWorkingSets} 组 · 手表另记 ${report.watchOnlyExercises.size} 次",
                            accent = TealBright,
                            modifier = Modifier.weight(1f)
                        )
                        KpiCard(
                            title = "总训练容量",
                            value = "${report.totalTonnageKg.roundToInt()} kg",
                            sub = report.latestWeightKg?.let { "最新体重 ${String.format("%.1f", it)} kg" } ?: "体重暂无",
                            accent = TealBright,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        KpiCard(
                            title = "平均睡眠 / 恢复",
                            value = report.avgSleepMinutes?.let { String.format("%.1f h", it / 60.0) } ?: "--",
                            sub = report.avgHrvMs?.let { "均 HRV ${String.format("%.0f", it)} ms" } ?: "HRV 暂无",
                            accent = IndigoSleep,
                            modifier = Modifier.weight(1f)
                        )
                        KpiCard(
                            title = "静息心率 / 步数",
                            value = when {
                                report.avgRestingHr != null -> "${report.avgRestingHr.roundToInt()} bpm"
                                report.avgEstimatedSleepHr != null -> "~${report.avgEstimatedSleepHr.roundToInt()} bpm"
                                else -> "--"
                            },
                            sub = (if (report.avgRestingHr == null && report.avgEstimatedSleepHr != null) "夜推 · " else "") +
                                (report.avgSteps?.let { "日均 ${it.roundToInt()} 步" } ?: "步数暂无"),
                            accent = CoralHr,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Sleep vs Volume Chart
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "训练容量 × 睡眠时长趋势",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(10.dp))
                        SleepVsVolumeChart(
                            dailySummaries = report.dailySummaries,
                            alignedWorkouts = report.alignedWorkouts
                        )
                    }
                }
            }

            // Muscle Group Volume Bars
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "各肌群有效工作组分布",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(10.dp))
                        MuscleDistributionBars(volumes = report.muscleVolumes)
                    }
                }
            }

            // Recovery Correlation & Fatigue Alerts
            if (report.correlation.fatigueAlerts.isNotEmpty() ||
                (report.correlation.wellSleptAvgVolumeKg != null && report.correlation.shortSleepAvgVolumeKg != null)
            ) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.WarningAmber, contentDescription = null, tint = AmberWarn)
                                Spacer(Modifier.width(6.dp))
                                Text("恢复相关性与疲劳提示", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            }
                            val c = report.correlation
                            if (c.wellSleptAvgVolumeKg != null && c.shortSleepAvgVolumeKg != null) {
                                Text(
                                    text = "睡眠≥7h 训练均容量 ${c.wellSleptAvgVolumeKg.roundToInt()} kg（${c.wellSleptCount}次） vs <7h 均容量 ${c.shortSleepAvgVolumeKg.roundToInt()} kg（${c.shortSleepCount}次）",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            c.fatigueAlerts.forEach { alert ->
                                Text(
                                    text = "• $alert",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = AmberWarn
                                )
                            }
                        }
                    }
                }
            }

            // Data Origin Provenance & Warnings
            if (state.hcSnapshot.originCounts.isNotEmpty() || state.hcSnapshot.warnings.isNotEmpty()) {
                item {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        shape = RoundedCornerShape(18.dp)
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Health Connect 数据来源校验", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            state.hcSnapshot.originCounts.entries.sortedByDescending { it.value }.forEach { (pkg, cnt) ->
                                Text("• $pkg：$cnt 条记录", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            state.hcSnapshot.warnings.forEach { warn ->
                                Text("• 告警：$warn", style = MaterialTheme.typography.bodySmall, color = AmberWarn)
                            }
                        }
                    }
                }
            }

            item {
                Button(
                    onClick = onNavigateToGemini,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("交给 Gemini 深度复盘这些数据", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    sub: String,
    accent: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = accent)
            Spacer(Modifier.height(2.dp))
            Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
