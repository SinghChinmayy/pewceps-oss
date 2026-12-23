package me.chinmaysingh.pewceps.feature.skincare.ui

import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.ProductPlan
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.DayMark
import me.chinmaysingh.pewceps.feature.skincare.ui.today.RowStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.WeekMark
import me.chinmaysingh.pewceps.feature.skincare.ui.today.buildTodayState
import me.chinmaysingh.pewceps.feature.skincare.ui.today.dayMarkOf
import me.chinmaysingh.pewceps.feature.skincare.ui.today.weekOffsetOf
import me.chinmaysingh.pewceps.feature.skincare.ui.today.weekTitle
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private typealias Product = me.chinmaysingh.pewceps.feature.skincare.data.Product

class TodayStateTest {
    private val monday = Today.minusDays(2)

    private fun state(
        logs: List<UsageLog> = emptyList(),
        checkIns: List<CheckIn> = emptyList(),
        products: List<Product> = SampleProducts,
        offset: Int = 0,
        selected: LocalDate? = null,
        today: LocalDate = Today,
    ) = buildTodayState(today, products, logs, checkIns, offset, selected)

    private fun log(date: LocalDate, period: Period, product: Product, status: UsageStatus) = UsageLog(date, period, product.id, status)

    @Test
    fun `both routines are built together, sorted by step with products without a step last`() {
        val s = state()
        assertEquals(listOf(Period.MORNING, Period.EVENING), s.sections.map { it.period })
        assertEquals(listOf("Gentle face wash", "Moisturizer", "SPF 50"), s.section(Period.MORNING)!!.rows.map { it.name })
        assertEquals(listOf("Gentle face wash", "Retinol cream", "Moisturizer", "Eye cream"), s.section(Period.EVENING)!!.rows.map { it.name })
        assertEquals("Wed 16 Dec", s.dateLabel)
    }

    @Test
    fun `each routine counts its own used products`() {
        val s = state(
            listOf(
                log(Today, Period.EVENING, FaceWash, UsageStatus.USED),
                log(Today, Period.MORNING, FaceWash, UsageStatus.USED),
                log(Today, Period.MORNING, Sunscreen, UsageStatus.USED),
            ),
        )
        assertEquals("2/3 used", s.section(Period.MORNING)!!.countLabel)
        assertEquals("1/4 used", s.section(Period.EVENING)!!.countLabel)
        assertEquals(RowStatus.USED, s.section(Period.EVENING)!!.rows.first { it.id == FaceWash.id }.status)
    }

    @Test
    fun `only products planned today show`() {
        val thursday = state(today = Today.plusDays(1))
        assertFalse(thursday.section(Period.EVENING)!!.rows.any { it.name == "Retinol cream" })
    }

    @Test
    fun `a skipped product says so, and mark all stays on while others are pending`() {
        val s = state(listOf(log(Today, Period.MORNING, Sunscreen, UsageStatus.SKIPPED)))
        val morning = s.section(Period.MORNING)!!
        val row = morning.rows.first { it.id == Sunscreen.id }
        assertEquals(RowStatus.SKIPPED, row.status)
        assertEquals("SPF 50, Protect, skipped today", row.description)
        assertTrue(morning.canMarkAll, "two are still pending")
    }

    @Test
    fun `mark all is off once everything is used or skipped`() {
        val logs = listOf(
            log(Today, Period.MORNING, FaceWash, UsageStatus.USED),
            log(Today, Period.MORNING, Moisturizer, UsageStatus.USED),
            log(Today, Period.MORNING, Sunscreen, UsageStatus.SKIPPED),
        )
        assertFalse(state(logs).section(Period.MORNING)!!.canMarkAll)
    }

    @Test
    fun `a routine with nothing planned says so`() {
        val s = state(products = listOf(Sunscreen))
        val evening = s.section(Period.EVENING)!!
        assertTrue(evening.rows.isEmpty())
        assertEquals("", evening.countLabel)
        assertEquals("Nothing planned this evening", evening.emptyTitle)
        assertFalse(evening.canMarkAll)
    }

    @Test
    fun `the check-in of each routine fills its own section`() {
        val s = state(checkIns = listOf(CheckIn(Today, Period.EVENING, Feel.CHANGES, setOf(Symptom.DRYNESS), "Cheeks dry")))
        val evening = s.section(Period.EVENING)!!
        assertEquals(Feel.CHANGES, evening.feel)
        assertEquals(setOf(Symptom.DRYNESS), evening.symptoms)
        assertEquals("Cheeks dry", evening.note)
        assertNull(s.section(Period.MORNING)!!.feel)
    }

    @Test
    fun `no products means the first-run state`() {
        val s = state(products = emptyList())
        assertFalse(s.hasProducts)
        assertTrue(s.schedule.isEmpty())
    }

    // Week overview.

    @Test
    fun `the week runs Monday to Sunday and marks today`() {
        val week = state().week!!
        assertEquals("This week", week.title)
        assertEquals((0L..6L).map { monday.plusDays(it) }, week.cells.map { it.date })
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), week.cells.map { it.letter })
        assertEquals(2, week.cells.indexOfFirst { it.isToday })
    }

    @Test
    fun `a day shows used of planned for each routine`() {
        val logs = listOf(
            log(monday, Period.EVENING, FaceWash, UsageStatus.USED),
            log(monday, Period.EVENING, Retinol, UsageStatus.USED),
            log(monday, Period.EVENING, Moisturizer, UsageStatus.USED),
            log(monday, Period.EVENING, EyeCream, UsageStatus.USED),
            log(monday, Period.MORNING, FaceWash, UsageStatus.USED),
        )
        val cell = state(logs).week!!.cells[0]
        assertEquals(DayMark.COMPLETE, cell.evening.mark)
        assertEquals("4/4", cell.evening.text)
        assertEquals(DayMark.PARTIAL, cell.morning.mark)
        assertEquals("1/3", cell.morning.text)
        assertEquals("Mon 14 Dec. Morning 1 of 3 used. Evening all 4 used.", cell.description)
    }

    @Test
    fun `a past day with a plan and no log reads as not logged, today as in progress, ahead as planned`() {
        val week = state().week!!
        val tuesday = week.cells[1]
        assertEquals(DayMark.NOT_LOGGED, tuesday.morning.mark)
        assertEquals("0/3", tuesday.morning.text)
        assertEquals("Morning not logged", tuesday.morning.spoken)
        val today = week.cells[2]
        assertEquals(DayMark.PARTIAL, today.morning.mark)
        val thursday = week.cells[3]
        assertEquals(DayMark.PLANNED, thursday.evening.mark)
        assertEquals("3", thursday.evening.text, "no retinol on Thursday")
        assertEquals("Evening 3 planned", thursday.evening.spoken)
    }

    @Test
    fun `a day with nothing planned is marked as such`() {
        val cell = state(products = listOf(Sunscreen)).week!!.cells[0]
        assertEquals(DayMark.NONE, cell.evening.mark)
        assertEquals("Evening nothing planned", cell.evening.spoken)
    }

    @Test
    fun `a day with a saved check-in gets the dot`() {
        val s = state(checkIns = listOf(CheckIn(monday, Period.MORNING, Feel.NORMAL)))
        assertEquals(listOf(true, false), s.week!!.cells.take(2).map { it.hasCheckIn })
        assertTrue(s.week!!.cells[0].description.endsWith("Skin check-in saved"))
    }

    @Test
    fun `other weeks are titled by their dates and bounded`() {
        assertEquals("7–13 Dec", state(offset = -1).week!!.title)
        assertEquals("21–27 Dec", state(offset = 1).week!!.title)
        assertEquals("28 Dec–3 Jan", weekTitle(LocalDate.of(2026, 12, 28), 2))

        // Products were added 30 days ago (Mon 16 Nov): that week is the first one.
        assertTrue(state(offset = -3).week!!.canGoBack)
        assertFalse(state(offset = -4).week!!.canGoBack)
        assertTrue(state(offset = 0).week!!.canGoForward)
        assertFalse(state(offset = 1).week!!.canGoForward)
        assertFalse(state(products = emptyList()).week!!.canGoBack)
    }

    @Test
    fun `a week ahead shows the plan only, even if logs exist`() {
        val s = state(listOf(log(Today.plusDays(7), Period.MORNING, FaceWash, UsageStatus.USED)), offset = 1)
        assertTrue(s.week!!.cells.all { it.morning.mark == DayMark.PLANNED })
        assertEquals(List(7) { WeekMark.PLANNED }, s.schedule.first { it.id == FaceWash.id && it.period == Period.MORNING }.marks)
    }

    @Test
    fun `the week offset of a date`() {
        assertEquals(0, weekOffsetOf(Today.plusDays(4), Today))
        assertEquals(-1, weekOffsetOf(Today.minusDays(3), Today))
        assertEquals(1, weekOffsetOf(Today.plusDays(5), Today))
    }

    // Schedule table.

    @Test
    fun `the schedule shows logged days, planned days and not logged days per product and routine`() {
        val logs = listOf(
            log(monday, Period.EVENING, Retinol, UsageStatus.USED),
            log(Today, Period.EVENING, Retinol, UsageStatus.SKIPPED),
        )
        val s = state(logs)
        val row = s.schedule.first { it.id == Retinol.id && it.period == Period.EVENING }
        assertEquals(listOf(WeekMark.USED, WeekMark.NONE, WeekMark.SKIPPED, WeekMark.NONE, WeekMark.PLANNED, WeekMark.NONE, WeekMark.NONE), row.marks)
        assertEquals("Retinol cream, evening. Monday used, Wednesday skipped, Friday planned", row.description)
        assertEquals(listOf("M", "T", "W", "T", "F", "S", "S"), s.scheduleDays)
        assertFalse(s.schedule.any { it.id == Sunscreen.id && it.period == Period.EVENING })

        val missed = buildTodayState(Today.plusDays(1), SampleProducts, emptyList(), emptyList()).schedule.first { it.id == Retinol.id }
        assertEquals(listOf(WeekMark.MISSED, WeekMark.NONE, WeekMark.MISSED, WeekMark.NONE, WeekMark.PLANNED, WeekMark.NONE, WeekMark.NONE), missed.marks)
        assertEquals("Retinol cream, evening. Monday not logged, Wednesday not logged, Friday planned", missed.description)
    }

    @Test
    fun `a product added today is not planned on earlier days`() {
        val fresh = Retinol.copy(addedOn = Today, plans = listOf(ProductPlan(Today, Retinol.periods, Retinol.days)))
        val row = state(products = listOf(fresh)).schedule.single()
        assertEquals(listOf(WeekMark.NONE, WeekMark.NONE, WeekMark.PLANNED, WeekMark.NONE, WeekMark.PLANNED, WeekMark.NONE, WeekMark.NONE), row.marks)
    }

    // Plan history.

    /** Evening on Mon, Wed, Fri until Tue 15 Dec; from Wed 16 Dec morning only, on Fridays. */
    private val edited = Retinol.copy(
        periods = setOf(Period.MORNING),
        days = setOf(DayOfWeek.FRIDAY),
        plans = listOf(
            ProductPlan(Today.minusDays(30), setOf(Period.EVENING), setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)),
            ProductPlan(Today, setOf(Period.MORNING), setOf(DayOfWeek.FRIDAY)),
        ),
    )

    @Test
    fun `editing a plan leaves the days before the edit as they were`() {
        val s = state(products = listOf(edited))
        val evening = s.schedule.first { it.period == Period.EVENING }
        // Monday keeps its old evening plan; today and Friday no longer have one.
        assertEquals(listOf(WeekMark.MISSED, WeekMark.NONE, WeekMark.NONE, WeekMark.NONE, WeekMark.NONE, WeekMark.NONE, WeekMark.NONE), evening.marks)
        val morning = s.schedule.first { it.period == Period.MORNING }
        assertEquals(listOf(WeekMark.NONE, WeekMark.NONE, WeekMark.NONE, WeekMark.NONE, WeekMark.PLANNED, WeekMark.NONE, WeekMark.NONE), morning.marks)
        // The checklists use today's entry: Wednesday has nothing planned for it.
        assertTrue(s.sections.all { it.rows.isEmpty() })
        // The overview agrees with the table.
        assertEquals(DayMark.NOT_LOGGED, s.week!!.cells[0].evening.mark)
        assertEquals(DayMark.NONE, s.week!!.cells[2].evening.mark)
    }

    // The week strip's one marker per day.

    @Test
    fun `a day folds both routines into one marker`() {
        val logs = listOf(FaceWash, Moisturizer, Sunscreen).map { log(monday, Period.MORNING, it, UsageStatus.USED) }
        val cells = state(logs).week!!.cells
        assertEquals(DayMark.PARTIAL, cells[0].dayMark)
        assertEquals(DayMark.NOT_LOGGED, cells[1].dayMark)
        assertEquals(DayMark.PLANNED, cells[3].dayMark)
        val everything = SampleProducts.flatMap { p -> p.periods.map { log(monday, it, p, UsageStatus.USED) } }
        assertEquals(DayMark.COMPLETE, state(everything).week!!.cells[0].dayMark)
        assertEquals(DayMark.NONE, dayMarkOf(DayMark.NONE, DayMark.NONE))
        assertEquals(DayMark.COMPLETE, dayMarkOf(DayMark.COMPLETE, DayMark.NONE))
    }

    @Test
    fun `my products lists every product, first step first`() {
        val names = state().products.map { it.name }
        assertEquals(SampleProducts.map { it.name }.toSet(), names.toSet())
        assertEquals("Gentle face wash", names.first())
        assertTrue(state(products = emptyList()).products.isEmpty())
    }
}
