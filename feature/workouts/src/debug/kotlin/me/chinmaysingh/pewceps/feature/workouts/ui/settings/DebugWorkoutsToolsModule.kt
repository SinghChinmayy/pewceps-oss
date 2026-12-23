package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import me.chinmaysingh.pewceps.feature.workouts.data.DebugWorkoutSeeder
import javax.inject.Inject

/** Debug builds: the Developer section of Workout settings can add sample workouts. */
class DebugWorkoutsTools @Inject constructor(private val seeder: DebugWorkoutSeeder) : WorkoutsDebugTools {
    override val available: Boolean = true

    override suspend fun addSampleWorkouts(): Int = seeder.seedIfEmpty()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class WorkoutsDebugToolsModule {
    @Binds
    abstract fun bindDebugTools(impl: DebugWorkoutsTools): WorkoutsDebugTools
}
