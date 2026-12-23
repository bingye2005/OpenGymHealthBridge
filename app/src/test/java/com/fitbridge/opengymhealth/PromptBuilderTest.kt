package com.fitbridge.opengymhealth

import com.fitbridge.opengymhealth.data.DemoDataFactory
import com.fitbridge.opengymhealth.data.FusionEngine
import com.fitbridge.opengymhealth.data.PromptBuilder
import com.fitbridge.opengymhealth.model.AnalysisPreset
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.OpenGymExerciseEntry
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class PromptBuilderTest {

    @Test
    fun build_containsGroundingRulesAndAlignedMetrics() {
        val (og, hc) = DemoDataFactory.createDemoPair()
        val report = FusionEngine.fuse(og, hc, rangeDays = 14, maxHr = 192)
        val built = PromptBuilder.build(
            report = report,
            preset = AnalysisPreset.PERIOD_OVERVIEW,
            maxHr = 192,
            customQuestion = "评估我的卧推恢复情况"
        )

        assertTrue(built.systemInstruction.contains("绝不编造"))
        assertTrue(built.userPrompt.contains("评估我的卧推恢复情况"))
        assertTrue(built.userPrompt.contains("杠铃卧推"))
        assertTrue(built.userPrompt.contains("前夜实际睡眠"))
        assertTrue(built.estimatedChars in 500..25000)
    }

    @Test
    fun build_includesRirAndExerciseNotes() {
        val now = System.currentTimeMillis()
        val w = OpenGymWorkout(
            id = "w_rir",
            dateIso = "2026-12-16",
            startMs = now - 3600_000L,
            endMs = now,
            name = "Leg Day",
            entries = listOf(
                OpenGymExerciseEntry(
                    exerciseId = "0043",
                    name = "Barbell Full Squat",
                    zhName = "杠铃全蹲",
                    bodyPart = "upper legs",
                    targetMuscle = "quads",
                    note = "慢下快起",
                    sets = listOf(OpenGymSet(60.0, 8, rir = 2.0, note = "很稳"))
                )
            ),
            totalVolumeKg = 480.0,
            workingSets = 1,
            warmupSets = 0,
            avgRpe = null,
            avgRir = 2.0,
            failureSets = 0
        )
        val report = FusionEngine.fuse(OpenGymDataset(workouts = listOf(w)), HealthConnectSnapshot(), rangeDays = 7, nowMs = now)
        val built = PromptBuilder.build(report, AnalysisPreset.LATEST_WORKOUT)
        assertTrue(built.userPrompt.contains("均RIR:2.0"))
        assertTrue(built.userPrompt.contains("@RIR2"))
        assertTrue(built.userPrompt.contains("(很稳)"))
        assertTrue(built.userPrompt.contains("[备注:慢下快起]"))
    }

    @Test
    fun build_includesPerSetHeartRateAndRestTelemetry() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 17)
        val wStart = day.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val wEnd = wStart + 8 * 60_000L
        val s1At = wStart + 60_000L
        val s2At = wStart + 200_000L

        val workout = OpenGymWorkout(
            id = "w_set_hr",
            dateIso = day.toString(),
            startMs = wStart,
            endMs = wEnd,
            name = "Timed Strength",
            entries = listOf(
                OpenGymExerciseEntry(
                    exerciseId = "0043",
                    name = "Barbell Full Squat",
                    zhName = "杠铃全蹲",
                    bodyPart = "upper legs",
                    targetMuscle = "quads",
                    sets = listOf(
                        OpenGymSet(60.0, 8, completedAtMs = s1At),
                        OpenGymSet(60.0, 8, completedAtMs = s2At)
                    )
                )
            ),
            totalVolumeKg = 960.0,
            workingSets = 2,
            warmupSets = 0,
            avgRpe = null,
            avgRir = null,
            failureSets = 0
        )
        val hrPts = (0..480).map { sec ->
            val ts = wStart + sec * 1_000L
            val bpm = when (sec) {
                in 36..60 -> 140
                in 61..176 -> 108
                in 177..200 -> 145
                else -> 112
            }
            HeartRatePoint(ts, bpm)
        }
        val report = FusionEngine.fuse(
            openGym = OpenGymDataset(workouts = listOf(workout)),
            healthConnect = HealthConnectSnapshot(heartRatePoints = hrPts),
            rangeDays = 7,
            nowMs = wEnd + 60_000L,
            zoneId = zone
        )
        val built = PromptBuilder.build(report, AnalysisPreset.LATEST_WORKOUT, zoneId = zone)
        assertTrue(built.userPrompt.contains("逐组心率对齐:2组"))
        assertTrue(built.userPrompt.contains("♥140/140"))
        assertTrue(built.userPrompt.contains("休116s→108"))
    }

    @Test
    fun build_includesRespiratoryRateAndHandlesMissingHrvCleanly() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 23)
        val now = day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val hc = HealthConnectSnapshot(
            dailySummaries = listOf(
                DailyHealthSummary(
                    dateIso = day.toString(),
                    steps = 6500,
                    respiratoryRateRpm = 14.8,
                    spo2Pct = 98.0
                )
            )
        )
        val report = FusionEngine.fuse(OpenGymDataset(), hc, rangeDays = 7, nowMs = now, zoneId = zone)
        val built = PromptBuilder.build(report, AnalysisPreset.RECOVERY_FATIGUE, zoneId = zone)
        assertTrue(built.userPrompt.contains("平均呼吸频率：14.8 次/分"))
        assertTrue(built.userPrompt.contains("呼:14.8"))
        assertTrue(built.userPrompt.contains("设备未写入 Health Connect"))
        assertFalse(built.userPrompt.contains("HRV:-"))
    }
}
