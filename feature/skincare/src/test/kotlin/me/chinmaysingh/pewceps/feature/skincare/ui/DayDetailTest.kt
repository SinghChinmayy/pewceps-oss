package me.chinmaysingh.pewceps.feature.skincare.ui

import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.ProductPlan
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.day.buildDayDetail
import org.junit.Test
import java.time.DayOfWeek
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DayDetailTest {
    private val monday = Today.minusDays(2)

    @Test
    fun `a past day lists both routines with each product's status and check-in`() {
        val logs = listOf(
            UsageLog(monday, Period.EVENING, FaceWash.id, UsageStatus.USED),
            UsageLog(monday, Period.EVENING, Retinol.id, UsageStatus.SKIPPED),
        )
        val checkIns = listOf(
            CheckIn(monday, Period.EVENING, Feel.CHANGES, setOf(Symptom.DRYNESS, Symptom.REDNESS), "Cheeks dry"),
            CheckIn(monday, Period.MORNING, Feel.NORMAL),
        )
        val detail = buildDayDetail(monday, Today, SampleProducts, logs, checkIns)
        assertEquals("Mon 14 Dec", detail.title)
        assertEquals("Daily record", detail.subtitle)

        val morning = detail.sections[0]
        assertEquals("Morning", morning.title)
        assertEquals("0 of 3 used", morning.summary)
        assertEquals(listOf("Not logged"), morning.rows.map { it.status }.distinct())
        assertEquals("Normal", morning.checkIn)

        val evening = detail.sections[1]
        assertEquals("1 of 4 used", evening.summary)
        assertEquals(
            listOf("Gentle face wash" to "Used", "Retinol cream" to "Skipped", "Moisturizer" to "Not logged", "Eye cream" to "Not logged"),
            evening.rows.map { it.name to it.status },
        )
        assertEquals("Changes: Dryness, Redness", evening.checkIn)
        assertEquals("Cheeks dry", evening.note)
    }

    @Test
    fun `a check-in that was not recorded says so`() {
        val detail = buildDayDetail(monday, Today, SampleProducts, emptyList(), emptyList())
        assertEquals("Not recorded", detail.sections[0].checkIn)
        assertEquals("", detail.sections[0].note)
    }

    @Test
    fun `a future day shows the plan only`() {
        val friday = Today.plusDays(2)
        val detail = buildDayDetail(friday, Today, SampleProducts, emptyList(), emptyList())
        assertEquals("Planned routines. Nothing logged yet", detail.subtitle)
        assertEquals("3 planned", detail.sections[0].summary)
        assertEquals(listOf("Planned"), detail.sections[1].rows.map { it.status }.distinct())
        assertNull(detail.sections[0].checkIn)
    }

    @Test
    fun `today's unlogged products are not yet, not missed`() {
        val detail = buildDayDetail(Today, Today, SampleProducts, emptyList(), emptyList())
        assertEquals("Today", detail.subtitle)
        assertEquals(listOf("Not yet"), detail.sections[0].rows.map { it.status }.distinct())
    }

    @Test
    fun `a day reads the plan that was in force then`() {
        val edited = Retinol.copy(
            periods = setOf(Period.MORNING),
            days = setOf(DayOfWeek.FRIDAY),
            plans = listOf(
                ProductPlan(Today.minusDays(30), setOf(Period.EVENING), setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
                ProductPlan(Today, setOf(Period.MORNING), setOf(DayOfWeek.FRIDAY)),
            ),
        )
        val past = buildDayDetail(monday, Today, listOf(edited), emptyList(), emptyList())
        assertEquals(listOf("Retinol cream"), past.sections[1].rows.map { it.name })
        val after = buildDayDetail(Today.plusDays(2), Today, listOf(edited), emptyList(), emptyList())
        assertEquals(listOf("Retinol cream"), after.sections[0].rows.map { it.name })
        assertEquals("Nothing planned", after.sections[1].summary)
    }
}
