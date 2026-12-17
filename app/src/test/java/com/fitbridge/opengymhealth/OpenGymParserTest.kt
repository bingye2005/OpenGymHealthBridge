package com.fitbridge.opengymhealth

import com.fitbridge.opengymhealth.data.ExerciseCatalog
import com.fitbridge.opengymhealth.data.OpenGymParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.ZoneId
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class OpenGymParserTest {

    private val catalog = ExerciseCatalog.fromJsonString(
        """
        {
          "exercises": {
            "0025": ["Barbell Bench Press", "杠铃卧推", "chest", "pectorals"],
            "0294": ["Dumbbell Curl", "哑铃弯举", "upper arms", "biceps"]
          },
          "aliases": {
            "9925": "0025"
          }
        }
        """.trimIndent()
    )

    @Test
    fun parseJson_resolvesWarmupDropSidesCustomAndSkipsIncomplete() {
        val json = """
        {
          "unit": "kg",
          "customEx": [{"id": "cx1", "n": "自制握力器", "bp": "lower arms"}],
          "workouts": [
            {
              "id": "w1",
              "d": "2026-12-14",
              "start": 1797246000000,
              "end": 1797249600000,
              "name": "胸臂强化",
              "entries": [
                {
                  "id": "9925",
                  "note": "下放控制2秒",
                  "sets": [
                    {"w": 40, "r": 10, "done": true, "phase": "warmup"},
                    {"w": 80, "r": 8, "done": true, "rpe": 8.5, "rir": 1.5, "note": "稳住肩胛"},
                    {"w": 80, "r": 6, "done": true, "failure": true, "rir": 0},
                    {"w": 80, "r": 8, "done": false}
                  ]
                },
                {
                  "id": "0294",
                  "sets": [
                    {"w": 14, "r": 10, "done": true, "type": "dropset", "drops": [{"w": 10, "r": 8}]},
                    {"done": true, "sides": {"L": {"w": 12, "r": 10, "done": true}, "R": {"w": 12, "r": 9, "done": true}}}
                  ]
                },
                {
                  "id": "cx1",
                  "sets": [{"w": 30, "r": 15, "done": true}]
                }
              ]
            }
          ],
          "bodyweight": [{"d": "2026-12-14", "w": 74.5}]
        }
        """.trimIndent()

        val ds = OpenGymParser.parseJson(json, catalog, "test.json", ZoneId.of("Asia/Shanghai"))
        assertEquals(1, ds.workouts.size)
        val w = ds.workouts.first()
        assertEquals("胸臂强化", w.name)
        assertEquals(1, w.warmupSets)
        // Working sets: 2 bench + 1 drop main + 1 drop child + 2 sides + 1 custom = 7
        assertEquals(7, w.workingSets)
        assertEquals(1, w.failureSets)

        val bench = w.entries[0]
        assertEquals("杠铃卧推", bench.zhName)
        assertEquals("chest", bench.bodyPart)
        assertEquals("下放控制2秒", bench.note)
        assertEquals(1.5, bench.workingSets[0].rir!!, 0.01)
        assertEquals("稳住肩胛", bench.workingSets[0].note)
        assertEquals(0.75, w.avgRir!!, 0.01)

        val custom = w.entries[2]
        assertEquals("自制握力器", custom.zhName)

        // Expected working volume: 80*8 + 80*6 + 14*10 + 10*8 + 12*10 + 12*9 + 30*15 = 640+480+140+80+120+108+450 = 2018
        assertEquals(2018.0, w.totalVolumeKg, 0.01)
        assertEquals(74.5, ds.bodyWeights.first().weightKg, 0.01)
    }

    @Test
    fun parseZip_readsOpenGymBackupJson() {
        val jsonBytes = """
            {"unit":"kg","workouts":[{"id":"wz1","d":"2026-12-14","start":1797246000000,"end":1797249600000,"name":"Zip训练","entries":[{"id":"0025","sets":[{"w":60,"r":10,"done":true}]}]}]}
        """.trimIndent().toByteArray(StandardCharsets.UTF_8)
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            zos.putNextEntry(ZipEntry("opengym-backup.json"))
            zos.write(jsonBytes)
            zos.closeEntry()
        }
        val ds = OpenGymParser.parseZip(ByteArrayInputStream(bos.toByteArray()), catalog)
        assertEquals(1, ds.workouts.size)
        assertEquals("Zip训练", ds.workouts.first().name)
        assertEquals(600.0, ds.workouts.first().totalVolumeKg, 0.01)
    }

    @Test
    fun parseCsv_handlesBomAndFormulaApostrophe() {
        val csv = "\uFEFFdate,start_time,end_time,workout,workout_note,exercise,exercise_id,body_part,superset_id,set,set_type,side,weight,unit,reps,rpe,rir,distance_km,seconds,incline,resistance_level,note,set_note,tempo,bands,set_color,rep_hold_sec\r\n" +
            "2026-12-14,2026-12-14 18:00,2026-12-14 19:00,'=PushDay,,Barbell Bench Press,0025,chest,,1,warmup,,40,kg,10,,,,,,,,,,,,,,\r\n" +
            "2026-12-14,2026-12-14 18:00,2026-12-14 19:00,'=PushDay,,Barbell Bench Press,0025,chest,,2,normal,,80,kg,8,8.5,,,,,,,,,,,,\r\n"

        val ds = OpenGymParser.parseCsv(csv, catalog, "export.csv", ZoneId.of("Asia/Shanghai"))
        assertEquals(1, ds.workouts.size)
        val w = ds.workouts.first()
        assertEquals("=PushDay", w.name)
        assertEquals(1, w.warmupSets)
        assertEquals(1, w.workingSets)
        assertEquals(640.0, w.totalVolumeKg, 0.01)
        assertTrue(w.avgRpe != null && w.avgRpe!! > 8.0)
    }

    @Test
    fun parseJson_readsPerSetTimestampAndPrefilledHr() {
        val json = """
        {
          "unit": "kg",
          "workouts": [
            {
              "id": "w_hr",
              "d": "2026-12-16",
              "start": 1797424800000,
              "end": 1797428400000,
              "name": "Leg Day",
              "entries": [
                {
                  "id": "0025",
                  "sets": [
                    {
                      "w": 60, "r": 8, "done": true,
                      "at": 1797425100000,
                      "hr": {"avg": 132.4, "max": 148},
                      "restHr": {"avg": 110, "max": 120}
                    },
                    {
                      "done": true,
                      "at": 1797425500000,
                      "sides": {
                        "L": {"w": 16, "r": 10, "done": true},
                        "R": {"w": 16, "r": 10, "done": true, "at": 1797425540000}
                      }
                    }
                  ]
                }
              ]
            }
          ]
        }
        """.trimIndent()

        val ds = OpenGymParser.parseJson(json, catalog, "timed.json", ZoneId.of("Asia/Shanghai"))
        val sets = ds.workouts.first().entries.first().sets
        assertEquals(3, sets.size)
        assertEquals(1797425100000L, sets[0].completedAtMs)
        assertEquals(132, sets[0].prefilledHrAvg)
        assertEquals(148, sets[0].prefilledHrMax)
        assertEquals(110, sets[0].prefilledRestHrAvg)
        assertEquals(120, sets[0].prefilledRestHrMax)
        assertEquals(1797425500000L, sets[1].completedAtMs)
        assertEquals(1797425540000L, sets[2].completedAtMs)
    }
}
