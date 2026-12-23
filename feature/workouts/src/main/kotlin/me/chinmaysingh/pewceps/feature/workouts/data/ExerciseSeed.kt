package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.InputStream

/** The shape of assets/exercises/seed.json, written by tool/exercise-seed/build.py. Unknown keys are ignored. */
@Serializable
data class SeedFile(
    val schema: Int,
    val seedVersion: String,
    val exercises: List<SeedExercise>,
)

@Serializable
data class SeedExercise(
    val id: String,
    val name: String,
    val aliases: List<String> = emptyList(),
    val source: String,
    val equipment: List<String>,
    val equipmentDetail: String? = null,
    val primaryMuscles: List<String> = emptyList(),
    val secondaryMuscles: List<String> = emptyList(),
    val logType: String,
    val category: String,
    val description: String = "",
    val instructions: List<String> = emptyList(),
    val tips: List<String> = emptyList(),
    val video: String? = null,
    /** Keys `start`, `peak` or `main`; values are file names under assets/exercises/img/. */
    val images: Map<String, String> = emptyMap(),
    val license: SeedLicense? = null,
)

@Serializable
data class SeedLicense(val author: String? = null, val name: String? = null, val url: String? = null)

internal val ExerciseJson = Json { ignoreUnknownKeys = true }

private val StringList = ListSerializer(String.serializer())

internal fun encodeList(values: List<String>): String = ExerciseJson.encodeToString(StringList, values)

internal fun decodeList(text: String): List<String> =
    if (text.isBlank()) emptyList() else runCatching { ExerciseJson.decodeFromString(StringList, text) }.getOrDefault(emptyList())

@OptIn(ExperimentalSerializationApi::class)
internal fun readSeed(stream: InputStream): SeedFile = ExerciseJson.decodeFromStream(SeedFile.serializer(), stream)
