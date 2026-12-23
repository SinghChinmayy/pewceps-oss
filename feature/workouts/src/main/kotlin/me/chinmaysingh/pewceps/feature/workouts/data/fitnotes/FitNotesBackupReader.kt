package me.chinmaysingh.pewceps.feature.workouts.data.fitnotes

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.chinmaysingh.pewceps.core.common.KG_PER_LB
import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID
import javax.inject.Inject
import kotlin.math.roundToInt

private val SQLITE_HEADER = "SQLite format 3\u0000".encodeToByteArray()
private val REQUIRED_TABLES = setOf("exercise", "Category", "training_log")
private val WORKOUT_TIME_FORMATS = listOf(
    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"),
    DateTimeFormatter.ISO_LOCAL_DATE_TIME,
)

interface FitNotesBackupSource {
    suspend fun read(uri: Uri): FitNotesBackup
}

/**
 * Reads a `.fitnotes` SQLite backup from a SAF [Uri] or [File] without altering the source file.
 * Runs I/O on [Dispatchers.IO].
 */
class FitNotesBackupReader @Inject constructor(
    @ApplicationContext private val context: Context,
) : FitNotesBackupSource {

    override suspend fun read(uri: Uri): FitNotesBackup = withContext(Dispatchers.IO) {
        val displayName = resolveDisplayName(uri) ?: "FitNotes backup"
        val tempFile = File(context.cacheDir, "fitnotes-import-${UUID.randomUUID()}.db")
        try {
            openUriStream(uri)?.use { input ->
                tempFile.outputStream().use { output -> input.copyTo(output) }
            } ?: throw FitNotesParseException.NotFitNotesFile()
            readFile(tempFile, displayName)
        } finally {
            tempFile.delete()
        }
    }

    private fun openUriStream(uri: Uri): InputStream? = when (uri.scheme) {
        "file" -> uri.path?.let { File(it) }?.takeIf { it.isFile }?.let(::FileInputStream)
        else -> context.contentResolver.openInputStream(uri)
    }

    /** Parses an already-local `.fitnotes` SQLite [file]. Exposed for Robolectric unit tests. */
    fun readFile(file: File, fileName: String = file.name, zone: ZoneId = ZoneId.systemDefault()): FitNotesBackup {
        if (!hasSqliteHeader(file)) throw FitNotesParseException.NotFitNotesFile()
        val db = try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
        } catch (e: SQLiteException) {
            throw FitNotesParseException.NotFitNotesFile(e)
        }
        return db.use { parseDatabase(it, fileName, zone) }
    }

    private fun resolveDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.path?.let { File(it).name }?.takeIf { it.isNotBlank() }
        }
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) return cursor.getString(0)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun hasSqliteHeader(file: File): Boolean {
        if (!file.isFile || file.length() < SQLITE_HEADER.size) return false
        val header = ByteArray(SQLITE_HEADER.size)
        val read = file.inputStream().use { stream: InputStream -> stream.read(header) }
        return read == SQLITE_HEADER.size && header.contentEquals(SQLITE_HEADER)
    }

    private fun parseDatabase(db: SQLiteDatabase, fileName: String, zone: ZoneId): FitNotesBackup {
        val tables = existingTables(db)
        if (!tables.containsAll(REQUIRED_TABLES)) {
            throw FitNotesParseException.NotFitNotesFile()
        }

        val categories = readCategories(db)
        val rawExercises = readExercises(db, categories)
        val setComments = if ("Comment" in tables) readSetComments(db) else emptyMap()
        val workoutComments = if ("WorkoutComment" in tables) readWorkoutComments(db) else emptyMap()
        val workoutTimes = if ("WorkoutTime" in tables) readWorkoutTimes(db, zone) else emptyMap()
        val supersetMap = if ("WorkoutGroup" in tables && "WorkoutGroupExercise" in tables) {
            readSupersets(db)
        } else {
            emptyMap()
        }

        val rawLogs = readTrainingLogs(db)
        if (rawLogs.isEmpty()) throw FitNotesParseException.EmptyBackup()

        val logsByExercise = rawLogs.groupBy { it.exerciseId }
        val logsByDate = rawLogs.groupBy { it.date }

        val usedExercises = LinkedHashMap<Long, FitNotesExercise>()
        val workouts = ArrayList<FitNotesWorkout>()
        var totalSets = 0

        for ((date, dayLogs) in logsByDate.entries.sortedBy { it.key }) {
            val groupedByExercise = LinkedHashMap<Long, MutableList<RawLogRow>>()
            for (row in dayLogs) {
                groupedByExercise.getOrPut(row.exerciseId) { ArrayList() }.add(row)
            }

            val daySupersets = assignDaySupersetNumbers(groupedByExercise.keys, supersetMap[date].orEmpty())
            val workoutExercises = ArrayList<FitNotesWorkoutExercise>()
            val categorySetCounts = LinkedHashMap<String, Int>()

            for ((exerciseId, rows) in groupedByExercise) {
                val rawEx = rawExercises[exerciseId] ?: continue
                val inferredLogType = inferLogType(rawEx, logsByExercise[exerciseId].orEmpty())
                val notes = LinkedHashSet<String>()
                val convertedSets = ArrayList<FitNotesSet>()

                for (row in rows) {
                    setComments[row.id]?.let { if (it.isNotBlank()) notes += it.trim() }
                    if (row.isAllZero()) continue
                    convertedSets += convertSet(row, inferredLogType)
                }

                if (convertedSets.isEmpty()) continue

                totalSets += convertedSets.size
                categorySetCounts[rawEx.categoryName] = (categorySetCounts[rawEx.categoryName] ?: 0) + convertedSets.size

                val prev = usedExercises[exerciseId]
                usedExercises[exerciseId] = FitNotesExercise(
                    id = exerciseId,
                    name = rawEx.name,
                    categoryName = rawEx.categoryName,
                    exerciseTypeId = rawEx.exerciseTypeId,
                    inferredLogType = inferredLogType,
                    setCount = (prev?.setCount ?: 0) + convertedSets.size,
                )

                workoutExercises += FitNotesWorkoutExercise(
                    fitNotesExerciseId = exerciseId,
                    supersetGroup = daySupersets[exerciseId],
                    note = notes.joinToString("; "),
                    sets = convertedSets,
                )
            }

            if (workoutExercises.isEmpty()) continue

            val (startedAt, endedAt) = workoutTimes[date] ?: defaultTimesForDate(date, zone)
            val derivedName = deriveWorkoutName(categorySetCounts)
            workouts += FitNotesWorkout(
                date = date,
                name = derivedName,
                startedAt = startedAt,
                endedAt = endedAt,
                note = workoutComments[date].orEmpty(),
                exercises = workoutExercises,
            )
        }

        if (workouts.isEmpty()) throw FitNotesParseException.EmptyBackup()

        return FitNotesBackup(
            fileName = fileName,
            exercises = usedExercises.values.sortedByDescending { it.setCount },
            workouts = workouts,
            totalSets = totalSets,
        )
    }

    private fun existingTables(db: SQLiteDatabase): Set<String> {
        val result = HashSet<String>()
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            while (cursor.moveToNext()) {
                result += cursor.getString(0)
            }
        }
        return result
    }

    private fun readCategories(db: SQLiteDatabase): Map<Long, String> {
        val map = HashMap<Long, String>()
        db.rawQuery("SELECT _id, name FROM Category", null).use { cursor ->
            while (cursor.moveToNext()) {
                map[cursor.getLong(0)] = cursor.getString(1).orEmpty().trim()
            }
        }
        return map
    }

    private fun readExercises(db: SQLiteDatabase, categories: Map<Long, String>): Map<Long, RawExerciseRow> {
        val map = HashMap<Long, RawExerciseRow>()
        db.rawQuery("SELECT _id, name, category_id, exercise_type_id FROM exercise", null).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val name = cursor.getString(1).orEmpty().trim()
                val categoryId = cursor.getLong(2)
                val typeId = cursor.getInt(3)
                if (name.isNotEmpty()) {
                    map[id] = RawExerciseRow(
                        id = id,
                        name = name,
                        categoryName = categories[categoryId] ?: "",
                        exerciseTypeId = typeId,
                    )
                }
            }
        }
        return map
    }

    private fun readSetComments(db: SQLiteDatabase): Map<Long, String> {
        val map = HashMap<Long, String>()
        db.rawQuery("SELECT owner_id, comment FROM Comment WHERE owner_type_id = 1 ORDER BY _id", null).use { cursor ->
            while (cursor.moveToNext()) {
                val ownerId = cursor.getLong(0)
                val comment = cursor.getString(1)?.trim().orEmpty()
                if (comment.isNotEmpty()) {
                    val existing = map[ownerId]
                    map[ownerId] = if (existing == null) comment else "$existing; $comment"
                }
            }
        }
        return map
    }

    private fun readWorkoutComments(db: SQLiteDatabase): Map<LocalDate, String> {
        val map = HashMap<LocalDate, String>()
        db.rawQuery("SELECT date, comment FROM WorkoutComment ORDER BY _id", null).use { cursor ->
            while (cursor.moveToNext()) {
                val date = parseLocalDate(cursor.getString(0)) ?: continue
                val comment = cursor.getString(1)?.trim().orEmpty()
                if (comment.isNotEmpty()) {
                    val existing = map[date]
                    map[date] = if (existing == null) comment else "$existing\n$comment"
                }
            }
        }
        return map
    }

    private fun readWorkoutTimes(db: SQLiteDatabase, zone: ZoneId): Map<LocalDate, Pair<Instant, Instant>> {
        val map = HashMap<LocalDate, Pair<Instant, Instant>>()
        db.rawQuery("SELECT workout_date, start_date_time, end_date_time FROM WorkoutTime", null).use { cursor ->
            while (cursor.moveToNext()) {
                val date = parseLocalDate(cursor.getString(0)) ?: continue
                val start = parseLocalDateTime(cursor.getString(1))?.atZone(zone)?.toInstant() ?: continue
                val end = parseLocalDateTime(cursor.getString(2))?.atZone(zone)?.toInstant() ?: start
                map[date] = start to if (end.isBefore(start)) start else end
            }
        }
        return map
    }

    private fun readSupersets(db: SQLiteDatabase): Map<LocalDate, Map<Long, Long>> {
        val result = HashMap<LocalDate, MutableMap<Long, Long>>()
        db.rawQuery(
            "SELECT ge.date, ge.exercise_id, ge.workout_group_id " +
                "FROM WorkoutGroupExercise ge " +
                "JOIN WorkoutGroup g ON g._id = ge.workout_group_id " +
                "ORDER BY ge._id",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val date = parseLocalDate(cursor.getString(0)) ?: continue
                val exerciseId = cursor.getLong(1)
                val groupId = cursor.getLong(2)
                result.getOrPut(date) { LinkedHashMap() }[exerciseId] = groupId
            }
        }
        return result
    }

    private fun readTrainingLogs(db: SQLiteDatabase): List<RawLogRow> {
        val rows = ArrayList<RawLogRow>()
        db.rawQuery(
            "SELECT _id, exercise_id, date, metric_weight, reps, unit, distance, duration_seconds " +
                "FROM training_log ORDER BY date ASC, _id ASC",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val date = parseLocalDate(cursor.getString(2)) ?: continue
                rows += RawLogRow(
                    id = cursor.getLong(0),
                    exerciseId = cursor.getLong(1),
                    date = date,
                    metricWeight = cursor.getDouble(3),
                    reps = cursor.getInt(4),
                    unit = cursor.getInt(5),
                    distance = cursor.getDouble(6),
                    durationSeconds = cursor.getInt(7),
                )
            }
        }
        return rows
    }

    private fun assignDaySupersetNumbers(
        dayExerciseIds: Collection<Long>,
        rawExerciseToGroup: Map<Long, Long>,
    ): Map<Long, Int> {
        if (rawExerciseToGroup.isEmpty()) return emptyMap()
        val countsByGroup = HashMap<Long, Int>()
        for (exId in dayExerciseIds) {
            val gId = rawExerciseToGroup[exId] ?: continue
            countsByGroup[gId] = (countsByGroup[gId] ?: 0) + 1
        }
        val groupNumbers = LinkedHashMap<Long, Int>()
        val result = HashMap<Long, Int>()
        for (exId in dayExerciseIds) {
            val gId = rawExerciseToGroup[exId] ?: continue
            if ((countsByGroup[gId] ?: 0) < 2) continue
            val number = groupNumbers.getOrPut(gId) { groupNumbers.size + 1 }
            result[exId] = number
        }
        return result
    }

    private fun inferLogType(exercise: RawExerciseRow, allSets: List<RawLogRow>): LogType {
        return when (exercise.exerciseTypeId) {
            1 -> LogType.DISTANCE_DURATION
            3 -> LogType.DURATION
            2 -> if (allSets.any { it.distance > 0.0 }) LogType.DISTANCE_DURATION else LogType.DURATION
            else -> {
                val lower = exercise.name.lowercase()
                when {
                    "assisted" in lower -> LogType.ASSISTED_REPS
                    allSets.any { !it.isAllZero() } &&
                        allSets.filterNot { it.isAllZero() }.all { it.metricWeight <= 0.0 && it.reps > 0 } ->
                        LogType.BODYWEIGHT_REPS
                    else -> LogType.WEIGHT_REPS
                }
            }
        }
    }

    private fun convertSet(row: RawLogRow, logType: LogType): FitNotesSet {
        val rawKg = when (row.unit) {
            1 -> row.metricWeight * KG_PER_LB
            else -> row.metricWeight
        }
        val cleanKg = ((rawKg * 100.0).roundToInt()) / 100.0
        val weightKg = if (cleanKg > 0.0) cleanKg else null
        val reps = if (row.reps > 0) row.reps else null
        val duration = if (row.durationSeconds > 0) row.durationSeconds else null
        val distanceM = if (row.distance > 0.0) row.distance else null
        return when (logType) {
            LogType.WEIGHT_REPS, LogType.BODYWEIGHT_REPS, LogType.ASSISTED_REPS ->
                FitNotesSet(weightKg = weightKg, reps = reps, durationSeconds = duration, distanceM = null)
            LogType.DURATION ->
                FitNotesSet(weightKg = null, reps = null, durationSeconds = duration, distanceM = null)
            LogType.DISTANCE_DURATION ->
                FitNotesSet(weightKg = null, reps = null, durationSeconds = duration, distanceM = distanceM)
        }
    }

    private fun defaultTimesForDate(date: LocalDate, zone: ZoneId): Pair<Instant, Instant> {
        val start = date.atTime(9, 0).atZone(zone).toInstant()
        return start to start
    }

    private fun deriveWorkoutName(categorySetCounts: Map<String, Int>): String {
        val top = categorySetCounts.entries
            .filter { it.key.isNotBlank() }
            .sortedByDescending { it.value }
            .take(2)
            .map { it.key }
        return if (top.isEmpty()) "Workout" else top.joinToString(" & ")
    }

    private fun parseLocalDate(text: String?): LocalDate? =
        text?.trim()?.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    private fun parseLocalDateTime(text: String?): LocalDateTime? {
        val clean = text?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        for (fmt in WORKOUT_TIME_FORMATS) {
            runCatching { return LocalDateTime.parse(clean, fmt) }
        }
        return null
    }

    private data class RawExerciseRow(
        val id: Long,
        val name: String,
        val categoryName: String,
        val exerciseTypeId: Int,
    )

    private data class RawLogRow(
        val id: Long,
        val exerciseId: Long,
        val date: LocalDate,
        val metricWeight: Double,
        val reps: Int,
        val unit: Int,
        val distance: Double,
        val durationSeconds: Int,
    ) {
        fun isAllZero(): Boolean = metricWeight == 0.0 && reps == 0 && distance == 0.0 && durationSeconds == 0
    }
}
