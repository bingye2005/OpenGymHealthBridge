package com.fitbridge.opengymhealth.data

import com.fitbridge.opengymhealth.model.AlignedWorkout
import com.fitbridge.opengymhealth.model.AnalysisPreset
import com.fitbridge.opengymhealth.model.FusionReport
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

object PromptBuilder {

    private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")

    data class BuiltPrompt(
        val systemInstruction: String,
        val userPrompt: String,
        val estimatedChars: Int
    )

    fun build(
        report: FusionReport,
        preset: AnalysisPreset,
        maxHr: Int = 192,
        customQuestion: String = "",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): BuiltPrompt {
        val systemInstruction = """
            你是一位拥有 NSCA-CSCS（体能训练专家）与运动生理学背景的中文私人力量与体能教练。
            用户使用智能手表/手环（经 Android Health Connect 同步）记录心率、睡眠、HRV 与有氧活动，同时使用开源软件 openGym 记录力量训练动作、重量、组数与 RPE/RIR。
            严格规范：
            1. 只基于下方提供的真实数值进行分析，绝不编造任何未提供的心率、HRV、呼吸频率、血氧、重量或日期；若某项指标标注为“设备未写入”，无需反复建议开启该项同步，直接改用夜间心率 P10、呼吸频率、1 分钟心率恢复（HRR1）与深睡/REM 评估恢复。
            2. 结合“训练负荷（容量/肌群/RPE/心率区间/逐组心率）”与“恢复状态（前夜深睡/REM、静息/夜间心率、呼吸频率、HRR1、HRV）”做交叉因果归因。
            3. 输出结构清晰、可直接执行的中文 Markdown 建议（包含：核心发现、强度与恢复诊断、肌群平衡与渐进超负荷建议、下一次训练具体调整清单）。
        """.trimIndent()

        val sb = StringBuilder()
        sb.appendLine("# 分析目标：${preset.title}")
        sb.appendLine("侧重点：${preset.subtitle}")
        if (customQuestion.isNotBlank()) {
            sb.appendLine("用户补充问题：${customQuestion.trim()}")
        }
        sb.appendLine("分析时间窗口：最近 ${report.rangeDays} 天 | 用户估算最大心率：$maxHr bpm")
        sb.appendLine()

        sb.appendLine("## 1. 周期总览 KPI")
        sb.appendLine("- 力量训练次数：${report.totalWorkouts} 次 | 正式工作组数：${report.totalWorkingSets} 组 | 总训练容量：${report.totalTonnageKg.roundToInt()} kg")
        sb.appendLine("- 手表独立有氧/其他记录：${report.watchOnlyExercises.size} 次")
        val sleepLine = buildString {
            append("- 平均每晚睡眠：")
            append(report.avgSleepMinutes?.let { String.format("%.1f 小时", it / 60.0) } ?: "暂无数据")
            report.avgRespiratoryRateRpm?.let {
                append(" | 平均呼吸频率：${String.format("%.1f 次/分", it)}")
            }
        }
        sb.appendLine(sleepLine)
        val rhrLine = buildString {
            append("- 平均静息心率：")
            append(report.avgRestingHr?.let { "${it.roundToInt()} bpm" } ?: "暂无数据")
            if (report.avgRestingHr == null && report.avgEstimatedSleepHr != null) {
                append("（夜间心率P10推算参考：${report.avgEstimatedSleepHr.roundToInt()} bpm）")
            }
            if (report.avgHrvMs != null) {
                append(" | 平均 HRV(RMSSD)：${String.format("%.1f ms", report.avgHrvMs)}")
            } else {
                append(" | HRV(RMSSD)：设备未写入 Health Connect（改用夜间心率/呼吸频率/HRR1评估）")
            }
        }
        sb.appendLine(rhrLine)
        sb.appendLine("- 日均步数：${report.avgSteps?.let { "${it.roundToInt()} 步" } ?: "暂无数据"} | 最新体重：${report.latestWeightKg?.let { String.format("%.1f kg", it) } ?: "暂无数据"}")
        sb.appendLine()

        if (report.muscleVolumes.isNotEmpty()) {
            sb.appendLine("## 2. 肌群容量分布")
            for (m in report.muscleVolumes) {
                sb.appendLine("- ${m.bodyPartZh}(${m.bodyPart})：${m.workingSets} 有效组，容量 ${m.totalVolumeKg.roundToInt()} kg")
            }
            sb.appendLine()
        }

        if (report.liftProgressions.isNotEmpty()) {
            sb.appendLine("## 3. 重点动作 1RM 估算与进度")
            for (p in report.liftProgressions) {
                val deltaStr = if (p.sessionCount > 1) {
                    val sign = if (p.delta1RmKg >= 0) "+" else ""
                    "（周期变化 $sign${String.format("%.1f", p.delta1RmKg)} kg）"
                } else ""
                sb.appendLine("- ${p.exerciseName} [${p.bodyPart}]：最佳组 ${p.latestTopSet}，估算1RM ${String.format("%.1f", p.latestEst1RmKg)} kg$deltaStr，出现 ${p.sessionCount} 次")
            }
            sb.appendLine()
        }

        val workoutsToInclude = when (preset) {
            AnalysisPreset.LATEST_WORKOUT -> report.alignedWorkouts.take(2)
            else -> report.alignedWorkouts.take(16)
        }
        sb.appendLine("## 4. 训练 × 手表心率 × 前夜睡眠 逐次对齐明细")
        if (workoutsToInclude.isEmpty()) {
            sb.appendLine("- 当前窗口内暂无 openGym 力量训练记录。")
        } else {
            for (aw in workoutsToInclude) {
                appendWorkoutLine(sb, aw, zoneId)
            }
        }
        sb.appendLine()

        if (report.watchOnlyExercises.isNotEmpty()) {
            sb.appendLine("## 5. 手表单独记录的有氧/其他运动（未在 openGym 重复记录）")
            for (ex in report.watchOnlyExercises.take(10)) {
                val st = Instant.ofEpochMilli(ex.startMs).atZone(zoneId).toLocalDateTime()
                val durMin = ((ex.endMs - ex.startMs) / 60_000L).coerceAtLeast(1L)
                val calStr = ex.activeCalories?.let { "${it.roundToInt()} kcal" } ?: "热量未知"
                val hrStr = ex.avgHr?.let { "平均心率 ${it.roundToInt()} bpm" } ?: "心率未知"
                sb.appendLine("- ${st.toLocalDate()} ${st.toLocalTime().format(TIME_FMT)} ${ex.title.ifBlank { ex.exerciseTypeLabel }}（${durMin}分钟，$calStr，$hrStr）")
            }
            sb.appendLine()
        }

        sb.appendLine("## 6. 恢复关联与疲劳预警")
        val c = report.correlation
        if (c.wellSleptAvgVolumeKg != null && c.shortSleepAvgVolumeKg != null) {
            sb.appendLine("- 睡眠≥7小时训练均容量：${c.wellSleptAvgVolumeKg.roundToInt()} kg（${c.wellSleptCount}次） vs 睡眠<7小时：${c.shortSleepAvgVolumeKg.roundToInt()} kg（${c.shortSleepCount}次）")
        }
        if (c.fatigueAlerts.isEmpty()) {
            sb.appendLine("- 暂未触发明显过度疲劳告警。")
        } else {
            c.fatigueAlerts.forEach { sb.appendLine("- 预警：$it") }
        }

        if (report.dailySummaries.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("## 7. 近期每日生理恢复流水（近14天）")
            for (d in report.dailySummaries.take(14)) {
                val sl = d.sleep?.let {
                    val awakeStr = if (it.awakeMinutes > 0) "/醒${it.awakeMinutes}m" else ""
                    val inBedExtra = if (it.inBedMinutes - it.totalMinutes >= 20) "(在床${String.format("%.1f", it.inBedMinutes / 60.0)}h)" else ""
                    String.format("睡%.1fh(深%dm/REM%dm%s)%s", it.totalMinutes / 60.0, it.deepMinutes, it.remMinutes, awakeStr, inBedExtra)
                } ?: "睡:-"
                val rhr = when {
                    d.restingHrBpm != null -> "RHR:${d.restingHrBpm.roundToInt()}"
                    d.estimatedSleepHrBpm != null -> "RHR:-(夜推${d.estimatedSleepHrBpm.roundToInt()})"
                    else -> "RHR:-"
                }
                val hasAnyHrv = report.avgHrvMs != null || d.hrvRmssdMs != null
                val hrvPart = if (hasAnyHrv) {
                    " | " + (d.hrvRmssdMs?.let { "HRV:${it.roundToInt()}" } ?: "HRV:-")
                } else ""
                val respPart = d.respiratoryRateRpm?.let { " | 呼:${String.format("%.1f", it)}" } ?: ""
                val steps = d.steps?.let { "步:${it}" } ?: "步:-"
                val spo2 = d.spo2Pct?.let { " | SpO2:${String.format("%.0f", it)}%" } ?: ""
                sb.appendLine("- ${d.dateIso} | $sl | $rhr$hrvPart$respPart | $steps$spo2")
            }
        }

        val userPrompt = sb.toString().trim()
        return BuiltPrompt(
            systemInstruction = systemInstruction,
            userPrompt = userPrompt,
            estimatedChars = systemInstruction.length + userPrompt.length
        )
    }

    private fun appendWorkoutLine(sb: StringBuilder, aw: AlignedWorkout, zoneId: ZoneId) {
        val w = aw.workout
        val startTime = Instant.ofEpochMilli(w.startMs).atZone(zoneId).toLocalTime().format(TIME_FMT)
        val hrText = if (aw.avgHr != null) {
            "平均心率 ${aw.avgHr.roundToInt()} / 峰值 ${aw.maxHr ?: "-"} bpm（${aw.hrSampleCount}点）"
        } else {
            "训练时段无手表心率"
        }
        val zoneText = aw.hrZones?.let { z ->
            " | 区间占比 Z1:${z.pct(z.z1Minutes)}% Z2:${z.pct(z.z2Minutes)}% Z3:${z.pct(z.z3Minutes)}% Z4:${z.pct(z.z4Minutes)}% Z5:${z.pct(z.z5Minutes)}%"
        } ?: ""
        val hrrText = aw.hrr1Min?.let { " | 1分钟心率恢复:${it}bpm" } ?: ""
        val calText = aw.watchActiveCalories?.let {
            val label = aw.watchCaloriesSource.ifBlank { "手表活动热量" }
            " | $label:${it.roundToInt()}kcal"
        } ?: ""
        val sleepText = aw.preWorkoutSleep?.let {
            val awakeStr = if (it.awakeMinutes > 0) "/醒${it.awakeMinutes}m" else ""
            String.format(" | 前夜实际睡眠:%.1fh(深%dm/REM%dm%s)", it.totalMinutes / 60.0, it.deepMinutes, it.remMinutes, awakeStr)
        } ?: " | 前夜睡眠:暂无"
        val rpeText = w.avgRpe?.let { " | 均RPE:${String.format("%.1f", it)}" } ?: ""
        val rirText = w.avgRir?.let { " | 均RIR:${String.format("%.1f", it)}" } ?: ""
        val setHrText = if (aw.setHrAlignedCount > 0) " | 逐组心率对齐:${aw.setHrAlignedCount}组" else ""

        sb.appendLine("### ${w.dateIso} $startTime · ${w.name}（${aw.durationMinutes}分钟，工作组${w.workingSets}组，总容量${w.totalVolumeKg.roundToInt()}kg$rpeText$rirText）")
        sb.appendLine("- 手表生理对齐：$hrText$zoneText$hrrText$calText$sleepText$setHrText")
        if (w.note.isNotBlank()) {
            sb.appendLine("- 训练备注：${w.note.replace('\n', ' ')}")
        }
        w.entries.forEachIndexed { ei, entry ->
            val exName = entry.zhName.ifBlank { entry.name }
            val setParts = entry.sets.mapIndexed { si, s ->
                val prefix = when {
                    s.isWarmup -> "[热身]"
                    s.isDrop -> "[递减]"
                    s.isFailure -> "[力竭]"
                    else -> ""
                }
                val side = if (s.side.isNotEmpty()) "(${s.side})" else ""
                val rpe = s.rpe?.let { "@RPE${formatNum(it)}" } ?: ""
                val rir = s.rir?.let { "@RIR${formatNum(it)}" } ?: ""
                val sNote = if (s.note.isNotBlank()) "(${s.note.replace('\n', ' ')})" else ""
                val base = when {
                    s.distanceKm > 0 -> "$prefix${String.format("%.2f", s.distanceKm)}km/${s.seconds}s$rpe$rir$sNote"
                    s.seconds > 0 && s.reps == 0 -> "$prefix${s.weight}${s.unit}×${s.seconds}s$rpe$rir$sNote"
                    else -> "$prefix$side${formatNum(s.weight)}${s.unit}×${s.reps}$rpe$rir$sNote"
                }
                val tel = aw.telemetryFor(ei, si)
                val telTag = if (tel != null) {
                    val parts = ArrayList<String>(2)
                    if (tel.avgHr != null) {
                        parts.add("♥${tel.avgHr}/${tel.maxHr ?: tel.avgHr}")
                    }
                    if (tel.restSeconds != null) {
                        parts.add("休${tel.restSeconds}s" + (tel.restMinHr?.let { "→$it" } ?: ""))
                    }
                    if (parts.isNotEmpty()) "[${parts.joinToString("|")}]" else ""
                } else ""
                "$base$telTag"
            }.joinToString(", ")
            val exNote = if (entry.note.isNotBlank()) " [备注:${entry.note.replace('\n', ' ')}]" else ""
            sb.appendLine("  · $exName [${ExerciseCatalog.bodyPartZh(entry.bodyPart)}]: $setParts$exNote")
        }
    }

    private fun formatNum(v: Double): String =
        if (v % 1.0 == 0.0) v.toInt().toString() else String.format("%.1f", v)
}
