package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import java.util.Locale

/** The columns a set row shows. [Set] is the row number. */
enum class SetColumn { Set, Kg, PlusKg, MinusKg, Reps, Time, Km }

/** Columns per log type (plan logging flow, section 3c). Shared by the detail table and the editor rows. */
fun columnsFor(type: LogType): List<SetColumn> = when (type) {
    LogType.WEIGHT_REPS -> listOf(SetColumn.Set, SetColumn.Kg, SetColumn.Reps)
    LogType.BODYWEIGHT_REPS -> listOf(SetColumn.Set, SetColumn.PlusKg, SetColumn.Reps)
    LogType.ASSISTED_REPS -> listOf(SetColumn.Set, SetColumn.MinusKg, SetColumn.Reps)
    LogType.DURATION -> listOf(SetColumn.Set, SetColumn.Time)
    LogType.DISTANCE_DURATION -> listOf(SetColumn.Set, SetColumn.Km, SetColumn.Time)
}

/** Seconds as m:ss ("1:30"). */
fun formatDuration(seconds: Int): String = "%d:%02d".format(Locale.ROOT, seconds / 60, seconds % 60)

/** "90" is 90 seconds, "1:30" is 90 seconds. Null for blank or invalid text. */
fun parseDuration(text: String): Int? {
    val t = text.trim()
    if (t.isEmpty()) return null
    val parts = t.split(":")
    return when (parts.size) {
        1 -> parts[0].toIntOrNull()?.takeIf { it >= 0 }
        2 -> {
            val m = parts[0].toIntOrNull()?.takeIf { it >= 0 } ?: return null
            val s = parts[1].toIntOrNull()?.takeIf { it in 0..59 } ?: return null
            m * 60 + s
        }
        else -> null
    }
}

/** 60.0 becomes "60", 62.5 stays "62.5"; at most two decimals. */
fun formatNumber(value: Double): String {
    val rounded = Math.round(value * 100) / 100.0
    return if (rounded == Math.floor(rounded)) rounded.toLong().toString() else rounded.toString()
}

fun formatKm(metres: Double): String = formatNumber(metres / 1000.0)

/** Decimal text (comma or dot) to a non-negative number, or null. */
fun parseDecimal(text: String): Double? =
    text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it >= 0 && it.isFinite() }

/** Kilometres typed by the user to metres. */
fun parseKm(text: String): Double? = parseDecimal(text)?.let { it * 1000.0 }

private const val Dash = "–"

/** Text of one read-only cell. Blank values show a dash; an unloaded bodyweight set shows BW. */
fun cellText(column: SetColumn, index: Int, set: RoutineSet): String = when (column) {
    SetColumn.Set -> (index + 1).toString()
    SetColumn.Kg, SetColumn.MinusKg -> set.weightKg?.let(::formatNumber) ?: Dash
    SetColumn.PlusKg -> set.weightKg?.let(::formatNumber) ?: "BW"
    SetColumn.Reps -> set.reps?.toString() ?: Dash
    SetColumn.Time -> set.durationSeconds?.let(::formatDuration) ?: Dash
    SetColumn.Km -> set.distanceM?.let(::formatKm) ?: Dash
}

/** Rest timer choices: Off (null), 0:30 to 2:00 in 15 s steps, then 2:30 to 5:00 in 30 s steps. */
val RestOptions: List<Int?> = listOf<Int?>(null) + (30..120 step 15).toList() + (150..300 step 30).toList()

fun formatRest(seconds: Int?): String = if (seconds == null) "Off" else formatDuration(seconds)

/** Clears groups with fewer than two members and renumbers the rest 1, 2, ... in order of appearance. */
fun tidySupersets(lines: List<RoutineExercise>): List<RoutineExercise> {
    val counts = lines.mapNotNull { it.supersetGroup }.groupingBy { it }.eachCount()
    val numbering = LinkedHashMap<Int, Int>()
    return lines.map { line ->
        val group = line.supersetGroup
        if (group == null || (counts[group] ?: 0) < 2) {
            line.copy(supersetGroup = null)
        } else {
            line.copy(supersetGroup = numbering.getOrPut(group) { numbering.size + 1 })
        }
    }
}

/** Puts the line at [index] and the one after it in one group (merging groups they already belong to). */
fun supersetWithNext(lines: List<RoutineExercise>, index: Int): List<RoutineExercise> {
    if (index !in 0 until lines.lastIndex) return lines
    val a = lines[index].supersetGroup
    val b = lines[index + 1].supersetGroup
    val target = a ?: b ?: ((lines.mapNotNull { it.supersetGroup }.maxOrNull() ?: 0) + 1)
    return tidySupersets(
        lines.mapIndexed { i, line ->
            val g = line.supersetGroup
            if (i == index || i == index + 1 || (g != null && (g == a || g == b))) line.copy(supersetGroup = target) else line
        },
    )
}

fun removeFromSuperset(lines: List<RoutineExercise>, index: Int): List<RoutineExercise> {
    if (index !in lines.indices) return lines
    return tidySupersets(lines.mapIndexed { i, line -> if (i == index) line.copy(supersetGroup = null) else line })
}

/** Moves the line at [index] by [delta] (-1 up, 1 down). A grouped line that leaves its neighbours leaves its superset. */
fun moveLine(lines: List<RoutineExercise>, index: Int, delta: Int): List<RoutineExercise> {
    val to = index + delta
    if (index !in lines.indices || to !in lines.indices) return lines
    val swapped = lines.toMutableList().also { it[index] = lines[to]; it[to] = lines[index] }
    val detached = swapped.mapIndexed { i, line ->
        val g = line.supersetGroup
        val touching = (i == to || i == index) && g != null &&
            swapped.getOrNull(i - 1)?.supersetGroup != g && swapped.getOrNull(i + 1)?.supersetGroup != g
        if (touching) line.copy(supersetGroup = null) else line
    }
    return tidySupersets(detached)
}
