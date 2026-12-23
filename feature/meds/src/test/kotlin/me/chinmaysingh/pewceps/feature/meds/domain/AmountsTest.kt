package me.chinmaysingh.pewceps.feature.meds.domain

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AmountsTest {
    @Test
    fun `mass units convert to micrograms`() {
        assertEquals(200_000.0, toMicrograms(200.0, "mg", null))
        assertEquals(5_000_000.0, toMicrograms(5.0, "g", null))
        assertEquals(50.0, toMicrograms(50.0, "mcg", null))
    }

    @Test
    fun `IU needs the ingredient's factor`() {
        // Vitamin D3: 1 IU = 0.025 mcg, so 2000 IU = 50 mcg.
        assertEquals(50.0, toMicrograms(2000.0, "IU", 0.025))
        assertNull(toMicrograms(2000.0, "IU", null))
    }

    @Test
    fun `count units have no mass`() {
        assertNull(toMicrograms(1.0, "capsule", null))
        assertNull(toMicrograms(1.0, "scoop", null))
    }

    @Test
    fun `half a serving gives half of every ingredient`() {
        val contents = listOf(ContentAmount("caffeine", 200.0, "mg"), ContentAmount("l-carnitine", 1.0, "g"))
        val taken = ingredientsTaken(contents, servingAmount = 1.0, takenAmount = 0.5)
        assertEquals(listOf(ContentAmount("caffeine", 100.0, "mg"), ContentAmount("l-carnitine", 0.5, "g")), taken)
    }

    @Test
    fun `no taken amount or no serving size counts one serving`() {
        val contents = listOf(ContentAmount("caffeine", 200.0, "mg"))
        assertEquals(contents, ingredientsTaken(contents, servingAmount = 1.0, takenAmount = null))
        assertEquals(contents, ingredientsTaken(contents, servingAmount = 0.0, takenAmount = 2.0))
    }

    @Test
    fun `built-in units are listed in a fixed order`() {
        assertEquals(listOf("tablet", "capsule", "scoop", "drop", "mL", "g", "mg", "mcg", "IU"), BuiltInUnits)
    }
}
