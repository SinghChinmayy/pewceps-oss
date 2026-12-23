package me.chinmaysingh.pewceps.core.photos

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PoseTest {
    @Test
    fun `keys are the stable strings in display order`() {
        assertEquals(
            listOf(
                "front", "back", "side_left", "side_right", "biceps_left", "biceps_right",
                "abs", "quads", "calves", "shoulders", "face_front", "face_left", "face_right",
            ),
            Pose.entries.map { it.key },
        )
    }

    @Test
    fun `existing poses keep their ordinals and face poses are appended`() {
        assertEquals(
            listOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT, Pose.BICEPS_LEFT, Pose.BICEPS_RIGHT),
            Pose.entries.take(6),
        )
        assertEquals(Pose.SHOULDERS, Pose.entries[9])
        assertEquals(listOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), Pose.entries.drop(10))
    }

    @Test
    fun `face poses are skin and every other pose is body`() {
        assertEquals(listOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), Pose.of(PoseGroup.SKIN))
        assertEquals(Pose.entries.take(10), Pose.of(PoseGroup.BODY))
        Pose.entries.forEach { assertEquals(if (it.key.startsWith("face_")) PoseGroup.SKIN else PoseGroup.BODY, it.group) }
    }

    @Test
    fun `group keys round-trip and unknown or null is null`() {
        PoseGroup.entries.forEach { assertEquals(it, PoseGroup.fromKey(it.key)) }
        assertNull(PoseGroup.fromKey("nope"))
        assertNull(PoseGroup.fromKey(null))
    }

    @Test
    fun `every key round-trips through fromKey and unknown is null`() {
        Pose.entries.forEach { assertEquals(it, Pose.fromKey(it.key)) }
        assertNull(Pose.fromKey("nope"))
    }
}
