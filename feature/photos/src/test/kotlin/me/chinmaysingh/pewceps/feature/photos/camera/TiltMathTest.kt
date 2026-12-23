package me.chinmaysingh.pewceps.feature.photos.camera

import org.junit.Test
import kotlin.math.sin
import kotlin.test.assertEquals

class TiltMathTest {
    private fun matrixWithScreenNormalUp(z: Float) = FloatArray(9).also { it[8] = z }

    @Test
    fun `an upright phone has pitch 0`() {
        assertEquals(0f, pitchDegrees(matrixWithScreenNormalUp(0f)), 0.01f)
    }

    @Test
    fun `the top leaning away turns the screen up and reads positive`() {
        assertEquals(10f, pitchDegrees(matrixWithScreenNormalUp(sin(Math.toRadians(10.0)).toFloat())), 0.01f)
        assertEquals(90f, pitchDegrees(matrixWithScreenNormalUp(1f)), 0.01f)
    }

    @Test
    fun `the top leaning towards the user reads negative`() {
        assertEquals(-7f, pitchDegrees(matrixWithScreenNormalUp(sin(Math.toRadians(-7.0)).toFloat())), 0.01f)
    }

    @Test
    fun `rounding error past 1 does not break asin`() {
        assertEquals(90f, pitchDegrees(matrixWithScreenNormalUp(1.0000001f)), 0.01f)
        assertEquals(-90f, pitchDegrees(matrixWithScreenNormalUp(-1.2f)), 0.01f)
    }

    @Test
    fun `the first sample of a low pass passes straight through`() {
        assertEquals(12f, LowPass(0.25f).filter(12f))
    }

    @Test
    fun `a low pass moves a fraction of the way to each new sample`() {
        val filter = LowPass(0.25f)
        filter.filter(0f)
        assertEquals(2.5f, filter.filter(10f), 0.0001f)
        assertEquals(4.375f, filter.filter(10f), 0.0001f)
    }
}
