package com.fitbridge.opengymhealth.data

import com.fitbridge.opengymhealth.model.BodyWeightEntry
import com.fitbridge.opengymhealth.model.DailyHealthSummary
import com.fitbridge.opengymhealth.model.HealthConnectSnapshot
import com.fitbridge.opengymhealth.model.HeartRatePoint
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.OpenGymExerciseEntry
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import com.fitbridge.opengymhealth.model.SleepRecordSummary
import com.fitbridge.opengymhealth.model.WatchExerciseSummary
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.sin

object DemoDataFactory {

    fun createDemoPair(nowMs: Long = System.currentTimeMillis()): Pair<OpenGymDataset, HealthConnectSnapshot> {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)

        val workouts = ArrayList<OpenGymWorkout>()
        val hrPoints = ArrayList<HeartRatePoint>()
        val sleeps = ArrayList<SleepRecordSummary>()
        val dailies = ArrayList<DailyHealthSummary>()
        val watchSessions = ArrayList<WatchExerciseSummary>()
        val weights = ArrayList<BodyWeightEntry>()

        for (daysAgo in 0..13) {
            val date = today.minusDays(daysAgo.toLong())
            val dateIso = date.toString()

            // Sleep ending morning of `date`
            val sleepEnd = date.atTime(7, 15).atZone(zone).toInstant().toEpochMilli()
            val totalSleepMin = when (daysAgo % 4) {
                1 -> 335 // 5.6h short sleep
                2 -> 455 // 7.6h
                3 -> 430 // 7.2h
                else -> 465 // 7.8h
            }
            val sleepStart = sleepEnd - totalSleepMin * 60_000L
            val sleepRecord = SleepRecordSummary(
                startMs = sleepStart,
                endMs = sleepEnd,
                dateIso = dateIso,
                totalMinutes = totalSleepMin,
                deepMinutes = (totalSleepMin * 0.21).toInt(),
                remMinutes = (totalSleepMin * 0.23).toInt(),
                lightMinutes = (totalSleepMin * 0.51).toInt(),
                awakeMinutes = (totalSleepMin * 0.05).toInt(),
                originPackage = "com.heytap.health"
            )
            sleeps.add(sleepRecord)

            val rhr = if (daysAgo == 1) 63.0 else 56.0 + (daysAgo % 3)
            val hrv = if (daysAgo == 1) 42.0 else 58.0 + (daysAgo % 4) * 3.0
            val wKg = 74.6 - (13 - daysAgo) * 0.04
            weights.add(BodyWeightEntry(dateIso, date.atTime(7, 30).atZone(zone).toInstant().toEpochMilli(), wKg, "OPPO 健康"))

            val steps = 7600L + (daysAgo % 5) * 1450L
            val activeCal = if (daysAgo % 2 == 0) 560.0 else 310.0

            dailies.add(
                DailyHealthSummary(
                    dateIso = dateIso,
                    steps = steps,
                    activeCalories = activeCal,
                    totalCalories = activeCal + 1720.0,
                    restingHrBpm = rhr,
                    hrvRmssdMs = hrv,
                    spo2Pct = 98.0,
                    weightKg = wKg,
                    bodyFatPct = 15.8,
                    sleep = sleepRecord
                )
            )

            // Strength workouts on daysAgo = 1, 3, 5, 8, 10, 12
            if (daysAgo in listOf(1, 3, 5, 8, 10, 12)) {
                val wStart = date.atTime(18, 30).atZone(zone).toInstant().toEpochMilli()
                val wEnd = wStart + 64 * 60_000L
                val isPush = daysAgo in listOf(1, 8)
                val isPull = daysAgo in listOf(3, 10)
                val wName = when {
                    isPush -> "推胸肩三头 (Push)"
                    isPull -> "拉背二头 (Pull)"
                    else -> "下肢深蹲日 (Legs)"
                }
                val entries = when {
                    isPush -> listOf(
                        OpenGymExerciseEntry(
                            "0025", "Barbell Bench Press", "杠铃卧推", "chest", "pectorals",
                            sets = listOf(
                                OpenGymSet(50.0, 10, isWarmup = true),
                                OpenGymSet(82.5, 6, rpe = 8.5),
                                OpenGymSet(82.5, 6, rpe = 9.0),
                                OpenGymSet(80.0, 7, isFailure = true, rpe = 9.5)
                            )
                        ),
                        OpenGymExerciseEntry(
                            "0404", "Dumbbell Shoulder Press", "哑铃推举", "shoulders", "delts",
                            sets = listOf(
                                OpenGymSet(22.0, 10, rpe = 8.0),
                                OpenGymSet(22.0, 9, rpe = 8.5),
                                OpenGymSet(22.0, 8, rpe = 9.0)
                            )
                        )
                    )
                    isPull -> listOf(
                        OpenGymExerciseEntry(
                            "0652", "Pull-up", "引体向上", "back", "lats",
                            sets = listOf(
                                OpenGymSet(75.0, 8, rpe = 8.0),
                                OpenGymSet(75.0, 8, rpe = 8.5),
                                OpenGymSet(75.0, 7, isFailure = true, rpe = 9.5)
                            )
                        ),
                        OpenGymExerciseEntry(
                            "0027", "Barbell Bent Over Row", "杠铃划船", "back", "upper back",
                            sets = listOf(
                                OpenGymSet(70.0, 8, rpe = 8.0),
                                OpenGymSet(70.0, 8, rpe = 8.5),
                                OpenGymSet(70.0, 8, rpe = 9.0)
                            )
                        )
                    )
                    else -> listOf(
                        OpenGymExerciseEntry(
                            "0043", "Barbell Full Squat", "杠铃全蹲", "upper legs", "quads",
                            sets = listOf(
                                OpenGymSet(60.0, 8, isWarmup = true),
                                OpenGymSet(105.0, 5, rpe = 8.5),
                                OpenGymSet(105.0, 5, rpe = 9.0),
                                OpenGymSet(105.0, 5, rpe = 9.0)
                            )
                        ),
                        OpenGymExerciseEntry(
                            "0085", "Romanian Deadlift", "罗马尼亚硬拉", "upper legs", "hamstrings",
                            sets = listOf(
                                OpenGymSet(90.0, 8, rpe = 8.0),
                                OpenGymSet(90.0, 8, rpe = 8.5),
                                OpenGymSet(90.0, 8, rpe = 9.0)
                            )
                        )
                    )
                }

                val workSets = entries.flatMap { it.workingSets }
                val warmCount = entries.sumOf { e -> e.sets.count { it.isWarmup } }
                workouts.add(
                    OpenGymWorkout(
                        id = "demo_$daysAgo",
                        dateIso = dateIso,
                        startMs = wStart,
                        endMs = wEnd,
                        name = wName,
                        note = if (daysAgo == 1) "前晚睡得少，最后一组略感力竭" else "状态稳步上升",
                        entries = entries,
                        totalVolumeKg = workSets.sumOf { it.volumeKg },
                        workingSets = workSets.size,
                        warmupSets = warmCount,
                        avgRpe = workSets.mapNotNull { it.rpe }.average(),
                        avgRir = null,
                        failureSets = workSets.count { it.isFailure }
                    )
                )

                // Generate realistic intra-workout + 6-min post-workout HR curve
                for (m in 0..70) {
                    val ts = wStart + m * 60_000L
                    val bpm = when {
                        m <= 64 -> (126 + 24 * sin(m * 0.45) + (if (daysAgo == 1) 6 else 0)).toInt().coerceIn(95, 174)
                        else -> (145 - (m - 64) * 7).coerceAtLeast(88)
                    }
                    hrPoints.add(HeartRatePoint(ts, bpm))
                }

                watchSessions.add(
                    WatchExerciseSummary(
                        id = "oppo_strength_$daysAgo",
                        title = "力量训练 (OPPO Watch S)",
                        exerciseType = 79,
                        exerciseTypeLabel = "力量训练",
                        startMs = wStart,
                        endMs = wEnd,
                        originPackage = "com.heytap.health",
                        activeCalories = if (isPush) 345.0 else 390.0,
                        avgHr = if (daysAgo == 1) 136.0 else 129.0,
                        maxHr = if (daysAgo == 1) 168 else 159
                    )
                )
            }

            // Watch-only outdoor run on daysAgo = 2, 7
            if (daysAgo in listOf(2, 7)) {
                val rStart = date.atTime(19, 10).atZone(zone).toInstant().toEpochMilli()
                val rEnd = rStart + 34 * 60_000L
                watchSessions.add(
                    WatchExerciseSummary(
                        id = "oppo_run_$daysAgo",
                        title = "户外慢跑 5km",
                        exerciseType = 56,
                        exerciseTypeLabel = "跑步",
                        startMs = rStart,
                        endMs = rEnd,
                        originPackage = "com.heytap.health",
                        activeCalories = 365.0,
                        avgHr = 152.0,
                        maxHr = 169
                    )
                )
            }
        }

        val og = OpenGymDataset(
            unit = "kg",
            workouts = workouts.sortedByDescending { it.startMs },
            bodyWeights = weights,
            sourceLabel = "内置示例数据（14天力量+OPPO手表模拟）",
            loadedAtMs = nowMs
        )
        val hc = HealthConnectSnapshot(
            fetchedAtMs = nowMs,
            rangeDays = 14,
            heartRatePoints = hrPoints.sortedBy { it.timestampMs },
            sleepSessions = sleeps,
            dailySummaries = dailies,
            watchExercises = watchSessions,
            bodyWeights = weights,
            originCounts = mapOf("com.heytap.health" to 42),
            grantedPermissionNames = setOf("DEMO_MODE")
        )
        return og to hc
    }
}
