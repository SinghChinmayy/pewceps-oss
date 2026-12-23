package me.chinmaysingh.pewceps.feature.workouts.ui.routine

import me.chinmaysingh.pewceps.feature.workouts.data.LogType
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineExercise
import me.chinmaysingh.pewceps.feature.workouts.data.RoutineSet
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RoutineFormatTest {
    @Test
    fun `duration formats as m ss`() {
        assertEquals("1:30", formatDuration(90))
        assertEquals("0:05", formatDuration(5))
        assertEquals("5:00", formatDuration(300))
        assertEquals("60:00", formatDuration(3600))
    }

    @Test
    fun `duration parses seconds or m ss`() {
        assertEquals(90, parseDuration("90"))
        assertEquals(90, parseDuration("1:30"))
        assertEquals(45, parseDuration("0:45"))
        assertEquals(65, parseDuration(" 1:5 "))
        assertNull(parseDuration(""))
        assertNull(parseDuration("abc"))
        assertNull(parseDuration("1:75"))
        assertNull(parseDuration("-3"))
    }

    @Test
    fun `numbers drop a trailing zero`() {
        assertEquals("60", formatNumber(60.0))
        assertEquals("62.5", formatNumber(62.5))
        assertEquals("0.33", formatNumber(0.333))
    }

    @Test
    fun `distance is stored in metres and shown in km`() {
        assertEquals("2.5", formatKm(2500.0))
        assertEquals(2500.0, parseKm("2.5"))
        assertEquals(2500.0, parseKm("2,5"))
        assertNull(parseKm(""))
    }

    @Test
    fun `columns follow the log type`() {
        assertEquals(listOf(SetColumn.Set, SetColumn.Kg, SetColumn.Reps), columnsFor(LogType.WEIGHT_REPS))
        assertEquals(listOf(SetColumn.Set, SetColumn.PlusKg, SetColumn.Reps), columnsFor(LogType.BODYWEIGHT_REPS))
        assertEquals(listOf(SetColumn.Set, SetColumn.MinusKg, SetColumn.Reps), columnsFor(LogType.ASSISTED_REPS))
        assertEquals(listOf(SetColumn.Set, SetColumn.Time), columnsFor(LogType.DURATION))
        assertEquals(listOf(SetColumn.Set, SetColumn.Km, SetColumn.Time), columnsFor(LogType.DISTANCE_DURATION))
    }

    @Test
    fun `read only cells`() {
        val set = RoutineSet(null, weightKg = 60.0, reps = 8, durationSeconds = 90, distanceM = 2500.0)
        assertEquals("60", cellText(SetColumn.Kg, 0, set))
        assertEquals("8", cellText(SetColumn.Reps, 0, set))
        assertEquals("1:30", cellText(SetColumn.Time, 0, set))
        assertEquals("2.5", cellText(SetColumn.Km, 0, set))
        assertEquals("1", cellText(SetColumn.Set, 0, set))
    }

    @Test
    fun `blank cells show a dash and an unloaded bodyweight set shows BW`() {
        val blank = RoutineSet(null)
        assertEquals("–", cellText(SetColumn.Kg, 0, blank))
        assertEquals("–", cellText(SetColumn.Reps, 0, blank))
        assertEquals("BW", cellText(SetColumn.PlusKg, 0, blank))
        assertEquals("10", cellText(SetColumn.PlusKg, 0, RoutineSet(null, weightKg = 10.0)))
    }

    @Test
    fun `rest options start at off then 0 30 up to 5 00`() {
        assertEquals(null, RestOptions.first())
        assertEquals(30, RestOptions[1])
        assertEquals(45, RestOptions[2])
        assertEquals(300, RestOptions.last())
        assertEquals("Off", formatRest(null))
        assertEquals("1:30", formatRest(90))
    }

    private fun line(group: Int?) = RoutineExercise(null, "x", "x", LogType.WEIGHT_REPS, null, null, "", group, emptyList())

    @Test
    fun `tidy groups drops single member groups and renumbers`() {
        val result = tidySupersets(listOf(line(5), line(null), line(7), line(7)))
        assertEquals(listOf(null, null, 1, 1), result.map { it.supersetGroup })
    }

    @Test
    fun `superset with next joins two lines`() {
        val result = supersetWithNext(listOf(line(null), line(null), line(null)), 1)
        assertEquals(listOf(null, 1, 1), result.map { it.supersetGroup })
    }

    @Test
    fun `superset with next extends an existing group`() {
        val result = supersetWithNext(listOf(line(1), line(1), line(null)), 1)
        assertEquals(listOf(1, 1, 1), result.map { it.supersetGroup })
    }

    @Test
    fun `superset with next merges two groups`() {
        val result = supersetWithNext(listOf(line(1), line(1), line(2), line(2)), 1)
        assertEquals(listOf(1, 1, 1, 1), result.map { it.supersetGroup })
    }

    @Test
    fun `remove from superset clears the group when one member is left`() {
        val result = removeFromSuperset(listOf(line(1), line(1)), 0)
        assertEquals(listOf(null, null), result.map { it.supersetGroup })
        val three = removeFromSuperset(listOf(line(1), line(1), line(1)), 2)
        assertEquals(listOf(1, 1, null), three.map { it.supersetGroup })
    }

    @Test
    fun `moving a line out of its group takes it out of the superset`() {
        val moved = moveLine(listOf(line(1), line(1), line(null)), 1, 1)
        assertEquals(listOf(null, null, null), moved.map { it.supersetGroup }) // group of two left with one member
        val inside = moveLine(listOf(line(1), line(1), line(1), line(null)), 0, 1)
        assertEquals(listOf(1, 1, 1, null), inside.map { it.supersetGroup })
    }

    @Test
    fun `moving past the ends does nothing`() {
        val lines = listOf(line(null), line(null))
        assertEquals(lines, moveLine(lines, 0, -1))
        assertEquals(lines, moveLine(lines, 1, 1))
    }
}
