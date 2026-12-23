package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.first
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import javax.inject.Inject

/**
 * Debug builds only. Writes about ten finished workouts over the last three weeks so the Workouts home has a calendar and history
 * to show. Not called by the app: a debug-only menu calls [seedIfEmpty].
 */
class DebugWorkoutSeeder @Inject constructor(
    private val routines: WorkoutsRepository,
    private val history: WorkoutHistoryRepository,
) {
    /** Returns how many workouts were written; 0 when there already are finished workouts. */
    suspend fun seedIfEmpty(now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Int {
        if (history.history.first().isNotEmpty()) return 0
        val routineIds = routines.routines.first().associate { it.name.lowercase() to it.id }
        val today = now.atZone(zone).toLocalDate()
        DAYS_AGO.forEachIndexed { index, daysAgo ->
            val name = NAMES[index % NAMES.size]
            // Evening sessions, but never later than two hours ago: today's one must not start in the future.
            val start = minOf(today.minusDays(daysAgo.toLong()).atTime(LocalTime.of(18, 0)).atZone(zone).toInstant(), now.minusSeconds(7200))
            history.insertFinishedWorkout(name, routineIds[name.lowercase()], start, start.plusSeconds(3600L + index * 120), exercisesFor(name, index))
        }
        return DAYS_AGO.size
    }

    private fun exercisesFor(name: String, index: Int): List<FinishedExercise> {
        val step = index / NAMES.size * 2.5 // a little progress over the weeks
        fun sets(weight: Double, reps: Int, count: Int = 3) = List(count) { FinishedSet(weightKg = weight + step, reps = reps) }
        val warmUp = FinishedSet(SetType.WARMUP, 20.0, 10)
        return when (name) {
            "Push" -> listOf(
                FinishedExercise("rdb:bench-press", listOf(warmUp) + sets(60.0, 8)),
                FinishedExercise("rdb:db-bench-press", sets(22.0, 10)),
            )
            "Pull" -> listOf(
                FinishedExercise("rdb:pull-up", listOf(FinishedSet(reps = 8), FinishedSet(reps = 7), FinishedSet(weightKg = 5.0, reps = 5))),
                FinishedExercise("rdb:lat-pulldown", sets(45.0, 10)),
            )
            else -> listOf(FinishedExercise("rdb:squat", listOf(warmUp) + sets(80.0, 5, 4)))
        }
    }

    private companion object {
        val NAMES = listOf("Push", "Pull", "Legs")
        val DAYS_AGO = listOf(20, 18, 16, 13, 11, 9, 6, 4, 2, 0)
    }
}
