package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutHistoryRepository
import me.chinmaysingh.pewceps.feature.workouts.FakeWorkoutsRepository
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DebugWorkoutSeederTest {
    private val now = Instant.parse("2026-12-16T12:00:00Z")

    @Test
    fun `seeds ten workouts over three weeks linked to routines named Push Pull Legs`() = runTest {
        val routines = FakeWorkoutsRepository(listOf(RoutineSummary("rp", "Push", null, emptyList()), RoutineSummary("rl", "Legs", null, emptyList())))
        val history = FakeWorkoutHistoryRepository()
        assertEquals(10, DebugWorkoutSeeder(routines, history).seedIfEmpty(now, ZoneOffset.UTC))
        val items = history.history.first()
        assertEquals(10, items.size)
        assertEquals(setOf("rp", "rl", null), items.map { it.routineId }.toSet())
        assertEquals(setOf("Push", "Pull", "Legs"), items.map { it.name }.toSet())
        assertTrue(items.all { it.startedAt >= now.minusSeconds(21 * 86400L) && it.startedAt <= now })
    }

    @Test
    fun `does nothing when finished workouts exist`() = runTest {
        val history = FakeWorkoutHistoryRepository()
        val seeder = DebugWorkoutSeeder(FakeWorkoutsRepository(), history)
        seeder.seedIfEmpty(now, ZoneOffset.UTC)
        assertEquals(0, seeder.seedIfEmpty(now, ZoneOffset.UTC))
        assertEquals(10, history.inserted.size)
    }
}
