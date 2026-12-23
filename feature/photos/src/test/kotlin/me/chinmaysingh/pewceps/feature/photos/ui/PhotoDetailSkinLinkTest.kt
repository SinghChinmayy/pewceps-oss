package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate
import kotlin.test.assertEquals

/** Photo detail: the "Skin check-in · <date>" row of a skin photo. */
@RunWith(RobolectricTestRunner::class)
class PhotoDetailSkinLinkTest {
    @get:Rule
    val compose = createComposeRule()

    private val day = LocalDate.of(2026, 12, 12)

    private fun show(pose: Pose?, onOpenSkinDay: ((LocalDate) -> Unit)?) {
        val content = PhotoDetailState.Content(
            id = "p1",
            file = File("/nope.jpg"),
            pose = pose,
            date = day,
            dateText = "Sat 12 Dec",
            note = null,
        )
        compose.setContent {
            PewcepsTheme {
                DetailContent(
                    content = content,
                    onBack = {},
                    onPose = {},
                    onDate = {},
                    onNote = {},
                    onCompare = {},
                    onDelete = {},
                    onOpenSkinDay = onOpenSkinDay,
                )
            }
        }
    }

    @Test
    fun `a skin photo shows the check-in row and opens its day`() {
        val opened = mutableListOf<LocalDate>()
        show(Pose.FACE_FRONT, { opened += it })
        compose.onNodeWithText("Skin check-in · Sat 12 Dec").assertIsDisplayed()
        compose.onNodeWithText("Skin check-in · Sat 12 Dec").performClick()
        assertEquals(listOf(day), opened)
    }

    @Test
    fun `without a target there is no row`() {
        show(Pose.FACE_LEFT, null)
        compose.onNodeWithText("Skin check-in · Sat 12 Dec").assertDoesNotExist()
    }

    @Test
    fun `a body photo has no row even with a target`() {
        show(Pose.FRONT, {})
        compose.onNodeWithText("Skin check-in · Sat 12 Dec").assertDoesNotExist()
    }

    @Test
    fun `an unlabelled photo has no row`() {
        show(null, {})
        compose.onNodeWithText("Skin check-in · Sat 12 Dec").assertDoesNotExist()
    }
}
