package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.ProgressPhoto
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DaySkinPhotos
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class DaySkinPhotosTest {
    @get:Rule
    val compose = createComposeRule()

    private fun photo(pose: Pose, id: String) = ProgressPhoto(id, pose, Today, File("/fake/$id.jpg"), createdAt = 1)

    @Test
    fun `each photo of the day is a thumbnail that opens its detail`() {
        val opened = mutableListOf<String>()
        compose.setContent {
            PewcepsTheme(darkTheme = false) {
                DaySkinPhotos(listOf(photo(Pose.FACE_FRONT, "a"), photo(Pose.FACE_RIGHT, "b")), onOpenPhoto = { opened += it })
            }
        }
        compose.onNodeWithText("Skin photos").assertExists()
        compose.onNodeWithContentDescription("Front photo").performClick()
        compose.onNodeWithContentDescription("Right photo").performClick()
        assertEquals(listOf("a", "b"), opened)
    }

    @Test
    fun `a day without skin photos draws nothing`() {
        compose.setContent { PewcepsTheme(darkTheme = false) { DaySkinPhotos(emptyList(), onOpenPhoto = {}) } }
        compose.onNodeWithText("Skin photos").assertDoesNotExist()
    }
}
