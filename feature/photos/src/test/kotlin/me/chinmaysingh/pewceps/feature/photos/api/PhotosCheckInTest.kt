package me.chinmaysingh.pewceps.feature.photos.api

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.FakeCheckInSettings
import me.chinmaysingh.pewceps.feature.photos.ui.FakePhotoRepository
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals

class PhotosCheckInTest {
    private val day = LocalDate.of(2026, 12, 13)
    private val photos = FakePhotoRepository()
    private val settings = FakeCheckInSettings()
    private val checkIn: PhotosCheckIn = DefaultPhotosCheckIn(settings, photos)

    @Test
    fun `no photos is 0 of the 4 default poses`() = runTest {
        checkIn.observeBody(day).test {
            assertEquals(CheckInCount(0, 4), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `counts each configured pose with a photo that day once`() = runTest {
        photos.photo(Pose.FRONT, day)
        photos.photo(Pose.FRONT, day)
        photos.photo(Pose.BACK, day)
        checkIn.observeBody(day).test {
            assertEquals(CheckInCount(2, 4), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `other days, unlabelled, extra body poses and face poses count for nothing`() = runTest {
        photos.photo(Pose.FRONT, day.minusDays(1))
        photos.photo(null, day)
        photos.photo(Pose.ABS, day)
        photos.photo(Pose.FACE_FRONT, day)
        checkIn.observeBody(day).test {
            assertEquals(CheckInCount(0, 4), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `required follows the setting and an extra pose counts once it is configured`() = runTest {
        photos.photo(Pose.FRONT, day)
        photos.photo(Pose.ABS, day)
        checkIn.observeBody(day).test {
            assertEquals(CheckInCount(1, 4), awaitItem())
            settings.setBodyPoses(setOf(Pose.FRONT, Pose.ABS))
            assertEquals(CheckInCount(2, 2), awaitItem())
            settings.setBodyPoses(setOf(Pose.QUADS))
            assertEquals(CheckInCount(0, 1), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a new photo that day raises done`() = runTest {
        checkIn.observeBody(day).test {
            assertEquals(CheckInCount(0, 4), awaitItem())
            photos.photo(Pose.SIDE_LEFT, day)
            assertEquals(CheckInCount(1, 4), awaitItem())
            photos.photo(Pose.SIDE_LEFT, day)
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }
}
