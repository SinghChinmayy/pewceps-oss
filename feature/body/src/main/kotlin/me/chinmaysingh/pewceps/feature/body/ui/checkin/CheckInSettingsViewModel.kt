package me.chinmaysingh.pewceps.feature.body.ui.checkin

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.common.reminder.ReminderConfig
import me.chinmaysingh.pewceps.core.common.reminder.ReminderRepository
import me.chinmaysingh.pewceps.feature.body.data.CheckInSettingsRepository
import me.chinmaysingh.pewceps.feature.body.data.DefaultCheckInSites
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.reminder.ReminderKind
import java.time.DayOfWeek
import java.time.LocalTime
import javax.inject.Inject

/**
 * Ticks and reminder changes save at once, so there is no Save button. The last ticked site cannot be cleared.
 * A reminder is daily (all seven days) or weekly (one day), at one time.
 */
@HiltViewModel
class CheckInSettingsViewModel @Inject constructor(
    private val repository: CheckInSettingsRepository,
    private val reminderRepository: ReminderRepository,
) : ViewModel() {
    val selected: StateFlow<Set<Site>> = repository.observeRequiredSites()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DefaultCheckInSites)

    val reminders: StateFlow<Map<ReminderKind, ReminderConfig>> =
        combine(ReminderKind.entries.map { kind -> reminderRepository.observe(kind.key) }) { configs ->
            ReminderKind.entries.zip(configs.toList()).toMap()
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ReminderKind.entries.associateWith { it.default })

    fun toggle(site: Site) {
        val current = selected.value
        val next = if (site in current) current - site else current + site
        if (next.isEmpty()) return
        viewModelScope.launch { repository.setRequiredSites(next) }
    }

    fun setReminderEnabled(kind: ReminderKind, enabled: Boolean) = update(kind) { it.copy(enabled = enabled) }

    fun setReminderDaily(kind: ReminderKind, daily: Boolean) = update(kind) { config ->
        when {
            daily == config.isDaily -> config
            daily -> config.copy(days = DayOfWeek.entries.toSet())
            else -> config.copy(days = setOf(kind.default.days.singleOrNull() ?: DayOfWeek.SUNDAY))
        }
    }

    fun setReminderDay(kind: ReminderKind, day: DayOfWeek) = update(kind) { it.copy(days = setOf(day)) }

    fun setReminderTime(kind: ReminderKind, time: LocalTime) = update(kind) { it.copy(time = time) }

    private fun update(kind: ReminderKind, change: (ReminderConfig) -> ReminderConfig) {
        viewModelScope.launch {
            reminderRepository.save(kind.key, change(reminderRepository.get(kind.key)))
        }
    }
}
