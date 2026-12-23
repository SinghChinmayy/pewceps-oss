package me.chinmaysingh.pewceps.feature.workouts.data

private inline fun <reified E : Enum<E>> parseEnum(name: String): E? = enumValues<E>().firstOrNull { it.name == name }

private inline fun <reified E : Enum<E>> parseEnums(csv: String): List<E> =
    csv.split(',').mapNotNull { if (it.isBlank()) null else parseEnum<E>(it.trim()) }

internal fun searchText(name: String, aliases: List<String>): String =
    (listOf(name) + aliases).joinToString(" ") { it.lowercase() }

/** A seed record becomes a row. Unknown enum names stop the app early rather than showing a half-broken exercise. */
internal fun SeedExercise.toEntity(): ExerciseEntity = ExerciseEntity(
    id = id,
    name = name,
    aliases = encodeList(aliases),
    source = source,
    equipment = equipment.joinToString(","),
    equipmentDetail = equipmentDetail,
    primaryMuscles = primaryMuscles.joinToString(","),
    secondaryMuscles = secondaryMuscles.joinToString(","),
    logType = logType,
    category = category,
    description = description,
    instructions = encodeList(instructions),
    tips = encodeList(tips),
    videoUrl = video,
    imageStart = images["start"],
    imagePeak = images["peak"],
    imageMain = images["main"],
    licenseAuthor = license?.author,
    licenseName = license?.name,
    licenseUrl = license?.url,
    searchText = searchText(name, aliases),
    isCustom = false,
    archived = false,
    userEdited = false,
)

internal fun ExerciseEntity.toExercise(): Exercise = Exercise(
    id = id,
    name = name,
    aliases = decodeList(aliases),
    equipment = parseEnums<Equipment>(equipment),
    equipmentDetail = equipmentDetail,
    primaryMuscles = parseEnums<Muscle>(primaryMuscles),
    secondaryMuscles = parseEnums<Muscle>(secondaryMuscles),
    logType = parseEnum<LogType>(logType) ?: LogType.WEIGHT_REPS,
    category = parseEnum<ExerciseCategory>(category) ?: ExerciseCategory.STRENGTH,
    description = description,
    instructions = decodeList(instructions),
    tips = decodeList(tips),
    videoUrl = videoUrl,
    imageStart = imageStart,
    imagePeak = imagePeak,
    imageMain = imageMain,
    license = if (licenseAuthor != null || licenseName != null || licenseUrl != null) {
        ExerciseLicense(licenseAuthor, licenseName, licenseUrl)
    } else {
        null
    },
    isCustom = isCustom,
)

internal fun ExerciseListRow.toSummary(): ExerciseSummary = ExerciseSummary(
    id = id,
    name = name,
    aliases = decodeList(aliases),
    equipment = parseEnums<Equipment>(equipment),
    primaryMuscles = parseEnums<Muscle>(primaryMuscles),
    logType = parseEnum<LogType>(logType) ?: LogType.WEIGHT_REPS,
    thumbnail = imageStart ?: imageMain,
    isCustom = isCustom,
)

/** A user-made exercise. The name is trimmed. */
internal fun ExerciseDraft.toEntity(id: String): ExerciseEntity {
    val trimmed = name.trim()
    return ExerciseEntity(
        id = id,
        name = trimmed,
        aliases = encodeList(emptyList()),
        source = "usr",
        equipment = equipment.ifEmpty { listOf(Equipment.OTHER) }.joinToString(",") { it.name },
        equipmentDetail = null,
        primaryMuscles = listOfNotNull(primaryMuscle).joinToString(",") { it.name },
        secondaryMuscles = secondaryMuscles.filter { it != primaryMuscle }.distinct().joinToString(",") { it.name },
        logType = logType.name,
        category = ExerciseCategory.STRENGTH.name,
        description = "",
        instructions = encodeList(emptyList()),
        tips = encodeList(emptyList()),
        videoUrl = null,
        imageStart = null,
        imagePeak = null,
        imageMain = null,
        licenseAuthor = null,
        licenseName = null,
        licenseUrl = null,
        searchText = searchText(trimmed, emptyList()),
        isCustom = true,
        archived = false,
        userEdited = false,
    )
}
