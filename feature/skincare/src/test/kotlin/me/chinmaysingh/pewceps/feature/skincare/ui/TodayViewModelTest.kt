package me.chinmaysingh.pewceps.feature.skincare.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.skincare.EveningClock
import me.chinmaysingh.pewceps.feature.skincare.FakeSkinPhotos
import me.chinmaysingh.pewceps.feature.skincare.FakeSkincareRepository
import me.chinmaysingh.pewceps.feature.skincare.MainDispatcherRule
import me.chinmaysingh.pewceps.feature.skincare.MorningClock
import me.chinmaysingh.pewceps.feature.skincare.MutableClock
import me.chinmaysingh.pewceps.feature.skincare.Today
import me.chinmaysingh.pewceps.feature.skincare.api.CheckInCount
import me.chinmaysingh.pewceps.feature.skincare.data.CheckIn
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.data.UsageLog
import me.chinmaysingh.pewceps.feature.skincare.data.UsageStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.RowStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.SkinStatus
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayEvent
import me.chinmaysingh.pewceps.feature.skincare.ui.today.TodayViewModel
import org.junit.Rule
import org.junit.Test
import java.time.Clock
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class TodayViewModelTest {
    @get:Rule
    val mainRule = MainDispatcherRule()

    private val repo = FakeSkincareRepository(SampleProducts)
    private val photos = FakeSkinPhotos()

    private fun viewModel(clock: Clock = EveningClock) =
        TodayViewModel(repo, photos, clock, SavedStateHandle(), mainRule.dispatcher)

    private fun TodayViewModel.statusOf(period: Period, id: String) =
        uiState.value.section(period)!!.rows.first { it.id == id }.status

    @Test
    fun `both routines load together, whatever the time of day`() = runTest {
        viewModel(EveningClock).uiState.test {
            val s = expectMostRecentItem()
            assertEquals(listOf(Period.MORNING, Period.EVENING), s.sections.map { it.period })
            assertEquals(3, s.section(Period.MORNING)!!.rows.size)
        }
    }

    @Test
    fun `mark all, then untick one product, keeps the others used`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.markAllUsed(Period.EVENING)
            vm.toggle(Period.EVENING, Retinol.id)
            cancelAndIgnoreRemainingEvents()
        }
        val evening = repo.logs.filter { it.date == Today && it.period == Period.EVENING }
        assertEquals(setOf(FaceWash.id, Moisturizer.id, EyeCream.id), evening.map { it.productId }.toSet())
        assertTrue(evening.all { it.status == UsageStatus.USED })
        assertTrue(repo.logs.none { it.period == Period.MORNING }, "the other routine is untouched")
    }

    @Test
    fun `mark all leaves a skipped product skipped`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.setSkipped(Period.MORNING, Sunscreen.id, true)
            vm.markAllUsed(Period.MORNING)
            assertEquals(RowStatus.SKIPPED, vm.statusOf(Period.MORNING, Sunscreen.id))
            assertEquals(RowStatus.USED, vm.statusOf(Period.MORNING, FaceWash.id))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `skip and undo skip change only today and only that routine`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.setSkipped(Period.EVENING, FaceWash.id, true)
            assertEquals(RowStatus.SKIPPED, vm.statusOf(Period.EVENING, FaceWash.id))
            assertEquals(RowStatus.PENDING, vm.statusOf(Period.MORNING, FaceWash.id))
            vm.toggle(Period.EVENING, FaceWash.id)
            assertEquals(RowStatus.USED, vm.statusOf(Period.EVENING, FaceWash.id))
            vm.setSkipped(Period.EVENING, FaceWash.id, true)
            vm.setSkipped(Period.EVENING, FaceWash.id, false)
            assertEquals(RowStatus.PENDING, vm.statusOf(Period.EVENING, FaceWash.id), "undo returns the row to pending")
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(FaceWash.days, repo.currentProducts.first { it.id == FaceWash.id }.days)
    }

    @Test
    fun `symptoms only count with Changes, and Normal clears them`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.toggleSymptom(Period.EVENING, Symptom.DRYNESS)
            assertTrue(repo.checkIns.isEmpty())
            vm.chooseFeel(Period.EVENING, Feel.CHANGES)
            vm.toggleSymptom(Period.EVENING, Symptom.DRYNESS)
            assertEquals(setOf(Symptom.DRYNESS), repo.checkIns.single().symptoms)
            vm.chooseFeel(Period.EVENING, Feel.NORMAL)
            assertEquals(Feel.NORMAL, repo.checkIns.single().feel)
            assertTrue(repo.checkIns.single().symptoms.isEmpty())
            vm.chooseFeel(Period.EVENING, Feel.NORMAL)
            assertTrue(repo.checkIns.isEmpty(), "tapping the answer again clears it")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `morning and evening keep separate check-ins and notes side by side`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.chooseFeel(Period.EVENING, Feel.CHANGES)
            vm.noteText(Period.EVENING).setTextAndPlaceCursorAtEnd("Cheeks dry")
            vm.onNoteEdited(Period.EVENING)
            vm.chooseFeel(Period.MORNING, Feel.NORMAL)
            vm.noteText(Period.MORNING).setTextAndPlaceCursorAtEnd("Fine")
            vm.onNoteEdited(Period.MORNING)
            advanceTimeBy(700)
            cancelAndIgnoreRemainingEvents()
        }
        val evening = repo.checkIns.single { it.period == Period.EVENING }
        assertEquals(Feel.CHANGES, evening.feel)
        assertEquals("Cheeks dry", evening.note)
        val morning = repo.checkIns.single { it.period == Period.MORNING }
        assertEquals(Feel.NORMAL, morning.feel)
        assertEquals("Fine", morning.note)
    }

    @Test
    fun `a saved note fills its own field once`() = runTest {
        repo.saveCheckIn(CheckIn(Today, Period.EVENING, Feel.CHANGES, emptySet(), "Dry"))
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertEquals("Dry", vm.noteText(Period.EVENING).text.toString())
            assertEquals("", vm.noteText(Period.MORNING).text.toString())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `the note saves after typing pauses`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.noteText(Period.MORNING).setTextAndPlaceCursorAtEnd("Started a new moisturizer")
            vm.onNoteEdited(Period.MORNING)
            advanceTimeBy(300)
            assertTrue(repo.checkIns.isEmpty())
            advanceTimeBy(400)
            assertEquals("Started a new moisturizer", repo.checkIns.single().note)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `flushing saves a pending note now`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.noteText(Period.EVENING).setTextAndPlaceCursorAtEnd("Tingly")
            vm.onNoteEdited(Period.EVENING)
            vm.flushNote()
            runCurrent()
            assertEquals("Tingly", repo.checkIns.single().note)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // Week overview and day sheet.

    @Test
    fun `the week moves back and forward inside its limits, and Today jumps back`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertEquals("This week", vm.uiState.value.week!!.title)
            vm.nextWeek()
            assertEquals("21–27 Dec", vm.uiState.value.week!!.title)
            vm.nextWeek()
            assertEquals("21–27 Dec", vm.uiState.value.week!!.title, "no further than next week")
            vm.previousWeek()
            vm.previousWeek()
            assertEquals("7–13 Dec", vm.uiState.value.week!!.title)
            repeat(10) { vm.previousWeek() }
            assertEquals("16–22 Nov", vm.uiState.value.week!!.title, "not before the first product")
            vm.thisWeek()
            assertEquals("This week", vm.uiState.value.week!!.title)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `browsing another week leaves the checklists on today`() = runTest {
        repo.putLog(UsageLog(Today, Period.MORNING, FaceWash.id, UsageStatus.USED))
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.previousWeek()
            assertEquals(RowStatus.USED, vm.statusOf(Period.MORNING, FaceWash.id))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a past week reads its own logs`() = runTest {
        repo.putLog(UsageLog(Today.minusDays(9), Period.EVENING, FaceWash.id, UsageStatus.USED))
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.previousWeek()
            val row = vm.uiState.value.schedule.first { it.id == FaceWash.id && it.period == Period.EVENING }
            assertEquals(me.chinmaysingh.pewceps.feature.skincare.ui.today.WeekMark.USED, row.marks[0], "Mon 7 Dec")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `opening a day shows its sheet with live data, closing hides it`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertNull(vm.uiState.value.dayDetail)
            vm.openDay(Today)
            assertEquals("Wed 16 Dec", vm.uiState.value.dayDetail!!.title)
            vm.toggle(Period.EVENING, FaceWash.id)
            assertEquals("Used", vm.uiState.value.dayDetail!!.sections[1].rows.first().status)
            vm.closeDay()
            assertNull(vm.uiState.value.dayDetail)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a future day opens as the plan`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            vm.nextWeek()
            vm.openDay(Today.plusDays(7))
            val detail = vm.uiState.value.dayDetail
            assertNotNull(detail)
            assertEquals("Planned routines. Nothing logged yet", detail.subtitle)
            cancelAndIgnoreRemainingEvents()
        }
    }

    // Midnight.

    @Test
    fun `after midnight the screen moves to the new day, back to this week, and logs go there`() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-16T21:00:00Z")) // Wed evening
        val vm = TodayViewModel(repo, photos, clock, SavedStateHandle(), mainRule.dispatcher)
        vm.uiState.test {
            skipItems(1)
            assertTrue(vm.uiState.value.section(Period.EVENING)!!.rows.any { it.id == Retinol.id }, "retinol is planned on Wednesday")
            vm.previousWeek()
            vm.openDay(Today)
            clock.now = Instant.parse("2026-12-17T00:30:00Z") // Thursday
            vm.refreshDate()
            runCurrent()
            assertEquals("Thu 17 Dec", vm.uiState.value.dateLabel)
            assertEquals("This week", vm.uiState.value.week!!.title)
            assertNull(vm.uiState.value.dayDetail)
            assertTrue(vm.uiState.value.section(Period.EVENING)!!.rows.none { it.id == Retinol.id }, "retinol is not planned on Thursday")
            vm.toggle(Period.EVENING, FaceWash.id)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(Today.plusDays(1), repo.logs.single().date)
    }

    @Test
    fun `refreshing on the same day changes nothing`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            val before = vm.uiState.value
            vm.refreshDate()
            runCurrent()
            assertEquals(before, vm.uiState.value)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a failed write is reported`() = runTest {
        val vm = viewModel()
        repo.failure = IllegalStateException("disk full")
        vm.events.test {
            vm.uiState.test {
                skipItems(1)
                vm.markAllUsed(Period.EVENING)
                cancelAndIgnoreRemainingEvents()
            }
            assertEquals(TodayEvent.WriteFailed, awaitItem())
        }
    }

    // Skin check-in card.

    @Test
    fun `the card shows the latest photo of each face pose today, an empty slot for the rest`() = runTest {
        photos.photo(Pose.FACE_FRONT, Today, id = "old-front")
        val newFront = photos.photo(Pose.FACE_FRONT, Today, id = "new-front")
        photos.photo(Pose.FACE_LEFT, Today.minusDays(1), id = "yesterday-left")
        photos.photo(Pose.FRONT, Today, id = "body-front")
        viewModel().uiState.test {
            val skin = expectMostRecentItem().skin
            assertEquals(listOf(Pose.FACE_FRONT, Pose.FACE_LEFT, Pose.FACE_RIGHT), skin.slots.map { it.pose })
            assertEquals(listOf("Front", "Left", "Right"), skin.slots.map { it.label })
            assertEquals(listOf(newFront, null, null), skin.slots.map { it.photo })
            assertEquals(CheckInCount(done = 1, required = 3), skin.photos)
        }
    }

    @Test
    fun `a photo added while the screen is open fills its slot`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertNull(vm.uiState.value.skin.slots[2].photo)
            val right = photos.photo(Pose.FACE_RIGHT, Today)
            cancelAndIgnoreRemainingEvents()
            assertEquals(right, vm.uiState.value.skin.slots[2].photo)
        }
    }

    @Test
    fun `the card starts on Morning before 15 00 and on Evening from 15 00`() = runTest {
        val morning = MutableClock(Instant.parse("2026-12-16T14:59:00Z"))
        viewModel(morning).uiState.test { assertEquals(Period.MORNING, expectMostRecentItem().skin.period) }
        val afternoon = MutableClock(Instant.parse("2026-12-16T15:00:00Z"))
        viewModel(afternoon).uiState.test { assertEquals(Period.EVENING, expectMostRecentItem().skin.period) }
    }

    @Test
    fun `choosing a routine on the card sticks, and a feel answer saves to that routine`() = runTest {
        val vm = viewModel(MorningClock)
        vm.uiState.test {
            skipItems(1)
            assertEquals(Period.MORNING, vm.uiState.value.skin.period)
            vm.selectSkinPeriod(Period.EVENING)
            vm.chooseFeel(Period.EVENING, Feel.NORMAL)
            cancelAndIgnoreRemainingEvents()
        }
        assertEquals(Period.EVENING, vm.uiState.value.skin.period)
        assertEquals(setOf(Period.EVENING), vm.uiState.value.skin.answered)
        assertEquals(Feel.NORMAL, repo.checkIns.single { it.period == Period.EVENING }.feel)
    }

    @Test
    fun `status reads not recorded, partly recorded, then recorded as parts come in`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertEquals(SkinStatus.NOT_RECORDED, vm.uiState.value.skin.status)
            photos.photo(Pose.FACE_FRONT, Today)
            assertEquals(SkinStatus.PARTLY, vm.uiState.value.skin.status)
            photos.photo(Pose.FACE_LEFT, Today)
            photos.photo(Pose.FACE_RIGHT, Today)
            assertEquals(SkinStatus.PARTLY, vm.uiState.value.skin.status, "feel is still missing")
            vm.chooseFeel(Period.EVENING, Feel.NORMAL)
            assertEquals(SkinStatus.RECORDED, vm.uiState.value.skin.status)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `the setting decides which poses and whether feel the status needs`() = runTest {
        repo.saveCheckInSettings(CheckInSettings(poses = setOf(Pose.FACE_FRONT), feelRequired = false))
        val vm = viewModel()
        vm.uiState.test {
            skipItems(1)
            assertEquals(listOf(true, false, false), vm.uiState.value.skin.slots.map { it.required })
            assertEquals(CheckInCount(0, 1), vm.uiState.value.skin.photos)
            photos.photo(Pose.FACE_FRONT, Today)
            assertEquals(SkinStatus.RECORDED, vm.uiState.value.skin.status)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `after midnight the card forgets the chosen routine and reads the new day's photos`() = runTest {
        val clock = MutableClock(Instant.parse("2026-12-16T08:00:00Z"))
        val vm = viewModel(clock)
        photos.photo(Pose.FACE_FRONT, Today)
        vm.uiState.test {
            skipItems(1)
            vm.selectSkinPeriod(Period.EVENING)
            clock.now = Instant.parse("2026-12-17T08:00:00Z")
            vm.refreshDate()
            runCurrent()
            val skin = vm.uiState.value.skin
            assertEquals(Period.MORNING, skin.period)
            assertNull(skin.slots[0].photo, "yesterday's photo does not fill today's slot")
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `the day sheet reads the skin photos of its own date`() = runTest {
        photos.photo(Pose.FACE_FRONT, Today.minusDays(2), id = "a")
        photos.photo(Pose.FACE_LEFT, Today, id = "b")
        viewModel().skinPhotosOn(Today.minusDays(2)).test {
            assertEquals(listOf("a"), awaitItem().map { it.id })
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a failed read shows the failed state, and retry reads again`() = runTest {
        var broken = true
        val flaky = object : me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository by repo {
            override val products = kotlinx.coroutines.flow.flow<List<me.chinmaysingh.pewceps.feature.skincare.data.Product>> {
                if (broken) throw java.io.IOException("disk")
                emitAll(repo.products)
            }
        }
        val vm = TodayViewModel(flaky, photos, EveningClock, SavedStateHandle(), mainRule.dispatcher)
        vm.uiState.test {
            val failed = expectMostRecentItem()
            assertTrue(failed.loaded && failed.failed)
            broken = false
            vm.retry()
            val ok = expectMostRecentItem()
            assertTrue(ok.loaded && !ok.failed)
            assertEquals(SampleProducts.size, ok.products.size)
            cancelAndIgnoreRemainingEvents()
        }
    }
}
