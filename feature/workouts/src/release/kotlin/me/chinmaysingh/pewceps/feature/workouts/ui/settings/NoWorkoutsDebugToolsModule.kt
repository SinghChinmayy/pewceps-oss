package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/** Release builds: no developer tools, so the Developer section never shows. */
class NoWorkoutsDebugTools @Inject constructor() : WorkoutsDebugTools {
    override val available: Boolean = false

    override suspend fun addSampleWorkouts(): Int = 0
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutsDebugToolsModule {
    @Binds
    abstract fun bindDebugTools(impl: NoWorkoutsDebugTools): WorkoutsDebugTools
}
