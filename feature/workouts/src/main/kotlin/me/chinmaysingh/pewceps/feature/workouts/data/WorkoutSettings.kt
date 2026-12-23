package me.chinmaysingh.pewceps.feature.workouts.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import javax.inject.Inject

enum class RestAlert { SOUND_AND_VIBRATION, SOUND, VIBRATION, SILENT }

enum class PreviousValues { SAME_EXERCISE, SAME_ROUTINE }

/** What the Workout settings page stores. These are the values used when nothing was saved yet. */
data class WorkoutSettings(
    val defaultRestSeconds: Int = 90,
    val restAlert: RestAlert = RestAlert.SOUND_AND_VIBRATION,
    val firstDayOfWeek: DayOfWeek = DayOfWeek.MONDAY,
    val previousValues: PreviousValues = PreviousValues.SAME_EXERCISE,
    val startRestAfterSet: Boolean = true,
    val keepScreenAwake: Boolean = true,
    val countWarmUpSets: Boolean = false,
)

interface WorkoutSettingsRepository {
    /** The saved settings, or the defaults when none were saved. */
    val settings: Flow<WorkoutSettings>

    suspend fun update(transform: (WorkoutSettings) -> WorkoutSettings)
}

class RoomWorkoutSettingsRepository @Inject constructor(
    private val dao: WorkoutDao,
) : WorkoutSettingsRepository {
    override val settings: Flow<WorkoutSettings> = dao.observeSettings().map { it?.toModel() ?: WorkoutSettings() }

    override suspend fun update(transform: (WorkoutSettings) -> WorkoutSettings) = dao.updateSettings { current ->
        transform(current?.toModel() ?: WorkoutSettings()).toEntity()
    }
}

private inline fun <reified E : Enum<E>> String.toEnumOr(default: E): E = enumValues<E>().firstOrNull { it.name == this } ?: default

private fun WorkoutSettingsEntity.toModel(): WorkoutSettings {
    val defaults = WorkoutSettings()
    return WorkoutSettings(
        defaultRestSeconds = defaultRestSeconds,
        restAlert = restAlert.toEnumOr(defaults.restAlert),
        firstDayOfWeek = firstDayOfWeek.toEnumOr(defaults.firstDayOfWeek),
        previousValues = previousValues.toEnumOr(defaults.previousValues),
        startRestAfterSet = startRestAfterSet,
        keepScreenAwake = keepScreenAwake,
        countWarmUpSets = countWarmUpSets,
    )
}

private fun WorkoutSettings.toEntity() = WorkoutSettingsEntity(
    defaultRestSeconds = defaultRestSeconds,
    restAlert = restAlert.name,
    firstDayOfWeek = firstDayOfWeek.name,
    previousValues = previousValues.name,
    startRestAfterSet = startRestAfterSet,
    keepScreenAwake = keepScreenAwake,
    countWarmUpSets = countWarmUpSets,
)
