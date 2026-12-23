package me.chinmaysingh.pewceps.core.photos

import androidx.room.Room
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@RunWith(RobolectricTestRunner::class)
class CheckInSettingsTest {
    private lateinit var database: PhotosDatabase
    private lateinit var settings: RoomCheckInSettings

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), PhotosDatabase::class.java)
            .allowMainThreadQueries().build()
        settings = RoomCheckInSettings(database.photoSettingDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun `unset reads as front, back and both sides`() = runTest {
        assertEquals(
            listOf(Pose.FRONT, Pose.BACK, Pose.SIDE_LEFT, Pose.SIDE_RIGHT),
            settings.observeBodyPoses().first(),
        )
    }

    @Test
    fun `a saved set comes back in display order`() = runTest {
        settings.setBodyPoses(setOf(Pose.ABS, Pose.FRONT))
        assertEquals(listOf(Pose.FRONT, Pose.ABS), settings.observeBodyPoses().first())
    }

    @Test
    fun `saving again replaces the set and the flow emits it`() = runTest {
        settings.observeBodyPoses().test {
            assertEquals(CheckInSettings.DefaultBodyPoses, awaitItem())
            settings.setBodyPoses(setOf(Pose.QUADS))
            assertEquals(listOf(Pose.QUADS), awaitItem())
            settings.setBodyPoses(setOf(Pose.QUADS, Pose.CALVES))
            assertEquals(listOf(Pose.QUADS, Pose.CALVES), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `an empty set is refused and nothing is written`() = runTest {
        assertFailsWith<IllegalArgumentException> { settings.setBodyPoses(emptySet()) }
        assertEquals(CheckInSettings.DefaultBodyPoses, settings.observeBodyPoses().first())
    }

    @Test
    fun `a skin pose is refused`() = runTest {
        assertFailsWith<IllegalArgumentException> { settings.setBodyPoses(setOf(Pose.FRONT, Pose.FACE_FRONT)) }
        assertEquals(CheckInSettings.DefaultBodyPoses, settings.observeBodyPoses().first())
    }

    @Test
    fun `stored keys that are unknown or not body poses are dropped`() = runTest {
        val dao = database.photoSettingDao()
        dao.upsert(PhotoSettingEntity("checkin_body_poses", "future_pose,face_left,abs"))
        assertEquals(listOf(Pose.ABS), settings.observeBodyPoses().first())
        dao.upsert(PhotoSettingEntity("checkin_body_poses", "future_pose,face_left"))
        assertEquals(CheckInSettings.DefaultBodyPoses, settings.observeBodyPoses().first())
    }
}
