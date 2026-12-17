package com.fitbridge.opengymhealth.data

import com.fitbridge.opengymhealth.model.ExerciseInfo
import org.json.JSONObject
import java.io.InputStream
import java.nio.charset.StandardCharsets

class ExerciseCatalog(
    private val exercises: Map<String, ExerciseInfo>,
    private val aliases: Map<String, String>
) {
    fun resolve(
        id: String,
        customExercises: Map<String, ExerciseInfo> = emptyMap(),
        fallbackName: String = "",
        fallbackBodyPart: String = ""
    ): ExerciseInfo {
        customExercises[id]?.let { return it }
        val canonical = aliases[id] ?: id
        exercises[canonical]?.let { return it }
        exercises[id]?.let { return it }
        return ExerciseInfo(
            id = id,
            enName = fallbackName.ifBlank { "Exercise #$id" },
            zhName = fallbackName,
            bodyPart = fallbackBodyPart
        )
    }

    val size: Int get() = exercises.size

    companion object {
        private val BODY_PART_ZH = mapOf(
            "chest" to "胸部",
            "back" to "背部",
            "upper legs" to "大腿",
            "lower legs" to "小腿",
            "shoulders" to "肩部",
            "upper arms" to "上臂",
            "lower arms" to "前臂",
            "waist" to "核心/腰腹",
            "cardio" to "有氧",
            "full body" to "全身",
            "neck" to "颈部"
        )

        fun bodyPartZh(bodyPart: String): String {
            val key = bodyPart.trim().lowercase()
            return BODY_PART_ZH[key] ?: bodyPart.ifBlank { "其他" }
        }

        fun empty(): ExerciseCatalog = ExerciseCatalog(emptyMap(), emptyMap())

        fun fromStream(inputStream: InputStream): ExerciseCatalog {
            val text = inputStream.bufferedReader(StandardCharsets.UTF_8).use { it.readText() }
            return fromJsonString(text)
        }

        fun fromJsonString(jsonString: String): ExerciseCatalog {
            val root = JSONObject(jsonString)
            val exObj = root.optJSONObject("exercises") ?: JSONObject()
            val exMap = HashMap<String, ExerciseInfo>(exObj.length())
            val keys = exObj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val arr = exObj.optJSONArray(id) ?: continue
                val en = arr.optString(0, "")
                val zh = arr.optString(1, "")
                val bp = arr.optString(2, "")
                val tg = arr.optString(3, "")
                exMap[id] = ExerciseInfo(
                    id = id,
                    enName = en,
                    zhName = zh,
                    bodyPart = bp,
                    targetMuscle = tg
                )
            }
            val aliasObj = root.optJSONObject("aliases") ?: JSONObject()
            val aliasMap = HashMap<String, String>(aliasObj.length())
            val aKeys = aliasObj.keys()
            while (aKeys.hasNext()) {
                val k = aKeys.next()
                aliasMap[k] = aliasObj.optString(k, k)
            }
            return ExerciseCatalog(exMap, aliasMap)
        }
    }
}
