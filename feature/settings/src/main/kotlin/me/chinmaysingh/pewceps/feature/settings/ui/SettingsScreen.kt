package me.chinmaysingh.pewceps.feature.settings.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.core.ui.component.AppIconBadge
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private val ContentMaxWidth = 600.dp

/** Units and profile (design spec section 4). Every control saves as it changes: there is no Save button. */
@Composable
fun SettingsScreen(
    modifier: Modifier = Modifier,
    showBack: Boolean = true,
    onBack: () -> Unit = {},
    onImportBmt: (() -> Unit)? = null,
    onImportFitNotes: (() -> Unit)? = null,
    onOpenHealthConnect: (() -> Unit)? = null,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val focusManager = LocalFocusManager.current
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                SettingsEvent.WriteFailed -> {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Couldn't save. Try again.")
                }
            }
        }
    }
    // Typing is reported to the view model, which writes a valid value at once.
    LaunchedEffect(viewModel) {
        snapshotFlow { viewModel.heightText.text.toString() }.collect { viewModel.onHeightEdited() }
    }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            SettingsAppBar(showBack, onBack)
            if (state.loaded) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxSize()
                            .imePadding()
                            .verticalScroll(rememberScrollState())
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp),
                    ) {
                        UnitsSection(state, viewModel)
                        ProfileSection(
                            state = state,
                            viewModel = viewModel,
                            onPickDate = { showDatePicker = true },
                            onDone = {
                                viewModel.commitHeight()
                                focusManager.clearFocus()
                            },
                        )
                        if (onImportBmt != null || onImportFitNotes != null || onOpenHealthConnect != null) {
                            DataSection(
                                onImportBmt = onImportBmt,
                                onImportFitNotes = onImportFitNotes,
                                onOpenHealthConnect = onOpenHealthConnect,
                            )
                        }
                        SyncSection()
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHost,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        )
    }

    if (showDatePicker) {
        BirthDatePicker(
            selected = state.birthDate,
            today = viewModel.today,
            onPick = { date ->
                showDatePicker = false
                viewModel.setBirthDate(date)
            },
            onCancel = { showDatePicker = false },
        )
    }
}

@Composable
private fun SettingsAppBar(showBack: Boolean, onBack: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = 56.dp)
            .padding(start = 4.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showBack) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) {
                Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        Text(
            text = "Settings",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(start = if (showBack) 4.dp else 12.dp).semantics { heading() },
        )
    }
}

@Composable
private fun UnitsSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    SectionHeader("Units")
    Caption("Switching units only changes how values are shown. Your data stays as it is.")
    SettingsCard {
        Label("Weight")
        Segmented(
            groupLabel = "Weight unit",
            options = listOf(
                Option("kg", "Kilograms", state.weightUnit == WeightUnit.KG) { viewModel.setWeightUnit(WeightUnit.KG) },
                Option("lb", "Pounds", state.weightUnit == WeightUnit.LB) { viewModel.setWeightUnit(WeightUnit.LB) },
            ),
        )
        Spacer(Modifier.height(16.dp))
        Label("Length")
        Segmented(
            groupLabel = "Length unit",
            options = listOf(
                Option("cm", "Centimetres", state.lengthUnit == LengthUnit.CM) { viewModel.setLengthUnit(LengthUnit.CM) },
                Option("in", "Inches", state.lengthUnit == LengthUnit.IN) { viewModel.setLengthUnit(LengthUnit.IN) },
            ),
        )
    }
}

@Composable
private fun ProfileSection(state: SettingsUiState, viewModel: SettingsViewModel, onPickDate: () -> Unit, onDone: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    SectionHeader("Profile")
    Caption("Used for body calculations. Stays on this phone.")
    SettingsCard {
        Label("Sex")
        Segmented(
            groupLabel = "Sex",
            options = listOf(
                Option("Male", "Male", state.sex == Sex.MALE) { viewModel.setSex(Sex.MALE) },
                Option("Female", "Female", state.sex == Sex.FEMALE) { viewModel.setSex(Sex.FEMALE) },
            ),
        )
        Spacer(Modifier.height(16.dp))
        Label("Date of birth")
        // Not an input: no focus border, a ripple on tap.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .semantics { contentDescription = state.birthDateDescription; role = Role.Button },
            shape = RoundedCornerShape(8.dp),
            color = colors.surfaceContainerHigh,
            onClick = onPickDate,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp).heightIn(min = 48.dp).clearAndSetSemantics { },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = state.birthDateLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (state.birthDate == null) colors.onSurfaceVariant else colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Icon(painterResource(PewcepsIcons.CalendarToday), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Label("Height")
        HeightField(state = state, viewModel = viewModel, onDone = onDone)
    }
}

@Composable
private fun DataSection(
    onImportBmt: (() -> Unit)?,
    onImportFitNotes: (() -> Unit)?,
    onOpenHealthConnect: (() -> Unit)?,
) {
    SectionHeader("Data")
    Caption("Bring in history from another app or Health Connect.")
    SettingsCard {
        if (onOpenHealthConnect != null) {
            HealthConnectRow(onClick = onOpenHealthConnect)
        }
        if (onOpenHealthConnect != null && (onImportBmt != null || onImportFitNotes != null)) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        if (onImportBmt != null) {
            DataImportRow(
                icon = PewcepsIcons.AppBmt,
                whiteBackdrop = true,
                title = "Import from BMT",
                subtitle = "Body Measurement Tracker CSV",
                onClick = onImportBmt,
            )
        }
        if (onImportBmt != null && onImportFitNotes != null) {
            HorizontalDivider(
                modifier = Modifier.padding(vertical = 8.dp),
                color = MaterialTheme.colorScheme.outlineVariant,
            )
        }
        if (onImportFitNotes != null) {
            DataImportRow(
                icon = PewcepsIcons.AppFitNotes,
                whiteBackdrop = false,
                title = "Import from FitNotes",
                subtitle = "FitNotes backup (.fitnotes)",
                onClick = onImportFitNotes,
            )
        }
    }
}

@Composable
private fun HealthConnectRow(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = "Health Connect", role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(PewcepsIcons.MonitorHeart),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = "Health Connect",
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
            )
            Text(
                text = "Permissions, historic fetch, background sync",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun DataImportRow(
    icon: Int,
    whiteBackdrop: Boolean,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClickLabel = title, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AppIconBadge(icon = icon, whiteBackdrop = whiteBackdrop)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.onSurface,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
        }
        Icon(
            painter = painterResource(PewcepsIcons.ChevronRight),
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun HeightField(state: SettingsUiState, viewModel: SettingsViewModel, onDone: () -> Unit) {
    val message = viewModel.heightError
    var wasFocused by remember { mutableStateOf(false) }
    OutlinedTextField(
        state = viewModel.heightText,
        modifier = Modifier
            .fillMaxWidth()
            .onFocusChanged { focus ->
                if (wasFocused && !focus.isFocused) viewModel.commitHeight()
                wasFocused = focus.isFocused
            }
            .semantics {
                contentDescription = state.heightDescription
                if (message != null) error(message)
            },
        textStyle = MaterialTheme.typography.bodyLarge,
        lineLimits = TextFieldLineLimits.SingleLine,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        onKeyboardAction = KeyboardActionHandler { onDone() },
        suffix = { Text(state.heightSuffix) },
        isError = message != null,
        supportingText = message?.let { text -> { Text(text) } },
        shape = RoundedCornerShape(8.dp),
    )
}

@Composable
internal fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
internal fun Caption(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
    )
}

@Composable
internal fun Label(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** A flat card: surface fill and a hairline border. No shadow. */
@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(16.dp)) { content() }
    }
}

private class Option(val label: String, val spoken: String, val selected: Boolean, val onSelect: () -> Unit)

/** `icon = {}` so a selected segment never adds a check mark and shifts widths (no layout shift). */
@Composable
private fun Segmented(groupLabel: String, options: List<Option>) {
    val colors = MaterialTheme.colorScheme
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().semantics { contentDescription = groupLabel }) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option.selected,
                onClick = option.onSelect,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = option.spoken },
                icon = {},
                colors = SegmentedButtonDefaults.colors(
                    activeContainerColor = colors.primaryContainer,
                    activeContentColor = colors.onPrimaryContainer,
                    activeBorderColor = colors.primaryContainer,
                    inactiveContainerColor = colors.surfaceContainerHigh,
                    inactiveContentColor = colors.onSurfaceVariant,
                    inactiveBorderColor = colors.outlineVariant,
                ),
                label = { Text(option.label) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthDatePicker(selected: LocalDate?, today: LocalDate, onPick: (LocalDate) -> Unit, onCancel: () -> Unit) {
    // The picker speaks UTC midnight milliseconds, so convert in UTC both ways or days are off by one.
    fun LocalDate.toPickerMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.toPickerDate() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = selected?.toPickerMillis(),
        yearRange = 1920..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis.toPickerDate().isBefore(today)

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            TextButton(onClick = { pickerState.selectedDateMillis?.let { onPick(it.toPickerDate()) } ?: onCancel() }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    ) {
        DatePicker(state = pickerState)
    }
}
