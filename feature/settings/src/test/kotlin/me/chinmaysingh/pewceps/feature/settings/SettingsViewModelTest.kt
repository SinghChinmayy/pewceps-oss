package me.chinmaysingh.pewceps.feature.settings

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import app.cash.turbine.test
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.settings.ui.SettingsEvent
import me.chinmaysingh.pewceps.feature.settings.ui.SettingsViewModel
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private fun viewModel(profiles: FakeProfileRepository = FakeProfileRepository()) =
        SettingsViewModel(profiles, TestClock)

    private fun SettingsViewModel.type(text: String) {
        heightText.setTextAndPlaceCursorAtEnd(text)
        onHeightEdited()
    }

    private val heightText: SettingsViewModel.() -> String = { heightText.text.toString() }

    @Test
    fun `a new install shows kg and cm, nothing chosen, and a blank height`() = runTest {
        val vm = viewModel()
        assertFalse(vm.uiState.value.loaded)
        vm.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.loaded)
            assertEquals(WeightUnit.KG, state.weightUnit)
            assertEquals(LengthUnit.CM, state.lengthUnit)
            assertNull(state.sex)
            assertEquals("Not set", state.birthDateLabel)
            assertEquals("Date of birth, not set. Double tap to set.", state.birthDateDescription)
            assertEquals("cm", state.heightSuffix)
            assertEquals("Height, centimetres", state.heightDescription)
        }
        assertEquals("", vm.heightText())
        assertNull(vm.heightError)
    }

    @Test
    fun `switching units writes them to the profile at once`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.setWeightUnit(WeightUnit.LB)
        vm.setLengthUnit(LengthUnit.IN)
        assertEquals(WeightUnit.LB, profiles.current.weightUnit)
        assertEquals(LengthUnit.IN, profiles.current.lengthUnit)
        vm.uiState.test {
            val state = expectMostRecentItem()
            assertEquals(WeightUnit.LB, state.weightUnit)
            assertEquals("in", state.heightSuffix)
            assertEquals("Height, inches", state.heightDescription)
        }
    }

    @Test
    fun `sex and date of birth are saved, and the date reads in full`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.setSex(Sex.MALE)
        vm.setBirthDate(LocalDate.of(2003, 3, 14))
        assertEquals(Sex.MALE, profiles.current.sex)
        assertEquals(LocalDate.of(2003, 3, 14), profiles.current.birthDate)
        vm.uiState.test {
            val state = expectMostRecentItem()
            assertEquals("14 Mar 2003", state.birthDateLabel)
            assertEquals("Date of birth, 14 Mar 2003. Double tap to change.", state.birthDateDescription)
        }
    }

    @Test
    fun `a date of birth of today or later is ignored`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.setBirthDate(LocalDate.of(2026, 12, 11))
        vm.setBirthDate(LocalDate.of(2026, 12, 12))
        vm.setBirthDate(LocalDate.of(2027, 1, 1))
        assertEquals(LocalDate.of(2026, 12, 11), profiles.current.birthDate)
        assertEquals(1, profiles.updates)
    }

    @Test
    fun `a valid height is written as soon as it is typed`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.type("178")
        assertEquals(178.0, profiles.current.heightCm)
        assertNull(vm.heightError)
    }

    @Test
    fun `height typed in inches is stored in centimetres`() = runTest {
        val profiles = FakeProfileRepository(Profile(lengthUnit = LengthUnit.IN))
        val vm = viewModel(profiles)
        vm.type("70")
        assertEquals(177.8, profiles.current.heightCm!!, 1e-9)
    }

    @Test
    fun `an out of range height writes nothing and shows its range only after leaving the field`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.type("300")
        assertNull(vm.heightError)
        vm.commitHeight()
        assertEquals("Enter 100–250 cm", vm.heightError)
        assertEquals(0, profiles.updates)
        assertNull(profiles.current.heightCm)
    }

    @Test
    fun `the height range reads in inches when inches are on`() = runTest {
        val vm = viewModel(FakeProfileRepository(Profile(lengthUnit = LengthUnit.IN)))
        vm.type("30")
        vm.commitHeight()
        assertEquals("Enter 39.4–98.4 in", vm.heightError)
    }

    @Test
    fun `text that is not a number shows Enter a number and writes nothing`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.type(".")
        vm.commitHeight()
        assertEquals("Enter a number", vm.heightError)
        assertEquals(0, profiles.updates)
    }

    @Test
    fun `the height error goes away when the text changes`() = runTest {
        val vm = viewModel()
        vm.type("300")
        vm.commitHeight()
        assertEquals("Enter 100–250 cm", vm.heightError)
        vm.type("178")
        assertNull(vm.heightError)
    }

    @Test
    fun `clearing the height and leaving restores the saved one`() = runTest {
        val profiles = FakeProfileRepository(Profile(heightCm = 178.0))
        val vm = viewModel(profiles)
        vm.uiState.test { expectMostRecentItem() }
        assertEquals("178", vm.heightText())
        vm.type("")
        vm.commitHeight()
        assertEquals("178", vm.heightText())
        assertNull(vm.heightError)
        assertEquals(0, profiles.updates)
    }

    @Test
    fun `switching the length unit re-renders the height from the stored centimetres`() = runTest {
        val vm = viewModel(FakeProfileRepository(Profile(heightCm = 178.0)))
        vm.uiState.test {
            expectMostRecentItem()
            assertEquals("178", vm.heightText())
            vm.setLengthUnit(LengthUnit.IN)
            expectMostRecentItem()
        }
        assertEquals("70.1", vm.heightText())
    }

    @Test
    fun `re-rendering the height after a unit switch does not write a rounded value back`() = runTest {
        val profiles = FakeProfileRepository(Profile(heightCm = 178.0))
        val vm = viewModel(profiles)
        vm.uiState.test {
            expectMostRecentItem()
            vm.setLengthUnit(LengthUnit.IN)
            expectMostRecentItem()
        }
        assertEquals("70.1", vm.heightText())
        // The screen reports every text change; the one it caused itself must not count as typing.
        vm.onHeightEdited()
        assertEquals(178.0, profiles.current.heightCm)
    }

    @Test
    fun `a saved height renders with one decimal at most and no trailing zero`() = runTest {
        val vm = viewModel(FakeProfileRepository(Profile(heightCm = 177.8)))
        vm.uiState.test { expectMostRecentItem() }
        assertEquals("177.8", vm.heightText())
    }

    @Test
    fun `what the user types is not rewritten when the write comes back`() = runTest {
        val profiles = FakeProfileRepository()
        val vm = viewModel(profiles)
        vm.uiState.test {
            expectMostRecentItem()
            vm.type("178.50")
            expectNoEvents()
        }
        assertEquals("178.50", vm.heightText())
        assertEquals(178.5, profiles.current.heightCm)
    }

    @Test
    fun `a failed write is reported and the controls keep the saved state`() = runTest {
        val profiles = FakeProfileRepository().apply { failure = IllegalStateException("disk") }
        val vm = viewModel(profiles)
        vm.events.test {
            vm.setWeightUnit(WeightUnit.LB)
            assertEquals(SettingsEvent.WriteFailed, awaitItem())
        }
        vm.uiState.test { assertEquals(WeightUnit.KG, expectMostRecentItem().weightUnit) }
    }
}
