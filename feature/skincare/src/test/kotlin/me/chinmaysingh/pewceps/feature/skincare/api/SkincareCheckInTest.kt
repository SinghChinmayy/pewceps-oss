package me.chinmaysingh.pewceps.feature.skincare.api

import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.FakeSkinPhotos
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.EyeCream
import me.chinmaysingh.pewceps.feature.skincare.ui.FaceWash
import me.chinmaysingh.pewceps.feature.skincare.ui.Retinol
import me.chinmaysingh.pewceps.feature.skincare.ui.SampleProducts
import me.chinmaysingh.pewceps.feature.skincare.ui.Sunscreen
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SkincareCheckInTest {
    private val skincare = FakeSkincareRepository(SampleProducts)
    private val photos = FakeSkinPhotos()
    private val api: SkincareCheckIn = DefaultSkincareCheckIn(skincare, photos)

    // Skin photos.

    @Test
    fun `no photos is none of three by default`() = runTest {
        api.observeSkinPhotos(Today).test { assertEquals(CheckInCount(0, 3), awaitItem()) }
    }

    @Test
    fun `each required face pose with a photo that day counts once, however many photos it has`() = runTest {
        photos.photo(Pose.FACE_FRONT, Today)
        photos.photo(Pose.FACE_FRONT, Today)
        photos.photo(Pose.FACE_RIGHT, Today)
        api.observeSkinPhotos(Today).test { assertEquals(CheckInCount(2, 3), awaitItem()) }
    }

    @Test
    fun `photos of other days and body poses do not count`() = runTest {
        photos.photo(Pose.FACE_FRONT, Today.minusDays(1))
        photos.photo(Pose.FRONT, Today)
        photos.photo(null, Today)
        api.observeSkinPhotos(Today).test { assertEquals(CheckInCount(0, 3), awaitItem()) }
    }

    @Test
    fun `only the poses the setting requires are counted, and a photo of another pose is not extra`() = runTest {
        skincare.saveCheckInSettings(CheckInSettings(poses = setOf(Pose.FACE_FRONT, Pose.FACE_LEFT), feelRequired = true))
        photos.photo(Pose.FACE_RIGHT, Today)
        api.observeSkinPhotos(Today).test {
            assertEquals(CheckInCount(0, 2), awaitItem())
            photos.photo(Pose.FACE_LEFT, Today)
            assertEquals(CheckInCount(1, 2), awaitItem())
        }
    }

    @Test
    fun `with no poses required the count is zero of zero, and that is complete`() = runTest {
        skincare.saveCheckInSettings(CheckInSettings(poses = emptySet(), feelRequired = true))
        photos.photo(Pose.FACE_FRONT, Today)
        api.observeSkinPhotos(Today).test {
            val count = awaitItem()
            assertEquals(CheckInCount(0, 0), count)
            assertTrue(count.isComplete)
        }
    }

    @Test
    fun `a photo taken while watching updates the count`() = runTest {
        api.observeSkinPhotos(Today).test {
            assertEquals(CheckInCount(0, 3), awaitItem())
            photos.photo(Pose.FACE_LEFT, Today)
            assertEquals(CheckInCount(1, 3), awaitItem())
        }
    }

    // Skin feel.

    @Test
    fun `feel is required by default and not done until an answer is saved`() = runTest {
        api.observeSkinFeel(Today).test { assertEquals(CheckInCount(0, 1), awaitItem()) }
    }

    @Test
    fun `an answer in either routine makes feel done, and both is still one`() = runTest {
        api.observeSkinFeel(Today).test {
            assertEquals(CheckInCount(0, 1), awaitItem())
            skincare.saveCheckIn(CheckIn(Today, Period.EVENING, Feel.NORMAL))
            assertEquals(CheckInCount(1, 1), awaitItem())
            skincare.saveCheckIn(CheckIn(Today, Period.MORNING, Feel.CHANGES))
            cancelAndIgnoreRemainingEvents()
        }
        api.observeSkinFeel(Today).test { assertEquals(CheckInCount(1, 1), awaitItem()) }
    }

    @Test
    fun `a note without an answer is not an answer`() = runTest {
        skincare.saveCheckIn(CheckIn(Today, Period.MORNING, feel = null, note = "Tight"))
        api.observeSkinFeel(Today).test { assertEquals(CheckInCount(0, 1), awaitItem()) }
    }

    @Test
    fun `an answer on another day does not count`() = runTest {
        skincare.saveCheckIn(CheckIn(Today.minusDays(1), Period.MORNING, Feel.NORMAL))
        api.observeSkinFeel(Today).test { assertEquals(CheckInCount(0, 1), awaitItem()) }
    }

    @Test
    fun `feel requires nothing when the setting turns it off`() = runTest {
        skincare.saveCheckInSettings(CheckInSettings(feelRequired = false))
        api.observeSkinFeel(Today).test {
            assertEquals(CheckInCount(0, 0), awaitItem())
            skincare.saveCheckIn(CheckIn(Today, Period.MORNING, Feel.NORMAL))
            assertEquals(CheckInCount(1, 0), awaitItem())
        }
    }

    // Routine.

    @Test
    fun `the routine counts every planned product across both routines`() = runTest {
        // Wednesday: morning wash, moisturizer, SPF; evening wash, moisturizer, retinol, eye cream.
        api.observeRoutine(Today).test { assertEquals(CheckInCount(0, 7), awaitItem()) }
    }

    @Test
    fun `used and skipped both count as done, in either routine`() = runTest {
        skincare.putLog(UsageLog(Today, Period.MORNING, FaceWash.id, UsageStatus.USED))
        skincare.putLog(UsageLog(Today, Period.MORNING, Sunscreen.id, UsageStatus.SKIPPED))
        skincare.putLog(UsageLog(Today, Period.EVENING, Retinol.id, UsageStatus.USED))
        api.observeRoutine(Today).test { assertEquals(CheckInCount(3, 7), awaitItem()) }
    }

    @Test
    fun `the same product used in both routines counts twice`() = runTest {
        skincare.putLog(UsageLog(Today, Period.MORNING, FaceWash.id, UsageStatus.USED))
        skincare.putLog(UsageLog(Today, Period.EVENING, FaceWash.id, UsageStatus.USED))
        api.observeRoutine(Today).test { assertEquals(CheckInCount(2, 7), awaitItem()) }
    }

    @Test
    fun `logs of other days are ignored and a product only planned on other weekdays is not required`() = runTest {
        skincare.putLog(UsageLog(Today.minusDays(1), Period.MORNING, FaceWash.id, UsageStatus.USED))
        // Thursday: no retinol (Mon, Wed, Fri only).
        api.observeRoutine(Today.plusDays(1)).test { assertEquals(CheckInCount(0, 6), awaitItem()) }
    }

    @Test
    fun `a log for a product not planned that day is not counted either way`() = runTest {
        skincare.putLog(UsageLog(Today.plusDays(1), Period.EVENING, Retinol.id, UsageStatus.USED))
        api.observeRoutine(Today.plusDays(1)).test { assertEquals(CheckInCount(0, 6), awaitItem()) }
    }

    @Test
    fun `a day with nothing planned is zero of zero`() = runTest {
        skincare.deleteProduct(Retinol.id)
        SampleProducts.filter { it.id != Retinol.id }.forEach { skincare.deleteProduct(it.id) }
        api.observeRoutine(Today).test {
            val count = awaitItem()
            assertEquals(CheckInCount(0, 0), count)
            assertTrue(count.isComplete)
        }
    }

    @Test
    fun `ticking a product while watching updates the count`() = runTest {
        api.observeRoutine(Today).test {
            assertEquals(CheckInCount(0, 7), awaitItem())
            skincare.setUsage(Today, Period.EVENING, listOf(EyeCream.id), UsageStatus.USED)
            assertEquals(CheckInCount(1, 7), awaitItem())
        }
    }
}
