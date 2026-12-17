package com.fitbridge.opengymhealth.data

import com.fitbridge.opengymhealth.model.BodyWeightEntry
import com.fitbridge.opengymhealth.model.ExerciseInfo
import com.fitbridge.opengymhealth.model.OpenGymDataset
import com.fitbridge.opengymhealth.model.OpenGymExerciseEntry
import com.fitbridge.opengymhealth.model.OpenGymSet
import com.fitbridge.opengymhealth.model.OpenGymWorkout
import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.ZipInputStream

object OpenGymParser {

    private val CSV_STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun parseAuto(
        fileName: String,
        inputStream: InputStream,
        catalog: ExerciseCatalog,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): OpenGymDataset {
        val lower = fileName.lowercase()
        return when {
            lower.endsWith(".zip") -> parseZip(inputStream, catalog, fileName, zoneId)
            lower.endsWith(".csv") -> {
                val text = inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                parseCsv(text, catalog, fileName, zoneId)
            }
            else -> {
                val text = inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
                parseJson(text, catalog, fileName, zoneId)
            }
        }
    }

    fun parseZip(
        inputStream: InputStream,
        catalog: ExerciseCatalog,
        sourceLabel: String = "opengym-backup.zip",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): OpenGymDataset {
        ZipInputStream(inputStream).use { zis ->
            var fallbackJson: String? = null
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.lowercase()
                    if (name == "opengym-backup.json" || name.endsWith("/opengym-backup.json")) {
                        val content = zis.readBytes().toString(StandardCharsets.UTF_8)
                        return parseJson(content, catalog, sourceLabel, zoneId)
                    } else if (name.endsWith(".json") && fallbackJson == null) {
                        fallbackJson = zis.readBytes().toString(StandardCharsets.UTF_8)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
            if (fallbackJson != null) {
                return parseJson(fallbackJson, catalog, sourceLabel, zoneId)
            }
        }
        throw IllegalArgumentException("ZIP 备份包中未找到 opengym-backup.json")
    }

    fun parseJson(
        jsonString: String,
        catalog: ExerciseCatalog,
        sourceLabel: String = "opengym-backup.json",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): OpenGymDataset {
        val cleaned = jsonString.removePrefix("\uFEFF").trim()
        val root = JSONObject(cleaned)
        val unit = if (root.optString("unit", "kg").equals("lb", ignoreCase = true)) "lb" else "kg"

        val customExercises = HashMap<String, ExerciseInfo>()
        val customArr = root.optJSONArray("customEx") ?: JSONArray()
        for (i in 0 until customArr.length()) {
            val obj = customArr.optJSONObject(i) ?: continue
            val id = obj.optString("id", "").trim()
            if (id.isEmpty()) continue
            val name = obj.optString("n", id).trim()
            val bp = obj.optString("bp", "").trim()
            val tg = obj.optString("tg", "").trim()
            customExercises[id] = ExerciseInfo(
                id = id,
                enName = name,
                zhName = name,
                bodyPart = bp,
                targetMuscle = tg
            )
        }

        val workouts = ArrayList<OpenGymWorkout>()
        val workoutsArr = root.optJSONArray("workouts") ?: JSONArray()
        for (i in 0 until workoutsArr.length()) {
            val wObj = workoutsArr.optJSONObject(i) ?: continue
            val entriesArr = wObj.optJSONArray("entries") ?: continue
            val startRaw = wObj.optLong("start", 0L)
            val endRaw = wObj.optLong("end", 0L)
            val dateRaw = wObj.optString("d", "").trim()

            val startMs = when {
                startRaw > 0L -> startRaw
                dateRaw.isNotEmpty() -> parseDateStartMs(dateRaw, zoneId)
                else -> continue
            }
            val dateIso = dateRaw.ifEmpty {
                Instant.ofEpochMilli(startMs).atZone(zoneId).toLocalDate().toString()
            }
            val id = wObj.optString("id", "").ifBlank { "w_${startMs}_$i" }
            val name = wObj.optString("name", "").ifBlank { "力量训练" }
            val note = wObj.optString("note", "")

            val entries = ArrayList<OpenGymExerciseEntry>()
            for (j in 0 until entriesArr.length()) {
                val eObj = entriesArr.optJSONObject(j) ?: continue
                val exId = eObj.optString("id", "").trim()
                if (exId.isEmpty()) continue
                val setsArr = eObj.optJSONArray("sets") ?: continue

                val info = catalog.resolve(exId, customExercises)
                val parsedSets = ArrayList<OpenGymSet>()
                for (k in 0 until setsArr.length()) {
                    val sObj = setsArr.optJSONObject(k) ?: continue
                    parsedSets.addAll(parseJsonSet(sObj, unit))
                }
                if (parsedSets.isEmpty()) continue
                entries.add(
                    OpenGymExerciseEntry(
                        exerciseId = exId,
                        name = info.enName,
                        zhName = info.zhName,
                        bodyPart = info.bodyPart,
                        targetMuscle = info.targetMuscle,
                        supersetGroup = eObj.optString("sg", ""),
                        note = eObj.optString("note", ""),
                        sets = parsedSets
                    )
                )
            }
            if (entries.isEmpty()) continue
            workouts.add(buildWorkout(id, dateIso, startMs, endRaw, name, note, entries))
        }

        val bodyWeights = ArrayList<BodyWeightEntry>()
        val bwArr = root.optJSONArray("bodyweight") ?: JSONArray()
        for (i in 0 until bwArr.length()) {
            val bwObj = bwArr.optJSONObject(i) ?: continue
            val d = bwObj.optString("d", "").trim()
            val w = bwObj.optDouble("w", Double.NaN)
            if (d.isEmpty() || w.isNaN() || w <= 0.0) continue
            val t = bwObj.optLong("t", 0L).let { if (it > 0L) it else parseDateStartMs(d, zoneId) }
            val kg = if (unit == "lb") w * 0.45359237 else w
            bodyWeights.add(BodyWeightEntry(dateIso = d, timestampMs = t, weightKg = kg, source = "openGym"))
        }

        return OpenGymDataset(
            unit = unit,
            workouts = workouts.sortedByDescending { it.startMs },
            bodyWeights = bodyWeights.sortedByDescending { it.timestampMs },
            sourceLabel = sourceLabel,
            loadedAtMs = System.currentTimeMillis()
        )
    }

    private fun parseJsonSet(sObj: JSONObject, unit: String): List<OpenGymSet> {
        val out = ArrayList<OpenGymSet>()
        val isWarmup = sObj.optString("phase", "").equals("warmup", ignoreCase = true) ||
            sObj.optBoolean("warmup", false)
        val isFailure = !isWarmup && sObj.optBoolean("failure", false)
        val parentAtMs = optPositiveLong(sObj, "at")

        // Check per-side set structure: { sides: { L: { w, r, done }, R: { w, r, done } } }
        val sidesObj = sObj.optJSONObject("sides")
        if (sidesObj != null) {
            listOf("L", "R").forEach { sideKey ->
                val sideObj = sidesObj.optJSONObject(sideKey)
                if (sideObj != null && sideObj.optBoolean("done", false)) {
                    out.addAll(extractWorkAndDrops(sideObj, unit, isWarmup, isFailure, sideKey, parentAtMs))
                }
            }
            return out
        }

        if (!hasCompletedWork(sObj)) return emptyList()
        val side = sObj.optString("side", "").let { if (it == "L" || it == "R") it else "" }
        out.addAll(extractWorkAndDrops(sObj, unit, isWarmup, isFailure, side, parentAtMs))
        return out
    }

    private fun extractWorkAndDrops(
        obj: JSONObject,
        unit: String,
        isWarmup: Boolean,
        isFailure: Boolean,
        side: String,
        parentAtMs: Long? = null
    ): List<OpenGymSet> {
        val result = ArrayList<OpenGymSet>()
        val weight = optPositiveDouble(obj, "w")
        val reps = obj.optInt("r", 0).coerceAtLeast(0)
        val sec = obj.optInt("sec", 0).coerceAtLeast(0)
        val min = optPositiveDouble(obj, "min")
        val speed = optPositiveDouble(obj, "speed")
        val kmDirect = optPositiveDouble(obj, "km")
        val mCarry = optPositiveDouble(obj, "m")
        val distanceKm = when {
            kmDirect > 0.0 -> kmDirect
            min > 0.0 && speed > 0.0 -> speed * min / 60.0
            mCarry > 0.0 -> mCarry / 1000.0
            else -> 0.0
        }
        val secondsFinal = when {
            sec > 0 -> sec
            min > 0.0 && reps == 0 -> (min * 60.0).toInt()
            else -> 0
        }
        val rpe = optNullableDouble(obj, "rpe")
        val rir = optNullableDouble(obj, "rir")
        val incline = optNullableDouble(obj, "incline")
        val setNote = obj.optString("note", "").trim()
        val completedAtMs = optPositiveLong(obj, "at") ?: parentAtMs
        val hrPair = parseHrPair(obj, "hr")
        val restHrPair = parseHrPair(obj, "restHr")

        result.add(
            OpenGymSet(
                weight = weight,
                reps = reps,
                unit = unit,
                isWarmup = isWarmup,
                isFailure = isFailure,
                isDrop = false,
                side = side,
                rpe = rpe,
                rir = rir,
                seconds = secondsFinal,
                distanceKm = distanceKm,
                incline = incline,
                note = setNote,
                completedAtMs = completedAtMs,
                prefilledHrAvg = hrPair?.first,
                prefilledHrMax = hrPair?.second,
                prefilledRestHrAvg = restHrPair?.first,
                prefilledRestHrMax = restHrPair?.second
            )
        )

        if (obj.optString("type", "") == "dropset") {
            val drops = obj.optJSONArray("drops")
            if (drops != null) {
                for (i in 0 until drops.length()) {
                    val dObj = drops.optJSONObject(i) ?: continue
                    val dw = optPositiveDouble(dObj, "w")
                    val dr = dObj.optInt("r", 0).coerceAtLeast(0)
                    if (dw > 0.0 || dr > 0) {
                        result.add(
                            OpenGymSet(
                                weight = dw,
                                reps = dr,
                                unit = unit,
                                isWarmup = false,
                                isFailure = false,
                                isDrop = true,
                                side = side
                            )
                        )
                    }
                }
            }
        }
        return result
    }

    private fun hasCompletedWork(sObj: JSONObject): Boolean {
        if (sObj.has("done") && !sObj.optBoolean("done", false)) return false
        if (!sObj.has("done")) {
            // Some legacy rows omit done when reps/time are present; still require actual work
            val w = optPositiveDouble(sObj, "w")
            val r = sObj.optInt("r", 0)
            val sec = sObj.optInt("sec", 0)
            val min = optPositiveDouble(sObj, "min")
            return r > 0 || sec > 0 || min > 0.0 || w > 0.0
        }
        return sObj.optInt("r", 0) > 0 ||
            sObj.optInt("sec", 0) > 0 ||
            optPositiveDouble(sObj, "min") > 0.0 ||
            optPositiveDouble(sObj, "speed") > 0.0 ||
            optPositiveDouble(sObj, "km") > 0.0 ||
            optPositiveDouble(sObj, "m") > 0.0
    }

    fun parseCsv(
        csvString: String,
        catalog: ExerciseCatalog,
        sourceLabel: String = "opengym-workouts.csv",
        zoneId: ZoneId = ZoneId.systemDefault()
    ): OpenGymDataset {
        val cleaned = csvString.removePrefix("\uFEFF")
        val rows = parseRfc4180Csv(cleaned)
        if (rows.size < 2) {
            return OpenGymDataset(workouts = emptyList(), sourceLabel = sourceLabel, loadedAtMs = System.currentTimeMillis())
        }

        val header = rows.first().map { it.trim().lowercase() }
        val idx = header.withIndex().associate { it.value to it.index }

        fun cell(row: List<String>, col: String): String {
            val i = idx[col] ?: return ""
            val raw = row.getOrNull(i) ?: return ""
            // openGym CSV prefixes formula-like strings with leading apostrophe '
            return if (raw.startsWith("'") && raw.length > 1 && raw[1] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
                raw.substring(1)
            } else {
                raw
            }
        }

        data class WorkoutKey(val date: String, val startTime: String, val workoutName: String)
        val grouped = LinkedHashMap<WorkoutKey, MutableList<List<String>>>()
        for (r in rows.drop(1)) {
            if (r.all { it.isBlank() }) continue
            val date = cell(r, "date").trim()
            if (date.isEmpty()) continue
            val st = cell(r, "start_time").trim()
            val wn = cell(r, "workout").trim()
            grouped.getOrPut(WorkoutKey(date, st, wn)) { ArrayList() }.add(r)
        }

        val workouts = ArrayList<OpenGymWorkout>()
        var defaultUnit = "kg"
        var wCounter = 0

        for ((key, wRows) in grouped) {
            wCounter++
            val first = wRows.first()
            val startMs = parseCsvTimestamp(key.startTime, key.date, zoneId)
            val endStr = cell(first, "end_time").trim()
            val endMs = if (endStr.isNotEmpty()) parseCsvTimestamp(endStr, key.date, zoneId) else 0L
            val workoutName = key.workoutName.ifBlank { "力量训练" }
            val workoutNote = cell(first, "workout_note")

            val entryOrder = LinkedHashMap<String, MutableList<List<String>>>()
            for (r in wRows) {
                val exId = cell(r, "exercise_id").trim()
                val exName = cell(r, "exercise").trim()
                val eKey = "${exId}::${exName}::${cell(r, "superset_id")}"
                entryOrder.getOrPut(eKey) { ArrayList() }.add(r)
            }

            val entries = ArrayList<OpenGymExerciseEntry>()
            for ((_, eRows) in entryOrder) {
                val eFirst = eRows.first()
                val exId = cell(eFirst, "exercise_id").trim()
                val exName = cell(eFirst, "exercise").trim()
                val bp = cell(eFirst, "body_part").trim()
                val info = catalog.resolve(exId, fallbackName = exName, fallbackBodyPart = bp)
                val note = eRows.firstNotNullOfOrNull { cell(it, "note").ifBlank { null } } ?: ""

                val sets = eRows.map { r ->
                    val u = cell(r, "unit").trim().ifBlank { "kg" }
                    if (u.equals("lb", ignoreCase = true)) defaultUnit = "lb"
                    val setType = cell(r, "set_type").trim().lowercase()
                    OpenGymSet(
                        weight = cell(r, "weight").toDoubleOrNull() ?: 0.0,
                        reps = cell(r, "reps").toDoubleOrNull()?.toInt() ?: 0,
                        unit = u,
                        isWarmup = setType == "warmup",
                        isFailure = setType == "failure",
                        isDrop = setType == "drop",
                        side = cell(r, "side").trim(),
                        rpe = cell(r, "rpe").toDoubleOrNull(),
                        rir = cell(r, "rir").toDoubleOrNull(),
                        seconds = cell(r, "seconds").toDoubleOrNull()?.toInt() ?: 0,
                        distanceKm = cell(r, "distance_km").toDoubleOrNull() ?: 0.0,
                        incline = cell(r, "incline").toDoubleOrNull(),
                        note = cell(r, "set_note").trim()
                    )
                }
                entries.add(
                    OpenGymExerciseEntry(
                        exerciseId = exId.ifEmpty { exName },
                        name = exName.ifEmpty { info.enName },
                        zhName = info.zhName,
                        bodyPart = bp.ifEmpty { info.bodyPart },
                        targetMuscle = info.targetMuscle,
                        supersetGroup = cell(eFirst, "superset_id").trim(),
                        note = note,
                        sets = sets
                    )
                )
            }
            if (entries.isNotEmpty()) {
                workouts.add(buildWorkout("csv_${startMs}_$wCounter", key.date, startMs, endMs, workoutName, workoutNote, entries))
            }
        }

        return OpenGymDataset(
            unit = defaultUnit,
            workouts = workouts.sortedByDescending { it.startMs },
            bodyWeights = emptyList(),
            sourceLabel = sourceLabel,
            loadedAtMs = System.currentTimeMillis()
        )
    }

    private fun buildWorkout(
        id: String,
        dateIso: String,
        startMs: Long,
        endMs: Long,
        name: String,
        note: String,
        entries: List<OpenGymExerciseEntry>
    ): OpenGymWorkout {
        val allSets = entries.flatMap { it.sets }
        val workSets = allSets.filter { !it.isWarmup }
        val warmupCount = allSets.count { it.isWarmup }
        val rpeValues = workSets.mapNotNull { it.rpe }
        val rirValues = workSets.mapNotNull { it.rir }
        return OpenGymWorkout(
            id = id,
            dateIso = dateIso,
            startMs = startMs,
            endMs = endMs,
            name = name,
            note = note,
            entries = entries,
            totalVolumeKg = workSets.sumOf { it.volumeKg },
            workingSets = workSets.size,
            warmupSets = warmupCount,
            avgRpe = if (rpeValues.isNotEmpty()) rpeValues.average() else null,
            avgRir = if (rirValues.isNotEmpty()) rirValues.average() else null,
            failureSets = workSets.count { it.isFailure }
        )
    }

    private fun parseDateStartMs(dateIso: String, zoneId: ZoneId): Long {
        return runCatching {
            LocalDate.parse(dateIso).atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    private fun parseCsvTimestamp(stamp: String, dateFallback: String, zoneId: ZoneId): Long {
        if (stamp.isNotBlank()) {
            runCatching {
                return LocalDateTime.parse(stamp, CSV_STAMP_FORMAT).atZone(zoneId).toInstant().toEpochMilli()
            }
        }
        return parseDateStartMs(dateFallback, zoneId)
    }

    private fun optPositiveDouble(obj: JSONObject, key: String): Double {
        if (!obj.has(key) || obj.isNull(key)) return 0.0
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite() && v > 0.0) v else 0.0
    }

    private fun optNullableDouble(obj: JSONObject, key: String): Double? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optDouble(key, Double.NaN)
        return if (v.isFinite()) v else null
    }

    private fun optPositiveLong(obj: JSONObject, key: String): Long? {
        if (!obj.has(key) || obj.isNull(key)) return null
        val v = obj.optLong(key, -1L)
        return if (v > 0L) v else null
    }

    private fun parseHrPair(obj: JSONObject, key: String): Pair<Int, Int>? {
        val hrObj = obj.optJSONObject(key) ?: return null
        val avg = hrObj.optDouble("avg", Double.NaN)
        val max = hrObj.optDouble("max", Double.NaN)
        if (!avg.isFinite() || !max.isFinite()) return null
        val avgI = kotlin.math.round(avg).toInt()
        val maxI = kotlin.math.round(max).toInt()
        if (avgI !in 25..250 || maxI !in 25..250 || maxI < avgI) return null
        return avgI to maxI
    }

    internal fun parseRfc4180Csv(text: String): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var currentRow = ArrayList<String>()
        val field = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    field.append(ch)
                }
            } else {
                when (ch) {
                    '"' -> inQuotes = true
                    ',' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                    }
                    '\r' -> {
                        if (i + 1 < text.length && text[i + 1] == '\n') i++
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    '\n' -> {
                        currentRow.add(field.toString())
                        field.setLength(0)
                        rows.add(currentRow)
                        currentRow = ArrayList()
                    }
                    else -> field.append(ch)
                }
            }
            i++
        }
        if (field.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(field.toString())
            rows.add(currentRow)
        }
        return rows
    }
}
