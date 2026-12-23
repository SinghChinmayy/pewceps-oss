package me.chinmaysingh.pewceps.feature.workouts.ui.detail

import me.chinmaysingh.pewceps.feature.workouts.data.Muscle
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MuscleRegionsTest {
    @Test
    fun `every muscle maps to at least one region`() {
        Muscle.entries.forEach { assertTrue(regionsFor(it).isNotEmpty(), "${it.name} has no region") }
        assertTrue(musclesWithoutRegion(Muscle.entries).isEmpty())
    }

    @Test
    fun `every region is used by some muscle and has a shape`() {
        val used = Muscle.entries.flatMap { regionsFor(it) }.toSet()
        assertEquals(BodyRegion.entries.toSet(), used)
        BodyRegion.entries.forEach { r ->
            assertTrue(r.shapes.isNotEmpty() && r.shapes.all { it.size >= 3 }, "${r.name} has no shape")
            assertTrue(r.shapes.flatten().all { it.x in 0f..50f && it.y in 0f..200f }, "${r.name} outside left half")
        }
    }

    @Test
    fun `primary beats secondary on the same region`() {
        val map = regionEmphasis(primary = listOf(Muscle.CHEST), secondary = listOf(Muscle.CHEST, Muscle.TRICEPS))
        assertEquals(Emphasis.PRIMARY, map[BodyRegion.FRONT_CHEST])
        assertEquals(Emphasis.SECONDARY, map[BodyRegion.BACK_TRICEPS])
        assertEquals(2, map.size)
    }

    @Test
    fun `a muscle on both sides lights both`() {
        val map = regionEmphasis(listOf(Muscle.SHOULDERS), emptyList())
        assertEquals(setOf(BodyRegion.FRONT_DELTS, BodyRegion.BACK_DELTS), map.keys)
    }
}
