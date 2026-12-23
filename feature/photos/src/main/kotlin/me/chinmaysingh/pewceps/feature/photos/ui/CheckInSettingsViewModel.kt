package me.chinmaysingh.pewceps.feature.photos.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds
import me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository
import me.chinmaysingh.pewceps.core.photos.CheckInSettings
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.core.photos.PoseGroup
import java.time.DayOfWeek
import java.time.LocalTime
import javax.inject.Inject

/**
 * [selected] is null until the saved pose setting is read. [reminder] starts null until the
 * reminder config is read. [permissionDenied] shows a hint after notifications were refused.
 * [saveFailed] stays until the next change succeeds.
 */
data class CheckInSettingsState(
    val selected: Set<Pose>? = null,
    val saveFailed: Boolean = false,
    val reminder: ReminderConfig? = null,
    val permissionDenied: Boolean = false,
) {
    /** Poses the user can switch (every body pose). */
    val poses: List<Pose> get() = Pose.of(PoseGroup.BODY)

    /** The last chosen pose cannot be switched off: a check-in needs at least one. */
    fun isLocked(pose: Pose): Boolean = selected?.singleOrNull() == pose
}

@HiltViewModel
class CheckInSettingsViewModel @Inject constructor(
    private val settings: CheckInSettings,
    private val reminders: ReminderRepository,
) : ViewModel() {
    private val permissionDenied = MutableStateFlow(false)
    private val saveFailed = MutableStateFlow(false)

    val uiState: StateFlow<CheckInSettingsState> = combine(
        settings.observeBodyPoses(),
        reminders.observe(ReminderKinds.BODY_PHOTOS),
        permissionDenied,
        saveFailed,
    ) { poses, reminder, denied, failed ->
        CheckInSettingsState(
            selected = poses.toSet(),
            saveFailed = failed,
            reminder = reminder,
            permissionDenied = denied,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInSettingsState())

    /** Switches [pose] on or off and saves at once. Switching off the last chosen pose does nothing. */
    fun toggle(pose: Pose) {
        val current = uiState.value.selected ?: return
        if (pose.group != PoseGroup.BODY) return
        val next = if (pose in current) current - pose else current + pose
        if (next.isEmpty()) return
        viewModelScope.launch {
            try {
                settings.setBodyPoses(next)
                saveFailed.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed.value = true
            }
        }
    }

    /** Turns the photo reminder on or off. The screen asks for notification permission before passing true. */
    fun setReminderEnabled(enabled: Boolean) {
        permissionDenied.value = false
        updateReminder { it.copy(enabled = enabled) }
    }

    /** The user refused notifications: keep the reminder off and show a hint. */
    fun onReminderPermissionDenied() {
        permissionDenied.value = true
        updateReminder { it.copy(enabled = false) }
    }

    /** Adds or removes [day]. The last chosen day cannot be removed. */
    fun toggleReminderDay(day: DayOfWeek) {
        updateReminder { current ->
            val days = if (day in current.days) current.days - day else current.days + day
            if (days.isEmpty()) current else current.copy(days = days)
        }
    }

    fun setReminderTime(time: LocalTime) = updateReminder { it.copy(time = time) }

    private fun updateReminder(change: (ReminderConfig) -> ReminderConfig) {
        val current = uiState.value.reminder ?: return
        val next = change(current)
        if (next == current) return
        viewModelScope.launch {
            try {
                reminders.save(ReminderKinds.BODY_PHOTOS, next)
                saveFailed.value = false
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                saveFailed.value = true
            }
        }
    }
}
