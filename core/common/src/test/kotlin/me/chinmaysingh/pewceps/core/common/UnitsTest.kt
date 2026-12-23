package me.chinmaysingh.pewceps.core.common

import kotlin.test.Test
import kotlin.test.assertEquals

class UnitsTest {
    private val samples = listOf(0.0, 0.1, 72.35, 500.0)

    @Test
    fun `one kilogram is 2_2046226218487757 pounds`() {
        assertEquals(2.2046226218487757, WeightUnit.LB.fromKg(1.0), 1e-12)
    }

    @Test
    fun `2_54 centimetres is exactly one inch`() {
        assertEquals(1.0, LengthUnit.IN.fromCm(2.54), 1e-12)
    }

    @Test
    fun `metric units are the identity`() {
        assertEquals(80.0, WeightUnit.KG.fromKg(80.0))
        assertEquals(80.0, WeightUnit.KG.toKg(80.0))
        assertEquals(175.0, LengthUnit.CM.fromCm(175.0))
        assertEquals(175.0, LengthUnit.CM.toCm(175.0))
    }

    @Test
    fun `weight round trip through pounds does not drift`() {
        for (kg in samples) {
            assertEquals(kg, WeightUnit.LB.toKg(WeightUnit.LB.fromKg(kg)), 1e-9)
        }
    }

    @Test
    fun `length round trip through inches does not drift`() {
        for (cm in samples) {
            assertEquals(cm, LengthUnit.IN.toCm(LengthUnit.IN.fromCm(cm)), 1e-9)
        }
    }
}
