package me.chinmaysingh.pewceps.feature.photos.camera

import org.junit.Test
import kotlin.test.assertEquals

class AngleCueTest {
    @Test
    fun `no reading is NoSensor whether or not an angle was saved`() {
        assertEquals(AngleCue.NoSensor, angleCue(null, null))
        assertEquals(AngleCue.NoSensor, angleCue(null, 12.0))
    }

    @Test
    fun `no saved angle and tilted more than 3 degrees says hold upright, either way`() {
        assertEquals(AngleCue.HoldUpright, angleCue(3.1f, null))
        assertEquals(AngleCue.HoldUpright, angleCue(-3.1f, null))
        assertEquals(AngleCue.HoldUpright, angleCue(40f, null))
    }

    @Test
    fun `no saved angle and within 3 degrees of vertical is hidden, 3 included`() {
        assertEquals(AngleCue.Hidden, angleCue(0f, null))
        assertEquals(AngleCue.Hidden, angleCue(3.0f, null))
        assertEquals(AngleCue.Hidden, angleCue(-3.0f, null))
    }

    @Test
    fun `within 2 degrees of the saved angle matches, 2 included`() {
        assertEquals(AngleCue.Matches, angleCue(10f, 10.0))
        assertEquals(AngleCue.Matches, angleCue(8.0f, 10.0))
        assertEquals(AngleCue.Matches, angleCue(12.0f, 10.0))
    }

    @Test
    fun `more than 2 below the saved angle says tilt the top away by the gap`() {
        assertEquals(AngleCue.TiltAway(4), angleCue(6f, 10.0))
        assertEquals(AngleCue.TiltAway(3), angleCue(7.5f, 10.0))
        assertEquals(AngleCue.TiltAway(3), angleCue(7.9f, 10.0))
    }

    @Test
    fun `more than 2 above the saved angle says tilt the top towards you by the gap`() {
        assertEquals(AngleCue.TiltTowards(4), angleCue(14f, 10.0))
        assertEquals(AngleCue.TiltTowards(3), angleCue(12.5f, 10.0))
    }

    @Test
    fun `a saved angle of zero is still a saved angle`() {
        assertEquals(AngleCue.TiltAway(5), angleCue(-5f, 0.0))
        assertEquals(AngleCue.Matches, angleCue(1f, 0.0))
    }
}
