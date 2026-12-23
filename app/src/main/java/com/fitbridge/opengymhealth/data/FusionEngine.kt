package com.fitbridge.opengymhealth.data

import com.fitbridge.opengymhealth.model.AlignedSetTelemetry
import com.fitbridge.opengymhealth.model.AlignedWorkout
import com.fitbridge.opengymhealth.model.CalorieSlice
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.FusionReport
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.HrZoneBreakdown
import com.fitbridge.opengymhealth.model.LiftProgress
import com.fitbridge.opengymhealth.model.MuscleGroupVolume
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import com.fitbridge.opengymhealth.model.RecoveryCorrelation
import com.fitbridge.opengymhealth.model.SleepRecordSummary
import com.fitbridge.opengymhealth.model.WatchExerciseSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

object FusionEngine {

    private const val ONE_MIN_MS = 60_000L
    private const val FIVE_MIN_MS = 5 * ONE_MIN_MS
    private const val FIFTEEN_MIN_MS = 15 * ONE_MIN_MS
    private const val THIRTY_MIN_MS = 30 * ONE_MIN_MS
    private const val TWENTY_HOURS_MS = 20 * 60 * ONE_MIN_MS
    private const val DEFAULT_WORKOUT_DURATION_MS = 60 * ONE_MIN_MS
    private const val REP_MS = 3_000L
    private const val SET_MIN_MS = 15_000L
    private const val SET_MAX_MS = 120_000L
    private const val WINDOW_MIN_MS = 5_000L
    private const val REST_MIN_MS = 10_000L
    private const val LAST_REST_MS = 5 * ONE_MIN_MS
    private const val SPARSE_GAP_MS = 20_000L
    private const val SLACK_MS = ONE_MIN_MS

    fun fuse(
        openGym: OpenGymDataset,
        healthConnect: HealthConnectSnapshot,
        rangeDays: Int,
        maxHr: Int = 192,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): FusionReport {
        val safeMaxHr = maxHr.coerceIn(130, 225)
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val cutoffDate = today.minusDays((rangeDays - 1).coerceAtLeast(0).toLong())
        val cutoffMs = cutoffDate.atStartOfDay(zoneId).toInstant().toEpochMilli()

        val sortedHr = healthConnect.heartRatePoints.sortedBy { it.timestampMs }
        val rawDaily = healthConnect.dailySummaries.map { d ->
            val estSleepHr = if (d.estimatedSleepHrBpm == null && d.sleep != null) {
                estimateSleepRestingHr(d.sleep.startMs, d.sleep.endMs, sortedHr)
            } else d.estimatedSleepHrBpm
            if (estSleepHr != d.estimatedSleepHrBpm) d.copy(estimatedSleepHrBpm = estSleepHr) else d
        }
        val dailyMap = rawDaily.associateBy { it.dateIso }
        val filteredDaily = rawDaily
            .filter { parseLocalDate(it.dateIso)?.let { d -> !d.isBefore(cutoffDate) } ?: false }
            .sortedByDescending { it.dateIso }

        val filteredWorkouts = openGym.workouts
            .filter { w ->
                val d = parseLocalDate(w.dateIso)
                (d != null && !d.isBefore(cutoffDate)) || w.startMs >= cutoffMs
            }
            .sortedByDescending { it.startMs }

        val matchedWatchIds = HashSet<String>()

        val alignedWorkouts = filteredWorkouts.map { workout ->
            val overlappingWatch = findMatchingWatchSession(workout, healthConnect.watchExercises)
            if (overlappingWatch != null) {
                matchedWatchIds.add(overlappingWatch.id)
            }

            val resolvedEndMs = when {
                workout.endMs > workout.startMs -> workout.endMs
                overlappingWatch != null && overlappingWatch.endMs > workout.startMs -> overlappingWatch.endMs
                else -> workout.startMs + DEFAULT_WORKOUT_DURATION_MS
            }

            val intraPoints = sortedHr.filter { it.timestampMs in workout.startMs..resolvedEndMs }
            val postPoints = sortedHr.filter { it.timestampMs in (resolvedEndMs + 1)..(resolvedEndMs + FIFTEEN_MIN_MS) }

            val avgHr = when {
                intraPoints.isNotEmpty() -> intraPoints.map { it.bpm }.average()
                overlappingWatch?.avgHr != null -> overlappingWatch.avgHr
                else -> null
            }
            val maxSessionHr = when {
                intraPoints.isNotEmpty() -> intraPoints.maxOf { it.bpm }
                overlappingWatch?.maxHr != null -> overlappingWatch.maxHr
                else -> null
            }
            val minSessionHr = intraPoints.minOfOrNull { it.bpm }

            val hrZones = if (intraPoints.size >= 2) {
                computeHrZones(intraPoints, workout.startMs, resolvedEndMs, safeMaxHr)
            } else null

            val hrr1 = computeHrr(intraPoints, postPoints, resolvedEndMs, ONE_MIN_MS)
            val hrr5 = computeHrr(intraPoints, postPoints, resolvedEndMs, FIVE_MIN_MS)

            val preSleep = findPreWorkoutSleep(workout.startMs, healthConnect.sleepSessions)
            val sameDay = dailyMap[workout.dateIso]

            val proratedActive = computeProratedCalories(
                startMs = workout.startMs,
                endMs = resolvedEndMs,
                slices = healthConnect.calorieSlices,
                isActive = true
            )
            val proratedTotal = computeProratedCalories(
                startMs = workout.startMs,
                endMs = resolvedEndMs,
                slices = healthConnect.calorieSlices,
                isActive = false
            )
            val (finalCalories, calSource) = when {
                proratedActive != null -> proratedActive to "手表活动热量"
                overlappingWatch?.activeCalories != null -> overlappingWatch.activeCalories to "手表运动会话"
                proratedTotal != null -> proratedTotal to "手表总热量估算"
                else -> null to ""
            }

            val setTelemetries = alignSetTelemetries(workout, resolvedEndMs, sortedHr)

            AlignedWorkout(
                workout = workout,
                resolvedEndMs = resolvedEndMs,
                avgHr = avgHr,
                maxHr = maxSessionHr,
                minHr = minSessionHr,
                hrSampleCount = intraPoints.size,
                hrCurvePoints = downsample(intraPoints, 20),
                hrZones = hrZones,
                hrr1Min = hrr1,
                hrr5Min = hrr5,
                watchActiveCalories = finalCalories,
                watchCaloriesSource = calSource,
                matchedWatchSession = overlappingWatch,
                preWorkoutSleep = preSleep,
                sameDayRecovery = sameDay,
                setTelemetries = setTelemetries
            )
        }

        val watchOnlyExercises = healthConnect.watchExercises
            .filter { ex ->
                ex.startMs >= cutoffMs &&
                    ex.id !in matchedWatchIds &&
                    !ex.originPackage.startsWith("ch.duartesantos.opengym")
            }
            .sortedByDescending { it.startMs }

        val muscleVolumes = computeMuscleVolumes(alignedWorkouts)
        val liftProgressions = computeLiftProgressions(alignedWorkouts)
        val correlation = computeRecoveryCorrelation(alignedWorkouts, filteredDaily)

        val sleepList = filteredDaily.mapNotNull { it.sleep?.totalMinutes?.toDouble() }
        val rhrList = filteredDaily.mapNotNull { it.restingHrBpm }
        val estRhrList = filteredDaily.mapNotNull { it.estimatedSleepHrBpm }
        val hrvList = filteredDaily.mapNotNull { it.hrvRmssdMs }
        val respList = filteredDaily.mapNotNull { it.respiratoryRateRpm }
        val stepList = filteredDaily.mapNotNull { it.steps?.toDouble() }

        val latestWeight = (healthConnect.bodyWeights + openGym.bodyWeights)
            .maxByOrNull { it.timestampMs }?.weightKg
            ?: filteredDaily.firstNotNullOfOrNull { it.weightKg }

        return FusionReport(
            rangeDays = rangeDays,
            generatedAtMs = nowMs,
            alignedWorkouts = alignedWorkouts,
            watchOnlyExercises = watchOnlyExercises,
            dailySummaries = filteredDaily,
            muscleVolumes = muscleVolumes,
            liftProgressions = liftProgressions,
            correlation = correlation,
            totalWorkouts = alignedWorkouts.size,
            totalWorkingSets = alignedWorkouts.sumOf { it.workout.workingSets },
            totalTonnageKg = alignedWorkouts.sumOf { it.workout.totalVolumeKg },
            avgSleepMinutes = if (sleepList.isNotEmpty()) sleepList.average() else null,
            avgRestingHr = if (rhrList.isNotEmpty()) rhrList.average() else null,
            avgEstimatedSleepHr = if (estRhrList.isNotEmpty()) estRhrList.average() else null,
            avgHrvMs = if (hrvList.isNotEmpty()) hrvList.average() else null,
            avgRespiratoryRateRpm = if (respList.isNotEmpty()) respList.average() else null,
            avgSteps = if (stepList.isNotEmpty()) stepList.average() else null,
            latestWeightKg = latestWeight
        )
    }

    private fun findMatchingWatchSession(
        workout: OpenGymWorkout,
        watchSessions: List<WatchExerciseSummary>
    ): WatchExerciseSummary? {
        val wStart = workout.startMs
        val wEnd = if (workout.endMs > workout.startMs) workout.endMs else workout.startMs + DEFAULT_WORKOUT_DURATION_MS
        val candidates = watchSessions.filter { s ->
            !s.originPackage.startsWith("ch.duartesantos.opengym") &&
                s.endMs >= (wStart - THIRTY_MIN_MS) &&
                s.startMs <= (wEnd + THIRTY_MIN_MS)
        }
        if (candidates.isEmpty()) return null
        return candidates.maxByOrNull { s ->
            val overlap = (minOf(wEnd, s.endMs) - maxOf(wStart, s.startMs)).coerceAtLeast(0L)
            overlap - abs(s.startMs - wStart) / 10L
        }
    }

    private fun findPreWorkoutSleep(
        workoutStartMs: Long,
        sleeps: List<SleepRecordSummary>
    ): SleepRecordSummary? {
        return sleeps
            .filter { it.endMs in (workoutStartMs - TWENTY_HOURS_MS)..workoutStartMs }
            .maxByOrNull { it.totalMinutes }
    }

    private fun computeHrZones(
        points: List<HeartRatePoint>,
        startMs: Long,
        endMs: Long,
        maxHr: Int
    ): HrZoneBreakdown {
        var z1 = 0.0
        var z2 = 0.0
        var z3 = 0.0
        var z4 = 0.0
        var z5 = 0.0

        for (i in points.indices) {
            val current = points[i]
            val nextTs = if (i + 1 < points.size) points[i + 1].timestampMs else endMs
            val spanMin = ((nextTs - current.timestampMs).coerceIn(1_000L, 120_000L)) / 60_000.0
            val ratio = current.bpm.toDouble() / maxHr.toDouble()
            when {
                ratio < 0.60 -> z1 += spanMin
                ratio < 0.70 -> z2 += spanMin
                ratio < 0.80 -> z3 += spanMin
                ratio < 0.90 -> z4 += spanMin
                else -> z5 += spanMin
            }
        }
        return HrZoneBreakdown(z1, z2, z3, z4, z5)
    }

    private fun computeHrr(
        intra: List<HeartRatePoint>,
        post: List<HeartRatePoint>,
        endMs: Long,
        offsetMs: Long
    ): Int? {
        if (intra.isEmpty() || post.isEmpty()) return null
        val tailMax = intra.filter { it.timestampMs >= endMs - 2 * ONE_MIN_MS }.maxOfOrNull { it.bpm }
            ?: intra.last().bpm
        val targetMin = post
            .filter { it.timestampMs in (endMs + offsetMs - 30_000L)..(endMs + offsetMs + 45_000L) }
            .minOfOrNull { it.bpm }
            ?: return null
        val drop = tailMax - targetMin
        return if (drop >= 0) drop else 0
    }

    private fun downsample(points: List<HeartRatePoint>, maxCount: Int): List<HeartRatePoint> {
        if (points.size <= maxCount) return points
        val step = points.size.toDouble() / maxCount.toDouble()
        val out = ArrayList<HeartRatePoint>(maxCount)
        for (i in 0 until maxCount) {
            val idx = (i * step).toInt().coerceIn(0, points.lastIndex)
            out.add(points[idx])
        }
        return out
    }

    private fun computeMuscleVolumes(aligned: List<AlignedWorkout>): List<MuscleGroupVolume> {
        data class Acc(var sets: Int = 0, var vol: Double = 0.0)
        val map = HashMap<String, Acc>()
        for (aw in aligned) {
            for (entry in aw.workout.entries) {
                val workSets = entry.workingSets
                if (workSets.isEmpty()) continue
                val key = entry.bodyPart.ifBlank { "other" }.lowercase()
                val acc = map.getOrPut(key) { Acc() }
                acc.sets += workSets.size
                acc.vol += workSets.sumOf { it.volumeKg }
            }
        }
        return map.entries.map { (bp, acc) ->
            MuscleGroupVolume(
                bodyPart = bp,
                bodyPartZh = ExerciseCatalog.bodyPartZh(bp),
                workingSets = acc.sets,
                totalVolumeKg = acc.vol
            )
        }.sortedByDescending { it.workingSets }
    }

    private fun computeLiftProgressions(aligned: List<AlignedWorkout>): List<LiftProgress> {
        data class LiftObs(val startMs: Long, val topSet: String, val est1Rm: Double, val bp: String)
        val byExercise = HashMap<String, MutableList<LiftObs>>()
        for (aw in aligned) {
            for (entry in aw.workout.entries) {
                val workSets = entry.workingSets.filter { it.weightKg > 0.0 && it.reps > 0 }
                if (workSets.isEmpty()) continue
                val bestSet = workSets.maxByOrNull { it.est1RmKg } ?: continue
                val label = entry.zhName.ifBlank { entry.name }
                val topStr = "${formatWeight(bestSet.weight)}${bestSet.unit}×${bestSet.reps}"
                byExercise.getOrPut(label) { ArrayList() }.add(
                    LiftObs(aw.workout.startMs, topStr, bestSet.est1RmKg, ExerciseCatalog.bodyPartZh(entry.bodyPart))
                )
            }
        }
        return byExercise.entries
            .map { (name, obsList) ->
                val sorted = obsList.sortedBy { it.startMs }
                val latest = sorted.last()
                val first = sorted.first()
                LiftProgress(
                    exerciseName = name,
                    bodyPart = latest.bp,
                    latestTopSet = latest.topSet,
                    latestEst1RmKg = latest.est1Rm,
                    delta1RmKg = latest.est1Rm - first.est1Rm,
                    sessionCount = sorted.size
                )
            }
            .sortedWith(compareByDescending<LiftProgress> { it.sessionCount }.thenByDescending { it.latestEst1RmKg })
            .take(10)
    }

    private fun computeRecoveryCorrelation(
        aligned: List<AlignedWorkout>,
        daily: List<DailyHealthSummary>
    ): RecoveryCorrelation {
        val wellSlept = ArrayList<Double>()
        val shortSleep = ArrayList<Double>()
        val alerts = ArrayList<String>()

        val rhrValues = daily.mapNotNull { it.restingHrBpm }.sorted()
        val medianRhr = if (rhrValues.isNotEmpty()) rhrValues[rhrValues.size / 2] else null
        val respValues = daily.mapNotNull { it.respiratoryRateRpm }.sorted()
        val medianResp = if (respValues.size >= 3) respValues[respValues.size / 2] else null

        for (aw in aligned) {
            val vol = aw.workout.totalVolumeKg
            val sleepMin = aw.preWorkoutSleep?.totalMinutes
            if (sleepMin != null && vol > 0.0) {
                if (sleepMin >= 420) wellSlept.add(vol) else shortSleep.add(vol)
            }
            val dayRhr = aw.sameDayRecovery?.restingHrBpm
            val dayResp = aw.sameDayRecovery?.respiratoryRateRpm
            val highRpe = (aw.workout.avgRpe ?: 0.0) >= 8.5
            if (sleepMin != null && sleepMin < 360) {
                alerts.add("${aw.workout.dateIso}「${aw.workout.name}」前夜睡眠仅 ${(sleepMin / 60.0).round1()} 小时，建议关注恢复")
            }
            if (medianRhr != null && dayRhr != null && dayRhr - medianRhr >= 5.0 && (highRpe || vol > 0)) {
                alerts.add("${aw.workout.dateIso} 静息心率 ${dayRhr.roundToInt()} bpm（高于近期中位 ${medianRhr.roundToInt()} bpm）")
            }
            if (medianResp != null && dayResp != null && dayResp - medianResp >= 2.0) {
                alerts.add("${aw.workout.dateIso} 呼吸频率 ${String.format("%.1f", dayResp)} 次/分（高于近期中位 ${String.format("%.1f", medianResp)} 次/分，建议关注恢复）")
            }
        }

        return RecoveryCorrelation(
            wellSleptAvgVolumeKg = if (wellSlept.isNotEmpty()) wellSlept.average() else null,
            shortSleepAvgVolumeKg = if (shortSleep.isNotEmpty()) shortSleep.average() else null,
            wellSleptCount = wellSlept.size,
            shortSleepCount = shortSleep.size,
            fatigueAlerts = alerts.distinct().take(5)
        )
    }

    internal fun alignSetTelemetries(
        workout: OpenGymWorkout,
        resolvedEndMs: Long,
        sortedHr: List<HeartRatePoint>
    ): List<AlignedSetTelemetry> {
        if (workout.startMs <= 0L || resolvedEndMs <= workout.startMs) return emptyList()

        val sessionSamples = sortedHr.filter {
            it.timestampMs in workout.startMs..(resolvedEndMs + LAST_REST_MS)
        }
        val inSessionPts = sessionSamples.filter { it.timestampMs in workout.startMs..resolvedEndMs }
        val gaps = ArrayList<Long>((inSessionPts.size - 1).coerceAtLeast(0))
        for (i in 1 until inSessionPts.size) {
            gaps.add(inSessionPts[i].timestampMs - inSessionPts[i - 1].timestampMs)
        }
        gaps.sort()
        val isDenseHr = gaps.isNotEmpty() && gaps[gaps.size / 2] <= SPARSE_GAP_MS

        data class TimedItem(
            val entryIndex: Int,
            val setIndex: Int,
            val tickMs: Long,
            val lenMs: Long,
            val set: OpenGymSet
        )

        data class WindowedItem(
            val item: TimedItem,
            val fromMs: Long
        )

        val timedItems = ArrayList<TimedItem>()
        val out = ArrayList<AlignedSetTelemetry>()

        workout.entries.forEachIndexed { ei, entry ->
            entry.sets.forEachIndexed { si, s ->
                val tick = s.completedAtMs
                if (tick != null && tick in (workout.startMs - SLACK_MS)..(resolvedEndMs + SLACK_MS)) {
                    val lenMs = when {
                        s.seconds > 0 -> s.seconds * 1_000L
                        else -> (s.reps * REP_MS).coerceIn(SET_MIN_MS, SET_MAX_MS)
                    }
                    timedItems.add(TimedItem(ei, si, tick, lenMs, s))
                } else if (s.prefilledHrAvg != null || s.prefilledRestHrAvg != null) {
                    out.add(
                        AlignedSetTelemetry(
                            entryIndex = ei,
                            setIndex = si,
                            completedAtMs = tick,
                            avgHr = s.prefilledHrAvg,
                            maxHr = s.prefilledHrMax,
                            restAvgHr = s.prefilledRestHrAvg,
                            source = "opengym"
                        )
                    )
                }
            }
        }

        val orderedTimed = timedItems.sortedWith(
            compareBy<TimedItem> { it.tickMs }
                .thenBy { it.entryIndex }
                .thenBy { it.setIndex }
        )
        var prevTick = workout.startMs
        val windows = orderedTimed.map { item ->
            val fromMs = maxOf(prevTick, item.tickMs - item.lenMs)
            prevTick = maxOf(prevTick, item.tickMs)
            WindowedItem(item, fromMs)
        }

        windows.forEachIndexed { idx, w ->
            val useInclusiveLeft = idx == 0 || w.fromMs == workout.startMs
            val workPts = if (isDenseHr && (w.item.tickMs - w.fromMs) >= WINDOW_MIN_MS) {
                sessionSamples.filter { p ->
                    val afterStart = if (useInclusiveLeft) p.timestampMs >= w.fromMs else p.timestampMs > w.fromMs
                    afterStart && p.timestampMs <= w.item.tickMs
                }
            } else {
                emptyList()
            }

            val hcAvg = if (workPts.isNotEmpty()) workPts.map { it.bpm }.average().roundToInt() else null
            val hcMax = workPts.maxOfOrNull { it.bpm }
            val avgHr = hcAvg ?: w.item.set.prefilledHrAvg
            val maxHr = hcMax ?: w.item.set.prefilledHrMax
            val source = when {
                hcAvg != null -> "hc_1hz"
                w.item.set.prefilledHrAvg != null -> "opengym"
                else -> ""
            }

            val next = windows.getOrNull(idx + 1)
            val restTo = next?.fromMs ?: minOf(w.item.tickMs + LAST_REST_MS, maxOf(resolvedEndMs, w.item.tickMs))
            var restSec: Int? = null
            var restAvg: Int? = null
            var restMin: Int? = null
            var hrDrop: Int? = null
            if (restTo - w.item.tickMs >= REST_MIN_MS) {
                restSec = ((restTo - w.item.tickMs) / 1_000L).toInt()
                val restPts = if (isDenseHr) {
                    sessionSamples.filter { p -> p.timestampMs > w.item.tickMs && p.timestampMs <= restTo }
                } else {
                    emptyList()
                }
                val hcRestAvg = if (restPts.isNotEmpty()) restPts.map { it.bpm }.average().roundToInt() else null
                restMin = restPts.minOfOrNull { it.bpm }
                restAvg = hcRestAvg ?: w.item.set.prefilledRestHrAvg
                hrDrop = maxHr?.let { mx -> restMin?.let { mn -> (mx - mn).coerceAtLeast(0) } }
            } else if (w.item.set.prefilledRestHrAvg != null) {
                restAvg = w.item.set.prefilledRestHrAvg
            }

            out.add(
                AlignedSetTelemetry(
                    entryIndex = w.item.entryIndex,
                    setIndex = w.item.setIndex,
                    completedAtMs = w.item.tickMs,
                    estimatedStartMs = w.fromMs,
                    avgHr = avgHr,
                    maxHr = maxHr,
                    restSeconds = restSec,
                    restAvgHr = restAvg,
                    restMinHr = restMin,
                    hrDropBpm = hrDrop,
                    source = source
                )
            )
        }

        return out.sortedWith(compareBy<AlignedSetTelemetry> { it.entryIndex }.thenBy { it.setIndex })
    }

    internal fun computeProratedCalories(
        startMs: Long,
        endMs: Long,
        slices: List<CalorieSlice>,
        isActive: Boolean
    ): Double? {
        if (endMs <= startMs || slices.isEmpty()) return null
        val byOrigin = slices
            .asSequence()
            .filter { s ->
                s.isActive == isActive &&
                    !s.originPackage.startsWith("ch.duartesantos.opengym") &&
                    s.endMs > s.startMs &&
                    s.kcal > 0.0 &&
                    minOf(endMs, s.endMs) > maxOf(startMs, s.startMs)
            }
            .groupBy { it.originPackage.ifBlank { "default" } }

        if (byOrigin.isEmpty()) return null

        var bestOriginTotal: Double? = null
        for ((_, originSlices) in byOrigin) {
            val ordered = originSlices.sortedWith(
                compareBy<CalorieSlice> { it.endMs - it.startMs }.thenBy { it.startMs }
            )
            var covered = mutableListOf<Pair<Long, Long>>()
            var originTotal = 0.0

            for (s in ordered) {
                val clipStart = maxOf(startMs, s.startMs)
                val clipEnd = minOf(endMs, s.endMs)
                if (clipEnd <= clipStart) continue

                var uncoveredMs = 0L
                var cursor = clipStart
                for ((cStart, cEnd) in covered) {
                    if (cEnd <= cursor) continue
                    if (cStart >= clipEnd) break
                    if (cStart > cursor) {
                        uncoveredMs += cStart - cursor
                    }
                    cursor = maxOf(cursor, cEnd)
                }
                if (cursor < clipEnd) {
                    uncoveredMs += clipEnd - cursor
                }

                if (uncoveredMs > 0L) {
                    val ratio = (uncoveredMs.toDouble() / (s.endMs - s.startMs).toDouble()).coerceIn(0.0, 1.0)
                    originTotal += s.kcal * ratio

                    val merged = ArrayList<Pair<Long, Long>>(covered.size + 1)
                    var newStart = clipStart
                    var newEnd = clipEnd
                    var inserted = false
                    for ((cStart, cEnd) in covered) {
                        when {
                            cEnd < newStart -> merged.add(cStart to cEnd)
                            cStart > newEnd -> {
                                if (!inserted) {
                                    merged.add(newStart to newEnd)
                                    inserted = true
                                }
                                merged.add(cStart to cEnd)
                            }
                            else -> {
                                newStart = minOf(newStart, cStart)
                                newEnd = maxOf(newEnd, cEnd)
                            }
                        }
                    }
                    if (!inserted) merged.add(newStart to newEnd)
                    covered = merged
                }
            }

            if (bestOriginTotal == null || originTotal > bestOriginTotal) {
                bestOriginTotal = originTotal
            }
        }

        return bestOriginTotal?.takeIf { it > 1.0 }
    }

    internal fun estimateSleepRestingHr(
        sleepStartMs: Long,
        sleepEndMs: Long,
        sortedHr: List<HeartRatePoint>
    ): Double? {
        if (sleepEndMs <= sleepStartMs) return null
        val bpms = sortedHr
            .filter { it.timestampMs in sleepStartMs..sleepEndMs }
            .map { it.bpm }
            .sorted()
        if (bpms.size < 20) return null
        val p10Idx = ((bpms.size - 1) * 0.10).toInt().coerceIn(0, bpms.lastIndex)
        return bpms[p10Idx].toDouble()
    }

    private fun parseLocalDate(s: String): LocalDate? = runCatching { LocalDate.parse(s) }.getOrNull()

    private fun Double.round1(): Double = (this * 10.0).roundToInt() / 10.0

    private fun formatWeight(w: Double): String =
        if (w % 1.0 == 0.0) w.toInt().toString() else String.format("%.1f", w)
}
