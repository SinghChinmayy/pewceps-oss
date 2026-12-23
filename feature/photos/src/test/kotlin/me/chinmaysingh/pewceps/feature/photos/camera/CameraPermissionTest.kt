package me.chinmaysingh.pewceps.feature.photos.camera

import org.junit.Test
import kotlin.test.assertEquals

class CameraPermissionTest {
    @Test
    fun `granted wins`() {
        assertEquals(CameraPermission.Granted, cameraPermission(granted = true, requestedBefore = true, canAskAgain = false))
    }

    @Test
    fun `never asked is Needed`() {
        assertEquals(CameraPermission.Needed, cameraPermission(granted = false, requestedBefore = false, canAskAgain = false))
    }

    @Test
    fun `asked and the system would show the dialog again is DeniedOnce`() {
        assertEquals(CameraPermission.DeniedOnce, cameraPermission(granted = false, requestedBefore = true, canAskAgain = true))
    }

    @Test
    fun `asked and the system will not show the dialog is Blocked`() {
        assertEquals(CameraPermission.Blocked, cameraPermission(granted = false, requestedBefore = true, canAskAgain = false))
    }
}
