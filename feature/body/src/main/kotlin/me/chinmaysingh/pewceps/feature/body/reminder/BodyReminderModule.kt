package me.chinmaysingh.pewceps.feature.body.reminder

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.StringKey
import kotlinx.coroutines.flow.first
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderCopy
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds
import me.chinmaysingh.pewceps.core.common.reminder.ReminderSuppressor
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.Site
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

/** The reminders the body feature offers. [key] matches the shared reminder storage key. */
enum class ReminderKind(
    val key: String,
    val label: String,
    val title: String,
    val text: String,
    val default: ReminderConfig,
) {
    WEIGHT(
        key = ReminderKinds.BODY_WEIGHT,
        label = "Weight",
        title = "Log your weight",
        text = "Step on the scale and log it.",
        default = ReminderConfig(DayOfWeek.entries.toSet(), LocalTime.of(8, 0), enabled = false),
    ),
    MEASUREMENTS(
        key = ReminderKinds.BODY_MEASUREMENTS,
        label = "Body measurements",
        title = "Body measurements",
        text = "Time to measure your body and log it.",
        default = ReminderConfig(setOf(DayOfWeek.SUNDAY), LocalTime.of(9, 0), enabled = false),
    ),
}

/** True when today already has what [kind] asks for: a weight, or any body part other than weight. */
internal fun alreadyLogged(kind: ReminderKind, loggedToday: Set<Site>): Boolean = when (kind) {
    ReminderKind.WEIGHT -> Site.WEIGHT in loggedToday
    ReminderKind.MEASUREMENTS -> loggedToday.any { it != Site.WEIGHT }
}

@Module
@InstallIn(SingletonComponent::class)
object BodyReminderModule {
    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_WEIGHT)
    fun weightCopy(): ReminderCopy = ReminderCopy(ReminderKind.WEIGHT.title, ReminderKind.WEIGHT.text)

    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_MEASUREMENTS)
    fun measurementsCopy(): ReminderCopy =
        ReminderCopy(ReminderKind.MEASUREMENTS.title, ReminderKind.MEASUREMENTS.text)

    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_WEIGHT)
    fun weightDefault(): ReminderConfig = ReminderKind.WEIGHT.default

    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_MEASUREMENTS)
    fun measurementsDefault(): ReminderConfig = ReminderKind.MEASUREMENTS.default

    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_WEIGHT)
    fun weightSuppressor(measurements: MeasurementRepository): ReminderSuppressor = ReminderSuppressor {
        alreadyLogged(ReminderKind.WEIGHT, measurements.observeDay(LocalDate.now()).first().keys)
    }

    @Provides
    @IntoMap
    @StringKey(ReminderKinds.BODY_MEASUREMENTS)
    fun measurementsSuppressor(measurements: MeasurementRepository): ReminderSuppressor = ReminderSuppressor {
        alreadyLogged(ReminderKind.MEASUREMENTS, measurements.observeDay(LocalDate.now()).first().keys)
    }
}
