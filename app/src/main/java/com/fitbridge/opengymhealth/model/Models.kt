package com.fitbridge.opengymhealth.model

data class ExerciseInfo(
    val id: String,
    val enName: String,
    val zhName: String = "",
    val bodyPart: String = "",
    val targetMuscle: String = ""
) {
    val displayName: String
        get() = when {
            zhName.isNotBlank() && enName.isNotBlank() -> "$zhName ($enName)"
            zhName.isNotBlank() -> zhName
            enName.isNotBlank() -> enName
            else -> id
        }

    val shortName: String
        get() = zhName.ifBlank { enName.ifBlank { id } }
}

data class OpenGymSet(
    val weight: Double = 0.0,
    val reps: Int = 0,
    val unit: String = "kg",
    val isWarmup: Boolean = false,
    val isFailure: Boolean = false,
    val isDrop: Boolean = false,
    val side: String = "",
    val rpe: Double? = null,
    val rir: Double? = null,
    val seconds: Int = 0,
    val distanceKm: Double = 0.0,
    val incline: Double? = null,
    val note: String = "",
    val completedAtMs: Long? = null,
    val prefilledHrAvg: Int? = null,
    val prefilledHrMax: Int? = null,
    val prefilledRestHrAvg: Int? = null,
    val prefilledRestHrMax: Int? = null
) {
    val weightKg: Double
        get() = if (unit.equals("lb", ignoreCase = true)) weight * 0.45359237 else weight

    val volumeKg: Double
        get() = if (reps > 0 && weightKg > 0.0) weightKg * reps else 0.0

    val est1RmKg: Double
        get() = if (reps in 1..15 && weightKg > 0.0) {
            if (reps == 1) weightKg else weightKg * (1.0 + reps / 30.0)
        } else 0.0
}

data class OpenGymExerciseEntry(
    val exerciseId: String,
    val name: String,
    val zhName: String,
    val bodyPart: String,
    val targetMuscle: String,
    val supersetGroup: String = "",
    val note: String = "",
    val sets: List<OpenGymSet>
) {
    val workingSets: List<OpenGymSet>
        get() = sets.filter { !it.isWarmup }

    val workingVolumeKg: Double
        get() = workingSets.sumOf { it.volumeKg }

    val bestEst1RmKg: Double
        get() = workingSets.maxOfOrNull { it.est1RmKg } ?: 0.0
}

data class OpenGymWorkout(
    val id: String,
    val dateIso: String,
    val startMs: Long,
    val endMs: Long,
    val name: String,
    val note: String = "",
    val entries: List<OpenGymExerciseEntry>,
    val totalVolumeKg: Double,
    val workingSets: Int,
    val warmupSets: Int,
    val avgRpe: Double?,
    val avgRir: Double?,
    val failureSets: Int
)

data class BodyWeightEntry(
    val dateIso: String,
    val timestampMs: Long,
    val weightKg: Double,
    val source: String = "openGym"
)

data class OpenGymDataset(
    val unit: String = "kg",
    val workouts: List<OpenGymWorkout> = emptyList(),
    val bodyWeights: List<BodyWeightEntry> = emptyList(),
    val sourceLabel: String = "",
    val loadedAtMs: Long = 0L
)

data class HeartRatePoint(
    val timestampMs: Long,
    val bpm: Int
)

data class SleepStageSummary(
    val stageType: String,
    val minutes: Int
)

data class SleepRecordSummary(
    val startMs: Long,
    val endMs: Long,
    val dateIso: String,
    val totalMinutes: Int,
    val deepMinutes: Int,
    val remMinutes: Int,
    val lightMinutes: Int,
    val awakeMinutes: Int,
    val originPackage: String = "",
    val inBedMinutes: Int = totalMinutes,
    val segmentCount: Int = 1
)

data class CalorieSlice(
    val startMs: Long,
    val endMs: Long,
    val kcal: Double,
    val isActive: Boolean,
    val originPackage: String = ""
)

data class DailyHealthSummary(
    val dateIso: String,
    val steps: Long? = null,
    val activeCalories: Double? = null,
    val totalCalories: Double? = null,
    val restingHrBpm: Double? = null,
    val estimatedSleepHrBpm: Double? = null,
    val hrvRmssdMs: Double? = null,
    val spo2Pct: Double? = null,
    val respiratoryRateRpm: Double? = null,
    val weightKg: Double? = null,
    val bodyFatPct: Double? = null,
    val sleep: SleepRecordSummary? = null
)

data class WatchExerciseSummary(
    val id: String,
    val title: String,
    val exerciseType: Int,
    val exerciseTypeLabel: String,
    val startMs: Long,
    val endMs: Long,
    val originPackage: String,
    val activeCalories: Double? = null,
    val avgHr: Double? = null,
    val maxHr: Int? = null
)

data class HealthConnectSnapshot(
    val fetchedAtMs: Long = 0L,
    val rangeDays: Int = 14,
    val heartRatePoints: List<HeartRatePoint> = emptyList(),
    val sleepSessions: List<SleepRecordSummary> = emptyList(),
    val dailySummaries: List<DailyHealthSummary> = emptyList(),
    val watchExercises: List<WatchExerciseSummary> = emptyList(),
    val bodyWeights: List<BodyWeightEntry> = emptyList(),
    val calorieSlices: List<CalorieSlice> = emptyList(),
    val originCounts: Map<String, Int> = emptyMap(),
    val grantedPermissionNames: Set<String> = emptySet(),
    val warnings: List<String> = emptyList()
)

data class HrZoneBreakdown(
    val z1Minutes: Double = 0.0,
    val z2Minutes: Double = 0.0,
    val z3Minutes: Double = 0.0,
    val z4Minutes: Double = 0.0,
    val z5Minutes: Double = 0.0
) {
    val totalMinutes: Double
        get() = z1Minutes + z2Minutes + z3Minutes + z4Minutes + z5Minutes

    fun pct(zoneMinutes: Double): Int =
        if (totalMinutes > 0.0) ((zoneMinutes / totalMinutes) * 100.0).toInt() else 0
}

data class AlignedSetTelemetry(
    val entryIndex: Int,
    val setIndex: Int,
    val completedAtMs: Long? = null,
    val estimatedStartMs: Long? = null,
    val avgHr: Int? = null,
    val maxHr: Int? = null,
    val restSeconds: Int? = null,
    val restAvgHr: Int? = null,
    val restMinHr: Int? = null,
    val hrDropBpm: Int? = null,
    val source: String = ""
)

data class AlignedWorkout(
    val workout: OpenGymWorkout,
    val resolvedEndMs: Long,
    val avgHr: Double? = null,
    val maxHr: Int? = null,
    val minHr: Int? = null,
    val hrSampleCount: Int = 0,
    val hrCurvePoints: List<HeartRatePoint> = emptyList(),
    val hrZones: HrZoneBreakdown? = null,
    val hrr1Min: Int? = null,
    val hrr5Min: Int? = null,
    val watchActiveCalories: Double? = null,
    val watchCaloriesSource: String = "",
    val matchedWatchSession: WatchExerciseSummary? = null,
    val preWorkoutSleep: SleepRecordSummary? = null,
    val sameDayRecovery: DailyHealthSummary? = null,
    val setTelemetries: List<AlignedSetTelemetry> = emptyList()
) {
    val durationMinutes: Int
        get() = ((resolvedEndMs - workout.startMs).coerceAtLeast(60_000L) / 60_000L).toInt()

    val setHrAlignedCount: Int
        get() = setTelemetries.count { it.avgHr != null }

    fun telemetryFor(entryIndex: Int, setIndex: Int): AlignedSetTelemetry? =
        setTelemetries.firstOrNull { it.entryIndex == entryIndex && it.setIndex == setIndex }
}

data class MuscleGroupVolume(
    val bodyPart: String,
    val bodyPartZh: String,
    val workingSets: Int,
    val totalVolumeKg: Double
)

data class LiftProgress(
    val exerciseName: String,
    val bodyPart: String,
    val latestTopSet: String,
    val latestEst1RmKg: Double,
    val delta1RmKg: Double,
    val sessionCount: Int
)

data class RecoveryCorrelation(
    val wellSleptAvgVolumeKg: Double?,
    val shortSleepAvgVolumeKg: Double?,
    val wellSleptCount: Int,
    val shortSleepCount: Int,
    val fatigueAlerts: List<String>
)

data class FusionReport(
    val rangeDays: Int,
    val generatedAtMs: Long,
    val alignedWorkouts: List<AlignedWorkout>,
    val watchOnlyExercises: List<WatchExerciseSummary>,
    val dailySummaries: List<DailyHealthSummary>,
    val muscleVolumes: List<MuscleGroupVolume>,
    val liftProgressions: List<LiftProgress>,
    val correlation: RecoveryCorrelation,
    val totalWorkouts: Int,
    val totalWorkingSets: Int,
    val totalTonnageKg: Double,
    val avgSleepMinutes: Double?,
    val avgRestingHr: Double?,
    val avgEstimatedSleepHr: Double? = null,
    val avgHrvMs: Double?,
    val avgRespiratoryRateRpm: Double? = null,
    val avgSteps: Double?,
    val latestWeightKg: Double?
)

enum class AnalysisPreset(val title: String, val subtitle: String) {
    PERIOD_OVERVIEW("周期综合复盘", "训练容量、肌群平衡、心率负荷与睡眠恢复全景分析"),
    LATEST_WORKOUT("最近一次训练精析", "单次训练心率区间、组间强度、卡路里与当日状态诊断"),
    RECOVERY_FATIGUE("恢复与疲劳预警", "深度/REM睡眠、静息心率、HRV 与渐进超负荷适配度"),
    NEXT_WEEK_PLAN("下周微调建议", "基于当前恢复与动作进展给出下周容量与强度调整")
}

data class SavedAiReport(
    val id: String,
    val createdAtMs: Long,
    val presetTitle: String,
    val rangeDays: Int,
    val model: String,
    val customQuestion: String,
    val markdownContent: String
)

data class AppSettings(
    val apiKey: String = "",
    val baseUrl: String = "https://generativelanguage.googleapis.com",
    val model: String = "gemini-4-hydrogen",
    val maxHr: Int = 192,
    val age: Int = 25,
    val weightUnit: String = "kg",
    val openGymFolderUri: String = "",
    val openGymFolderLabel: String = "",
    val openGymFileUri: String = "",
    val openGymFileLabel: String = "",
    val demoMode: Boolean = false,
    val syncUrl: String = "",
    val syncToken: String = "",
    val autoSyncOnRefresh: Boolean = true,
    val autoCheckUpdates: Boolean = true,
    val ignoredUpdateTag: String = "",
    val updateMirrorPrefix: String = ""
)
