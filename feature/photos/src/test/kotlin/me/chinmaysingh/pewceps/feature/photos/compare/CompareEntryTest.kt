package me.chinmaysingh.pewceps.feature.photos.compare

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.FakePhotoRepository
import me.chinmaysingh.pewceps.feature.photos.ui.PhotoFilter
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CompareEntryTest {
    private fun repo() = FakePhotoRepository().apply {
        photo(Pose.FRONT, Today.minusDays(9), "f1")
        photo(Pose.FRONT, Today.minusDays(5), "f2")
        photo(Pose.FRONT, Today, "f3")
        photo(Pose.BACK, Today.minusDays(4), "b1")
        photo(Pose.BACK, Today, "b2")
        photo(Pose.ABS, Today, "a1")
        photo(null, Today, "u1")
    }

    @Test
    fun `the pose with the most photos wins, ties go to the earlier pose`() {
        assertEquals(Pose.FRONT, poseWithMostPhotos(repo().all))
        val tied = FakePhotoRepository().apply {
            photo(Pose.BACK, Today, "b")
            photo(Pose.ABS, Today, "a")
        }
        assertEquals(Pose.BACK, poseWithMostPhotos(tied.all))
        assertNull(poseWithMostPhotos(emptyList()))
        assertNull(poseWithMostPhotos(FakePhotoRepository().apply { photo(null, Today) }.all))
    }

    @Test
    fun `the action opens on the active pose when it has two photos`() {
        assertEquals(Pose.BACK, comparePoseFor(repo().all, PhotoFilter.Of(Pose.BACK)))
    }

    @Test
    fun `the action falls back to the pose with the most photos`() {
        val all = repo().all
        assertEquals(Pose.FRONT, comparePoseFor(all, PhotoFilter.All))
        assertEquals(Pose.FRONT, comparePoseFor(all, PhotoFilter.Unlabelled))
        assertEquals(Pose.FRONT, comparePoseFor(all, PhotoFilter.Of(Pose.ABS)))
        assertEquals(Pose.FRONT, comparePoseFor(all, PhotoFilter.Of(Pose.QUADS)))
    }

    @Test
    fun `the action is hidden until some pose has two photos`() {
        val one = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today, "f")
            photo(Pose.BACK, Today, "b")
            photo(null, Today, "u")
            photo(null, Today, "v")
        }
        assertNull(comparePoseFor(one.all, PhotoFilter.All))
        assertNull(comparePoseFor(emptyList(), PhotoFilter.All))
    }

    @Test
    fun `detail target is After, or Before for the oldest photo of the pose`() {
        val all = repo().all
        fun target(id: String) = compareTargetFor(all.first { it.id == id }, all)
        assertEquals(CompareTarget(Pose.FRONT, "f3", CompareSide.After), target("f3"))
        assertEquals(CompareTarget(Pose.FRONT, "f2", CompareSide.After), target("f2"))
        assertEquals(CompareTarget(Pose.FRONT, "f1", CompareSide.Before), target("f1"))
        assertEquals(CompareTarget(Pose.BACK, "b1", CompareSide.Before), target("b1"))
    }

    @Test
    fun `detail has no target without a pose or a second photo`() {
        val all = repo().all
        assertNull(compareTargetFor(all.first { it.id == "u1" }, all))
        assertNull(compareTargetFor(all.first { it.id == "a1" }, all))
    }

    @Test
    fun `the oldest photo is found by date then created time`() {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, Today, "second")
            photo(Pose.FRONT, Today, "third")
            photo(Pose.FRONT, Today.minusDays(1), "oldest")
        }
        val all = repo.all
        assertEquals(CompareSide.Before, compareTargetFor(all.first { it.id == "oldest" }, all)?.side)
        assertEquals(CompareSide.After, compareTargetFor(all.first { it.id == "second" }, all)?.side)
    }
}
