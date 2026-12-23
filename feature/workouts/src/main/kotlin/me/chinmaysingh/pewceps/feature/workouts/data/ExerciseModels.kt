package me.chinmaysingh.pewceps.feature.workouts.data

enum class Equipment(val label: String) {
    BODYWEIGHT("Bodyweight"), BARBELL("Barbell"), EZ_BAR("EZ bar"), DUMBBELL("Dumbbell"), KETTLEBELL("Kettlebell"),
    CABLE("Cable"), MACHINE("Machine"), BAND("Band"), BENCH("Bench"), PULL_UP_BAR("Pull-up bar"),
    CARDIO_MACHINE("Cardio machine"), OTHER("Other"),
}

enum class MuscleGroup(val label: String) {
    CHEST("Chest"), SHOULDERS("Shoulders"), BACK("Back"), ARMS("Arms"), CORE("Core"), LEGS("Legs"),
}

enum class Muscle(val label: String, val group: MuscleGroup) {
    CHEST("Chest", MuscleGroup.CHEST),
    SHOULDERS("Shoulders", MuscleGroup.SHOULDERS),
    LATS("Lats", MuscleGroup.BACK),
    UPPER_BACK("Upper back", MuscleGroup.BACK),
    LOWER_BACK("Lower back", MuscleGroup.BACK),
    TRAPS("Traps", MuscleGroup.BACK),
    NECK("Neck", MuscleGroup.BACK),
    BICEPS("Biceps", MuscleGroup.ARMS),
    TRICEPS("Triceps", MuscleGroup.ARMS),
    FOREARMS("Forearms", MuscleGroup.ARMS),
    ABS("Abs", MuscleGroup.CORE),
    OBLIQUES("Obliques", MuscleGroup.CORE),
    GLUTES("Glutes", MuscleGroup.LEGS),
    QUADS("Quads", MuscleGroup.LEGS),
    HAMSTRINGS("Hamstrings", MuscleGroup.LEGS),
    CALVES("Calves", MuscleGroup.LEGS),
    ADDUCTORS("Adductors", MuscleGroup.LEGS),
    ABDUCTORS("Abductors", MuscleGroup.LEGS),
    HIP_FLEXORS("Hip flexors", MuscleGroup.LEGS),
}

/** What a set row asks for. */
enum class LogType(val label: String) {
    WEIGHT_REPS("Weight and reps"),
    BODYWEIGHT_REPS("Bodyweight, optional added weight"),
    ASSISTED_REPS("Assistance and reps"),
    DURATION("Time"),
    DISTANCE_DURATION("Distance and time"),
}

enum class ExerciseCategory { STRENGTH, STRETCHING, CARDIO, OLYMPIC, PLYOMETRICS, STRONGMAN }

data class ExerciseLicense(val author: String?, val name: String?, val url: String?)

/** One exercise with everything the detail screen shows. */
data class Exercise(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val equipment: List<Equipment>,
    /** The source's own wording for the equipment, for example "hip abduction machine". */
    val equipmentDetail: String?,
    val primaryMuscles: List<Muscle>,
    val secondaryMuscles: List<Muscle>,
    val logType: LogType,
    val category: ExerciseCategory,
    val description: String,
    val instructions: List<String>,
    val tips: List<String>,
    val videoUrl: String?,
    /** File names under assets/exercises/img/. */
    val imageStart: String?,
    val imagePeak: String?,
    val imageMain: String?,
    val license: ExerciseLicense?,
    val isCustom: Boolean,
)

/** The few fields a list row needs. */
data class ExerciseSummary(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val equipment: List<Equipment>,
    val primaryMuscles: List<Muscle>,
    val logType: LogType,
    /** Illustration file name, or null. */
    val thumbnail: String?,
    val isCustom: Boolean,
)

/** What the Create exercise form collects. */
data class ExerciseDraft(
    val name: String,
    val equipment: List<Equipment>,
    val primaryMuscle: Muscle?,
    val logType: LogType,
    val secondaryMuscles: List<Muscle> = emptyList(),
)
