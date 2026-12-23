package me.chinmaysingh.pewceps.feature.workouts.data

data class RoutineFolder(val id: String, val name: String)

/** A routine in a list: its name and the names of its exercises in order. */
data class RoutineSummary(val id: String, val name: String, val folderId: String?, val exerciseNames: List<String>)

/** A whole routine. [id] is null for one that is not saved yet; ids inside it are null for new lines and sets. */
data class RoutineDetail(val id: String?, val name: String, val folderId: String?, val exercises: List<RoutineExercise>)

/** [name], [logType] and [thumbnail] come from the exercise library; they are ignored when saving. */
data class RoutineExercise(
    val id: String?,
    val exerciseId: String,
    val name: String,
    val logType: LogType,
    val thumbnail: String?,
    val restSeconds: Int?,
    val note: String,
    val supersetGroup: Int?,
    val sets: List<RoutineSet>,
)

enum class SetType { NORMAL, WARMUP, FAILURE, DROP }

/** Weight in kg and distance in metres. */
data class RoutineSet(
    val id: String?,
    val setType: SetType = SetType.NORMAL,
    val weightKg: Double? = null,
    val reps: Int? = null,
    val durationSeconds: Int? = null,
    val distanceM: Double? = null,
)
