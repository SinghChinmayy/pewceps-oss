package me.chinmaysingh.pewceps.feature.photos.camera

import app.cash.turbine.test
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
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Fast pose capture (design m3b 1b): the session, auto-advance and the review of saved photos. */
class CameraSessionTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val jpeg = byteArrayOf(1, 2, 3)
    private val dec1 = LocalDate.of(2026, 12, 1)

    private fun viewModel(repo: FakePhotoRepository = FakePhotoRepository(), pose: Pose? = null) =
        CameraViewModel(pose, repo, TestClock, FakeTiltSource()).also { it.onCameraReady() }

    /** Takes and saves one photo on whatever pose the camera is on. */
    private fun CameraViewModel.shoot() {
        onShutter()
        onCaptured(jpeg)
        save()
    }

    private val CameraViewModel.state get() = uiState.value

    // --- next pose ---------------------------------------------------------------------------------------------

    @Test
    fun `the next pose is the first after this one in order with no shot yet`() {
        assertEquals(Pose.BACK, nextUnshotPose(Pose.FRONT, setOf(Pose.FRONT)))
        assertEquals(Pose.SIDE_RIGHT, nextUnshotPose(Pose.FRONT, setOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT)))
        assertEquals(Pose.ABS, nextUnshotPose(Pose.BICEPS_RIGHT, setOf(Pose.BICEPS_RIGHT)))
    }

    @Test
    fun `the next pose wraps round to the start`() {
        assertEquals(Pose.FRONT, nextUnshotPose(Pose.SHOULDERS, setOf(Pose.SHOULDERS)))
        assertEquals(Pose.BACK, nextUnshotPose(Pose.SHOULDERS, setOf(Pose.SHOULDERS, Pose.FRONT)))
    }

    @Test
    fun `with every pose shot the next pose is the same one`() {
        assertEquals(Pose.ABS, nextUnshotPose(Pose.ABS, Pose.entries.toSet()))
    }

    // --- the session -------------------------------------------------------------------------------------------

    @Test
    fun `a visit starts with an empty session and auto-advance on`() = runTest {
        val s = viewModel().state
        assertTrue(s.session.isEmpty())
        assertTrue(s.shotPoses.isEmpty())
        assertTrue(s.autoAdvance)
        assertNull(s.focus)
    }

    @Test
    fun `a new visit starts empty even when photos were saved on the last one`() = runTest {
        val repo = FakePhotoRepository()
        viewModel(repo).shoot()
        assertEquals(1, repo.all.size)
        val next = viewModel(repo)
        assertTrue(next.state.session.isEmpty())
        assertTrue(next.state.shotPoses.isEmpty())
    }

    @Test
    fun `saved photos land in the session oldest first and mark their poses`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        vm.selectPose(Pose.ABS)
        vm.shoot()
        assertEquals(repo.all.map { it.id }, vm.state.session.map { it.id })
        assertEquals(listOf(Pose.FRONT, Pose.ABS), vm.state.session.map { it.pose })
        assertEquals(setOf(Pose.FRONT, Pose.ABS), vm.state.shotPoses)
    }

    @Test
    fun `two photos of one pose count once in the shot poses`() = runTest {
        val vm = viewModel()
        vm.setAutoAdvance(false)
        vm.shoot()
        vm.shoot()
        assertEquals(2, vm.state.session.size)
        assertEquals(setOf(Pose.FRONT), vm.state.shotPoses)
    }

    @Test
    fun `retake and a failed save leave the session alone`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.retake()
        repo.addFailure = IOException("No space left on device")
        vm.shoot()
        assertTrue(vm.state.session.isEmpty())
        assertEquals(Pose.FRONT, vm.state.pose)
    }

    // --- auto-advance ------------------------------------------------------------------------------------------

    @Test
    fun `save moves on to the next pose and the snackbar names the saved one`() = runTest {
        val vm = viewModel()
        vm.events.test {
            vm.onShutter()
            assertEquals(CameraEvent.CaptureNow, awaitItem())
            vm.onCaptured(jpeg)
            vm.save()
            assertEquals(CameraEvent.Saved(Pose.FRONT), awaitItem())
        }
        assertEquals(Pose.BACK, vm.state.pose)
        assertNull(vm.state.review)
    }

    @Test
    fun `a shot set goes through the poses in order`() = runTest {
        val vm = viewModel()
        val seen = mutableListOf<Pose>()
        repeat(10) {
            seen += vm.state.pose
            vm.shoot()
        }
        assertEquals(BodyCameraPoses, seen.toList())
        // All ten done: it stays on the last one.
        assertEquals(Pose.SHOULDERS, vm.state.pose)
        vm.shoot()
        assertEquals(Pose.SHOULDERS, vm.state.pose)
        assertEquals(11, vm.state.session.size)
    }

    @Test
    fun `advance skips poses already shot this visit`() = runTest {
        val vm = viewModel()
        vm.shoot() // Front, now on Back
        vm.shoot() // Back, now on Side left
        vm.selectPose(Pose.FRONT)
        vm.shoot() // Front again: Back is shot, so Side left
        assertEquals(Pose.SIDE_LEFT, vm.state.pose)
    }

    @Test
    fun `advance wraps from the last pose to the first one not shot`() = runTest {
        val vm = viewModel(pose = Pose.SHOULDERS)
        vm.shoot()
        assertEquals(Pose.FRONT, vm.state.pose)
        vm.shoot() // Front
        vm.selectPose(Pose.SHOULDERS)
        vm.shoot() // Shoulders again; Front is shot
        assertEquals(Pose.BACK, vm.state.pose)
    }

    @Test
    fun `with auto-advance off the camera stays on the pose`() = runTest {
        val vm = viewModel()
        vm.setAutoAdvance(false)
        assertEquals(false, vm.state.autoAdvance)
        vm.shoot()
        assertEquals(Pose.FRONT, vm.state.pose)
        vm.setAutoAdvance(true)
        vm.shoot()
        assertEquals(Pose.BACK, vm.state.pose)
    }

    @Test
    fun `advance starts from the pose picked on the review`() = runTest {
        val vm = viewModel(pose = Pose.FRONT)
        vm.onShutter()
        vm.onCaptured(jpeg)
        vm.setReviewPose(Pose.ABS)
        vm.save()
        assertEquals(Pose.QUADS, vm.state.pose)
        assertEquals(setOf(Pose.ABS), vm.state.shotPoses)
    }

    @Test
    fun `the ghost and angle reload for the pose it advanced to`() = runTest {
        val repo = FakePhotoRepository()
        val backShot = repo.photo(Pose.BACK, dec1, tiltDeg = 7.0)
        val vm = viewModel(repo)
        vm.shoot()
        assertEquals(Pose.BACK, vm.state.pose)
        assertEquals(backShot.file, vm.state.overlayPhoto)
        assertEquals(7.0, vm.state.savedTiltDeg)
        assertEquals(false, vm.state.ghostLoading)
    }

    @Test
    fun `picking a pose on the rail reloads its ghost and angle`() = runTest {
        val repo = FakePhotoRepository()
        val abs = repo.photo(Pose.ABS, dec1, tiltDeg = 3.5)
        val vm = viewModel(repo)
        assertNull(vm.state.overlayPhoto)
        vm.selectPose(Pose.ABS)
        assertEquals(Pose.ABS, vm.state.pose)
        assertEquals(abs.file, vm.state.overlayPhoto)
        assertEquals(3.5, vm.state.savedTiltDeg)
        vm.selectPose(Pose.CALVES)
        assertNull(vm.state.overlayPhoto)
        assertNull(vm.state.savedTiltDeg)
        assertTrue(vm.state.noEarlierPhoto)
    }

    // --- review of the session ---------------------------------------------------------------------------------

    @Test
    fun `opening the session shows the newest saved photo, or a tapped one`() = runTest {
        val vm = viewModel()
        vm.shoot()
        vm.shoot()
        vm.shoot()
        val ids = vm.state.session.map { it.id }
        vm.openSession()
        assertEquals(ids.last(), assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
        vm.leaveSessionView()
        vm.openSession(ids.first())
        assertEquals(ids.first(), assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
        vm.viewSessionShot(ids[1])
        assertEquals(ids[1], assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
    }

    @Test
    fun `opening an empty session or an unknown photo does nothing`() = runTest {
        val vm = viewModel()
        vm.openSession()
        assertNull(vm.state.focus)
        vm.shoot()
        vm.openSession("nope")
        assertNull(vm.state.focus)
    }

    @Test
    fun `done returns to the live camera and the session stays`() = runTest {
        val vm = viewModel()
        vm.shoot()
        vm.openSession()
        vm.leaveSessionView()
        assertNull(vm.state.focus)
        assertEquals(1, vm.state.session.size)
    }

    @Test
    fun `with an unsaved shot, the strip switches between it and saved photos and done returns to it`() = runTest {
        val vm = viewModel()
        vm.shoot()
        vm.onShutter()
        vm.onCaptured(jpeg)
        assertEquals(ReviewFocus.Draft, vm.state.focus)
        val id = vm.state.session.single().id
        vm.viewSessionShot(id)
        assertEquals(id, assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
        vm.leaveSessionView()
        assertEquals(ReviewFocus.Draft, vm.state.focus)
        assertNotNull(vm.state.review)
        vm.viewSessionShot(id)
        vm.viewSessionShot(null)
        assertEquals(ReviewFocus.Draft, vm.state.focus)
    }

    @Test
    fun `relabelling a saved photo writes through the repository and updates the session`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        assertEquals(setOf(Pose.FRONT), vm.state.shotPoses)
        vm.openSession()
        vm.relabel(id, Pose.SIDE_RIGHT)
        assertEquals(Pose.SIDE_RIGHT, repo.get(id)?.pose)
        assertEquals(Pose.SIDE_RIGHT, vm.state.session.single().pose)
        assertEquals(Pose.SIDE_RIGHT, assertIs<ReviewFocus.Saved>(vm.state.focus).photo.pose)
        assertEquals(setOf(Pose.SIDE_RIGHT), vm.state.shotPoses)
    }

    @Test
    fun `relabelling reloads the ghost of the live pose`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.setAutoAdvance(false)
        vm.shoot()
        val saved = vm.state.session.single()
        assertEquals(saved.file, vm.state.overlayPhoto)
        vm.relabel(saved.id, Pose.BACK)
        assertNull(vm.state.overlayPhoto)
        assertTrue(vm.state.noEarlierPhoto)
    }

    @Test
    fun `a failed relabel keeps the old pose and says so`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        repo.writeFailure = IOException("disk")
        vm.events.test {
            skipItems(2) // CaptureNow, Saved
            vm.relabel(id, Pose.BACK)
            assertEquals(CameraEvent.EditFailed, awaitItem())
        }
        assertEquals(Pose.FRONT, vm.state.session.single().pose)
    }

    @Test
    fun `date and note edits on a saved photo are written at once`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        vm.setSavedDate(id, dec1)
        vm.setSavedNote(id, "  fasted ")
        assertEquals(dec1, repo.get(id)?.date)
        assertEquals("fasted", repo.get(id)?.note)
        assertEquals(dec1, vm.state.session.single().date)
        assertEquals("fasted", vm.state.session.single().note)
        vm.setSavedNote(id, "")
        assertNull(repo.get(id)?.note)
        assertNull(vm.state.session.single().note)
    }

    @Test
    fun `a saved note set to what it already is writes nothing`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        vm.setSavedNote(id, "fasted")
        repo.writeFailure = IOException("disk")
        vm.events.test {
            skipItems(2) // CaptureNow, Saved
            vm.setSavedNote(id, " fasted ")
            vm.setSavedNote(id, "fasted")
            expectNoEvents()
        }
        assertEquals("fasted", vm.state.session.single().note)
    }

    @Test
    fun `a date after today is ignored on a saved photo`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        vm.setSavedDate(id, Today.plusDays(1))
        assertEquals(Today, repo.get(id)?.date)
    }

    @Test
    fun `deleting a session photo removes the row, the strip entry and the check`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        vm.shoot()
        val (first, second) = vm.state.session
        vm.deleteSessionShot(first.id)
        assertEquals(listOf(first.id), repo.deletes)
        assertEquals(listOf(second.id), vm.state.session.map { it.id })
        assertEquals(setOf(Pose.BACK), vm.state.shotPoses)
    }

    @Test
    fun `deleting the photo on screen shows the one before it, then the live camera when none is left`() = runTest {
        val vm = viewModel()
        vm.shoot()
        vm.shoot()
        vm.shoot()
        val ids = vm.state.session.map { it.id }
        vm.openSession(ids[1])
        vm.deleteSessionShot(ids[1])
        assertEquals(ids[0], assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
        vm.deleteSessionShot(ids[0])
        assertEquals(ids[2], assertIs<ReviewFocus.Saved>(vm.state.focus).photo.id)
        vm.deleteSessionShot(ids[2])
        assertNull(vm.state.focus)
        assertTrue(vm.state.session.isEmpty())
    }

    @Test
    fun `deleting the last saved photo while a shot is unsaved goes back to that shot`() = runTest {
        val vm = viewModel()
        vm.shoot()
        vm.onShutter()
        vm.onCaptured(jpeg)
        val id = vm.state.session.single().id
        vm.viewSessionShot(id)
        vm.deleteSessionShot(id)
        assertEquals(ReviewFocus.Draft, vm.state.focus)
    }

    @Test
    fun `a failed delete keeps the photo in the session and says so`() = runTest {
        val repo = FakePhotoRepository()
        val vm = viewModel(repo)
        vm.shoot()
        val id = vm.state.session.single().id
        repo.deleteFailure = IOException("disk")
        vm.events.test {
            skipItems(2) // CaptureNow, Saved
            vm.deleteSessionShot(id)
            assertEquals(CameraEvent.DeleteFailed, awaitItem())
        }
        assertEquals(1, vm.state.session.size)
    }

    @Test
    fun `deleting reloads the ghost of the live pose`() = runTest {
        val vm = viewModel()
        vm.setAutoAdvance(false)
        vm.shoot()
        val saved = vm.state.session.single()
        assertEquals(saved.file, vm.state.overlayPhoto)
        vm.deleteSessionShot(saved.id)
        assertNull(vm.state.overlayPhoto)
    }
}
