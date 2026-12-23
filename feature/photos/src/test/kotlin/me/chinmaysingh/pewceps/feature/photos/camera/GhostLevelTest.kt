package me.chinmaysingh.pewceps.feature.photos.camera

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GhostLevelTest {
    @Test
    fun `steps are None Low Medium Strong with their alpha`() {
        assertEquals(
            listOf("None" to 0f, "Low" to 0.20f, "Medium" to 0.40f, "Strong" to 0.65f),
            GhostLevel.entries.map { it.name to it.alpha },
        )
    }

    @Test
    fun `alpha only grows from one step to the next`() {
        val alphas = GhostLevel.entries.map { it.alpha }

        assertTrue(alphas.zipWithNext().all { (a, b) -> a < b })
    }
}
