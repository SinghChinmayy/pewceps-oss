package me.chinmaysingh.pewceps.feature.body.ui.measurements

import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.body.ui.log.LogSheet
import me.chinmaysingh.pewceps.feature.body.ui.log.LogSheetViewModel

private val ContentMaxWidth = 600.dp

/** The Measurements screen: chart, metric chips and the history of one metric, with the Log and edit sheets over it. */
@Composable
fun Measurements(
    onBack: () -> Unit,
    onOpenCheckInSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: MeasurementsViewModel = hiltViewModel(),
    logViewModel: LogSheetViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val selectedKey by viewModel.selectedKey.collectAsStateWithLifecycle()
    val editor by viewModel.editor.collectAsStateWithLifecycle()
    val confirm by viewModel.deleteConfirm.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var showLog by rememberSaveable { mutableStateOf(false) }
    var showRanges by rememberSaveable { mutableStateOf(false) }
    val addFocus = remember { FocusRequester() }

    // "Today" labels are computed when rows are emitted, so refresh them when the app comes back.
    LifecycleResumeEffect(viewModel) {
        viewModel.refresh()
        onPauseOrDispose { }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                MeasurementsEvent.DeleteFailed -> {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Couldn't delete. Try again.")
                }
            }
        }
    }

    MeasurementsScreen(
        state = state,
        selectedKey = selectedKey,
        snackbarHost = snackbarHost,
        addFocus = addFocus,
        onAdd = {
            logViewModel.open()
            showLog = true
        },
        onBack = onBack,
        onOpenCheckInSettings = onOpenCheckInSettings,
        onSelectMetric = viewModel::selectMetric,
        onOpenRanges = { showRanges = true },
        onEdit = viewModel::startEdit,
        onRetry = viewModel::retry,
        modifier = modifier,
    )

    if (showRanges) {
        RangeSheet(
            selected = state.range,
            onSelect = viewModel::selectRange,
            onDismiss = { showRanges = false },
        )
    }

    if (showLog) {
        LogSheet(
            viewModel = logViewModel,
            onDismiss = {
                showLog = false
                runCatching { addFocus.requestFocus() }
            },
            onSaved = { count ->
                showLog = false
                runCatching { addFocus.requestFocus() }
                scope.launch {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar(if (count == 1) "Saved 1 measurement" else "Saved $count measurements")
                }
            },
        )
    }

    editor?.let { model -> EditSheet(model = model, viewModel = viewModel) }

    confirm?.let { model ->
        DeleteDialog(model = model, onCancel = viewModel::dismissDelete, onDelete = viewModel::confirmDelete)
    }
}

@Composable
internal fun MeasurementsScreen(
    state: MeasurementsUiState,
    selectedKey: String,
    snackbarHost: SnackbarHostState,
    addFocus: FocusRequester,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    onOpenCheckInSettings: () -> Unit,
    onSelectMetric: (String) -> Unit,
    onOpenRanges: () -> Unit,
    onEdit: (String) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    // Scrub position is UI state: it resets when the metric or the range changes, and falls back to the latest point.
    var scrubDay by remember(selectedKey, state.range) { mutableStateOf<Long?>(null) }

    Box(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            MeasurementsAppBar(
                listState = listState,
                onBack = onBack,
                onAdd = onAdd,
                onOpenCheckInSettings = onOpenCheckInSettings,
                addFocus = addFocus,
            )
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                MeasurementsList(
                    state = state,
                    selectedKey = selectedKey,
                    listState = listState,
                    scrubDay = scrubDay,
                    onScrub = { scrubDay = it },
                    onSelectMetric = onSelectMetric,
                    onOpenRanges = onOpenRanges,
                    onEdit = onEdit,
                    onRetry = onRetry,
                )
            }
        }
        SnackbarHost(
            hostState = snackbarHost,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp),
        )
    }
}

/** 56 dp bar: back, centred title, add, check-in settings. It reads the list state itself, so scrolling never recomposes the list. */
@Composable
private fun MeasurementsAppBar(
    listState: LazyListState,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onOpenCheckInSettings: () -> Unit,
    addFocus: FocusRequester,
) {
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (scrolled) colors.surfaceContainer else colors.background,
        animationSpec = tween(200),
        label = "appBarContainer",
    )
    Column(Modifier.fillMaxWidth().background(container).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) {
                Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
            }
            // Balances the two trailing icons so the title stays centred.
            Spacer(Modifier.size(48.dp))
            Text(
                text = "Measurements",
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            IconButton(
                onClick = onAdd,
                modifier = Modifier.size(48.dp).focusRequester(addFocus).semantics { contentDescription = "Log measurement" },
            ) {
                Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = colors.onSurface)
            }
            IconButton(
                onClick = onOpenCheckInSettings,
                modifier = Modifier.size(48.dp).semantics { contentDescription = "Check-in settings" },
            ) {
                Icon(painterResource(PewcepsIcons.Settings), contentDescription = null, tint = colors.onSurface)
            }
        }
        if (scrolled) Hairline(inset = 0.dp)
    }
}

@Composable
private fun MeasurementsList(
    state: MeasurementsUiState,
    selectedKey: String,
    listState: LazyListState,
    scrubDay: Long?,
    onScrub: (Long) -> Unit,
    onSelectMetric: (String) -> Unit,
    onOpenRanges: () -> Unit,
    onEdit: (String) -> Unit,
    onRetry: () -> Unit,
) {
    val bottom = with(LocalDensity.current) { WindowInsets.navigationBars.getBottom(this).toDp() } + 16.dp
    val content = state.body as? MeasurementsBody.Content
    val log = state.body as? MeasurementsBody.Log
    val isAll = selectedKey == ALL_KEY
    val columns = content?.chart?.columns.orEmpty()
    val selected = columns.firstOrNull { it.day == scrubDay } ?: columns.lastOrNull()

    LazyColumn(
        state = listState,
        modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
        contentPadding = PaddingValues(bottom = bottom),
    ) {
        if (!isAll) {
            item(key = "readout", contentType = "readout") {
                ReadoutRow(readout = selected, range = state.range, onOpenRanges = onOpenRanges)
            }
            if (content != null && content.chart.isPair && columns.isNotEmpty()) {
                item(key = "legend", contentType = "legend") {
                    ChartLegend(content.chart.series, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
                }
            }
        }
        // The all view has no chart; it only needs the box for loading, error and empty.
        if (!isAll || state.body is MeasurementsBody.Error || state.body is MeasurementsBody.Empty) {
            item(key = "chart", contentType = "chart") {
                ChartArea(body = state.body, selectedDay = selected?.day, onScrub = onScrub, onRetry = onRetry)
            }
        }
        item(key = "chips", contentType = "chips") {
            Column {
                if (isAll) Spacer(Modifier.height(8.dp))
                MetricChipRow(selectedKey = selectedKey, onSelect = onSelectMetric)
            }
        }
        if (state.body is MeasurementsBody.Loading || content != null || log != null) {
            item(key = "header", contentType = "header") {
                Text(
                    text = state.historyTitle,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp)
                        .semantics { heading() },
                )
            }
        }
        if (log != null) {
            log.days.forEach { day ->
                item(key = "day_${day.key}", contentType = "day_header") { DayHeader(day.label) }
                items(day.entries, key = { it.id }, contentType = { "day_entry" }) { entry ->
                    Column(Modifier.animateItem(fadeInSpec = null)) {
                        DayEntryRow(entry, onEdit)
                        if (entry !== day.entries.last()) Hairline()
                    }
                }
            }
        }
        when (val history = content?.history) {
            is HistoryModel.Single -> itemsIndexed(history.rows, key = { _, row -> row.id }, contentType = { _, _ -> "entry" }) { index, row ->
                val previous = history.rows.getOrNull(index - 1)
                val next = history.rows.getOrNull(index + 1)
                Column(Modifier.animateItem(fadeInSpec = null)) {
                    if (previous?.dayKey != row.dayKey) DayHeader(row.date)
                    SingleRow(row, onEdit)
                    if (next != null && next.dayKey == row.dayKey) Hairline()
                }
            }
            is HistoryModel.Pair -> {
                item(key = "pair_header", contentType = "pair_header") { PairHeader() }
                itemsIndexed(history.rows, key = { _, row -> row.key }, contentType = { _, _ -> "pair_entry" }) { index, row ->
                    val firstOfDay = history.rows.getOrNull(index - 1)?.dayKey != row.dayKey
                    Column(Modifier.animateItem(fadeInSpec = null)) {
                        PairRow(row, showDate = firstOfDay, onEdit = onEdit)
                        if (row !== history.rows.last()) Hairline()
                    }
                }
            }
            null -> Unit
        }
    }
}

/** "Today", "Yesterday", "Tue 8 Dec": the day a run of entries belongs to. */
@Composable
private fun DayHeader(label: String) {
    Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

/** One entry of the all view: metric name on the left, value on the right. */
@Composable
private fun DayEntryRow(entry: DayEntryModel, onEdit: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit entry", role = Role.Button) { onEdit(entry.id) }
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = entry.description }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(entry.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                entry.value,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

/** "79.8 kg  Oct 20" on the left, the range picker on the right, on one text baseline. */
@Composable
private fun ReadoutRow(readout: ChartColumn?, range: MeasurementRange, onOpenRanges: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 8.dp)) {
        if (readout != null) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = colors.onSurface)) { append(readout.value) }
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = colors.primary)) { append("  ${readout.date.replace(' ', '\u00A0')}") }
                },
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f).alignByBaseline(),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        // One Text with the chevron inline, so the picker's own baseline lines up with the readout's.
        val chevron = "chevron"
        Text(
            text = buildAnnotatedString {
                append(range.label)
                append(" ")
                appendInlineContent(chevron, "v")
            },
            inlineContent = mapOf(
                chevron to InlineTextContent(
                    Placeholder(20.sp, 20.sp, PlaceholderVerticalAlign.TextCenter),
                ) {
                    Icon(
                        painterResource(PewcepsIcons.ChevronRight),
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.fillMaxSize().rotate(90f),
                    )
                },
            ),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.primary,
            modifier = Modifier
                .alignByBaseline()
                .minimumInteractiveComponentSize()
                .clickable(onClickLabel = "Change time range", role = Role.Button, onClick = onOpenRanges)
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .semantics { contentDescription = "Time range, ${range.label}" },
        )
    }
}

/** The chart box keeps its height in every state, so nothing below it jumps. */
@Composable
private fun ChartArea(body: MeasurementsBody, selectedDay: Long?, onScrub: (Long) -> Unit, onRetry: () -> Unit) {
    when (body) {
        MeasurementsBody.Loading -> Box(Modifier.fillMaxWidth().height(ChartHeight))
        is MeasurementsBody.Log -> Unit
        MeasurementsBody.Error -> Column(Modifier.fillMaxWidth().heightIn(min = ChartHeight).padding(horizontal = 16.dp, vertical = 24.dp)) {
            Text("Couldn't load your measurements.", style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text("Try again") }
        }
        is MeasurementsBody.Empty -> Column(Modifier.fillMaxWidth().heightIn(min = ChartHeight).padding(horizontal = 16.dp, vertical = 24.dp)) {
            Icon(
                painterResource(PewcepsIcons.Straighten),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
            Text(body.line, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
            Text(
                "Tap + to log one.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        is MeasurementsBody.Content -> if (body.chart.columns.isEmpty()) {
            Box(Modifier.fillMaxWidth().heightIn(min = ChartHeight).padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
                Text(
                    "No entries in this period",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            MeasurementsChart(body.chart, selectedDay = selectedDay, onScrub = onScrub)
        }
    }
}

/** One pill per body row, single selection, the selected one scrolls into view. */
@Composable
private fun MetricChipRow(selectedKey: String, onSelect: (String) -> Unit) {
    val rowState = rememberLazyListState()
    LaunchedEffect(selectedKey) {
        val index = metricChips.indexOfFirst { it.key == selectedKey }
        // Only bring the chip into view when it is off screen (first open, restored state). A tap on a
        // visible chip never moves the row: the pill stays where the finger pressed it.
        val info = rowState.layoutInfo
        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
        val fullyVisible = item != null &&
            item.offset >= info.viewportStartOffset &&
            item.offset + item.size <= info.viewportEndOffset
        if (index >= 0 && !fullyVisible) rowState.animateScrollToItem(index)
    }
    LazyRow(
        state = rowState,
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(metricChips, key = { it.key }, contentType = { "chip" }) { chip ->
            val selected = chip.key == selectedKey
            val colors = MaterialTheme.colorScheme
            // The pill is visually compact; the touch target around it is 48 dp.
            Box(
                modifier = Modifier
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelect(chip.key) })
                    .minimumInteractiveComponentSize()
                    .clip(CircleShape)
                    .background(if (selected) colors.primary else colors.surfaceContainerHigh)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = chip.name,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (selected) colors.onPrimary else colors.onSurface,
                )
            }
        }
    }
}

@Composable
private fun SingleRow(row: HistoryRowModel, onEdit: (String) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit entry", role = Role.Button) { onEdit(row.id) }
            .heightIn(min = 56.dp)
            .semantics(mergeDescendants = true) { contentDescription = row.description }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(Modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
            Text(row.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(
                row.value,
                style = MaterialTheme.typography.bodyLarge,
                textAlign = TextAlign.End,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun PairHeader() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clearAndSetSemantics { }) {
        listOf("Date", "Left", "Right").forEach { title ->
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
        }
    }
    Hairline(Modifier.padding(top = 8.dp))
}

/** Date (on the first row of a day), then left and right side by side. A side without an entry is a dash and cannot be tapped. */
@Composable
private fun PairRow(row: PairRowModel, showDate: Boolean, onEdit: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(horizontal = 16.dp)) {
        Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 56.dp).clearAndSetSemantics { }, contentAlignment = Alignment.CenterStart) {
            if (showDate) Text(text = row.date, style = MaterialTheme.typography.bodyLarge)
        }
        PairCellView(row.left, onEdit, Modifier.weight(1f))
        PairCellView(row.right, onEdit, Modifier.weight(1f))
    }
}

@Composable
private fun PairCellView(cell: PairCell, onEdit: (String) -> Unit, modifier: Modifier = Modifier) {
    val clickable = cell.id?.let { id ->
        Modifier.clickable(onClickLabel = "Edit entry", role = Role.Button) { onEdit(id) }
    } ?: Modifier
    Box(
        modifier = modifier
            .fillMaxHeight()
            .heightIn(min = 56.dp)
            .then(clickable)
            .semantics(mergeDescendants = true) { contentDescription = cell.description },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = cell.text,
            style = MaterialTheme.typography.bodyLarge,
            color = if (cell.id == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.clearAndSetSemantics { },
        )
    }
}

/** Three radio rows; a tap selects and closes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RangeSheet(selected: MeasurementRange, onSelect: (MeasurementRange) -> Unit, onDismiss: () -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainer,
        tonalElevation = 0.dp,
        contentWindowInsets = { WindowInsets(0) },
        scrimColor = sheetScrim(),
        dragHandle = {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                HorizontalDivider(color = colors.outlineVariant)
                BottomSheetDefaults.DragHandle()
            }
        },
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 8.dp).selectableGroup()) {
            MeasurementRange.entries.forEach { option ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .selectable(
                            selected = option == selected,
                            role = Role.RadioButton,
                            onClick = {
                                onSelect(option)
                                scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                            },
                        )
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = option == selected, onClick = null)
                    Text(option.label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp))
                }
            }
        }
    }
}
