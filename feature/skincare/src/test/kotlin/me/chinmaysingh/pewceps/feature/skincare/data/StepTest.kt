package me.chinmaysingh.pewceps.feature.skincare.data

import org.junit.Test
import kotlin.test.assertEquals

class StepTest {
    @Test
    fun `every step's default type belongs to that step, whichever enum loads first`() {
        Step.entries.forEach { assertEquals(it, it.defaultCategory.step) }
        assertEquals(Step.TREAT, Category.EXFOLIANT.step)
    }

    @Test
    fun `weekday masks round-trip`() {
        val days = setOf(java.time.DayOfWeek.MONDAY, java.time.DayOfWeek.SUNDAY)
        assertEquals(days, days.toMask().toDays())
        assertEquals(0b1000001, days.toMask())
    }
}
