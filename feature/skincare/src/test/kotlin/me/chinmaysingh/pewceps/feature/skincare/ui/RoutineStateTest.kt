package me.chinmaysingh.pewceps.feature.skincare.ui

import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.ui.routine.buildPlan
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoutineStateTest {
    @Test
    fun `the plan groups products under their routines in step order`() {
        val plan = buildPlan(SampleProducts)
        assertEquals(listOf(Period.MORNING, Period.EVENING), plan.sections.map { it.period })
        assertEquals(listOf("Gentle face wash", "Moisturizer", "SPF 50"), plan.sections[0].rows.map { it.name })
        assertEquals(listOf("Gentle face wash", "Retinol cream", "Moisturizer", "Eye cream"), plan.sections[1].rows.map { it.name })
    }

    @Test
    fun `a row says its step and its days`() {
        val rows = buildPlan(listOf(Retinol, EyeCream)).sections.single().rows
        assertEquals("Treat · Mon, Wed, Fri", rows[0].detail)
        assertEquals("Eye care · Every day", rows[1].detail)
    }

    @Test
    fun `no products means no sections`() {
        val plan = buildPlan(emptyList())
        assertTrue(plan.loaded)
        assertTrue(plan.sections.isEmpty())
    }
}
