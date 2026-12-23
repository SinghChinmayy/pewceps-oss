package me.chinmaysingh.pewceps.feature.photos.navigation

import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The route helpers another module uses (through :app) to open the library on Skin and the camera in skin mode. */
class SkinRoutesTest {
    @Test
    fun `the library route defaults to All`() {
        assertNull(PhotosRoute().group)
    }

    @Test
    fun `the skin library route carries the skin group key`() {
        assertEquals(PoseGroup.SKIN, PoseGroup.fromKey(skinPhotosRoute().group))
    }

    @Test
    fun `the skin camera route carries the skin group and no fixed pose`() {
        val route = skinCameraRoute()
        assertEquals(PoseGroup.SKIN, PoseGroup.fromKey(route.group))
        assertNull(route.pose)
    }

    @Test
    fun `the default camera route is the body rail`() {
        val route = CameraRoute()
        assertNull(route.group)
        assertNull(route.pose)
    }

    @Test
    fun `a face pose key in the camera route names a real pose`() {
        assertEquals(Pose.FACE_LEFT, Pose.fromKey(CameraRoute(pose = Pose.FACE_LEFT.key).pose!!))
    }
}
