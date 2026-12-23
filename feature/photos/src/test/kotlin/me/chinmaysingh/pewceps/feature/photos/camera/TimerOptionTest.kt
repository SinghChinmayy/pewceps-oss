package me.chinmaysingh.pewceps.feature.photos.camera

import org.junit.Test
import kotlin.test.assertEquals

class TimerOptionTest {
    @Test
    fun `seconds and wheel labels`() {
        assertEquals(listOf(0, 3, 10), TimerOption.entries.map { it.seconds })
        assertEquals(listOf("Off", "00:03", "00:10"), TimerOption.entries.map { it.wheelLabel })
    }

    @Test
    fun `button label is empty when off`() {
        assertEquals(listOf(null, "3 s", "10 s"), TimerOption.entries.map { it.buttonLabel })
    }
}
