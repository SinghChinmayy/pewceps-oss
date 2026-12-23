package me.chinmaysingh.pewceps.feature.workouts.data

import java.io.ByteArrayInputStream
import java.io.InputStream

/** A tiny seed for tests, in the same shape as assets/exercises/seed.json. */
fun seedJson(version: String, vararg exercises: String): String =
    """{"schema":1,"seedVersion":"$version","exercises":[${exercises.joinToString(",")}]}"""

fun seedExercise(
    id: String,
    name: String,
    equipment: String = "BARBELL",
    muscle: String = "CHEST",
    logType: String = "WEIGHT_REPS",
    extra: String = "",
): String =
    """{"id":"$id","name":"$name","source":"rdb","equipment":["$equipment"],"primaryMuscles":["$muscle"],"logType":"$logType",""" +
        """"category":"STRENGTH","description":"About $name","instructions":["Step one","Step two"],"tips":["A tip"]$extra}"""

class FakeSeedSource(var version: String, var json: String) : SeedSource {
    var opens = 0
    override fun version(): String = version
    override fun open(): InputStream {
        opens++
        return ByteArrayInputStream(json.toByteArray())
    }
}
