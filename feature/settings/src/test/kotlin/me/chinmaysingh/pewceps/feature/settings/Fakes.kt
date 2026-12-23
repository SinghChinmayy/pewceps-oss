package me.chinmaysingh.pewceps.feature.settings

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** Saturday 12 Dec 2026. */
val TestClock: Clock = Clock.fixed(Instant.parse("2026-12-12T08:00:00Z"), ZoneOffset.UTC)

@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule : TestWatcher() {
    val dispatcher = UnconfinedTestDispatcher()

    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

class FakeProfileRepository(initial: Profile = Profile()) : ProfileRepository {
    private val state = MutableStateFlow(initial)
    override val profile: Flow<Profile> = state

    val current: Profile get() = state.value

    /** Number of calls to [update], including failed ones. */
    var updates = 0
        private set

    /** When set, [update] throws it. */
    var failure: Throwable? = null

    override suspend fun update(transform: (Profile) -> Profile) {
        updates++
        failure?.let { throw it }
        state.update(transform)
    }
}
