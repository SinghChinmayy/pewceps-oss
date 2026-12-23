package me.chinmaysingh.pewceps.feature.body.data

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SiteTest {
    @Test
    fun `every key round-trips through fromKey`() {
        Site.entries.forEach { assertEquals(it, Site.fromKey(it.key)) }
    }

    @Test
    fun `keys are the stable strings of the plan`() {
        assertEquals(
            listOf(
                "weight", "body_fat", "neck", "shoulder", "chest", "waist", "hip", "biceps_left", "biceps_right",
                "forearm_left", "forearm_right", "thigh_left", "thigh_right", "calf_left", "calf_right",
            ),
            Site.entries.map { it.key },
        )
    }

    @Test
    fun `unknown key is null`() {
        assertNull(Site.fromKey("nope"))
    }

    @Test
    fun `weight accepts 20 and rejects 19_9`() {
        assertFalse(Site.WEIGHT.isValid(19.9))
        assertTrue(Site.WEIGHT.isValid(20.0))
    }

    @Test
    fun `body fat rejects above 70`() {
        assertFalse(Site.BODY_FAT.isValid(70.1))
    }

    @Test
    fun `lengths accept 250 and reject non numbers`() {
        assertTrue(Site.WAIST.isValid(250.0))
        assertFalse(Site.WAIST.isValid(Double.NaN))
    }
}
