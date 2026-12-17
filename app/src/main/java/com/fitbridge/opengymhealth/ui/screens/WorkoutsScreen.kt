package com.fitbridge.opengymhealth.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fitbridge.opengymhealth.data.ExerciseCatalog
import com.fitbridge.opengymhealth.model.AlignedWorkout
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.WatchExerciseSummary
import com.fitbridge.opengymhealth.ui.MainUiState
import com.fitbridge.opengymhealth.ui.components.HeartRateSparkline
import com.fitbridge.opengymhealth.ui.theme.CoralHr
import com.fitbridge.opengymhealth.ui.theme.IndigoSleep
import com.fitbridge.opengymhealth.ui.theme.TealBright
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val HM_FMT = DateTimeFormatter.ofPattern("HH:mm")

@Composable
fun WorkoutsScreen(state: MainUiState) {
    val report = state.fusionReport
    val aligned = report?.alignedWorkouts.orEmpty()
    val watchOnly = report?.watchOnlyExercises.orEmpty()

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = "训练明细 × 手表生理对齐",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "点击任意训练卡片展开心率曲线、区间占比与每组重量明细",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (aligned.isEmpty() && watchOnly.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text("当前时间窗内暂无对齐训练记录", fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "请先在「设置」中授权 Health Connect 并绑定 openGym 自动备份文件夹，或在总览页开启演示数据。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        items(aligned, key = { it.workout.id }) { aw ->
            AlignedWorkoutCard(aw)
        }

        if (watchOnly.isNotEmpty()) {
            item {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "手表独立运动记录（OPPO Watch S）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            items(watchOnly, key = { it.id }) { wx ->
                WatchOnlyCard(wx)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlignedWorkoutCard(aw: AlignedWorkout) {
    var expanded by remember { mutableStateOf(false) }
    val w = aw.workout
    val zone = ZoneId.systemDefault()
    val startText = Instant.ofEpochMilli(w.startMs).atZone(zone).toLocalTime().format(HM_FMT)

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { expanded = !expanded },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${w.dateIso} $startText · ${w.name}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${aw.durationMinutes} 分钟 · ${w.workingSets} 有效组 · 容量 ${w.totalVolumeKg.roundToInt()} kg" +
                            (w.avgRpe?.let { " · 均RPE ${String.format("%.1f", it)}" } ?: "") +
                            (w.avgRir?.let { " · 均RIR ${String.format("%.1f", it)}" } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = TealBright
                    )
                }
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                aw.avgHr?.let {
                    AssistChip(
                        onClick = { expanded = !expanded },
                        label = {
                            Text(
                                "均心率 ${it.roundToInt()} / 峰 ${aw.maxHr ?: "-"}",
                                color = CoralHr,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
                aw.watchActiveCalories?.let {
                    val calLabel = if (aw.watchCaloriesSource == "手表总热量估算") "总${it.roundToInt()} kcal" else "${it.roundToInt()} kcal"
                    AssistChip(
                        onClick = { expanded = !expanded },
                        label = { Text(calLabel, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                aw.preWorkoutSleep?.let { sl ->
                    AssistChip(
                        onClick = { expanded = !expanded },
                        label = {
                            Text(
                                "前夜睡 ${String.format("%.1f", sl.totalMinutes / 60.0)}h (深${sl.deepMinutes}m)",
                                color = IndigoSleep,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
                aw.hrr1Min?.let {
                    AssistChip(
                        onClick = { expanded = !expanded },
                        label = { Text("HRR1 -${it}bpm", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (aw.setHrAlignedCount > 0) {
                    AssistChip(
                        onClick = { expanded = !expanded },
                        label = {
                            Text(
                                "逐组心率 ${aw.setHrAlignedCount}组",
                                color = TealBright,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (aw.hrCurvePoints.size >= 2 || aw.hrZones != null) {
                        HorizontalDivider()
                        Text("手表心率曲线与训练区间", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        HeartRateSparkline(points = aw.hrCurvePoints, zones = aw.hrZones)
                    }

                    HorizontalDivider()
                    if (w.note.isNotBlank()) {
                        Text("备注：${w.note}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    w.entries.forEachIndexed { ei, entry ->
                        val title = entry.zhName.ifBlank { entry.name }
                        val hasSetTimeline = entry.sets.indices.any { si ->
                            val t = aw.telemetryFor(ei, si)
                            t != null && (t.avgHr != null || t.restSeconds != null || t.completedAtMs != null)
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "$title (${ExerciseCatalog.bodyPartZh(entry.bodyPart)})",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (hasSetTimeline) {
                                entry.sets.forEachIndexed { si, s ->
                                    val tel = aw.telemetryFor(ei, si)
                                    val setText = formatSetLabel(s)
                                    val clockStr = tel?.completedAtMs?.let {
                                        " · " + Instant.ofEpochMilli(it).atZone(zone).toLocalTime().format(HM_FMT)
                                    }.orEmpty()
                                    val hrStr = tel?.avgHr?.let { avg ->
                                        "♥ $avg/${tel.maxHr ?: avg} bpm"
                                    }.orEmpty()
                                    val restStr = tel?.restSeconds?.let { sec ->
                                        "休 ${formatSetRest(sec)}" + (tel.restMinHr?.let { mn ->
                                            " → ${mn}bpm" + (tel.hrDropBpm?.let { d -> " (-$d)" } ?: "")
                                        } ?: "")
                                    }.orEmpty()
                                    Column {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "#${si + 1} $setText$clockStr",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (hrStr.isNotEmpty()) {
                                                Text(
                                                    text = hrStr,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = CoralHr,
                                                    fontWeight = FontWeight.Medium
                                                )
                                            }
                                        }
                                        if (restStr.isNotEmpty()) {
                                            Text(
                                                text = restStr,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TealBright
                                            )
                                        }
                                    }
                                }
                            } else {
                                val setsStr = entry.sets.joinToString("  |  ") { formatSetLabel(it) }
                                Text(
                                    text = setsStr,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (entry.note.isNotBlank()) {
                                Text(
                                    text = "备注：${entry.note}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (aw.setTelemetries.isEmpty()) {
                        Text(
                            text = "提示：训练时在 openGym 做完每组立即打勾，即可自动对齐 OPPO 手表逐组心率与组间恢复",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchOnlyCard(wx: WatchExerciseSummary) {
    val zone = ZoneId.systemDefault()
    val st = Instant.ofEpochMilli(wx.startMs).atZone(zone).toLocalDateTime()
    val durMin = ((wx.endMs - wx.startMs) / 60_000L).coerceAtLeast(1L)

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "${st.toLocalDate()} ${st.toLocalTime().format(HM_FMT)} · ${wx.title}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${durMin} 分钟" +
                    (wx.activeCalories?.let { " · ${it.roundToInt()} kcal" } ?: "") +
                    (wx.avgHr?.let { " · 均心率 ${it.roundToInt()} bpm" } ?: "") +
                    (wx.maxHr?.let { " / 峰 $it" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatSetLabel(s: OpenGymSet): String {
    val tag = when {
        s.isWarmup -> "热身 "
        s.isDrop -> "递减 "
        s.isFailure -> "力竭 "
        else -> ""
    }
    val wStr = if (s.weight % 1.0 == 0.0) s.weight.toInt().toString() else String.format("%.1f", s.weight)
    val effStr = buildString {
        s.rpe?.let { append(" @RPE$it") }
        s.rir?.let { append(" @RIR$it") }
        if (s.note.isNotBlank()) append(" (${s.note})")
    }
    return when {
        s.distanceKm > 0 -> "$tag${String.format("%.2f", s.distanceKm)}km/${s.seconds}s$effStr"
        s.seconds > 0 && s.reps == 0 -> "$tag$wStr${s.unit}×${s.seconds}s$effStr"
        else -> "$tag$wStr${s.unit}×${s.reps}$effStr"
    }
}

private fun formatSetRest(sec: Int): String {
    if (sec < 60) return "${sec}秒"
    val m = sec / 60
    val s = sec % 60
    return if (s == 0) "${m}分" else "${m}分${s}秒"
}
