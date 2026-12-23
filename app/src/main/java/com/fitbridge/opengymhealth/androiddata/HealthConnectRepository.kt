package com.fitbridge.opengymhealth.androiddata

import android.content.Context
import android.content.Intent
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.HealthConnectFeatures
import androidx.health.connect.client.aggregate.AggregateMetric
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.BodyFatRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.HeartRateVariabilityRmssdRecord
import androidx.health.connect.client.records.OxygenSaturationRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.RespiratoryRateRecord
import androidx.health.connect.client.records.RestingHeartRateRecord
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.StepsRecord
import androidx.health.connect.client.records.TotalCaloriesBurnedRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.DataOrigin
import androidx.health.connect.client.request.AggregateGroupByPeriodRequest
import androidx.health.connect.client.request.AggregateRequest
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import com.fitbridge.opengymhealth.data.FusionEngine
import com.fitbridge.opengymhealth.model.BodyWeightEntry
import com.fitbridge.opengymhealth.model.CalorieSlice
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import com.fitbridge.opengymhealth.model.SleepRecordSummary
import com.fitbridge.opengymhealth.model.WatchExerciseSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.Period
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt
import kotlin.reflect.KClass

enum class HealthConnectAvailability {
    AVAILABLE,
    UPDATE_REQUIRED,
    UNAVAILABLE
}

class HealthConnectRepository(private val context: Context) {

    companion object {
        val CORE_PERMISSIONS: Set<String> = setOf(
            HealthPermission.getReadPermission(HeartRateRecord::class),
            HealthPermission.getReadPermission(RestingHeartRateRecord::class),
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class),
            HealthPermission.getReadPermission(SleepSessionRecord::class),
            HealthPermission.getReadPermission(OxygenSaturationRecord::class),
            HealthPermission.getReadPermission(RespiratoryRateRecord::class),
            HealthPermission.getReadPermission(StepsRecord::class),
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class),
            HealthPermission.getReadPermission(ExerciseSessionRecord::class),
            HealthPermission.getReadPermission(WeightRecord::class),
            HealthPermission.getReadPermission(BodyFatRecord::class)
        )

        val PERMISSION_LABELS: List<Pair<String, String>> = listOf(
            HealthPermission.getReadPermission(HeartRateRecord::class) to "实时/训练心率",
            HealthPermission.getReadPermission(RestingHeartRateRecord::class) to "静息心率",
            HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class) to "心率变异性 (HRV)",
            HealthPermission.getReadPermission(SleepSessionRecord::class) to "睡眠与分期",
            HealthPermission.getReadPermission(OxygenSaturationRecord::class) to "血氧饱和度 (SpO2)",
            HealthPermission.getReadPermission(RespiratoryRateRecord::class) to "呼吸频率 (次/分)",
            HealthPermission.getReadPermission(StepsRecord::class) to "步数",
            HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class) to "活动消耗热量",
            HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class) to "总消耗热量",
            HealthPermission.getReadPermission(ExerciseSessionRecord::class) to "手表运动记录",
            HealthPermission.getReadPermission(WeightRecord::class) to "体重",
            HealthPermission.getReadPermission(BodyFatRecord::class) to "体脂率",
            HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY to "30天以上历史数据"
        )

        fun openHealthConnectSettings(context: Context) {
            val intent = Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(intent) }
        }
    }

    fun checkAvailability(): HealthConnectAvailability {
        return when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> HealthConnectAvailability.AVAILABLE
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> HealthConnectAvailability.UPDATE_REQUIRED
            else -> HealthConnectAvailability.UNAVAILABLE
        }
    }

    fun buildRequestedPermissions(client: HealthConnectClient): Set<String> {
        val perms = LinkedHashSet(CORE_PERMISSIONS)
        val historyStatus = runCatching {
            client.features.getFeatureStatus(HealthConnectFeatures.FEATURE_READ_HEALTH_DATA_HISTORY)
        }.getOrNull()
        if (historyStatus == HealthConnectFeatures.FEATURE_STATUS_AVAILABLE) {
            perms.add(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        }
        return perms
    }

    suspend fun getGrantedPermissions(): Set<String> = withContext(Dispatchers.IO) {
        if (checkAvailability() != HealthConnectAvailability.AVAILABLE) return@withContext emptySet()
        runCatching {
            val client = HealthConnectClient.getOrCreate(context)
            client.permissionController.getGrantedPermissions()
        }.getOrDefault(emptySet())
    }

    suspend fun fetchSnapshot(rangeDays: Int): HealthConnectSnapshot = withContext(Dispatchers.IO) {
        if (checkAvailability() != HealthConnectAvailability.AVAILABLE) {
            return@withContext HealthConnectSnapshot(
                fetchedAtMs = System.currentTimeMillis(),
                rangeDays = rangeDays,
                warnings = listOf("当前设备未启用 Health Connect 服务")
            )
        }

        val client = HealthConnectClient.getOrCreate(context)
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        val warnings = ArrayList<String>()
        val originCounts = HashMap<String, Int>()

        fun trackOrigin(pkg: String) {
            if (pkg.isNotBlank()) {
                originCounts[pkg] = (originCounts[pkg] ?: 0) + 1
            }
        }

        val zone = ZoneId.systemDefault()
        val now = Instant.now()
        val today = LocalDate.now(zone)
        // Health Connect allows up to 30 days by default without READ_HEALTH_DATA_HISTORY
        val hasHistory = granted.contains(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)
        val effectiveDays = if (hasHistory) rangeDays else rangeDays.coerceAtMost(30)
        if (rangeDays > 30 && !hasHistory) {
            warnings.add("未授予「30天以上历史数据」权限，当前仅读取最近 30 天记录")
        }
        val startInstant = today.minusDays(effectiveDays.toLong()).atStartOfDay(zone).toInstant()
        val filter = TimeRangeFilter.between(startInstant, now)

        val hrPoints = ArrayList<HeartRatePoint>()
        if (granted.contains(HealthPermission.getReadPermission(HeartRateRecord::class))) {
            runCatching {
                readAllRecords(client, HeartRateRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    rec.samples.forEach { s ->
                        if (s.beatsPerMinute in 25..245) {
                            hrPoints.add(HeartRatePoint(s.time.toEpochMilli(), s.beatsPerMinute.toInt()))
                        }
                    }
                }
            }.onFailure { warnings.add("心率读取失败: ${it.message}") }
        }

        val sleepList = ArrayList<SleepRecordSummary>()
        if (granted.contains(HealthPermission.getReadPermission(SleepSessionRecord::class))) {
            runCatching {
                readAllRecords(client, SleepSessionRecord::class, filter).forEach { rec ->
                    val pkg = rec.metadata.dataOrigin.packageName
                    trackOrigin(pkg)
                    val spanMin = Duration.between(rec.startTime, rec.endTime).toMinutes().toInt().coerceAtLeast(0)
                    var deep = 0
                    var rem = 0
                    var light = 0
                    var awake = 0
                    for (st in rec.stages) {
                        val m = Duration.between(st.startTime, st.endTime).toMinutes().toInt().coerceAtLeast(0)
                        when (st.stage) {
                            SleepSessionRecord.STAGE_TYPE_DEEP -> deep += m
                            SleepSessionRecord.STAGE_TYPE_REM -> rem += m
                            SleepSessionRecord.STAGE_TYPE_LIGHT,
                            SleepSessionRecord.STAGE_TYPE_SLEEPING -> light += m
                            SleepSessionRecord.STAGE_TYPE_AWAKE,
                            SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> awake += m
                        }
                    }
                    val stageAsleep = deep + rem + light
                    val actualAsleep = if (rec.stages.isNotEmpty() && stageAsleep > 0) stageAsleep else spanMin
                    val endLocalDate = rec.endTime.atZone(zone).toLocalDate().toString()
                    sleepList.add(
                        SleepRecordSummary(
                            startMs = rec.startTime.toEpochMilli(),
                            endMs = rec.endTime.toEpochMilli(),
                            dateIso = endLocalDate,
                            totalMinutes = actualAsleep,
                            deepMinutes = deep,
                            remMinutes = rem,
                            lightMinutes = light,
                            awakeMinutes = awake,
                            originPackage = pkg,
                            inBedMinutes = spanMin,
                            segmentCount = 1
                        )
                    )
                }
            }.onFailure { warnings.add("睡眠读取失败: ${it.message}") }
        }

        val stepsByDay = HashMap<String, Long>()
        if (granted.contains(HealthPermission.getReadPermission(StepsRecord::class))) {
            runCatching {
                readAllRecords(client, StepsRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    val d = rec.startTime.atZone(zone).toLocalDate().toString()
                    stepsByDay[d] = (stepsByDay[d] ?: 0L) + rec.count
                }
            }.onFailure { warnings.add("步数读取失败: ${it.message}") }
        }

        val activeCalByDay = HashMap<String, Double>()
        val calorieSlices = ArrayList<CalorieSlice>()
        if (granted.contains(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))) {
            runCatching {
                val recs = readAllRecords(client, ActiveCaloriesBurnedRecord::class, filter)
                recs.forEach { rec ->
                    val pkg = rec.metadata.dataOrigin.packageName
                    trackOrigin(pkg)
                    val kcal = rec.energy.inKilocalories
                    val d = rec.startTime.atZone(zone).toLocalDate().toString()
                    activeCalByDay[d] = (activeCalByDay[d] ?: 0.0) + kcal
                    calorieSlices.add(
                        CalorieSlice(
                            startMs = rec.startTime.toEpochMilli(),
                            endMs = rec.endTime.toEpochMilli(),
                            kcal = kcal,
                            isActive = true,
                            originPackage = pkg
                        )
                    )
                }
            }.onFailure { warnings.add("活动热量读取失败: ${it.message}") }
        }

        val totalCalByDay = HashMap<String, Double>()
        if (granted.contains(HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class))) {
            runCatching {
                readAllRecords(client, TotalCaloriesBurnedRecord::class, filter).forEach { rec ->
                    val pkg = rec.metadata.dataOrigin.packageName
                    trackOrigin(pkg)
                    val kcal = rec.energy.inKilocalories
                    val d = rec.startTime.atZone(zone).toLocalDate().toString()
                    totalCalByDay[d] = (totalCalByDay[d] ?: 0.0) + kcal
                    calorieSlices.add(
                        CalorieSlice(
                            startMs = rec.startTime.toEpochMilli(),
                            endMs = rec.endTime.toEpochMilli(),
                            kcal = kcal,
                            isActive = false,
                            originPackage = pkg
                        )
                    )
                }
            }.onFailure { warnings.add("总热量读取失败: ${it.message}") }
        }

        // Replace raw summation for daily steps & daily calories with Health Connect native deduplicated aggregation
        val dailyMetrics = linkedSetOf<AggregateMetric<*>>()
        if (granted.contains(HealthPermission.getReadPermission(StepsRecord::class))) {
            dailyMetrics.add(StepsRecord.COUNT_TOTAL)
        }
        if (granted.contains(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))) {
            dailyMetrics.add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
        }
        if (granted.contains(HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class))) {
            dailyMetrics.add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
        }
        if (dailyMetrics.isNotEmpty()) {
            val startLdt = today.minusDays(effectiveDays.toLong()).atStartOfDay()
            val endLdt = LocalDateTime.now(zone)
            if (endLdt.isAfter(startLdt)) {
                runCatching {
                    client.aggregateGroupByPeriod(
                        AggregateGroupByPeriodRequest(
                            metrics = dailyMetrics,
                            timeRangeFilter = TimeRangeFilter.between(startLdt, endLdt),
                            timeRangeSlicer = Period.ofDays(1)
                        )
                    )
                }.onSuccess { buckets ->
                    if (StepsRecord.COUNT_TOTAL in dailyMetrics) {
                        stepsByDay.clear()
                        buckets.forEach { bucket ->
                            bucket.result[StepsRecord.COUNT_TOTAL]?.let { cnt ->
                                val d = bucket.startTime.toLocalDate().toString()
                                stepsByDay[d] = cnt
                            }
                        }
                    }
                    if (ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL in dailyMetrics) {
                        activeCalByDay.clear()
                        buckets.forEach { bucket ->
                            bucket.result[ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL]?.inKilocalories?.let { kcal ->
                                val d = bucket.startTime.toLocalDate().toString()
                                activeCalByDay[d] = kcal
                            }
                        }
                    }
                    if (TotalCaloriesBurnedRecord.ENERGY_TOTAL in dailyMetrics) {
                        totalCalByDay.clear()
                        buckets.forEach { bucket ->
                            bucket.result[TotalCaloriesBurnedRecord.ENERGY_TOTAL]?.inKilocalories?.let { kcal ->
                                val d = bucket.startTime.toLocalDate().toString()
                                totalCalByDay[d] = kcal
                            }
                        }
                    }
                }.onFailure {
                    warnings.add("官方去重聚合失败，已回退原始累加: ${it.message}")
                }
            }
        }

        val rhrByDay = HashMap<String, MutableList<Double>>()
        if (granted.contains(HealthPermission.getReadPermission(RestingHeartRateRecord::class))) {
            runCatching {
                readAllRecords(client, RestingHeartRateRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    val d = rec.time.atZone(zone).toLocalDate().toString()
                    rhrByDay.getOrPut(d) { ArrayList() }.add(rec.beatsPerMinute.toDouble())
                }
            }.onFailure { warnings.add("静息心率读取失败: ${it.message}") }
        }

        val hrvByDay = HashMap<String, MutableList<Double>>()
        if (granted.contains(HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class))) {
            runCatching {
                readAllRecords(client, HeartRateVariabilityRmssdRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    val d = rec.time.atZone(zone).toLocalDate().toString()
                    hrvByDay.getOrPut(d) { ArrayList() }.add(rec.heartRateVariabilityMillis)
                }
            }.onFailure { warnings.add("HRV读取失败: ${it.message}") }
        }

        val spo2ByDay = HashMap<String, MutableList<Double>>()
        if (granted.contains(HealthPermission.getReadPermission(OxygenSaturationRecord::class))) {
            runCatching {
                readAllRecords(client, OxygenSaturationRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    val d = rec.time.atZone(zone).toLocalDate().toString()
                    spo2ByDay.getOrPut(d) { ArrayList() }.add(rec.percentage.value)
                }
            }.onFailure { warnings.add("血氧读取失败: ${it.message}") }
        }

        val respByDay = HashMap<String, MutableList<Double>>()
        if (granted.contains(HealthPermission.getReadPermission(RespiratoryRateRecord::class))) {
            runCatching {
                readAllRecords(client, RespiratoryRateRecord::class, filter).forEach { rec ->
                    if (rec.rate in 4.0..50.0) {
                        trackOrigin(rec.metadata.dataOrigin.packageName)
                        val d = rec.time.atZone(zone).toLocalDate().toString()
                        respByDay.getOrPut(d) { ArrayList() }.add(rec.rate)
                    }
                }
            }.onFailure { warnings.add("呼吸频率读取失败: ${it.message}") }
        }

        val bodyWeights = ArrayList<BodyWeightEntry>()
        val weightByDay = HashMap<String, Double>()
        if (granted.contains(HealthPermission.getReadPermission(WeightRecord::class))) {
            runCatching {
                readAllRecords(client, WeightRecord::class, filter).forEach { rec ->
                    val pkg = rec.metadata.dataOrigin.packageName
                    trackOrigin(pkg)
                    val d = rec.time.atZone(zone).toLocalDate().toString()
                    val kg = rec.weight.inKilograms
                    weightByDay[d] = kg
                    bodyWeights.add(BodyWeightEntry(d, rec.time.toEpochMilli(), kg, pkg))
                }
            }.onFailure { warnings.add("体重读取失败: ${it.message}") }
        }

        val bodyFatByDay = HashMap<String, Double>()
        if (granted.contains(HealthPermission.getReadPermission(BodyFatRecord::class))) {
            runCatching {
                readAllRecords(client, BodyFatRecord::class, filter).forEach { rec ->
                    trackOrigin(rec.metadata.dataOrigin.packageName)
                    val d = rec.time.atZone(zone).toLocalDate().toString()
                    bodyFatByDay[d] = rec.percentage.value
                }
            }.onFailure { warnings.add("体脂读取失败: ${it.message}") }
        }

        val watchExercises = ArrayList<WatchExerciseSummary>()
        if (granted.contains(HealthPermission.getReadPermission(ExerciseSessionRecord::class))) {
            val sessionMetrics = linkedSetOf<AggregateMetric<*>>()
            if (granted.contains(HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class))) {
                sessionMetrics.add(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)
            }
            if (granted.contains(HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class))) {
                sessionMetrics.add(TotalCaloriesBurnedRecord.ENERGY_TOTAL)
            }
            runCatching {
                readAllRecords(client, ExerciseSessionRecord::class, filter).forEach { rec ->
                    val pkg = rec.metadata.dataOrigin.packageName
                    trackOrigin(pkg)
                    val sMs = rec.startTime.toEpochMilli()
                    val eMs = rec.endTime.toEpochMilli()
                    val sessionHrs = hrPoints.filter { it.timestampMs in sMs..eMs }
                    val aggCals = if (!pkg.startsWith("ch.duartesantos.opengym") &&
                        sessionMetrics.isNotEmpty() &&
                        rec.endTime.isAfter(rec.startTime)
                    ) {
                        val agg = runCatching {
                            client.aggregate(
                                AggregateRequest(
                                    metrics = sessionMetrics,
                                    timeRangeFilter = TimeRangeFilter.between(rec.startTime, rec.endTime),
                                    dataOriginFilter = if (pkg.isNotBlank()) setOf(DataOrigin(pkg)) else emptySet()
                                )
                            )
                        }.getOrNull()
                        agg?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories?.takeIf { it > 1.0 }
                            ?: agg?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories?.takeIf { it > 1.0 }
                    } else null
                    val cals = aggCals
                        ?: FusionEngine.computeProratedCalories(sMs, eMs, calorieSlices, isActive = true)
                        ?: FusionEngine.computeProratedCalories(sMs, eMs, calorieSlices, isActive = false)
                    watchExercises.add(
                        WatchExerciseSummary(
                            id = rec.metadata.id,
                            title = rec.title?.takeIf { it.isNotBlank() } ?: exerciseTypeName(rec.exerciseType),
                            exerciseType = rec.exerciseType,
                            exerciseTypeLabel = exerciseTypeName(rec.exerciseType),
                            startMs = sMs,
                            endMs = eMs,
                            originPackage = pkg,
                            activeCalories = cals,
                            avgHr = if (sessionHrs.isNotEmpty()) sessionHrs.map { it.bpm }.average() else null,
                            maxHr = sessionHrs.maxOfOrNull { it.bpm }
                        )
                    )
                }
            }.onFailure { warnings.add("运动记录读取失败: ${it.message}") }
        }

        // Build per-day summary covering all active days in window
        val mergedSleepList = mergeDailySleepSessions(sleepList, zone)
        val sleepByDay = mergedSleepList.associateBy { it.dateIso }
        val allDays = LinkedHashSet<String>()
        for (i in 0 until effectiveDays) {
            allDays.add(today.minusDays(i.toLong()).toString())
        }
        val dailySummaries = allDays.map { d ->
            DailyHealthSummary(
                dateIso = d,
                steps = stepsByDay[d],
                activeCalories = activeCalByDay[d],
                totalCalories = totalCalByDay[d],
                restingHrBpm = rhrByDay[d]?.average(),
                hrvRmssdMs = hrvByDay[d]?.average(),
                spo2Pct = spo2ByDay[d]?.average(),
                respiratoryRateRpm = respByDay[d]?.average(),
                weightKg = weightByDay[d],
                bodyFatPct = bodyFatByDay[d],
                sleep = sleepByDay[d]
            )
        }.sortedByDescending { it.dateIso }

        HealthConnectSnapshot(
            fetchedAtMs = System.currentTimeMillis(),
            rangeDays = rangeDays,
            heartRatePoints = hrPoints.sortedBy { it.timestampMs },
            sleepSessions = mergedSleepList.sortedByDescending { it.endMs },
            dailySummaries = dailySummaries,
            watchExercises = watchExercises.sortedByDescending { it.startMs },
            bodyWeights = bodyWeights.sortedByDescending { it.timestampMs },
            calorieSlices = calorieSlices,
            originCounts = originCounts,
            grantedPermissionNames = granted,
            warnings = warnings
        )
    }

    suspend fun runDiagnosticDump(
        days: Int = 7,
        recentWorkouts: List<OpenGymWorkout> = emptyList()
    ): String = withContext(Dispatchers.IO) {
        val zone = ZoneId.systemDefault()
        val fmt = DateTimeFormatter.ofPattern("MM-dd HH:mm")
        fun fmtTs(ms: Long): String = Instant.ofEpochMilli(ms).atZone(zone).toLocalDateTime().format(fmt)

        val sb = StringBuilder()
        sb.appendLine("=== Health Connect & openGym ${days}天真机自检 ===")
        sb.appendLine("生成时间: ${fmtTs(System.currentTimeMillis())} | 时区: $zone")

        if (checkAvailability() != HealthConnectAvailability.AVAILABLE) {
            sb.appendLine("错误: Health Connect 服务当前不可用 (${checkAvailability()})")
            return@withContext sb.toString()
        }

        val client = HealthConnectClient.getOrCreate(context)
        val granted = runCatching { client.permissionController.getGrantedPermissions() }.getOrDefault(emptySet())
        val now = Instant.now()
        val startInstant = LocalDate.now(zone).minusDays(days.toLong()).atStartOfDay(zone).toInstant()
        val filter = TimeRangeFilter.between(startInstant, now)

        sb.appendLine()
        sb.appendLine("[1. 权限与原始记录概览]")

        suspend fun <T : Record> probe(
            label: String,
            perm: String,
            kClass: KClass<T>,
            timeExtract: (T) -> Pair<Long, Long>,
            extra: (List<T>) -> String = { "" }
        ): List<T> {
            val isGranted = granted.contains(perm)
            if (!isGranted) {
                sb.appendLine("- $label | DENIED")
                return emptyList()
            }
            return try {
                val recs = readAllRecords(client, kClass, filter)
                val origins = recs.groupingBy { it.metadata.dataOrigin.packageName }.eachCount()
                val span = if (recs.isNotEmpty()) {
                    val times = recs.map(timeExtract)
                    "${fmtTs(times.minOf { it.first })} ~ ${fmtTs(times.maxOf { it.second })}"
                } else "(无记录)"
                val ex = extra(recs)
                sb.appendLine("- $label | GRANTED | count=${recs.size}$ex | origins=$origins | $span")
                recs
            } catch (e: Exception) {
                sb.appendLine("- $label | GRANTED | ERROR=${e.javaClass.simpleName}: ${e.message}")
                emptyList()
            }
        }

        probe("HeartRateRecord", HealthPermission.getReadPermission(HeartRateRecord::class), HeartRateRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() },
            { recs -> " (samples=${recs.sumOf { r -> r.samples.size }})" }
        )
        val rhrRecs = probe("RestingHeartRateRecord", HealthPermission.getReadPermission(RestingHeartRateRecord::class), RestingHeartRateRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        val hrvRecs = probe("HRV_RmssdRecord", HealthPermission.getReadPermission(HeartRateVariabilityRmssdRecord::class), HeartRateVariabilityRmssdRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        val sleepRecs = probe("SleepSessionRecord", HealthPermission.getReadPermission(SleepSessionRecord::class), SleepSessionRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
        )
        probe("OxygenSaturationRecord", HealthPermission.getReadPermission(OxygenSaturationRecord::class), OxygenSaturationRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        probe("RespiratoryRateRecord", HealthPermission.getReadPermission(RespiratoryRateRecord::class), RespiratoryRateRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        val stepRecs = probe("StepsRecord", HealthPermission.getReadPermission(StepsRecord::class), StepsRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
        )
        val actCalRecs = probe("ActiveCaloriesRecord", HealthPermission.getReadPermission(ActiveCaloriesBurnedRecord::class), ActiveCaloriesBurnedRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
        )
        val totCalRecs = probe("TotalCaloriesRecord", HealthPermission.getReadPermission(TotalCaloriesBurnedRecord::class), TotalCaloriesBurnedRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
        )
        val exRecs = probe("ExerciseSessionRecord", HealthPermission.getReadPermission(ExerciseSessionRecord::class), ExerciseSessionRecord::class,
            { it.startTime.toEpochMilli() to it.endTime.toEpochMilli() }
        )
        probe("WeightRecord", HealthPermission.getReadPermission(WeightRecord::class), WeightRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        probe("BodyFatRecord", HealthPermission.getReadPermission(BodyFatRecord::class), BodyFatRecord::class,
            { it.time.toEpochMilli() to it.time.toEpochMilli() }
        )
        sb.appendLine("- READ_HEALTH_DATA_HISTORY | ${if (granted.contains(HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY)) "GRANTED" else "DENIED"}")

        if (rhrRecs.isNotEmpty() || hrvRecs.isNotEmpty()) {
            sb.appendLine()
            sb.appendLine("[1b. RHR / HRV 最近原始样本]")
            rhrRecs.takeLast(3).forEach { sb.appendLine("  RHR: ${fmtTs(it.time.toEpochMilli())} -> ${it.beatsPerMinute} bpm (${it.metadata.dataOrigin.packageName})") }
            hrvRecs.takeLast(3).forEach { sb.appendLine("  HRV: ${fmtTs(it.time.toEpochMilli())} -> ${it.heartRateVariabilityMillis} ms (${it.metadata.dataOrigin.packageName})") }
        }

        sb.appendLine()
        sb.appendLine("[1c. 每日步数去重对照 (近${days}天)]")
        val rawStepsByDay = HashMap<String, Long>()
        stepRecs.forEach { rec ->
            val d = rec.startTime.atZone(zone).toLocalDate().toString()
            rawStepsByDay[d] = (rawStepsByDay[d] ?: 0L) + rec.count
        }
        val aggStepsByDay = HashMap<String, Long>()
        if (granted.contains(HealthPermission.getReadPermission(StepsRecord::class))) {
            val startLdt = LocalDate.now(zone).minusDays(days.toLong()).atStartOfDay()
            val endLdt = LocalDateTime.now(zone)
            if (endLdt.isAfter(startLdt)) {
                runCatching {
                    client.aggregateGroupByPeriod(
                        AggregateGroupByPeriodRequest(
                            metrics = setOf(StepsRecord.COUNT_TOTAL),
                            timeRangeFilter = TimeRangeFilter.between(startLdt, endLdt),
                            timeRangeSlicer = Period.ofDays(1)
                        )
                    )
                }.onSuccess { buckets ->
                    buckets.forEach { b ->
                        b.result[StepsRecord.COUNT_TOTAL]?.let { cnt ->
                            aggStepsByDay[b.startTime.toLocalDate().toString()] = cnt
                        }
                    }
                }.onFailure {
                    sb.appendLine("- 步数聚合失败: ${it.message}")
                }
            }
        }
        val stepDates = (rawStepsByDay.keys + aggStepsByDay.keys).sortedDescending()
        if (stepDates.isEmpty()) {
            sb.appendLine("- 无步数记录")
        } else {
            stepDates.forEach { d ->
                sb.appendLine("- $d | 原始累加=${rawStepsByDay[d] ?: 0} | HC去重=${aggStepsByDay[d]?.toString() ?: "null"}")
            }
        }

        sb.appendLine()
        sb.appendLine("[2. 睡眠原始分段明细]")
        if (sleepRecs.isEmpty()) {
            sb.appendLine("- 无 SleepSessionRecord")
        } else {
            sleepRecs.sortedByDescending { it.endTime }.forEach { rec ->
                val spanM = Duration.between(rec.startTime, rec.endTime).toMinutes()
                var deep = 0L; var rem = 0L; var light = 0L; var awake = 0L
                rec.stages.forEach { st ->
                    val m = Duration.between(st.startTime, st.endTime).toMinutes()
                    when (st.stage) {
                        SleepSessionRecord.STAGE_TYPE_DEEP -> deep += m
                        SleepSessionRecord.STAGE_TYPE_REM -> rem += m
                        SleepSessionRecord.STAGE_TYPE_LIGHT, SleepSessionRecord.STAGE_TYPE_SLEEPING -> light += m
                        SleepSessionRecord.STAGE_TYPE_AWAKE, SleepSessionRecord.STAGE_TYPE_OUT_OF_BED -> awake += m
                    }
                }
                sb.appendLine("- ${fmtTs(rec.startTime.toEpochMilli())} ~ ${fmtTs(rec.endTime.toEpochMilli())} | 跨度=${spanM}m | 深=${deep}m REM=${rem}m 浅=${light}m 醒=${awake}m | stages=${rec.stages.size} | ${rec.metadata.dataOrigin.packageName}")
            }
        }

        sb.appendLine()
        sb.appendLine("[3. 手表 ExerciseSessionRecord & 最近训练时段热量对照]")
        exRecs.sortedByDescending { it.startTime }.take(10).forEach { rec ->
            sb.appendLine("- WatchEx: ${fmtTs(rec.startTime.toEpochMilli())} ~ ${fmtTs(rec.endTime.toEpochMilli())} | type=${exerciseTypeName(rec.exerciseType)} | ${rec.metadata.dataOrigin.packageName}")
        }
        recentWorkouts.take(4).forEach { w ->
            val wEnd = if (w.endMs > w.startMs) w.endMs else w.startMs + 60 * 60_000L
            val actHits = actCalRecs.filter { it.endTime.toEpochMilli() >= w.startMs - 60_000L && it.startTime.toEpochMilli() <= wEnd + 60_000L }
            val totHits = totCalRecs.filter { it.endTime.toEpochMilli() >= w.startMs - 60_000L && it.startTime.toEpochMilli() <= wEnd + 60_000L }
            val aggResp = runCatching {
                client.aggregate(
                    AggregateRequest(
                        metrics = setOf(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL, TotalCaloriesBurnedRecord.ENERGY_TOTAL),
                        timeRangeFilter = TimeRangeFilter.between(Instant.ofEpochMilli(w.startMs), Instant.ofEpochMilli(wEnd))
                    )
                )
            }.getOrNull()
            val aggAct = aggResp?.get(ActiveCaloriesBurnedRecord.ACTIVE_CALORIES_TOTAL)?.inKilocalories
            val aggTot = aggResp?.get(TotalCaloriesBurnedRecord.ENERGY_TOTAL)?.inKilocalories
            sb.appendLine("- openGym ${w.dateIso} ${fmtTs(w.startMs)}~${fmtTs(wEnd)} (${w.name}):")
            sb.appendLine("  · 重叠Active切片(${actHits.size}): ${actHits.take(4).joinToString { "${fmtTs(it.startTime.toEpochMilli())}-${fmtTs(it.endTime.toEpochMilli())}:${it.energy.inKilocalories.roundToInt()}kcal" }}")
            sb.appendLine("  · 重叠Total切片(${totHits.size}): ${totHits.take(4).joinToString { "${fmtTs(it.startTime.toEpochMilli())}-${fmtTs(it.endTime.toEpochMilli())}:${it.energy.inKilocalories.roundToInt()}kcal" }}")
            sb.appendLine("  · HC aggregate(): Active=${aggAct?.roundToInt() ?: "null"}kcal | Total=${aggTot?.roundToInt() ?: "null"}kcal")
        }

        sb.appendLine()
        sb.appendLine("[4. openGym 原始字段覆盖]")
        val wSlice = recentWorkouts.take(10)
        val allSets = wSlice.flatMap { it.entries }.flatMap { it.sets }
        val rpeCnt = allSets.count { it.rpe != null }
        val rirCnt = allSets.count { it.rir != null }
        val setNoteCnt = allSets.count { it.note.isNotBlank() }
        val exNoteCnt = wSlice.flatMap { it.entries }.count { it.note.isNotBlank() }
        val atCnt = allSets.count { it.completedAtMs != null }
        val preHrCnt = allSets.count { it.prefilledHrAvg != null }
        sb.appendLine("- 统计最近${wSlice.size}次训练 共${allSets.size}组 | 含RPE=${rpeCnt}组 | 含RIR=${rirCnt}组 | 含组备注=${setNoteCnt}组 | 含动作备注=${exNoteCnt}条 | 含打勾时间(at)=${atCnt}组 | 含预填心率=${preHrCnt}组")
        wSlice.firstOrNull()?.let { latestW ->
            val latestAts = latestW.entries.flatMap { it.sets }.mapNotNull { it.completedAtMs }.sorted()
            val secFmt = DateTimeFormatter.ofPattern("HH:mm:ss")
            val atSpan = if (latestAts.isNotEmpty()) {
                val sStr = Instant.ofEpochMilli(latestAts.first()).atZone(zone).toLocalTime().format(secFmt)
                val eStr = Instant.ofEpochMilli(latestAts.last()).atZone(zone).toLocalTime().format(secFmt)
                "$sStr~$eStr"
            } else "无at时间戳"
            sb.appendLine("- 最近一次「${latestW.name}」: 含at=${latestAts.size}组 ($atSpan)")
        }

        sb.toString().trim()
    }

    internal fun mergeDailySleepSessions(
        sessions: List<SleepRecordSummary>,
        zone: ZoneId = ZoneId.systemDefault()
    ): List<SleepRecordSummary> {
        if (sessions.isEmpty()) return emptyList()
        return sessions.groupBy { it.dateIso }.mapNotNull { (_, daySessions) ->
            // Pick primary origin package for the day (highest total asleep minutes)
            val bestOrigin = daySessions
                .groupBy { it.originPackage }
                .maxByOrNull { (_, list) -> list.sumOf { it.totalMinutes } }
                ?.key ?: ""
            val originSessions = daySessions
                .filter { it.originPackage == bestOrigin }
                .sortedBy { it.startMs }

            // Separate overnight sleep (starts or wakes before noon, or >= 180m) vs short afternoon nap
            val overnight = originSessions.filter { s ->
                val endHour = Instant.ofEpochMilli(s.endMs).atZone(zone).hour
                endHour <= 13 || s.totalMinutes >= 180
            }
            val candidates = if (overnight.isNotEmpty()) overnight else originSessions
            if (candidates.isEmpty()) return@mapNotNull null

            val anchor = candidates.maxByOrNull { it.totalMinutes } ?: return@mapNotNull null
            val cluster = mutableListOf(anchor)
            for (s in candidates) {
                if (s === anchor) continue
                val minStart = cluster.minOf { it.startMs }
                val maxEnd = cluster.maxOf { it.endMs }
                // Merge segments within 3h gap of the main sleep cluster without double-counting overlaps
                val gapBefore = minStart - s.endMs
                val gapAfter = s.startMs - maxEnd
                if (gapBefore in 0L..10_800_000L || gapAfter in 0L..10_800_000L) {
                    cluster.add(s)
                }
            }
            val ordered = cluster.sortedBy { it.startMs }
            if (ordered.size == 1) ordered.first() else {
                ordered.first().copy(
                    startMs = ordered.minOf { it.startMs },
                    endMs = ordered.maxOf { it.endMs },
                    totalMinutes = ordered.sumOf { it.totalMinutes },
                    deepMinutes = ordered.sumOf { it.deepMinutes },
                    remMinutes = ordered.sumOf { it.remMinutes },
                    lightMinutes = ordered.sumOf { it.lightMinutes },
                    awakeMinutes = ordered.sumOf { it.awakeMinutes },
                    inBedMinutes = ordered.sumOf { it.inBedMinutes },
                    segmentCount = ordered.size
                )
            }
        }
    }

    private suspend fun <T : Record> readAllRecords(
        client: HealthConnectClient,
        recordType: KClass<T>,
        timeRangeFilter: TimeRangeFilter,
        maxPages: Int = 50
    ): List<T> {
        val result = ArrayList<T>()
        var pageToken: String? = null
        var pages = 0
        do {
            val response = client.readRecords(
                ReadRecordsRequest(
                    recordType = recordType,
                    timeRangeFilter = timeRangeFilter,
                    pageSize = 1000,
                    pageToken = pageToken
                )
            )
            result.addAll(response.records)
            pageToken = response.pageToken
            pages++
        } while (pageToken != null && pages < maxPages)
        return result
    }

    private fun exerciseTypeName(type: Int): String = when (type) {
        ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING -> "力量训练"
        ExerciseSessionRecord.EXERCISE_TYPE_WEIGHTLIFTING -> "举重/器械"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING -> "跑步"
        ExerciseSessionRecord.EXERCISE_TYPE_RUNNING_TREADMILL -> "跑步机"
        ExerciseSessionRecord.EXERCISE_TYPE_WALKING -> "步行"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING -> "骑行"
        ExerciseSessionRecord.EXERCISE_TYPE_BIKING_STATIONARY -> "动感单车"
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_POOL,
        ExerciseSessionRecord.EXERCISE_TYPE_SWIMMING_OPEN_WATER -> "游泳"
        ExerciseSessionRecord.EXERCISE_TYPE_BADMINTON -> "羽毛球"
        ExerciseSessionRecord.EXERCISE_TYPE_BASKETBALL -> "篮球"
        ExerciseSessionRecord.EXERCISE_TYPE_HIGH_INTENSITY_INTERVAL_TRAINING -> "HIIT"
        ExerciseSessionRecord.EXERCISE_TYPE_YOGA -> "瑜伽"
        ExerciseSessionRecord.EXERCISE_TYPE_ELLIPTICAL -> "椭圆机"
        ExerciseSessionRecord.EXERCISE_TYPE_ROWING_MACHINE -> "划船机"
        ExerciseSessionRecord.EXERCISE_TYPE_HIKING -> "徒步"
        else -> "综合运动"
    }
}
