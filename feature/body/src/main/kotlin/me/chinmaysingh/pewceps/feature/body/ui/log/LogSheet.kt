package me.chinmaysingh.pewceps.feature.body.ui.log

import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.ui.common.SheetTopBar
import me.chinmaysingh.pewceps.feature.body.ui.format.SiteGroup
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private const val SHEET_SETTLE_MS = 300L

/**
 * The full-height log sheet (design spec section 2). The caller calls [LogSheetViewModel.open] before
 * showing it, so a rotation keeps the draft.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogSheet(
    viewModel: LogSheetViewModel,
    onDismiss: () -> Unit,
    onSaved: (count: Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val form = remember(viewModel) { LogForm(viewModel) }
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val canSave by remember { derivedStateOf { viewModel.canSave } }
    var askDiscard by rememberSaveable { mutableStateOf(false) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }
    var helpGroup by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()

    // Every way of closing the sheet goes through here: with typed input it asks first.
    val sheetState = rememberModalBottomSheetState(
        skipPartiallyExpanded = true,
        confirmValueChange = { target ->
            if (target == SheetValue.Hidden && viewModel.hasUnsavedInput()) {
                askDiscard = true
                false
            } else {
                true
            }
        },
    )

    fun closeSheet() {
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    // First focus: Weight, once the sheet has slid in and the day has loaded.
    LaunchedEffect(Unit) {
        delay(SHEET_SETTLE_MS)
        snapshotFlow { viewModel.uiState.value.loading }.first { !it }
        delay(16)
        form.focus(Site.WEIGHT)
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is LogEvent.Saved -> {
                    sheetState.hide()
                    onSaved(event.count)
                }
                is LogEvent.FocusSite -> form.focus(event.site)
                LogEvent.ScrollToDate -> scrollState.animateScrollTo(0)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0) },
        scrimColor = sheetScrim(),
        dragHandle = {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                BottomSheetDefaults.DragHandle()
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .imePadding(),
        ) {
            SheetTopBar(
                title = "Log measurements",
                saveEnabled = canSave,
                onCancel = {
                    focusManager.clearFocus()
                    if (viewModel.hasUnsavedInput()) askDiscard = true else closeSheet()
                },
                onSave = {
                    focusManager.clearFocus()
                    viewModel.save()
                },
            )
            Hairline(inset = 0.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState),
            ) {
                DateRow(
                    label = state.dateLabel,
                    isToday = state.isToday,
                    status = state.status,
                    viewModel = viewModel,
                    onClick = { showDatePicker = true },
                    onReset = viewModel::resetDateToToday,
                )
                Hairline()
                if (!state.loading) {
                    state.groups.forEach { group ->
                        GroupHeader(
                            title = group.title,
                            helpDescription = group.helpDescription,
                            onHelp = { helpGroup = group.group.key },
                        )
                        group.rows.forEachIndexed { index, row ->
                            key(row.key) {
                                MeasurementRow(row, form, showHairline = index < group.rows.lastIndex)
                            }
                        }
                    }
                    androidx.compose.foundation.layout.Spacer(Modifier.navigationBarsPadding().padding(bottom = 24.dp))
                }
            }
        }
    }

    if (showDatePicker) {
        LogDatePicker(
            selected = state.date,
            today = viewModel.today,
            onPick = { date ->
                showDatePicker = false
                viewModel.setDate(date)
                form.focus(form.lastFocused ?: Site.WEIGHT)
            },
            onCancel = {
                showDatePicker = false
                form.lastFocused?.let(form::focus)
            },
        )
    }

    helpGroup?.let { key ->
        SiteGroup.entries.firstOrNull { it.key == key }?.let { group ->
            HelpSheet(group = group, onDismiss = { helpGroup = null })
        }
    }

    if (askDiscard) {
        DiscardDialog(
            onKeepEditing = { askDiscard = false },
            onDiscard = {
                askDiscard = false
                viewModel.discard()
                closeSheet()
            },
        )
    }
}

@Composable
private fun DateRow(
    label: String,
    isToday: Boolean,
    status: String,
    viewModel: LogSheetViewModel,
    onClick: () -> Unit,
    onReset: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Date, $label. Double tap to change." }
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Date",
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.clearAndSetSemantics { },
            )
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                if (!isToday) {
                    TextButton(
                        onClick = onReset,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .semantics { contentDescription = "Set date to today" },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                    ) {
                        Text("Today")
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(end = 8.dp).clearAndSetSemantics { },
            )
        }
        StatusLine(status, viewModel)
    }
}

/** Always present, so changing the date shifts nothing. A failed save replaces it until the next edit. */
@Composable
private fun StatusLine(status: String, viewModel: LogSheetViewModel) {
    val failed = viewModel.saveFailed
    Text(
        text = if (failed) "Couldn't save. Try again." else status,
        style = MaterialTheme.typography.bodySmall,
        color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = if (failed) "Couldn't save. Try again." else status
            if (failed) liveRegion = LiveRegionMode.Polite
        },
    )
}

@Composable
private fun GroupHeader(title: String, helpDescription: String, onHelp: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp)
            .heightIn(min = 48.dp)
            .padding(start = 16.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        IconButton(
            onClick = onHelp,
            modifier = Modifier.size(48.dp).semantics { contentDescription = helpDescription },
            colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
        ) {
            Icon(painterResource(PewcepsIcons.Help), contentDescription = null, modifier = Modifier.size(20.dp))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogDatePicker(
    selected: LocalDate,
    today: LocalDate,
    onPick: (LocalDate) -> Unit,
    onCancel: () -> Unit,
) {
    // The picker speaks UTC midnight milliseconds, so convert in UTC both ways or days are off by one.
    fun LocalDate.toPickerMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    fun Long.toPickerDate() = Instant.ofEpochMilli(this).atZone(ZoneOffset.UTC).toLocalDate()

    val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = selected.toPickerMillis(),
        yearRange = 2000..today.year,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !utcTimeMillis.toPickerDate().isAfter(today)

            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onCancel,
        confirmButton = {
            TextButton(onClick = { pickerState.selectedDateMillis?.let { onPick(it.toPickerDate()) } ?: onCancel() }) {
                Text("OK")
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
    ) {
        DatePicker(state = pickerState)
    }
}

@Composable
private fun DiscardDialog(onKeepEditing: () -> Unit, onDiscard: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text("Discard changes?") },
        text = { Text("Values you typed won't be saved.") },
        dismissButton = { TextButton(onClick = onKeepEditing) { Text("Keep editing") } },
        confirmButton = {
            Button(
                onClick = onDiscard,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Discard")
            }
        },
    )
}
