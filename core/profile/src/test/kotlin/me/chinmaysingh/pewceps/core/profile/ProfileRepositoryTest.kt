package me.chinmaysingh.pewceps.core.profile

import androidx.room.Room
import app.cash.turbine.test
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
class ProfileRepositoryTest {
    private lateinit var database: ProfileDatabase
    private lateinit var repository: RoomProfileRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), ProfileDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = RoomProfileRepository(database.profileDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `empty database emits the default profile`() = runTest {
        assertEquals(Profile(), repository.profile.first())
    }

    @Test
    fun `update is emitted by the profile flow`() = runTest {
        repository.profile.test {
            assertEquals(Profile(), awaitItem())
            repository.update { it.copy(heightCm = 178.0, weightUnit = WeightUnit.LB) }
            assertEquals(Profile(heightCm = 178.0, weightUnit = WeightUnit.LB), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `two sequential updates compose`() = runTest {
        repository.update { it.copy(sex = Sex.MALE, birthDate = LocalDate.of(2004, 3, 9)) }
        repository.update { it.copy(lengthUnit = LengthUnit.IN) }
        assertEquals(
            Profile(sex = Sex.MALE, birthDate = LocalDate.of(2004, 3, 9), lengthUnit = LengthUnit.IN),
            repository.profile.first(),
        )
    }

    @Test
    fun `a new repository on the same database keeps the values`() = runTest {
        repository.update { it.copy(heightCm = 178.0, weightUnit = WeightUnit.LB) }
        val restarted = RoomProfileRepository(database.profileDao())
        assertEquals(Profile(heightCm = 178.0, weightUnit = WeightUnit.LB), restarted.profile.first())
    }
}
