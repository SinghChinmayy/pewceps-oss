package me.chinmaysingh.pewceps.feature.skincare.ui.settings

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderKinds
import me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository
import me.chinmaysingh.pewceps.core.photos.Pose
import me.chinmaysingh.pewceps.feature.skincare.data.CheckInSettings
import me.chinmaysingh.pewceps.feature.skincare.data.SkincareRepository
import java.time.DayOfWeek
import java.time.LocalTime
import javax.inject.Inject

@Immutable
data class CheckInSettingsUiState(
    val loaded: Boolean = false,
    val settings: CheckInSettings = CheckInSettings.Default,
    val reminder: ReminderConfig = ReminderConfig.Default,
    val permissionDenied: Boolean = false,
)

sealed interface CheckInSettingsEvent {
    data object WriteFailed : CheckInSettingsEvent
}

/** "Skin check-in needs": which face poses count, whether feel is needed, and the weekly reminder. */
@HiltViewModel
class CheckInSettingsViewModel @Inject constructor(
    private val repository: SkincareRepository,
    private val reminders: ReminderRepository,
) : ViewModel() {
    private val permissionDenied = MutableStateFlow(false)

    val uiState: StateFlow<CheckInSettingsUiState> = combine(
        repository.checkInSettings,
        reminders.observe(ReminderKinds.SKINCARE_CHECKIN),
        permissionDenied,
    ) { settings, reminder, denied ->
        CheckInSettingsUiState(
            loaded = true,
            settings = settings,
            reminder = reminder,
            permissionDenied = denied,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CheckInSettingsUiState())

    private val eventChannel = Channel<CheckInSettingsEvent>(Channel.BUFFERED)
    val events: Flow<CheckInSettingsEvent> = eventChannel.receiveAsFlow()

    /** Adds [pose] to the required poses, or takes it out. Only face poses count. */
    fun togglePose(pose: Pose) = update { it.copy(poses = if (pose in it.poses) it.poses - pose else it.poses + pose) }

    fun setFeelRequired(required: Boolean) = update { it.copy(feelRequired = required) }

    fun setReminderEnabled(enabled: Boolean) {
        permissionDenied.value = false
        updateReminder { it.copy(enabled = enabled) }
    }

    fun onReminderPermissionDenied() {
        permissionDenied.value = true
        updateReminder { it.copy(enabled = false) }
    }

    fun toggleReminderDay(day: DayOfWeek) {
        updateReminder { current ->
            val days = if (day in current.days) current.days - day else current.days + day
            if (days.isEmpty()) current else current.copy(days = days)
        }
    }

    fun setReminderTime(time: LocalTime) = updateReminder { it.copy(time = time) }

    private fun update(change: (CheckInSettings) -> CheckInSettings) {
        viewModelScope.launch {
            try {
                // Read what is saved now, so two quick taps never undo each other.
                repository.saveCheckInSettings(change(repository.checkInSettings.first()))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                eventChannel.send(CheckInSettingsEvent.WriteFailed)
            }
        }
    }

    private fun updateReminder(change: (ReminderConfig) -> ReminderConfig) {
        val next = change(uiState.value.reminder)
        if (next == uiState.value.reminder) return
        viewModelScope.launch {
            try {
                reminders.save(ReminderKinds.SKINCARE_CHECKIN, next)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                eventChannel.send(CheckInSettingsEvent.WriteFailed)
            }
        }
    }
}
