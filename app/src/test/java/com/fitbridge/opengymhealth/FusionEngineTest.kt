package com.fitbridge.opengymhealth

import com.fitbridge.opengymhealth.androiddata.HealthConnectRepository
import com.fitbridge.opengymhealth.data.FusionEngine
import com.fitbridge.opengymhealth.model.CalorieSlice
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.OpenGymExerciseEntry
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import com.fitbridge.opengymhealth.model.SleepRecordSummary
import com.fitbridge.opengymhealth.model.WatchExerciseSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FusionEngineTest {

    @Test
    fun fuse_alignsHeartRateZonesHrrSleepAndFiltersOpenGymDuplicates() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 14)
        val nowMs = day.plusDays(1).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()

        val wStart = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val wEnd = wStart + 60 * 60_000L

        val ogWorkout = OpenGymWorkout(
            id = "og1",
            dateIso = day.toString(),
            startMs = wStart,
            endMs = wEnd,
            name = "Push Day",
            entries = listOf(
                OpenGymExerciseEntry(
                    exerciseId = "0025",
                    name = "Barbell Bench Press",
                    zhName = "杠铃卧推",
                    bodyPart = "chest",
                    targetMuscle = "pectorals",
                    sets = listOf(OpenGymSet(80.0, 8, rpe = 9.0))
                )
            ),
            totalVolumeKg = 640.0,
            workingSets = 1,
            warmupSets = 0,
            avgRpe = 9.0,
            avgRir = null,
            failureSets = 0
        )

        // Intra-workout HR samples (135 bpm ~70% of 190 -> Z3) + post-workout HRR1 drop to 105
        val hrPoints = listOf(
            HeartRatePoint(wStart + 5 * 60_000L, 128),
            HeartRatePoint(wStart + 30 * 60_000L, 140),
            HeartRatePoint(wEnd - 30_000L, 150),
            HeartRatePoint(wEnd + 60_000L, 115) // HRR1 = 150 - 115 = 35
        )

        val sleep = SleepRecordSummary(
            startMs = day.atTime(1, 0).atZone(zone).toInstant().toEpochMilli(),
            endMs = day.atTime(6, 30).atZone(zone).toInstant().toEpochMilli(),
            dateIso = day.toString(),
            totalMinutes = 330, // < 6h triggers fatigue alert
            deepMinutes = 60,
            remMinutes = 70,
            lightMinutes = 190,
            awakeMinutes = 10,
            originPackage = "com.heytap.health"
        )

        val watchSessions = listOf(
            // Matching watch strength session
            WatchExerciseSummary(
                id = "oppo_w1",
                title = "力量训练",
                exerciseType = 79,
                exerciseTypeLabel = "力量训练",
                startMs = wStart + 60_000L,
                endMs = wEnd,
                originPackage = "com.heytap.health",
                activeCalories = 320.0
            ),
            // Duplicate written by openGym itself -> must be filtered from watchOnlyExercises
            WatchExerciseSummary(
                id = "og_dup",
                title = "Push Day",
                exerciseType = 79,
                exerciseTypeLabel = "力量训练",
                startMs = wStart,
                endMs = wEnd,
                originPackage = "ch.duartesantos.opengym"
            ),
            // Watch-only run on the same morning
            WatchExerciseSummary(
                id = "oppo_run",
                title = "户外跑步",
                exerciseType = 56,
                exerciseTypeLabel = "跑步",
                startMs = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli(),
                endMs = day.atTime(8, 30).atZone(zone).toInstant().toEpochMilli(),
                originPackage = "com.heytap.health",
                activeCalories = 280.0
            )
        )

        val hc = HealthConnectSnapshot(
            fetchedAtMs = nowMs,
            rangeDays = 7,
            heartRatePoints = hrPoints,
            sleepSessions = listOf(sleep),
            dailySummaries = listOf(DailyHealthSummary(dateIso = day.toString(), restingHrBpm = 62.0, sleep = sleep)),
            watchExercises = watchSessions
        )
        val og = OpenGymDataset(workouts = listOf(ogWorkout))

        val report = FusionEngine.fuse(og, hc, rangeDays = 7, maxHr = 190, nowMs = nowMs, zoneId = zone)
        assertEquals(1, report.alignedWorkouts.size)
        val aw = report.alignedWorkouts.first()
        assertNotNull(aw.avgHr)
        assertEquals(150, aw.maxHr)
        assertEquals(35, aw.hrr1Min)
        assertEquals(320.0, aw.watchActiveCalories!!, 0.01)
        assertEquals(330, aw.preWorkoutSleep?.totalMinutes)
        assertEquals(1, report.watchOnlyExercises.size)
        assertEquals("oppo_run", report.watchOnlyExercises.first().id)
        assertTrue(report.correlation.fatigueAlerts.isNotEmpty())
    }

    @Test
    fun fuse_proratesCrossHourCaloriesWithoutExerciseSessionAndEstimatesSleepHr() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 16)
        val nowMs = day.plusDays(1).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()

        // Workout 20:30 ~ 21:30 (half in 20:00-21:00 bucket, half in 21:00-22:00 bucket)
        val wStart = day.atTime(20, 30).atZone(zone).toInstant().toEpochMilli()
        val wEnd = day.atTime(21, 30).atZone(zone).toInstant().toEpochMilli()

        val ogWorkout = OpenGymWorkout(
            id = "og_leg",
            dateIso = day.toString(),
            startMs = wStart,
            endMs = wEnd,
            name = "Leg Day",
            entries = listOf(
                OpenGymExerciseEntry("0043", "Barbell Full Squat", "杠铃全蹲", "upper legs", "quads", sets = listOf(OpenGymSet(60.0, 8, rir = 2.0)))
            ),
            totalVolumeKg = 480.0,
            workingSets = 1,
            warmupSets = 0,
            avgRpe = null,
            avgRir = 2.0,
            failureSets = 0
        )

        val h20Start = day.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val h21Start = day.atTime(21, 0).atZone(zone).toInstant().toEpochMilli()
        val h22Start = day.atTime(22, 0).atZone(zone).toInstant().toEpochMilli()

        val slices = listOf(
            CalorieSlice(h20Start, h21Start, 200.0, isActive = true, originPackage = "com.heytap.health"),
            CalorieSlice(h21Start, h22Start, 300.0, isActive = true, originPackage = "com.heytap.health")
        )

        val sleepStart = day.atTime(1, 0).atZone(zone).toInstant().toEpochMilli()
        val sleepEnd = day.atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val sleep = SleepRecordSummary(
            startMs = sleepStart,
            endMs = sleepEnd,
            dateIso = day.toString(),
            totalMinutes = 400,
            deepMinutes = 80,
            remMinutes = 100,
            lightMinutes = 220,
            awakeMinutes = 20,
            originPackage = "com.heytap.health",
            inBedMinutes = 420
        )
        // 25 overnight HR points ranging 52..76
        val sleepHrs = (0 until 25).map { idx ->
            HeartRatePoint(sleepStart + idx * 10 * 60_000L, 52 + idx)
        }

        val hc = HealthConnectSnapshot(
            fetchedAtMs = nowMs,
            rangeDays = 7,
            heartRatePoints = sleepHrs,
            sleepSessions = listOf(sleep),
            dailySummaries = listOf(DailyHealthSummary(dateIso = day.toString(), sleep = sleep)),
            watchExercises = emptyList(), // No ExerciseSessionRecord!
            calorieSlices = slices
        )

        val report = FusionEngine.fuse(OpenGymDataset(workouts = listOf(ogWorkout)), hc, rangeDays = 7, nowMs = nowMs, zoneId = zone)
        val aw = report.alignedWorkouts.first()
        // 0.5 * 200 + 0.5 * 300 = 250 kcal
        assertEquals(250.0, aw.watchActiveCalories!!, 0.5)
        assertEquals("手表活动热量", aw.watchCaloriesSource)
        assertEquals(null, report.avgRestingHr)
        assertNotNull(report.avgEstimatedSleepHr)
        assertTrue(report.avgEstimatedSleepHr!! in 53.0..56.0)
    }

    @Test
    fun mergeDailySleepSessions_mergesOvernightSplitAndIgnoresShortAfternoonNap() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 16)
        val s1 = SleepRecordSummary(
            startMs = day.atTime(0, 30).atZone(zone).toInstant().toEpochMilli(),
            endMs = day.atTime(4, 30).atZone(zone).toInstant().toEpochMilli(),
            dateIso = day.toString(),
            totalMinutes = 230,
            deepMinutes = 60,
            remMinutes = 50,
            lightMinutes = 120,
            awakeMinutes = 10,
            originPackage = "com.heytap.health",
            inBedMinutes = 240
        )
        val s2 = SleepRecordSummary(
            startMs = day.atTime(5, 0).atZone(zone).toInstant().toEpochMilli(),
            endMs = day.atTime(8, 30).atZone(zone).toInstant().toEpochMilli(),
            dateIso = day.toString(),
            totalMinutes = 200,
            deepMinutes = 30,
            remMinutes = 60,
            lightMinutes = 110,
            awakeMinutes = 10,
            originPackage = "com.heytap.health",
            inBedMinutes = 210
        )
        val nap = SleepRecordSummary(
            startMs = day.atTime(13, 30).atZone(zone).toInstant().toEpochMilli(),
            endMs = day.atTime(14, 15).atZone(zone).toInstant().toEpochMilli(),
            dateIso = day.toString(),
            totalMinutes = 45,
            deepMinutes = 10,
            remMinutes = 5,
            lightMinutes = 30,
            awakeMinutes = 0,
            originPackage = "com.heytap.health",
            inBedMinutes = 45
        )
        val merged = HealthConnectRepository(android.app.Application()).mergeDailySleepSessions(listOf(s1, s2, nap), zone)
        assertEquals(1, merged.size)
        assertEquals(430, merged.first().totalMinutes)
        assertEquals(2, merged.first().segmentCount)
    }

    @Test
    fun computeProratedCalories_deduplicatesOverlappingSummaryAndPerMinuteSlices() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 15)
        val h20 = day.atTime(20, 0).atZone(zone).toInstant().toEpochMilli()
        val h21 = day.atTime(21, 0).atZone(zone).toInstant().toEpochMilli()

        val perMinSlices = (0 until 60).map { m ->
            val s = h20 + m * 60_000L
            CalorieSlice(s, s + 60_000L, 5.0, isActive = false, originPackage = "com.heytap.health")
        }
        val summarySlice = CalorieSlice(h20, h21, 305.0, isActive = false, originPackage = "com.heytap.health")
        val openGymSlice = CalorieSlice(h20, h21, 363.0, isActive = true, originPackage = "ch.duartesantos.opengym")

        val allSlices = perMinSlices + summarySlice + openGymSlice
        val totalDedup = FusionEngine.computeProratedCalories(h20, h21, allSlices, isActive = false)
        val openGymFiltered = FusionEngine.computeProratedCalories(h20, h21, allSlices, isActive = true)
        assertEquals(300.0, totalDedup!!, 0.5)
        assertEquals(null, openGymFiltered)

        // Partial gap: 30 per-minute slices cover 20:00-20:30 (150 kcal), summary covers 20:00-21:00 (300 kcal -> 150 kcal uncovered)
        val gapSlices = perMinSlices.take(30) + summarySlice.copy(kcal = 300.0)
        val gapTotal = FusionEngine.computeProratedCalories(h20, h21, gapSlices, isActive = false)
        assertEquals(300.0, gapTotal!!, 0.5)
    }

    @Test
    fun alignSetTelemetries_slices1HzHrPerSetComputesRestDropAndSkipsBursts() {
        val zone = ZoneId.of("Asia/Shanghai")
        val day = LocalDate.of(2026, 12, 17)
        val wStart = day.atTime(18, 0).atZone(zone).toInstant().toEpochMilli()
        val wEnd = wStart + 10 * 60_000L

        val s1At = wStart + 60_000L      // effort: [36s, 60s]
        val s2At = wStart + 210_000L     // effort: [186s, 210s], rest after s1: 126s
        val s3At = wStart + 360_000L     // effort: [336s, 360s], rest after s2: 126s
        val burstAt = wStart + 362_000L  // only 2s after s3 (< WINDOW_MIN_MS 5s)

        val workout = OpenGymWorkout(
            id = "w_1hz",
            dateIso = day.toString(),
            startMs = wStart,
            endMs = wEnd,
            name = "Squat Session",
            entries = listOf(
                OpenGymExerciseEntry(
                    exerciseId = "0043",
                    name = "Barbell Full Squat",
                    zhName = "杠铃全蹲",
                    bodyPart = "upper legs",
                    targetMuscle = "quads",
                    sets = listOf(
                        OpenGymSet(60.0, 8, completedAtMs = s1At),
                        OpenGymSet(60.0, 8, completedAtMs = s2At),
                        OpenGymSet(60.0, 8, completedAtMs = s3At),
                        OpenGymSet(60.0, 8, completedAtMs = burstAt)
                    )
                )
            ),
            totalVolumeKg = 1920.0,
            workingSets = 4,
            warmupSets = 0,
            avgRpe = null,
            avgRir = null,
            failureSets = 0
        )

        val dense1Hz = (0..600).map { sec ->
            val ts = wStart + sec * 1_000L
            val bpm = when (sec) {
                in 37..55 -> 140
                in 56..60 -> 152
                in 61..186 -> 105
                in 187..210 -> 144
                in 211..336 -> 108
                in 337..360 -> 148
                else -> 115
            }
            HeartRatePoint(ts, bpm)
        }

        val aligned = FusionEngine.alignSetTelemetries(workout, wEnd, dense1Hz)
        assertEquals(4, aligned.size)

        val t0 = aligned[0]
        assertEquals("hc_1hz", t0.source)
        assertEquals(152, t0.maxHr)
        assertTrue(t0.avgHr != null && t0.avgHr!! in 140..150)
        assertEquals(126, t0.restSeconds)
        assertEquals(105, t0.restMinHr)
        assertEquals(47, t0.hrDropBpm)

        val t1 = aligned[1]
        assertEquals(144, t1.avgHr)
        assertEquals(126, t1.restSeconds)
        assertEquals(108, t1.restMinHr)

        val tBurst = aligned[3]
        assertEquals(null, tBurst.avgHr)

        // Sparse HR (>20s gap): must NOT fabricate per-set HR from sparse points; keep prefilled HR only
        val sparseHr = (0..20).map { idx -> HeartRatePoint(wStart + idx * 30_000L, 120) }
        val workoutWithPrefill = workout.copy(
            entries = listOf(
                workout.entries.first().copy(
                    sets = listOf(
                        OpenGymSet(60.0, 8, completedAtMs = s1At, prefilledHrAvg = 130, prefilledHrMax = 145),
                        OpenGymSet(60.0, 8, completedAtMs = s2At)
                    )
                )
            )
        )
        val sparseAligned = FusionEngine.alignSetTelemetries(workoutWithPrefill, wEnd, sparseHr)
        assertEquals("opengym", sparseAligned[0].source)
        assertEquals(130, sparseAligned[0].avgHr)
        assertEquals(145, sparseAligned[0].maxHr)
        assertEquals(null, sparseAligned[1].avgHr)
    }
}
