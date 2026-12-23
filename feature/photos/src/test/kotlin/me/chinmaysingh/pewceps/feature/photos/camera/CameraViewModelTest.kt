package me.chinmaysingh.pewceps.feature.photos.camera

import app.cash.turbine.test
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.photos.ui.FakePhotoRepository
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.Today
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CameraViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val dec8 = LocalDate.of(2026, 12, 8)

    private fun viewModel(
        repository: FakePhotoRepository = FakePhotoRepository(),
        pose: Pose? = null,
        tilt: FakeTiltSource = FakeTiltSource(),
    ) = CameraViewModel(pose, repository, TestClock, tilt).also { it.onCameraReady() }

    private val jpeg = byteArrayOf(1, 2, 3)

    @Test
    fun `starts on front with everything off`() = runTest {
        val state = CameraViewModel(null, FakePhotoRepository(), TestClock, FakeTiltSource()).uiState.value
        assertEquals(Pose.FRONT, state.pose)
        assertEquals(TimerOption.OFF, state.timer)
        assertEquals(GhostLevel.Medium, state.ghostLevel)
        assertNull(state.countdown)
        assertNull(state.review)
        assertEquals(CameraStatus.Starting, state.camera)
    }

    @Test
    fun `starts on the pose it was given`() = runTest {
        assertEquals(Pose.ABS, viewModel(pose = Pose.ABS).uiState.value.pose)
    }

    @Test
    fun `the shutter does nothing until the camera is ready`() = runTest {
        val vm = CameraViewModel(null, FakePhotoRepository(), TestClock, FakeTiltSource())
        vm.events.test {
            vm.onShutter()
            expectNoEvents()
        }
    }

    @Test
    fun `timer off captures at once`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
        }
        assertNull(vm.uiState.value.countdown)
    }

    @Test
    fun `a second shutter tap while a capture is in flight is ignored`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onShutter()
            expectNoEvents()
        }
    }

    @Test
    fun `timer counts down 3 2 1 then captures`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.THREE)
        vm.events.test {
            vm.onShutter()
            assertEquals(3, vm.uiState.value.countdown)
            assertEquals(CameraEvent.Tick, awaitItem())
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(2, vm.uiState.value.countdown)
            assertEquals(CameraEvent.Tick, awaitItem())
            advanceTimeBy(1_000)
            runCurrent()
            assertEquals(1, vm.uiState.value.countdown)
            assertEquals(CameraEvent.Tick, awaitItem())
            advanceTimeBy(1_000)
            runCurrent()
            assertNull(vm.uiState.value.countdown)
            assertEquals(CameraEvent.CaptureNow, awaitItem())
        }
    }

    @Test
    fun `the ten second timer starts at 10`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.TEN)
        vm.onShutter()
        assertEquals(10, vm.uiState.value.countdown)
    }

    @Test
    fun `tapping the shutter again cancels the countdown and nothing is captured`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.THREE)
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.Tick, awaitItem())
            vm.onShutter()
            assertNull(vm.uiState.value.countdown)
            advanceTimeBy(10_000)
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `cancelCountdown (leaving the screen or opening a sheet) stops it`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.THREE)
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.Tick, awaitItem())
            vm.cancelCountdown()
            assertNull(vm.uiState.value.countdown)
            advanceTimeBy(10_000)
            runCurrent()
            expectNoEvents()
        }
    }

    @Test
    fun `changing the pose cancels a countdown`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.THREE)
        vm.onShutter()
        vm.selectPose(Pose.BACK)
        assertNull(vm.uiState.value.countdown)
        assertEquals(Pose.BACK, vm.uiState.value.pose)
    }

    @Test
    fun `the timer is not lost by a cancelled countdown`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.TEN)
        vm.onShutter()
        vm.cancelCountdown()
        assertEquals(TimerOption.TEN, vm.uiState.value.timer)
    }

    @Test
    fun `a captured photo goes to review and is not saved yet`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.onShutter()
        vm.onCaptured(jpeg)
        assertNotNull(vm.uiState.value.review)
        assertTrue(repo.all.isEmpty())
    }

    @Test
    fun `the pose cannot change during review`() = runTest {
        val vm = viewModel()
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.selectPose(Pose.BACK)
        assertEquals(Pose.FRONT, vm.uiState.value.pose)
    }

    @Test
    fun `with auto-advance off, save saves with the pose and today then returns to the live camera on the same pose`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, Pose.SIDE_LEFT)
        vm.setAutoAdvance(false)
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onCaptured(jpeg)
            vm.save()
            assertEquals(CameraEvent.Saved(Pose.SIDE_LEFT), awaitItem())
        }
        val saved = repo.all.single()
        assertEquals(Pose.SIDE_LEFT, saved.pose)
        assertEquals(Today, saved.date)
        assertNull(vm.uiState.value.review)
        assertEquals(Pose.SIDE_LEFT, vm.uiState.value.pose)
        // Ready for another shot at once.
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
        }
    }

    private fun reviewing(repo: FakePhotoRepository, pose: Pose? = null, tilt: FakeTiltSource = FakeTiltSource()) =
        viewModel(repo, pose, tilt).also {
            it.onShutter()
            it.onCaptured(jpeg)
        }

    @Test
    fun `the review starts on the shot's pose, today and no note`() = runTest {
        val vm = reviewing(FakePhotoRepository(), Pose.BACK)
        val draft = assertNotNull(vm.uiState.value.review)
        assertEquals(Pose.BACK, draft.pose)
        assertEquals(Today, draft.date)
        assertEquals("", draft.note)
    }

    @Test
    fun `save writes the note, the pose, the date and the angle`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, Pose.SIDE_LEFT, FakeTiltSource(6.26f))
        keepPitchHot(vm)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.setReviewNote("Morning, fasted")
        vm.save()
        val add = repo.adds.single()
        assertEquals(Pose.SIDE_LEFT, add.pose)
        assertEquals(Today, add.date)
        assertEquals("Morning, fasted", add.note)
        assertEquals(6.3, add.tiltDeg)
    }

    @Test
    fun `an edited pose and date are what is saved, and without auto-advance the camera returns on the new pose`() = runTest {
        val repo = FakePhotoRepository()
        val vm = reviewing(repo, Pose.FRONT)
        vm.setAutoAdvance(false)
        vm.setReviewPose(Pose.ABS)
        vm.setReviewDate(dec8)
        vm.events.test {
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.save()
            assertEquals(CameraEvent.Saved(Pose.ABS), awaitItem())
        }
        val add = repo.adds.single()
        assertEquals(Pose.ABS, add.pose)
        assertEquals(dec8, add.date)
        assertNull(vm.uiState.value.review)
        assertEquals(Pose.ABS, vm.uiState.value.pose)
        assertEquals(repo.all.single().file, vm.uiState.value.overlayPhoto)
    }

    @Test
    fun `a note typed past 200 characters is cut at 200`() = runTest {
        val vm = reviewing(FakePhotoRepository())
        vm.setReviewNote("a".repeat(250))
        assertEquals(200, vm.uiState.value.review?.note?.length)
    }

    @Test
    fun `the note counter appears from 180 characters`() = runTest {
        val vm = reviewing(FakePhotoRepository())
        vm.setReviewNote("a".repeat(179))
        assertFalse(assertNotNull(vm.uiState.value.review).showNoteCounter)
        vm.setReviewNote("a".repeat(180))
        assertTrue(assertNotNull(vm.uiState.value.review).showNoteCounter)
    }

    @Test
    fun `a future date is rejected and the draft keeps its date`() = runTest {
        val vm = reviewing(FakePhotoRepository())
        vm.setReviewDate(dec8)
        vm.setReviewDate(Today.plusDays(1))
        assertEquals(dec8, vm.uiState.value.review?.date)
    }

    @Test
    fun `a blank note is saved as null and a note is trimmed`() = runTest {
        val repo = FakePhotoRepository()
        val blank = reviewing(repo)
        blank.setReviewNote("   \n ")
        blank.save()
        assertNull(repo.adds.single().note)

        val padded = reviewing(repo)
        padded.setReviewNote("  Fasted  ")
        padded.save()
        assertEquals("Fasted", repo.adds.last().note)
    }

    @Test
    fun `a pose change on the review does not move the live camera until save`() = runTest {
        val vm = reviewing(FakePhotoRepository(), Pose.FRONT)
        vm.setReviewPose(Pose.BACK)
        assertEquals(Pose.FRONT, vm.uiState.value.pose)
        assertEquals(Pose.BACK, vm.uiState.value.review?.pose)
    }

    @Test
    fun `retake after editing the draft writes nothing and the next shot starts clean`() = runTest {
        val repo = FakePhotoRepository()
        val vm = reviewing(repo, Pose.FRONT)
        vm.setReviewPose(Pose.ABS)
        vm.setReviewNote("gone")
        vm.setReviewDate(dec8)
        vm.retake()
        assertTrue(repo.adds.isEmpty())
        assertNull(vm.uiState.value.review)
        assertEquals(Pose.FRONT, vm.uiState.value.pose)
        vm.onShutter()
        vm.onCaptured(jpeg)
        val next = assertNotNull(vm.uiState.value.review)
        assertEquals(Pose.FRONT, next.pose)
        assertEquals("", next.note)
        assertEquals(Today, next.date)
    }

    @Test
    fun `retake while the save is running is ignored and the photo still lands`() = runTest {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        val repo = FakePhotoRepository().apply { addGate = gate }
        val vm = reviewing(repo)
        vm.save()
        assertTrue(vm.uiState.value.saving)
        vm.retake()
        assertNotNull(vm.uiState.value.review)
        gate.complete(Unit)
        assertEquals(1, repo.adds.size)
        assertNull(vm.uiState.value.review)
        assertFalse(vm.uiState.value.saving)
    }

    @Test
    fun `retake throws the capture away and saves nothing`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.retake()
        assertNull(vm.uiState.value.review)
        assertTrue(repo.all.isEmpty())
    }

    @Test
    fun `a failed save returns to the live camera with a snackbar event and no photo`() = runTest {
        val repo = FakePhotoRepository().apply { addFailure = IOException("disk") }
        val vm = viewModel(repo)
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onCaptured(jpeg)
            vm.save()
            assertEquals(CameraEvent.SaveFailed(lowStorage = false), awaitItem())
        }
        assertNull(vm.uiState.value.review)
        assertTrue(repo.all.isEmpty())
    }

    @Test
    fun `a save failing for lack of space says so`() = runTest {
        val repo = FakePhotoRepository().apply { addFailure = IOException("write failed: ENOSPC (No space left on device)") }
        val vm = viewModel(repo)
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onCaptured(jpeg)
            vm.save()
            assertEquals(CameraEvent.SaveFailed(lowStorage = true), awaitItem())
        }
    }

    @Test
    fun `a failed capture emits the failure and allows another try`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onCaptureFailed()
            assertEquals(CameraEvent.SaveFailed(lowStorage = false), awaitItem())
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
        }
    }

    @Test
    fun `the overlay shows the newest photo of the current pose`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, "old")
            photo(Pose.FRONT, Today, "new")
            photo(Pose.BACK, Today, "other")
        }
        val vm = viewModel(repo)
        assertEquals("new", vm.uiState.value.overlayPhoto?.nameWithoutExtension)
    }

    @Test
    fun `the ghost starts on Medium and shows when the pose has an earlier photo`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val state = viewModel(repo).uiState.value
        assertEquals(GhostLevel.Medium, state.ghostLevel)
        assertEquals(0.40f, state.ghostAlpha)
        assertTrue(state.overlayVisible)
    }

    @Test
    fun `choosing a ghost step sets the level and its alpha`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        GhostLevel.entries.forEach { level ->
            vm.setGhostLevel(level)
            assertEquals(level, vm.uiState.value.ghostLevel)
            assertEquals(level.alpha, vm.uiState.value.ghostAlpha)
        }
        vm.setGhostLevel(GhostLevel.None)
        assertFalse(vm.uiState.value.overlayVisible)
    }

    @Test
    fun `the overlay button sets None and a second tap restores the level that was on`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        vm.setGhostLevel(GhostLevel.Strong)
        vm.toggleOverlay()
        assertEquals(GhostLevel.None, vm.uiState.value.ghostLevel)
        assertFalse(vm.uiState.value.overlayVisible)
        vm.toggleOverlay()
        assertEquals(GhostLevel.Strong, vm.uiState.value.ghostLevel)
        assertTrue(vm.uiState.value.overlayVisible)
    }

    @Test
    fun `the first tap from the default turns the ghost off and the second brings Medium back`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        vm.toggleOverlay()
        assertFalse(vm.uiState.value.overlayVisible)
        vm.toggleOverlay()
        assertEquals(GhostLevel.Medium, vm.uiState.value.ghostLevel)
    }

    @Test
    fun `choosing None by chip then the overlay button restores the last non-None step`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        vm.setGhostLevel(GhostLevel.Low)
        vm.setGhostLevel(GhostLevel.None)
        vm.toggleOverlay()
        assertEquals(GhostLevel.Low, vm.uiState.value.ghostLevel)
    }

    @Test
    fun `with no earlier photo the overlay says why and the level is untouched`() = runTest {
        val vm = viewModel()
        assertTrue(vm.uiState.value.noEarlierPhoto)
        vm.events.test {
            vm.toggleOverlay()
            assertEquals(CameraEvent.NoEarlierPhoto(Pose.FRONT), awaitItem())
        }
        assertEquals(GhostLevel.Medium, vm.uiState.value.ghostLevel)
        assertFalse(vm.uiState.value.overlayVisible)
    }

    @Test
    fun `a pose with an earlier photo is not flagged as having none`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        assertFalse(vm.uiState.value.noEarlierPhoto)
        vm.selectPose(Pose.BACK)
        assertTrue(vm.uiState.value.noEarlierPhoto)
    }

    @Test
    fun `changing the pose swaps the ghost`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, "f")
            photo(Pose.BACK, dec8, "b")
        }
        val vm = viewModel(repo)
        vm.selectPose(Pose.BACK)
        assertEquals("b", vm.uiState.value.overlayPhoto?.nameWithoutExtension)
        assertTrue(vm.uiState.value.overlayVisible)
    }

    @Test
    fun `a pose with no photo hides the ghost but a later pose with one shows it again`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8, "f") }
        val vm = viewModel(repo)
        vm.selectPose(Pose.BACK)
        assertFalse(vm.uiState.value.overlayVisible)
        vm.selectPose(Pose.FRONT)
        assertTrue(vm.uiState.value.overlayVisible)
    }

    @Test
    fun `saving a photo makes it the new ghost`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.setAutoAdvance(false)
        assertNull(vm.uiState.value.overlayPhoto)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.save()
        assertEquals(repo.all.single().file, vm.uiState.value.overlayPhoto)
        assertFalse(vm.uiState.value.noEarlierPhoto)
    }

    @Test
    fun `a failing ghost lookup just means no ghost`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8); latestFailure = IOException("db") }
        val vm = viewModel(repo)
        assertNull(vm.uiState.value.overlayPhoto)
    }

    @Test
    fun `camera status follows what the camera reports`() = runTest {
        val vm = CameraViewModel(null, FakePhotoRepository(), TestClock, FakeTiltSource())
        vm.onCameraReady()
        assertEquals(CameraStatus.Ready, vm.uiState.value.camera)
        vm.onCameraError()
        assertEquals(CameraStatus.Error, vm.uiState.value.camera)
        vm.onCameraStarting()
        assertEquals(CameraStatus.Starting, vm.uiState.value.camera)
        vm.onNoCamera()
        assertEquals(CameraStatus.NoCamera, vm.uiState.value.camera)
    }

    @Test
    fun `a camera error cancels a running countdown`() = runTest {
        val vm = viewModel()
        vm.setTimer(TimerOption.THREE)
        vm.onShutter()
        vm.onCameraError()
        assertNull(vm.uiState.value.countdown)
    }

    @Test
    fun `the saved angle is the newest photo of this pose that has one`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, tiltDeg = 5.0)
            photo(Pose.FRONT, Today, tiltDeg = null)
            photo(Pose.BACK, Today, tiltDeg = 30.0)
        }
        assertEquals(5.0, viewModel(repo).uiState.value.savedTiltDeg)
    }

    @Test
    fun `a pose with no angle on record has no saved angle`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8, tiltDeg = null) }
        assertNull(viewModel(repo).uiState.value.savedTiltDeg)
    }

    @Test
    fun `the saved angle is reloaded when the pose changes`() = runTest {
        val repo = FakePhotoRepository().apply {
            photo(Pose.FRONT, dec8, tiltDeg = 5.0)
            photo(Pose.BACK, dec8, tiltDeg = 12.5)
        }
        val vm = viewModel(repo)
        vm.selectPose(Pose.BACK)
        assertEquals(12.5, vm.uiState.value.savedTiltDeg)
        vm.selectPose(Pose.SIDE_LEFT)
        assertNull(vm.uiState.value.savedTiltDeg)
        vm.selectPose(Pose.FRONT)
        assertEquals(5.0, vm.uiState.value.savedTiltDeg)
    }

    @Test
    fun `the cue compares the live pitch with the saved angle`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8, tiltDeg = 10.0) }
        val tilt = FakeTiltSource(6f)
        val vm = viewModel(repo, tilt = tilt)
        vm.cue.test {
            assertEquals(AngleCue.TiltAway(4), expectMostRecentItem())
            tilt.value.value = 14f
            assertEquals(AngleCue.TiltTowards(4), expectMostRecentItem())
            tilt.value.value = 10.5f
            assertEquals(AngleCue.Matches, expectMostRecentItem())
        }
    }

    @Test
    fun `without a saved angle the cue asks to hold the phone upright`() = runTest {
        val tilt = FakeTiltSource(20f)
        val vm = viewModel(tilt = tilt)
        vm.cue.test {
            assertEquals(AngleCue.HoldUpright, expectMostRecentItem())
            tilt.value.value = 1f
            assertEquals(AngleCue.Hidden, expectMostRecentItem())
        }
    }

    @Test
    fun `without a sensor the cue is NoSensor`() = runTest {
        val vm = viewModel(FakePhotoRepository().apply { photo(Pose.FRONT, dec8, tiltDeg = 10.0) }, tilt = FakeTiltSource(null))
        vm.cue.test { assertEquals(AngleCue.NoSensor, expectMostRecentItem()) }
    }

    @Test
    fun `the cue follows the pose when it changes`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.BACK, dec8, tiltDeg = 0.0) }
        val vm = viewModel(repo, tilt = FakeTiltSource(10f))
        vm.cue.test {
            assertEquals(AngleCue.HoldUpright, expectMostRecentItem())
            vm.selectPose(Pose.BACK)
            assertEquals(AngleCue.TiltTowards(10), expectMostRecentItem())
        }
    }

    @Test
    fun `the sensor runs only while something collects the pitch`() = runTest {
        val tilt = FakeTiltSource(3f)
        val vm = viewModel(tilt = tilt)
        assertEquals(0, tilt.collectors)
        vm.pitch.test {
            assertEquals(1, tilt.collectors)
            assertEquals(3f, expectMostRecentItem())
        }
        assertEquals(0, tilt.collectors)
    }

    /** The screen collects the pitch while resumed; this stands in for it. */
    private fun TestScope.keepPitchHot(vm: CameraViewModel) {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.pitch.collect { } }
    }

    @Test
    fun `save saves the pitch from the moment the shutter fired, to one decimal`() = runTest {
        val repo = FakePhotoRepository()
        val tilt = FakeTiltSource(12.34f)
        val vm = viewModel(repo, tilt = tilt)
        keepPitchHot(vm)
        vm.onShutter()
        tilt.value.value = 40f
        vm.onCaptured(jpeg)
        vm.save()
        assertEquals(12.3, repo.adds.single().tiltDeg)
    }

    @Test
    fun `with a timer the pitch is read when the countdown ends`() = runTest {
        val repo = FakePhotoRepository()
        val tilt = FakeTiltSource(5f)
        val vm = viewModel(repo, tilt = tilt)
        keepPitchHot(vm)
        vm.setTimer(TimerOption.THREE)
        vm.onShutter()
        tilt.value.value = 9f
        advanceTimeBy(3_000)
        runCurrent()
        vm.onCaptured(jpeg)
        vm.save()
        assertEquals(9.0, repo.adds.single().tiltDeg)
    }

    @Test
    fun `without a sensor the photo is saved with no angle`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, tilt = FakeTiltSource(null))
        keepPitchHot(vm)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.save()
        assertNull(repo.adds.single().tiltDeg)
    }

    @Test
    fun `a negative pitch is saved as is`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, tilt = FakeTiltSource(-4.5f))
        keepPitchHot(vm)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.save()
        assertEquals(-4.5, repo.adds.single().tiltDeg)
    }

    @Test
    fun `a saved photo with an angle becomes the saved angle for the next shot`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, tilt = FakeTiltSource(7f))
        keepPitchHot(vm)
        vm.setAutoAdvance(false)
        assertNull(vm.uiState.value.savedTiltDeg)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.save()
        assertEquals(7.0, vm.uiState.value.savedTiltDeg)
    }

    @Test
    fun `retake saves nothing, angle included`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo, tilt = FakeTiltSource(7f))
        keepPitchHot(vm)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.retake()
        assertTrue(repo.adds.isEmpty())
    }

    @Test
    fun `the first-photo hint shows for a pose with no earlier photo`() = runTest {
        assertTrue(viewModel().uiState.value.showFirstPhotoHint)
    }

    @Test
    fun `the first-photo hint stays away when the pose already has a photo`() = runTest {
        val repo = FakePhotoRepository().apply { photo(Pose.FRONT, dec8) }
        val vm = viewModel(repo)
        assertFalse(vm.uiState.value.showFirstPhotoHint)
        vm.selectPose(Pose.BACK)
        assertTrue(vm.uiState.value.showFirstPhotoHint)
    }

    @Test
    fun `tapping the hint hides it for that pose only`() = runTest {
        val vm = viewModel()
        vm.dismissHint()
        assertFalse(vm.uiState.value.showFirstPhotoHint)
        vm.selectPose(Pose.BACK)
        assertTrue(vm.uiState.value.showFirstPhotoHint)
        vm.selectPose(Pose.FRONT)
        assertFalse(vm.uiState.value.showFirstPhotoHint)
    }

    @Test
    fun `the hint is gone once a photo of the pose is saved`() = runTest {
        val vm = viewModel()
        vm.setAutoAdvance(false)
        vm.onShutter()
        vm.onCaptured(jpeg)
        assertFalse(vm.uiState.value.showFirstPhotoHint)
        vm.save()
        assertFalse(vm.uiState.value.showFirstPhotoHint)
        vm.retake()
        assertFalse(vm.uiState.value.noEarlierPhoto)
    }
}
