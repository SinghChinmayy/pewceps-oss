package me.chinmaysingh.pewceps.core.common.reminder

import java.time.DayOfWeek
import java.time.LocalTime

/** Fires on each of [days] at [time] (device time zone) while [enabled]. All seven days is a daily reminder. */
data class ReminderConfig(
    val days: Set<DayOfWeek>,
    val time: LocalTime,
    val enabled: Boolean,
) {
    val isDaily: Boolean get() = days.size == DayOfWeek.entries.size

    companion object {
        /** Off by default; Sunday 09:00 once turned on. */
        val Default = ReminderConfig(
            days = setOf(DayOfWeek.SUNDAY),
            time = LocalTime.of(9, 0),
            enabled = false,
        )
    }
}

/** Notification copy for one reminder kind. */
data class ReminderCopy(val title: String, val text: String)

/** Well-known reminder kind ids. Body uses `"weight"` and `"measurements"` to preserve saved preferences. */
object ReminderKinds {
    const val BODY_WEIGHT = "weight"
    const val BODY_MEASUREMENTS = "measurements"
    const val BODY_PHOTOS = "body_photos"
    const val SKINCARE_CHECKIN = "skincare_checkin"
}
