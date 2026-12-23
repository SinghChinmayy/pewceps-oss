package me.chinmaysingh.pewceps.feature.body.ui.log

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.MeasurementRepository
import me.chinmaysingh.pewceps.feature.body.data.SaveResult
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.format.MeasurementFormat
import me.chinmaysingh.pewceps.feature.body.ui.format.SiteGroup
import me.chinmaysingh.pewceps.feature.body.ui.format.bodyRowsByGroup
import me.chinmaysingh.pewceps.feature.body.ui.format.sideName
import java.time.Clock
import java.time.LocalDate
import javax.inject.Inject

/** One input (a single site, or one side of a pair). */
@Immutable
data class LogSideModel(
    val site: Site,
    /** "L" or "R" on a pair row; null on a single row. */
    val letter: String?,
    /** "Left" or "Right" for stacked pairs; null on a single row. */
    val sideName: String?,
    /** Last earlier value as a bare number, shown grey when the input is blank. */
    val hint: String?,
    /** True when the day already has an entry for this site. */
    val hasSaved: Boolean,
    /** "Weight, kilograms" / "Biceps, left, centimetres". */
    val description: String,
    /** "Last value 80.2 kilograms, 3 Dec" when a hint exists. */
    val stateDescription: String?,
)

@Immutable
data class LogRowModel(
    val key: String,
    /** "Weight", "Biceps". */
    val name: String,
    /** "kg", "lb", "%", "cm" or "in": shown once, after the name. */
    val unit: String,
    val sides: List<LogSideModel>,
) {
    /** "Weight (kg)", "Biceps (cm)". */
    val label: String get() = "$name ($unit)"
}

@Immutable
data class LogGroupModel(
    val group: SiteGroup,
    val title: String,
    /** "How to measure: torso". */
    val helpDescription: String,
    val rows: List<LogRowModel>,
)

@Immutable
data class LogUiState(
    /** True until the day's saved values and hints have loaded; the rows stay hidden. */
    val loading: Boolean,
    val date: LocalDate,
    val dateLabel: String,
    val isToday: Boolean,
    /** "Nothing saved for this day", "1 value saved for this day. Saving adds a new entry." */
    val status: String,
    val groups: List<LogGroupModel>,
)

sealed interface LogEvent {
    /** The save succeeded; [count] values were written. */
    data class Saved(val count: Int) : LogEvent

    /** Move focus to the first input that has an error. */
    data class FocusSite(val site: Site) : LogEvent

    /** Scroll to the Date row (an unexpected failure shows its message there). */
    data object ScrollToDate : LogEvent
}

@HiltViewModel
class LogSheetViewModel @Inject constructor(
    private val measurements: MeasurementRepository,
    private val profiles: ProfileRepository,
    private val clock: Clock,
) : ViewModel() {
    /** One text state per site, in site order. The inputs draw straight from these. */
    val fields: Map<Site, TextFieldState> = Site.entries.associateWith { TextFieldState() }

    private val state = MutableStateFlow(initialState(LocalDate.now(clock)))
    val uiState: StateFlow<LogUiState> = state.asStateFlow()

    private val eventChannel = Channel<LogEvent>(Channel.BUFFERED)
    val events: Flow<LogEvent> = eventChannel.receiveAsFlow()

    /** Today as of the moment the sheet opened. It does not move if midnight passes while the sheet is open. */
    var today: LocalDate = LocalDate.now(clock)
        private set

    private var date: LocalDate = today
    private var profile: Profile = Profile()
    private var loadJob: Job? = null

    // Snapshot state: the Save button and the error lines read these through derivedStateOf.
    /** What the sheet put into each input when the day loaded (bare numbers, blank for no value). */
    private var filled by mutableStateOf<Map<Site, String>>(emptyMap())
    private var errors by mutableStateOf<Map<Site, FieldError>>(emptyMap())
    private var saving by mutableStateOf(false)
    private var failedDraft by mutableStateOf<String?>(null)

    /** True when saving would write something and no write is running. Snapshot-state read. */
    val canSave: Boolean get() = !saving && Site.entries.any(::isDirty)

    /** True when a save failed with an unexpected error and nothing was edited since. */
    val saveFailed: Boolean get() = failedDraft != null && failedDraft == draftSignature()

    /** Resets the draft to an empty form for today and loads that day. */
    fun open() {
        today = LocalDate.now(clock)
        date = today
        fields.values.forEach { it.clearText() }
        filled = emptyMap()
        errors = emptyMap()
        failedDraft = null
        saving = false
        state.value = initialState(today)
        load()
    }

    /** Reloads for [date] (today or earlier); typed and cleared inputs keep their text. */
    fun setDate(date: LocalDate) {
        if (date.isAfter(today)) return
        this.date = date
        failedDraft = null
        errors = emptyMap()
        state.update { it.copy(date = date, dateLabel = MeasurementFormat.dateLabel(date, clock), isToday = date == today) }
        load()
    }

    fun resetDateToToday() = setDate(today)

    fun save() {
        if (saving) return
        val dirty = Site.entries.filter(::isDirty)
        if (dirty.isEmpty()) return

        val parsed = mutableMapOf<Site, Double>()
        val notNumbers = mutableMapOf<Site, FieldError>()
        for (site in dirty) {
            val text = textOf(site)
            val number = MeasurementFormat.parse(text)
            if (number == null) notNumbers[site] = FieldError(withSide(site, "Enter a number"), text) else parsed[site] = number
        }
        if (notNumbers.isNotEmpty()) {
            errors = notNumbers
            eventChannel.trySend(LogEvent.FocusSite(notNumbers.keys.first()))
            return
        }

        val valuesSi = parsed.mapValues { (site, value) -> MeasurementFormat.toSi(site, value, profile) }
        val saveDate = date
        val saveProfile = profile
        errors = emptyMap()
        failedDraft = null
        saving = true
        viewModelScope.launch {
            try {
                when (val result = measurements.save(saveDate, valuesSi)) {
                    SaveResult.Ok -> eventChannel.send(LogEvent.Saved(valuesSi.size))
                    is SaveResult.Invalid -> {
                        errors = result.sites.associateWith { site ->
                            val range = MeasurementFormat.rangeText(site, saveProfile)
                            FieldError(withSide(site, "Enter $range"), textOf(site))
                        }
                        Site.entries.firstOrNull { it in result.sites }?.let { eventChannel.send(LogEvent.FocusSite(it)) }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failedDraft = draftSignature()
                eventChannel.send(LogEvent.ScrollToDate)
            } finally {
                saving = false
            }
        }
    }

    /** True when any input differs from what the sheet filled in (typed or cleared). */
    fun hasUnsavedInput(): Boolean = Site.entries.any { textOf(it) != filled[it].orEmpty() }

    /** The error to show under [site]'s row, or null. It disappears when the input text changes. */
    fun errorFor(site: Site): String? = errors[site]?.takeIf { it.text == textOf(site) }?.message

    /** Puts every input back to what the sheet filled in (after Discard). */
    fun discard() {
        Site.entries.forEach { fields.getValue(it).setTextAndPlaceCursorAtEnd(filled[it].orEmpty()) }
        errors = emptyMap()
        failedDraft = null
    }

    private fun load() {
        loadJob?.cancel()
        val loadDate = date
        loadJob = viewModelScope.launch {
            val loadedProfile = profiles.profile.first()
            val day = measurements.observeDay(loadDate).first()
            val before = measurements.lastBefore(loadDate)
            apply(loadDate, loadedProfile, day, before)
        }
    }

    private fun apply(loadDate: LocalDate, loadedProfile: Profile, day: Map<Site, Measurement>, before: Map<Site, Measurement>) {
        // Inputs always start blank: a save adds a new entry and never edits the day's earlier ones.
        profile = loadedProfile
        state.update {
            it.copy(
                loading = false,
                date = loadDate,
                dateLabel = MeasurementFormat.dateLabel(loadDate, clock),
                isToday = loadDate == today,
                status = statusText(day.size),
                groups = buildGroups(loadedProfile, day, before),
            )
        }
    }

    private fun buildGroups(profile: Profile, day: Map<Site, Measurement>, before: Map<Site, Measurement>): List<LogGroupModel> =
        SiteGroup.entries.map { group ->
            LogGroupModel(
                group = group,
                title = group.title,
                helpDescription = "How to measure: ${group.spokenName}",
                rows = bodyRowsByGroup.getValue(group).map { row ->
                    LogRowModel(
                        key = row.key,
                        name = row.name,
                        unit = MeasurementFormat.unitLabel(row.sites.first(), profile),
                        sides = row.sites.map { site ->
                            val last = before[site]
                            val spokenUnit = MeasurementFormat.spokenUnit(site, profile)
                            val hint = last?.let { MeasurementFormat.inputText(site, it.valueSi, profile) }
                            LogSideModel(
                                site = site,
                                letter = site.sideName?.take(1),
                                sideName = site.sideName,
                                hint = hint,
                                hasSaved = site in day,
                                description = site.sideName
                                    ?.let { "${row.name}, ${it.lowercase()}, $spokenUnit" }
                                    ?: "${row.name}, $spokenUnit",
                                stateDescription = last?.let {
                                    "Last value $hint $spokenUnit, ${MeasurementFormat.shortDate(it.date, clock)}"
                                },
                            )
                        },
                    )
                },
            )
        }

    private fun textOf(site: Site): String = fields.getValue(site).text.toString().trim()

    /** Blank, or the same number as the filled text: nothing to write. */
    private fun isDirty(site: Site): Boolean {
        val text = textOf(site)
        if (text.isEmpty()) return false
        val original = filled[site].orEmpty()
        if (text == original) return false
        val typed = MeasurementFormat.parse(text)
        val before = MeasurementFormat.parse(original)
        return typed == null || before == null || typed != before
    }

    private fun draftSignature(): String = Site.entries.joinToString("|") { fields.getValue(it).text.toString() }

    private fun withSide(site: Site, message: String): String = site.sideName?.let { "$it: $message" } ?: message

    private data class FieldError(val message: String, val text: String)

    private companion object {
        fun initialState(date: LocalDate) = LogUiState(
            loading = true,
            date = date,
            dateLabel = "Today",
            isToday = true,
            status = statusText(0),
            groups = emptyList(),
        )

        fun statusText(saved: Int): String = when (saved) {
            0 -> "Nothing saved for this day"
            1 -> "1 value saved for this day. Saving adds a new entry."
            else -> "$saved values saved for this day. Saving adds new entries."
        }
    }
}
