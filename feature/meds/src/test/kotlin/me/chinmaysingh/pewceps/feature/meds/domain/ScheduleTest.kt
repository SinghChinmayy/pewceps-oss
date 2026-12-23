package me.chinmaysingh.pewceps.feature.meds.domain

import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Monday 14 Dec 2026. */
private val Mon: LocalDate = LocalDate.of(2026, 12, 14)
private val settings = MedsSettings() // training Mon, Wed, Fri at 18:30 for 60 min

private fun dose(index: Int = 0, slot: Slot = Slot.MORNING, time: Int = 480, amount: Double? = 1.0, unit: String? = "capsule") =
    DosePlan(index, slot, null, time, amount, unit, remind = true)

private fun plan(
    from: LocalDate = Mon.minusDays(30),
    schedule: ScheduleKind = ScheduleKind.DAILY,
    active: Boolean = true,
    days: Set<DayOfWeek> = emptySet(),
    everyX: Int = 1,
    anchor: LocalDate = from,
    courseEnd: LocalDate? = null,
    doses: List<DosePlan> = listOf(dose()),
) = ItemPlan("omega", from, active, schedule, days, everyX, anchor, courseEnd, doses)

class ScheduleTest {
    @Test
    fun `every day is due every day`() {
        assertTrue(plan().isDue(Mon, settings))
        assertTrue(plan().isDue(Mon.plusDays(5), settings))
    }

    @Test
    fun `specific days are due only on those weekdays`() {
        val p = plan(schedule = ScheduleKind.WEEKDAYS, days = setOf(DayOfWeek.TUESDAY, DayOfWeek.SATURDAY))
        assertEquals(listOf(false, true, false, false, false, true, false), (0L..6L).map { p.isDue(Mon.plusDays(it), settings) })
    }

    @Test
    fun `training and rest days follow the meds settings`() {
        val training = plan(schedule = ScheduleKind.TRAINING)
        val rest = plan(schedule = ScheduleKind.REST)
        val week = (0L..6L).map { Mon.plusDays(it) }
        assertEquals(listOf(true, false, true, false, true, false, false), week.map { training.isDue(it, settings) })
        assertEquals(listOf(false, true, false, true, false, true, true), week.map { rest.isDue(it, settings) })
    }

    @Test
    fun `every x days counts from the anchor day`() {
        val p = plan(schedule = ScheduleKind.EVERY_X, everyX = 3, anchor = Mon)
        assertEquals(listOf(true, false, false, true, false, false, true), (0L..6L).map { p.isDue(Mon.plusDays(it), settings) })
        assertFalse(p.isDue(Mon.minusDays(1), settings))
    }

    @Test
    fun `as needed is never due, stopped is never due, and nothing is due after the course ends`() {
        assertFalse(plan(schedule = ScheduleKind.AS_NEEDED).isDue(Mon, settings))
        assertFalse(plan(active = false).isDue(Mon, settings))
        val course = plan(courseEnd = Mon)
        assertTrue(course.isDue(Mon, settings))
        assertFalse(course.isDue(Mon.plusDays(1), settings))
    }

    @Test
    fun `the plan in force is the latest entry on or before the day`() {
        val old = plan(from = Mon.minusDays(10), doses = listOf(dose(amount = 1.0)))
        val new = plan(from = Mon, doses = listOf(dose(slot = Slot.EVENING, time = 1080, amount = 2.0)))
        val plans = listOf(new, old)
        assertEquals(1.0, plans.planOn(Mon.minusDays(1))!!.doses.single().amount)
        assertEquals(2.0, plans.planOn(Mon)!!.doses.single().amount)
        assertNull(plans.planOn(Mon.minusDays(11)))
    }

    @Test
    fun `a stop and a restart leave a gap with nothing due`() {
        val plans = listOf(
            plan(from = Mon.minusDays(20)),
            plan(from = Mon.minusDays(10), active = false),
            plan(from = Mon),
        )
        val due = { d: LocalDate -> dosesDue(d, mapOf("omega" to plans), settings) }
        assertEquals(1, due(Mon.minusDays(11)).size)
        assertEquals(0, due(Mon.minusDays(5)).size)
        assertEquals(1, due(Mon).size)
    }

    @Test
    fun `doses due come in time order across items`() {
        val plans = mapOf(
            "calcium" to listOf(plan(doses = listOf(dose(slot = Slot.NIGHT, time = 1260))).copy(itemId = "calcium")),
            "omega" to listOf(plan(doses = listOf(dose(1, Slot.EVENING, 1080), dose(0, Slot.MORNING, 480)))),
        )
        val due = dosesDue(Mon, plans, settings)
        assertEquals(listOf("omega" to 480, "omega" to 1080, "calcium" to 1260), due.map { it.itemId to it.dose.timeMin })
    }

    @Test
    fun `workout slots take their time from gym time and session length`() {
        assertEquals(18 * 60, Slot.PRE_WORKOUT.defaultTime(settings))
        assertEquals(19 * 60 + 30, Slot.POST_WORKOUT.defaultTime(settings))
        assertEquals(12 * 60, Slot.AFTERNOON.defaultTime(settings))
    }

    @Test
    fun `dose state separates taken, skipped, open today and not taken on a past day`() {
        val log = { s: LogStatus -> DoseLog("l", Mon, "omega", 0, s, 1.0, "capsule", 0L) }
        assertEquals(DoseState.TAKEN, doseState(log(LogStatus.TAKEN), Mon.minusDays(1), Mon))
        assertEquals(DoseState.SKIPPED, doseState(log(LogStatus.SKIPPED), Mon.minusDays(1), Mon))
        assertEquals(DoseState.OPEN, doseState(null, Mon, Mon))
        assertEquals(DoseState.NOT_TAKEN, doseState(null, Mon.minusDays(1), Mon))
        assertEquals(DoseState.UPCOMING, doseState(null, Mon.plusDays(1), Mon))
    }
}
