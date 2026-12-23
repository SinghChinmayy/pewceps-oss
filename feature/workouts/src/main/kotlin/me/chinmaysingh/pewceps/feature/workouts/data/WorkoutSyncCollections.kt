package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import me.chinmaysingh.pewceps.core.sync.LocalDoc
import me.chinmaysingh.pewceps.core.sync.RemoteDoc
import me.chinmaysingh.pewceps.core.sync.SyncCollection
import me.chinmaysingh.pewceps.core.sync.SyncVersionTracker
import javax.inject.Inject

private fun JsonObject.str(key: String): String? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.content
private fun JsonObject.lng(key: String): Long? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.longOrNull
private fun JsonObject.num(key: String): Int? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.intOrNull
private fun JsonObject.dbl(key: String): Double? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.doubleOrNull
private fun JsonObject.bool(key: String): Boolean? = this[key]?.takeUnless { it is JsonNull }?.jsonPrimitive?.booleanOrNull

private fun jsonOpt(v: String?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull
private fun jsonOpt(v: Number?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull
private fun jsonOpt(v: Boolean?): JsonElement = v?.let(::JsonPrimitive) ?: JsonNull

/** Syncs logged workouts (full workout -> exercises -> sets graph) under collection `workouts`. */
class WorkoutSyncCollection @Inject constructor(
    private val workoutDao: WorkoutDao,
    private val workoutsDao: WorkoutsDao,
    private val versions: SyncVersionTracker,
) : SyncCollection {
    override val name: String = "workouts"

    override suspend fun snapshot(): List<LocalDoc> {
        val workouts = workoutDao.allWorkouts()
        if (workouts.isEmpty()) return emptyList()
        val exercisesByWorkout = workoutDao.allWorkoutExercises().groupBy { it.workoutId }
        val setsByExercise = workoutDao.allWorkoutSets().groupBy { it.workoutExerciseId }
        return workouts.map { w ->
            val data = w.toJson(exercisesByWorkout[w.id].orEmpty(), setsByExercise)
            val updatedAt = versions.stableUpdatedAt(name, w.id, data)
            LocalDoc(w.id, updatedAt, data)
        }
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val routineId = d.str("routineId")?.takeIf { workoutsDao.getRoutine(it) != null }
        val workout = WorkoutEntity(
            id = doc.id,
            routineId = routineId,
            name = d.str("name") ?: "Workout",
            startedAt = d.lng("startedAtMillis") ?: doc.updatedAt,
            endedAt = d.lng("endedAtMillis"),
            status = d.str("status") ?: WorkoutStatus.FINISHED.name,
            note = d.str("note") ?: "",
        )
        val exRows = mutableListOf<WorkoutExerciseEntity>()
        val setRows = mutableListOf<WorkoutSetEntity>()
        for (exEl in d["exercises"]?.jsonArray.orEmpty()) {
            val exObj = exEl.jsonObject
            val exId = exObj.str("id") ?: continue
            exRows += WorkoutExerciseEntity(
                id = exId,
                workoutId = doc.id,
                exerciseId = exObj.str("exerciseId") ?: continue,
                position = exObj.num("position") ?: 0,
                supersetGroup = exObj.num("supersetGroup"),
                restSeconds = exObj.num("restSeconds"),
                note = exObj.str("note") ?: "",
            )
            for (sEl in exObj["sets"]?.jsonArray.orEmpty()) {
                val sObj = sEl.jsonObject
                val sId = sObj.str("id") ?: continue
                setRows += WorkoutSetEntity(
                    id = sId,
                    workoutExerciseId = exId,
                    position = sObj.num("position") ?: 0,
                    setType = sObj.str("setType") ?: "NORMAL",
                    weightKg = sObj.dbl("weightKg"),
                    reps = sObj.num("reps"),
                    durationSeconds = sObj.num("durationSeconds"),
                    distanceM = sObj.dbl("distanceM"),
                    completedAt = sObj.lng("completedAt"),
                )
            }
        }
        workoutDao.replaceWorkoutGraph(workout, exRows, setRows)
        versions.recordRemoteVersion(name, doc.id, d, doc.updatedAt)
    }

    override suspend fun deleteLocal(id: String) {
        workoutDao.deleteWorkout(id)
        versions.removeVersion(name, id)
    }

    private fun WorkoutEntity.toJson(
        exercises: List<WorkoutExerciseEntity>,
        setsByExercise: Map<String, List<WorkoutSetEntity>>,
    ) = JsonObject(
        mapOf(
            "routineId" to jsonOpt(routineId),
            "name" to JsonPrimitive(name),
            "startedAtMillis" to JsonPrimitive(startedAt),
            "endedAtMillis" to jsonOpt(endedAt),
            "status" to JsonPrimitive(status),
            "note" to JsonPrimitive(note),
            "exercises" to JsonArray(
                exercises.map { ex ->
                    JsonObject(
                        mapOf(
                            "id" to JsonPrimitive(ex.id),
                            "exerciseId" to JsonPrimitive(ex.exerciseId),
                            "position" to JsonPrimitive(ex.position),
                            "supersetGroup" to jsonOpt(ex.supersetGroup),
                            "restSeconds" to jsonOpt(ex.restSeconds),
                            "note" to JsonPrimitive(ex.note),
                            "sets" to JsonArray(
                                setsByExercise[ex.id].orEmpty().map { s ->
                                    JsonObject(
                                        mapOf(
                                            "id" to JsonPrimitive(s.id),
                                            "position" to JsonPrimitive(s.position),
                                            "setType" to JsonPrimitive(s.setType),
                                            "weightKg" to jsonOpt(s.weightKg),
                                            "reps" to jsonOpt(s.reps),
                                            "durationSeconds" to jsonOpt(s.durationSeconds),
                                            "distanceM" to jsonOpt(s.distanceM),
                                            "completedAt" to jsonOpt(s.completedAt),
                                        ),
                                    )
                                },
                            ),
                        ),
                    )
                },
            ),
        ),
    )
}

/** Syncs saved workout routines (plus their folder reference) under collection `routines`. */
class RoutineSyncCollection @Inject constructor(
    private val dao: WorkoutsDao,
) : SyncCollection {
    override val name: String = "routines"

    override suspend fun snapshot(): List<LocalDoc> {
        val routines = dao.allRoutines()
        if (routines.isEmpty()) return emptyList()
        val foldersById = dao.allFolders().associateBy { it.id }
        val exercisesByRoutine = dao.allRoutineExercises().groupBy { it.routineId }
        val setsByExercise = dao.allRoutineSets().groupBy { it.routineExerciseId }
        return routines.map { r ->
            LocalDoc(
                id = r.id,
                updatedAt = r.updatedAt,
                data = r.toJson(foldersById[r.folderId], exercisesByRoutine[r.id].orEmpty(), setsByExercise),
            )
        }
    }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val folderObj = (d["folder"] as? JsonObject)
        val folderId = if (folderObj != null) {
            val fid = folderObj.str("id")
            if (fid != null) {
                dao.upsertFolder(
                    RoutineFolderEntity(
                        id = fid,
                        name = folderObj.str("name") ?: "Folder",
                        sortOrder = folderObj.num("sortOrder") ?: 0,
                        createdAt = folderObj.lng("createdAt") ?: doc.updatedAt,
                    ),
                )
            }
            fid
        } else {
            null
        }
        val routine = RoutineEntity(
            id = doc.id,
            name = d.str("name") ?: "Routine",
            sortOrder = d.num("sortOrder") ?: 0,
            createdAt = d.lng("createdAt") ?: doc.updatedAt,
            updatedAt = doc.updatedAt,
            folderId = folderId,
        )
        val exRows = mutableListOf<RoutineExerciseEntity>()
        val setRows = mutableListOf<RoutineSetEntity>()
        for (exEl in d["exercises"]?.jsonArray.orEmpty()) {
            val exObj = exEl.jsonObject
            val exId = exObj.str("id") ?: continue
            exRows += RoutineExerciseEntity(
                id = exId,
                routineId = doc.id,
                exerciseId = exObj.str("exerciseId") ?: continue,
                position = exObj.num("position") ?: 0,
                supersetGroup = exObj.num("supersetGroup"),
                restSeconds = exObj.num("restSeconds"),
                note = exObj.str("note") ?: "",
            )
            for (sEl in exObj["sets"]?.jsonArray.orEmpty()) {
                val sObj = sEl.jsonObject
                val sId = sObj.str("id") ?: continue
                setRows += RoutineSetEntity(
                    id = sId,
                    routineExerciseId = exId,
                    position = sObj.num("position") ?: 0,
                    setType = sObj.str("setType") ?: "NORMAL",
                    weightKg = sObj.dbl("weightKg"),
                    reps = sObj.num("reps"),
                    durationSeconds = sObj.num("durationSeconds"),
                    distanceM = sObj.dbl("distanceM"),
                )
            }
        }
        dao.replaceRoutineGraph(routine, exRows, setRows)
    }

    override suspend fun deleteLocal(id: String) = dao.deleteRoutine(id)

    private fun RoutineEntity.toJson(
        folder: RoutineFolderEntity?,
        exercises: List<RoutineExerciseEntity>,
        setsByExercise: Map<String, List<RoutineSetEntity>>,
    ) = JsonObject(
        mapOf(
            "name" to JsonPrimitive(name),
            "sortOrder" to JsonPrimitive(sortOrder),
            "createdAt" to JsonPrimitive(createdAt),
            "folder" to (folder?.let {
                JsonObject(
                    mapOf(
                        "id" to JsonPrimitive(it.id),
                        "name" to JsonPrimitive(it.name),
                        "sortOrder" to JsonPrimitive(it.sortOrder),
                        "createdAt" to JsonPrimitive(it.createdAt),
                    ),
                )
            } ?: JsonNull),
            "exercises" to JsonArray(
                exercises.map { ex ->
                    JsonObject(
                        mapOf(
                            "id" to JsonPrimitive(ex.id),
                            "exerciseId" to JsonPrimitive(ex.exerciseId),
                            "position" to JsonPrimitive(ex.position),
                            "supersetGroup" to jsonOpt(ex.supersetGroup),
                            "restSeconds" to jsonOpt(ex.restSeconds),
                            "note" to JsonPrimitive(ex.note),
                            "sets" to JsonArray(
                                setsByExercise[ex.id].orEmpty().map { s ->
                                    JsonObject(
                                        mapOf(
                                            "id" to JsonPrimitive(s.id),
                                            "position" to JsonPrimitive(s.position),
                                            "setType" to JsonPrimitive(s.setType),
                                            "weightKg" to jsonOpt(s.weightKg),
                                            "reps" to jsonOpt(s.reps),
                                            "durationSeconds" to jsonOpt(s.durationSeconds),
                                            "distanceM" to jsonOpt(s.distanceM),
                                        ),
                                    )
                                },
                            ),
                        ),
                    )
                },
            ),
        ),
    )
}

/** Syncs user-created and user-edited exercises under collection `exercises`. */
class ExerciseSyncCollection @Inject constructor(
    private val dao: ExerciseDao,
    private val versions: SyncVersionTracker,
) : SyncCollection {
    override val name: String = "exercises"

    override suspend fun snapshot(): List<LocalDoc> =
        dao.customOrEdited().map { ex ->
            val data = ex.toJson()
            val updatedAt = versions.stableUpdatedAt(name, ex.id, data)
            LocalDoc(ex.id, updatedAt, data)
        }

    override suspend fun applyRemote(doc: RemoteDoc, blob: ByteArray?) {
        val d = doc.data ?: return
        val entity = ExerciseEntity(
            id = doc.id,
            name = d.str("name") ?: "Exercise",
            aliases = d.str("aliases") ?: "[]",
            source = d.str("source") ?: "USER",
            equipment = d.str("equipment") ?: "",
            equipmentDetail = d.str("equipmentDetail"),
            primaryMuscles = d.str("primaryMuscles") ?: "",
            secondaryMuscles = d.str("secondaryMuscles") ?: "",
            logType = d.str("logType") ?: "WEIGHT_REPS",
            category = d.str("category") ?: "",
            description = d.str("description") ?: "",
            instructions = d.str("instructions") ?: "[]",
            tips = d.str("tips") ?: "[]",
            videoUrl = d.str("videoUrl"),
            imageStart = d.str("imageStart"),
            imagePeak = d.str("imagePeak"),
            imageMain = d.str("imageMain"),
            licenseAuthor = d.str("licenseAuthor"),
            licenseName = d.str("licenseName"),
            licenseUrl = d.str("licenseUrl"),
            searchText = d.str("searchText") ?: (d.str("name")?.lowercase() ?: ""),
            isCustom = d.bool("isCustom") ?: true,
            archived = d.bool("archived") ?: false,
            userEdited = d.bool("userEdited") ?: true,
        )
        dao.upsert(entity)
        versions.recordRemoteVersion(name, doc.id, d, doc.updatedAt)
    }

    override suspend fun deleteLocal(id: String) {
        dao.delete(id)
        versions.removeVersion(name, id)
    }

    private fun ExerciseEntity.toJson() = JsonObject(
        mapOf(
            "name" to JsonPrimitive(name),
            "aliases" to JsonPrimitive(aliases),
            "source" to JsonPrimitive(source),
            "equipment" to JsonPrimitive(equipment),
            "equipmentDetail" to jsonOpt(equipmentDetail),
            "primaryMuscles" to JsonPrimitive(primaryMuscles),
            "secondaryMuscles" to JsonPrimitive(secondaryMuscles),
            "logType" to JsonPrimitive(logType),
            "category" to JsonPrimitive(category),
            "description" to JsonPrimitive(description),
            "instructions" to JsonPrimitive(instructions),
            "tips" to JsonPrimitive(tips),
            "videoUrl" to jsonOpt(videoUrl),
            "imageStart" to jsonOpt(imageStart),
            "imagePeak" to jsonOpt(imagePeak),
            "imageMain" to jsonOpt(imageMain),
            "licenseAuthor" to jsonOpt(licenseAuthor),
            "licenseName" to jsonOpt(licenseName),
            "licenseUrl" to jsonOpt(licenseUrl),
            "searchText" to JsonPrimitive(searchText),
            "isCustom" to JsonPrimitive(isCustom),
            "archived" to JsonPrimitive(archived),
            "userEdited" to JsonPrimitive(userEdited),
        ),
    )
}
