package me.chinmaysingh.pewceps.feature.settings.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.common.fromCm
import me.chinmaysingh.pewceps.core.common.toCm
import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.core.profile.ProfileRepository
import me.chinmaysingh.pewceps.core.profile.Sex
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import kotlin.math.ceil
import kotlin.math.floor

/** Everything the controls draw. The height text lives in [SettingsViewModel.heightText]. */
@Immutable
data class SettingsUiState(
    /** False until the profile's first emission; the screen shows only its app bar. */
    val loaded: Boolean,
    val weightUnit: WeightUnit,
    val lengthUnit: LengthUnit,
    val sex: Sex?,
    val birthDate: LocalDate?,
    /** "Not set" or "14 Mar 2003". */
    val birthDateLabel: String,
    /** "Date of birth, 14 Mar 2003. Double tap to change." */
    val birthDateDescription: String,
    /** "cm" or "in". */
    val heightSuffix: String,
    /** "Height, centimetres". */
    val heightDescription: String,
)

sealed interface SettingsEvent {
    /** A profile write failed; the controls stay on the saved state. */
    data object WriteFailed : SettingsEvent
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val profiles: ProfileRepository,
    clock: Clock,
) : ViewModel() {
    /** Date of birth must be before this day. */
    val today: LocalDate = LocalDate.now(clock)

    /** The height input. Valid values are written as they are typed; the text itself is never rewritten by that. */
    val heightText: TextFieldState = TextFieldState()

    private var error by mutableStateOf<HeightError?>(null)

    /** The error under Height. Set when the field loses focus or Done is pressed, cleared when the text changes. */
    val heightError: String? get() = error?.takeIf { it.text == heightText.text.toString().trim() }?.message

    private var renderedUnit: LengthUnit? = null
    private var renderedCm: Double? = null
    private var lastWrittenCm: Double? = null

    /** The text this view model put into the field itself; reporting it back is not typing. */
    private var renderedText: String? = null

    val uiState: StateFlow<SettingsUiState> = profiles.profile
        .onEach(::renderHeight)
        .map(::toUiState)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), toUiState(Profile(), loaded = false))

    private val eventChannel = Channel<SettingsEvent>(Channel.BUFFERED)
    val events: Flow<SettingsEvent> = eventChannel.receiveAsFlow()

    fun setWeightUnit(unit: WeightUnit) = write { it.copy(weightUnit = unit) }

    fun setLengthUnit(unit: LengthUnit) = write { it.copy(lengthUnit = unit) }

    fun setSex(sex: Sex) = write { it.copy(sex = sex) }

    /** Past dates only: today and later are ignored. */
    fun setBirthDate(date: LocalDate) {
        if (!date.isBefore(today)) return
        write { it.copy(birthDate = date) }
    }

    /** Call when the height text changed. A value that parses and is in range is written at once. */
    fun onHeightEdited() {
        val text = heightText.text.toString().trim()
        if (text == renderedText) return
        val typed = parse(text) ?: return
        viewModelScope.launch {
            val unit = profiles.profile.first().lengthUnit
            val cm = unit.toCm(typed)
            if (cm !in HEIGHT_CM) return@launch
            lastWrittenCm = cm
            writeNow { it.copy(heightCm = cm) }
        }
    }

    /** Call when the height field loses focus or Done is pressed: shows an error, or restores a cleared field. */
    fun commitHeight() {
        val text = heightText.text.toString().trim()
        viewModelScope.launch {
            val profile = profiles.profile.first()
            val typed = parse(text)
            when {
                text.isEmpty() -> {
                    error = null
                    render(profile.heightCm?.let { heightString(it, profile.lengthUnit) }.orEmpty())
                }
                typed == null -> error = HeightError("Enter a number", text)
                profile.lengthUnit.toCm(typed) !in HEIGHT_CM -> error = HeightError("Enter ${heightRange(profile.lengthUnit)}", text)
                else -> error = null
            }
        }
    }

    private fun write(transform: (Profile) -> Profile) {
        viewModelScope.launch { writeNow(transform) }
    }

    private suspend fun writeNow(transform: (Profile) -> Profile) {
        try {
            profiles.update(transform)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            eventChannel.send(SettingsEvent.WriteFailed)
        }
    }

    /** Puts the saved height into the field when the unit changes or the stored value changed from elsewhere. */
    private fun renderHeight(profile: Profile) {
        val unitChanged = renderedUnit != profile.lengthUnit
        val storedChanged = profile.heightCm != renderedCm && profile.heightCm != lastWrittenCm
        if (unitChanged || storedChanged) {
            render(profile.heightCm?.let { heightString(it, profile.lengthUnit) }.orEmpty())
            error = null
        }
        renderedUnit = profile.lengthUnit
        renderedCm = profile.heightCm
    }

    private fun render(text: String) {
        renderedText = text
        heightText.setTextAndPlaceCursorAtEnd(text)
    }

    private fun toUiState(profile: Profile) = toUiState(profile, loaded = true)

    private fun toUiState(profile: Profile, loaded: Boolean): SettingsUiState {
        val birth = profile.birthDate?.let { birthFormat.format(it) }
        val inches = profile.lengthUnit == LengthUnit.IN
        return SettingsUiState(
            loaded = loaded,
            weightUnit = profile.weightUnit,
            lengthUnit = profile.lengthUnit,
            sex = profile.sex,
            birthDate = profile.birthDate,
            birthDateLabel = birth ?: "Not set",
            birthDateDescription = if (birth != null) {
                "Date of birth, $birth. Double tap to change."
            } else {
                "Date of birth, not set. Double tap to set."
            },
            heightSuffix = if (inches) "in" else "cm",
            heightDescription = if (inches) "Height, inches" else "Height, centimetres",
        )
    }

    private data class HeightError(val message: String, val text: String)

    private companion object {
        val HEIGHT_CM = 100.0..250.0
        val numberPattern = Regex("""\d+[.,]?\d*|[.,]\d+""")
        val birthFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)

        /** The typed number: digits with at most one `.` or `,`; null on anything else. */
        fun parse(text: String): Double? =
            if (numberPattern.matches(text)) text.replace(',', '.').toDoubleOrNull() else null

        /** "178", "70.1": one decimal at most, trailing ".0" trimmed. */
        fun heightString(cm: Double, unit: LengthUnit): String =
            String.format(Locale.ROOT, "%.1f", unit.fromCm(cm)).removeSuffix(".0")

        /** "100–250 cm" or "39.4–98.4 in", rounded inward so the shown range is always accepted. */
        fun heightRange(unit: LengthUnit): String = when (unit) {
            LengthUnit.CM -> "100–250 cm"
            LengthUnit.IN -> {
                val low = ceil(unit.fromCm(HEIGHT_CM.start) * 10 - 1e-9) / 10
                val high = floor(unit.fromCm(HEIGHT_CM.endInclusive) * 10 + 1e-9) / 10
                String.format(Locale.ROOT, "%.1f–%.1f in", low, high)
            }
        }
    }
}
