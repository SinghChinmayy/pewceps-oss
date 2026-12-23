package me.chinmaysingh.pewceps.feature.workouts.ui.home

import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HomeCalendarTest {
    private val zone = ZoneId.of("UTC")
    private val today = LocalDate.of(2026, 12, 14)

    private fun workout(id: String, date: LocalDate, hour: Int = 9, name: String = "Workout", routineId: String? = null) =
        Instant.parse("${date}T%02d:00:00Z".format(hour)).let {
            WorkoutHistoryItem(id, routineId, name, it, it.plusSeconds(3600), 3600, 0.0, 0, emptyList())
        }

    private fun grid(
        month: YearMonth = YearMonth.of(2026, 12),
        first: DayOfWeek = DayOfWeek.MONDAY,
        history: List<WorkoutHistoryItem> = emptyList(),
        routineNames: Map<String, String> = emptyMap(),
    ) = buildMonthGrid(month, first, today, history, routineNames, zone)

    @Test
    fun `december 2026 starts on tuesday so monday-first has one leading blank`() {
        val g = grid()
        assertEquals(1, g.leadingBlanks)
        assertEquals(31, g.days.size)
        assertEquals(DayOfWeek.entries, g.weekdays)
    }

    @Test
    fun `sunday-first puts the weekday header and blanks in sunday order`() {
        val g = grid(first = DayOfWeek.SUNDAY)
        assertEquals(DayOfWeek.SUNDAY, g.weekdays.first())
        assertEquals(DayOfWeek.SATURDAY, g.weekdays.last())
        assertEquals(2, g.leadingBlanks)
    }

    @Test
    fun `leading blanks are right for a month starting on each weekday with monday first`() {
        // 2026: Jun 1 Mon, Sep 1 Tue, Apr 1 Wed, Oct 1 Thu, May 1 Fri, Aug 1 Sat, Feb 1 Sun
        val cases = mapOf(6 to 0, 9 to 1, 4 to 2, 10 to 3, 5 to 4, 8 to 5, 2 to 6)
        cases.forEach { (month, blanks) -> assertEquals(blanks, grid(YearMonth.of(2026, month)).leadingBlanks, "month $month") }
    }

    @Test
    fun `rows are padded to full weeks`() {
        val g = grid()
        assertTrue(g.rows.all { it.size == 7 })
        assertNull(g.rows.first().first())
        assertEquals(5, g.rows.size)
        assertEquals(1, g.rows.first()[1]?.date?.dayOfMonth)
    }

    @Test
    fun `february 2027 monday-first fits four rows`() {
        assertEquals(4, grid(YearMonth.of(2027, 2)).rows.size)
    }

    @Test
    fun `today is flagged and later days are future`() {
        val g = grid()
        assertTrue(g.days[13].isToday)
        assertFalse(g.days[12].isToday)
        assertFalse(g.days[13].isFuture)
        assertTrue(g.days[14].isFuture)
    }

    @Test
    fun `a trained day is labelled with the routine name when the routine exists`() {
        val g = grid(
            history = listOf(workout("a", LocalDate.of(2026, 12, 10), name = "Old name", routineId = "r1")),
            routineNames = mapOf("r1" to "Legs"),
        )
        val day = g.days[9]
        assertTrue(day.trained)
        assertEquals("Legs", day.label)
        assertEquals(1, day.workoutCount)
    }

    @Test
    fun `a trained day falls back to the workout name`() {
        val g = grid(history = listOf(workout("a", LocalDate.of(2026, 12, 3), name = "Workout")))
        assertEquals("Workout", g.days[2].label)
        assertNull(g.days[3].label)
        assertFalse(g.days[3].trained)
    }

    @Test
    fun `several workouts on one day show the first one's name and the count`() {
        val d = LocalDate.of(2026, 12, 9)
        val g = grid(
            history = listOf(
                workout("late", d, hour = 18, name = "Evening"),
                workout("early", d, hour = 7, name = "Morning"),
            ),
        )
        assertEquals("Morning", g.days[8].label)
        assertEquals(2, g.days[8].workoutCount)
    }

    @Test
    fun `workouts of other months are not on the grid`() {
        val g = grid(history = listOf(workout("a", LocalDate.of(2026, 11, 30))))
        assertTrue(g.days.none { it.trained })
    }

    @Test
    fun `a late evening workout lands on its local day`() {
        val ist = ZoneId.of("Asia/Kolkata")
        val item = workout("a", LocalDate.of(2026, 12, 9), hour = 22) // 03:30 on the 10th in IST
        val g = buildMonthGrid(YearMonth.of(2026, 12), DayOfWeek.MONDAY, today, listOf(item), emptyMap(), ist)
        assertTrue(g.days[9].trained)
        assertFalse(g.days[8].trained)
    }

    @Test
    fun `filtering by day keeps only that day and null keeps everything`() {
        val a = workout("a", LocalDate.of(2026, 12, 9))
        val b = workout("b", LocalDate.of(2026, 12, 10))
        assertEquals(listOf(b), filterHistoryByDay(listOf(a, b), LocalDate.of(2026, 12, 10), zone))
        assertEquals(listOf(a, b), filterHistoryByDay(listOf(a, b), null, zone))
    }

    @Test
    fun `trained dates are the local days with a workout`() {
        val items = listOf(workout("a", LocalDate.of(2026, 12, 9)), workout("b", LocalDate.of(2026, 12, 9), hour = 12))
        assertEquals(setOf(LocalDate.of(2026, 12, 9)), trainedDates(items, zone))
    }
}
