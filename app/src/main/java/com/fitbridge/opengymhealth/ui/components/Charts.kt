package com.fitbridge.opengymhealth.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fitbridge.opengymhealth.model.AlignedWorkout
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.HrZoneBreakdown
import com.fitbridge.opengymhealth.model.MuscleGroupVolume
import com.fitbridge.opengymhealth.ui.theme.CoralHr
import com.fitbridge.opengymhealth.ui.theme.IndigoSleep
import com.fitbridge.opengymhealth.ui.theme.TealBright
import kotlin.math.roundToInt

@Composable
fun SleepVsVolumeChart(
    dailySummaries: List<DailyHealthSummary>,
    alignedWorkouts: List<AlignedWorkout>,
    modifier: Modifier = Modifier
) {
    val daysAsc = dailySummaries.sortedBy { it.dateIso }.takeLast(14)
    if (daysAsc.isEmpty()) {
        Text(
            text = "暂无近期睡眠或训练数据",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val volumeByDay = alignedWorkouts.groupBy { it.workout.dateIso }
        .mapValues { (_, list) -> list.sumOf { it.workout.totalVolumeKg } }
    val maxVol = (volumeByDay.values.maxOrNull() ?: 1000.0).coerceAtLeast(1000.0)

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            LegendDot(color = TealBright, label = "训练容量 (kg)")
            LegendDot(color = IndigoSleep, label = "睡眠时长 (h)")
        }
        Spacer(Modifier.height(10.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(148.dp)
        ) {
            val w = size.width
            val h = size.height
            val n = daysAsc.size.coerceAtLeast(1)
            val slotW = w / n
            val barW = (slotW * 0.48f).coerceAtMost(24.dp.toPx())

            // Baseline and 7h sleep reference line (7h / 10h scale)
            val refY = h * (1f - 7f / 10f)
            drawLine(
                color = IndigoSleep.copy(alpha = 0.35f),
                start = Offset(0f, refY),
                end = Offset(w, refY),
                strokeWidth = 1.5f
            )

            val sleepPath = Path()
            var hasPathPoint = false

            daysAsc.forEachIndexed { idx, d ->
                val cx = slotW * idx + slotW / 2f
                val vol = volumeByDay[d.dateIso] ?: 0.0
                if (vol > 0.0) {
                    val barH = ((vol / maxVol).toFloat().coerceIn(0.06f, 1f)) * (h * 0.88f)
                    drawRoundRect(
                        color = TealBright.copy(alpha = 0.82f),
                        topLeft = Offset(cx - barW / 2f, h - barH),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(6f, 6f)
                    )
                }

                val sleepHrs = (d.sleep?.totalMinutes ?: 0) / 60f
                if (sleepHrs > 0f) {
                    val sy = h * (1f - (sleepHrs / 10f).coerceIn(0.05f, 0.96f))
                    if (!hasPathPoint) {
                        sleepPath.moveTo(cx, sy)
                        hasPathPoint = true
                    } else {
                        sleepPath.lineTo(cx, sy)
                    }
                    drawCircle(color = IndigoSleep, radius = 4.dp.toPx(), center = Offset(cx, sy))
                }
            }

            if (hasPathPoint) {
                drawPath(
                    path = sleepPath,
                    color = IndigoSleep,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = daysAsc.first().dateIso.takeLast(5),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "虚线 = 7h 恢复基线",
                style = MaterialTheme.typography.labelSmall,
                color = IndigoSleep
            )
            Text(
                text = daysAsc.last().dateIso.takeLast(5),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun MuscleDistributionBars(
    volumes: List<MuscleGroupVolume>,
    modifier: Modifier = Modifier
) {
    if (volumes.isEmpty()) {
        Text(
            text = "导入 openGym 训练记录后将显示各肌群有效组数分布",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        return
    }
    val maxSets = (volumes.maxOfOrNull { it.workingSets } ?: 1).coerceAtLeast(1)
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        volumes.take(7).forEach { m ->
            val ratio = (m.workingSets.toFloat() / maxSets.toFloat()).coerceIn(0.05f, 1f)
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = m.bodyPartZh,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${m.workingSets} 组 · ${m.totalVolumeKg.roundToInt()} kg",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(ratio)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(TealBright)
                    )
                }
            }
        }
    }
}

@Composable
fun HeartRateSparkline(
    points: List<HeartRatePoint>,
    zones: HrZoneBreakdown?,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        if (points.size >= 2) {
            val minBpm = (points.minOf { it.bpm } - 8).coerceAtLeast(40)
            val maxBpm = (points.maxOf { it.bpm } + 8).coerceAtLeast(minBpm + 20)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                val w = size.width
                val h = size.height
                val path = Path()
                points.forEachIndexed { i, p ->
                    val x = if (points.size == 1) 0f else w * i / (points.size - 1).toFloat()
                    val norm = ((p.bpm - minBpm).toFloat() / (maxBpm - minBpm).toFloat()).coerceIn(0f, 1f)
                    val y = h * (1f - norm)
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = CoralHr,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }
        }

        if (zones != null && zones.totalMinutes > 0.0) {
            Spacer(Modifier.height(6.dp))
            val zoneColors = listOf(
                Color(0xFF64748B), // Z1
                Color(0xFF38BDF8), // Z2
                Color(0xFF34D399), // Z3
                Color(0xFFFBBF24), // Z4
                CoralHr            // Z5
            )
            val pcts = listOf(
                zones.pct(zones.z1Minutes),
                zones.pct(zones.z2Minutes),
                zones.pct(zones.z3Minutes),
                zones.pct(zones.z4Minutes),
                zones.pct(zones.z5Minutes)
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            ) {
                pcts.forEachIndexed { idx, pct ->
                    if (pct > 0) {
                        Box(
                            modifier = Modifier
                                .weight(pct.toFloat())
                                .height(8.dp)
                                .background(zoneColors[idx])
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "心率区间 Z1:${pcts[0]}%  Z2:${pcts[1]}%  Z3:${pcts[2]}%  Z4:${pcts[3]}%  Z5:${pcts[4]}%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun SimpleMarkdownView(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val lines = markdown.lines()
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            when {
                line.isBlank() -> Spacer(Modifier.height(2.dp))
                line.startsWith("### ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("### ").trim()),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = TealBright,
                    modifier = Modifier.padding(top = 6.dp)
                )
                line.startsWith("## ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("## ").trim()),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 8.dp)
                )
                line.startsWith("# ") -> Text(
                    text = parseInlineMarkdown(line.removePrefix("# ").trim()),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp)
                )
                line.trim() == "---" || line.trim() == "***" -> Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
                )
                line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                    val content = line.trimStart().drop(2).trim()
                    Row(modifier = Modifier.fillMaxWidth().padding(start = 6.dp)) {
                        Text(
                            text = "• ",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = parseInlineMarkdown(content),
                            style = MaterialTheme.typography.bodyMedium,
                            lineHeight = 22.sp
                        )
                    }
                }
                else -> Text(
                    text = parseInlineMarkdown(line),
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 22.sp
                )
            }
        }
    }
}

private fun parseInlineMarkdown(text: String) = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**")
                    i += 2
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, color = TealBright)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('`')
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}
