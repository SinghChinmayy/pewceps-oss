package me.chinmaysingh.pewceps.feature.photos.camera

import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import me.chinmaysingh.pewceps.feature.photos.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.photos.TestClock
import me.chinmaysingh.pewceps.feature.photos.ui.FakePhotoRepository
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The camera in skin mode: the rail holds only the three face poses, and the default rail holds none of them. */
class CameraSkinModeTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val jpeg = byteArrayOf(1, 2, 3)

    private fun viewModel(
        repo: FakePhotoRepository = FakePhotoRepository(),
        pose: Pose? = null,
        group: PoseGroup? = null,
    ) = CameraViewModel(pose, repo, TestClock, FakeTiltSource(), group).also { it.onCameraReady() }

    private fun CameraViewModel.shoot() {
        onShutter()
        onCaptured(jpeg)
        save()
    }

    private val CameraViewModel.state get() = uiState.value

    @Test
    fun `the default rail is the ten body poses and no face pose`() = runTest {
        val s = viewModel().state
        assertEquals(Pose.entries.take(10), s.poses)
        assertTrue(s.poses.none { it.group == PoseGroup.SKIN })
        assertEquals(Pose.FRONT, s.pose)
    }

    @Test
    fun `skin mode offers Face front then Face left then Face right and starts on Face front`() = runTest {
        val s = viewModel(group = PoseGroup.SKIN).state
        assertEquals(listOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), s.poses)
        assertEquals(Pose.FACE_FRONT, s.pose)
    }

    @Test
    fun `body mode ignores a face start pose when the group says body`() = runTest {
        val s = viewModel(pose = Pose.FACE_LEFT, group = PoseGroup.BODY).state
        assertEquals(Pose.FRONT, s.pose)
        assertTrue(s.poses.none { it.group == PoseGroup.SKIN })
    }

    @Test
    fun `a face start pose without a group opens the skin rail on that pose`() = runTest {
        val s = viewModel(pose = Pose.FACE_RIGHT).state
        assertEquals(Pose.FACE_RIGHT, s.pose)
        assertEquals(PoseGroup.SKIN, s.poses.first().group)
    }

    @Test
    fun `a body start pose in skin mode falls back to Face front`() = runTest {
        assertEquals(Pose.FACE_FRONT, viewModel(pose = Pose.ABS, group = PoseGroup.SKIN).state.pose)
    }

    @Test
    fun `selecting a pose outside the rail does nothing`() = runTest {
        val skin = viewModel(group = PoseGroup.SKIN)
        skin.selectPose(Pose.FRONT)
        assertEquals(Pose.FACE_FRONT, skin.state.pose)
        val body = viewModel()
        body.selectPose(Pose.FACE_LEFT)
        assertEquals(Pose.FRONT, body.state.pose)
        skin.selectPose(Pose.FACE_RIGHT)
        assertEquals(Pose.FACE_RIGHT, skin.state.pose)
    }

    @Test
    fun `saving advances through the face poses and wraps within them`() = runTest {
        val vm = viewModel(group = PoseGroup.SKIN)
        vm.shoot()
        assertEquals(Pose.FACE_LEFT, vm.state.pose)
        vm.shoot()
        assertEquals(Pose.FACE_RIGHT, vm.state.pose)
        vm.shoot()
        // Every face pose is shot: it stays where it is, never leaving for a body pose.
        assertEquals(Pose.FACE_RIGHT, vm.state.pose)
        assertEquals(setOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), vm.state.shotPoses)
    }

    @Test
    fun `the next pose runs over the given set only`() {
        assertEquals(Pose.FACE_LEFT, nextUnshotPose(Pose.FACE_FRONT, setOf(Pose.FACE_FRONT), SkinCameraPoses))
        assertEquals(Pose.FACE_FRONT, nextUnshotPose(Pose.FACE_RIGHT, setOf(Pose.FACE_RIGHT), SkinCameraPoses))
        assertEquals(Pose.FRONT, nextUnshotPose(Pose.SHOULDERS, setOf(Pose.SHOULDERS)))
    }

    @Test
    fun `a face photo is saved with its face pose and today's date`() = runTest {
        val repo = FakePhotoRepository()
        viewModel(repo, group = PoseGroup.SKIN).shoot()
        assertEquals(Pose.FACE_FRONT, repo.all.single().pose)
        assertEquals(LocalDate.now(TestClock), repo.all.single().date)
    }

    @Test
    fun `the ghost is the newest earlier photo of that face pose only`() = runTest {
        val repo = FakePhotoRepository()
        repo.photo(Pose.FACE_LEFT, LocalDate.of(2026, 12, 1))
        val newer = repo.photo(Pose.FACE_LEFT, LocalDate.of(2026, 12, 5))
        repo.photo(Pose.SIDE_LEFT, LocalDate.of(2026, 12, 6))
        val front = repo.photo(Pose.FACE_FRONT, LocalDate.of(2026, 12, 7))
        val vm = viewModel(repo, group = PoseGroup.SKIN)

        assertEquals(front.file, vm.state.overlayPhoto)
        vm.selectPose(Pose.FACE_LEFT)
        assertEquals(newer.file, vm.state.overlayPhoto)
        vm.selectPose(Pose.FACE_RIGHT)
        assertNull(vm.state.overlayPhoto)
    }

    @Test
    fun `review relabel keeps the visit on its own rail`() = runTest {
        val vm = viewModel(group = PoseGroup.SKIN)
        vm.shoot()
        val id = vm.state.session.single().id
        vm.relabel(id, Pose.FACE_RIGHT)
        assertEquals(Pose.FACE_RIGHT, vm.state.session.single().pose)
        assertEquals(SkinCameraPoses, vm.state.poses)
    }
}
