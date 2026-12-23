package me.chinmaysingh.pewceps.feature.workouts.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.os.ConfigurationCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing
import me.chinmaysingh.pewceps.feature.workouts.R
import me.chinmaysingh.pewceps.feature.workouts.data.WorkoutHistoryItem
import me.chinmaysingh.pewceps.feature.workouts.ui.home.DayCell
import me.chinmaysingh.pewceps.feature.workouts.ui.home.MonthGrid
import me.chinmaysingh.pewceps.feature.workouts.ui.home.formatCardDate
import me.chinmaysingh.pewceps.feature.workouts.ui.home.formatChipDate
import me.chinmaysingh.pewceps.feature.workouts.ui.home.formatDuration
import me.chinmaysingh.pewceps.feature.workouts.ui.home.formatMonth
import me.chinmaysingh.pewceps.feature.workouts.ui.home.formatVolume
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

private val ContentMaxWidth = 600.dp
private val CardWidth = 176.dp
private val NewCardWidth = 120.dp
private val DayCircle = 36.dp
private val DayLabelHeight = 16.dp
private const val MaxExerciseLines = 3

/** Test tag of the page's scrolling list. */
const val HomeListTag = "workouts_home_list"

@Composable
fun WorkoutsScreenRoot(
    onBack: () -> Unit,
    onOpenExercises: () -> Unit = {},
    onOpenRoutine: (String) -> Unit = {},
    onNewRoutine: () -> Unit = {},
    onSeeAllRoutines: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    viewModel: WorkoutsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val liveSoon = stringResource(R.string.home_live_soon)
    // Live logging is the next milestone: every start or copy action only shows this note for now.
    val notice: () -> Unit = {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(liveSoon)
        }
    }
    WorkoutsScreen(
        state = state,
        onBack = onBack,
        onOpenExercises = onOpenExercises,
        onOpenRoutine = onOpenRoutine,
        onNewRoutine = onNewRoutine,
        onSeeAllRoutines = onSeeAllRoutines,
        onOpenSettings = onOpenSettings,
        snackbarHostState = snackbarHostState,
        onStartEmpty = notice,
        onCopyPast = notice,
        onStartRoutine = { notice() },
        onCopyWorkout = { notice() },
        onSelectDay = viewModel::selectDay,
        onClearDay = viewModel::clearDay,
        onPreviousMonth = viewModel::previousMonth,
        onNextMonth = viewModel::nextMonth,
    )
}

/** The Workouts home: actions, routines and the history calendar with workout cards, in one scrolling list. */
@Composable
fun WorkoutsScreen(
    state: WorkoutsUiState,
    onBack: () -> Unit,
    onOpenExercises: () -> Unit = {},
    onOpenRoutine: (String) -> Unit = {},
    onNewRoutine: () -> Unit = {},
    onSeeAllRoutines: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    onStartEmpty: () -> Unit = {},
    onCopyPast: () -> Unit = {},
    onStartRoutine: (String) -> Unit = {},
    onCopyWorkout: (String) -> Unit = {},
    onSelectDay: (LocalDate) -> Unit = {},
    onClearDay: () -> Unit = {},
    onPreviousMonth: () -> Unit = {},
    onNextMonth: () -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    val titleScrolledOut by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 } }
    val locale = ConfigurationCompat.getLocales(LocalConfiguration.current).get(0) ?: Locale.getDefault()
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            HomeAppBar(titleScrolledOut, onBack, onOpenExercises, onOpenSettings)
            if (state.loaded) {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(bottom = PewcepsSpacing.xl) + WindowInsets.navigationBars.asPaddingValues(),
                    modifier = Modifier.fillMaxSize().testTag(HomeListTag),
                ) {
                    item(key = "title") { HomeContent { HomeTitle() } }
                    item(key = "actions") { HomeContent { ActionButtons(onStartEmpty, onCopyPast) } }
                    if (state.routines.isEmpty()) {
                        item(key = "routines-empty") { HomeContent { EmptyRoutines(onNewRoutine) } }
                    } else {
                        item(key = "routines-header") { HomeContent { RoutinesHeader(state.routines.size, onSeeAllRoutines) } }
                        item(key = "routines-row") {
                            HomeContent {
                                RoutinesRow(state.routines, locale, onOpenRoutine, onStartRoutine, onNewRoutine)
                            }
                        }
                    }
                    item(key = "history-header") { HomeContent { HistoryHeader(state, locale) } }
                    state.grid?.let { grid ->
                        item(key = "calendar") {
                            HomeContent {
                                CalendarCard(grid, state, locale, onSelectDay, onPreviousMonth, onNextMonth)
                            }
                        }
                    }
                    state.selectedDay?.let { day ->
                        item(key = "chip") { HomeContent { DayChip(day, locale, onClearDay) } }
                    }
                    if (state.history.isEmpty()) {
                        item(key = "history-empty") { HomeContent { EmptyHistory(state.historyEmpty) } }
                    } else {
                        items(state.history, key = { it.id }) { workout ->
                            HomeContent { WorkoutCard(workout, locale, onCopyWorkout) }
                        }
                    }
                }
            }
        }
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(PewcepsSpacing.l),
        ) { data -> Snackbar(data) }
    }
}

private operator fun PaddingValues.plus(other: PaddingValues): PaddingValues = object : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) =
        this@plus.calculateLeftPadding(layoutDirection) + other.calculateLeftPadding(layoutDirection)
    override fun calculateTopPadding() = this@plus.calculateTopPadding() + other.calculateTopPadding()
    override fun calculateRightPadding(layoutDirection: androidx.compose.ui.unit.LayoutDirection) =
        this@plus.calculateRightPadding(layoutDirection) + other.calculateRightPadding(layoutDirection)
    override fun calculateBottomPadding() = this@plus.calculateBottomPadding() + other.calculateBottomPadding()
}

/** Centres a list item and caps its width on wide screens. */
@Composable
private fun HomeContent(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
        Box(Modifier.widthIn(max = ContentMaxWidth).fillMaxWidth()) { content() }
    }
}

@Composable
private fun HomeAppBar(titleVisible: Boolean, onBack: () -> Unit, onOpenExercises: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 56.dp).padding(horizontal = PewcepsSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val backLabel = stringResource(R.string.home_back)
        IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = backLabel }) {
            Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
        }
        if (titleVisible) {
            Text(
                text = stringResource(R.string.home_title),
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                modifier = Modifier.weight(1f).padding(start = PewcepsSpacing.xs),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        val exercisesLabel = stringResource(R.string.exercises_open_library)
        IconButton(onClick = onOpenExercises, modifier = Modifier.size(48.dp).semantics { contentDescription = exercisesLabel }) {
            Icon(painterResource(PewcepsIcons.FitnessCenter), contentDescription = null, tint = colors.onSurfaceVariant)
        }
        val settingsLabel = stringResource(R.string.home_open_settings)
        IconButton(onClick = onOpenSettings, modifier = Modifier.size(48.dp).semantics { contentDescription = settingsLabel }) {
            Icon(painterResource(PewcepsIcons.Settings), contentDescription = null, tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeTitle() {
    Text(
        text = stringResource(R.string.home_title),
        style = MaterialTheme.typography.headlineMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(horizontal = PewcepsSpacing.l).semantics { heading() },
    )
}

@Composable
private fun ActionButtons(onStartEmpty: () -> Unit, onCopyPast: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.l),
        horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s),
    ) {
        Button(
            onClick = onStartEmpty,
            shape = MaterialTheme.shapes.small,
            contentPadding = PaddingValues(horizontal = PewcepsSpacing.m),
            modifier = Modifier.weight(1.6f).height(48.dp),
        ) {
            Icon(painterResource(PewcepsIcons.Add), contentDescription = null, modifier = Modifier.size(18.dp))
            Text(
                stringResource(R.string.home_start_empty),
                modifier = Modifier.padding(start = PewcepsSpacing.s),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        NeutralButton(onClick = onCopyPast, modifier = Modifier.weight(1f).height(48.dp)) {
            Text(stringResource(R.string.home_copy_past), color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The secondary button of the design system: neutral fill, hairline border. */
@Composable
private fun NeutralButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        shape = MaterialTheme.shapes.small,
        colors = ButtonDefaults.outlinedButtonColors(containerColor = colors.surfaceContainerHigh, contentColor = colors.onSurface),
        border = BorderStroke(1.dp, colors.outlineVariant),
        contentPadding = PaddingValues(horizontal = PewcepsSpacing.m),
        modifier = modifier,
    ) { content() }
}

@Composable
private fun RoutinesHeader(count: Int, onSeeAll: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = PewcepsSpacing.l, end = PewcepsSpacing.xs, top = PewcepsSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.routines_section_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            count.toString(),
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = PewcepsSpacing.s).weight(1f),
        )
        TextButton(onClick = onSeeAll) { Text(stringResource(R.string.routines_see_all)) }
    }
}

@Composable
private fun RoutinesRow(
    routines: List<RoutineCardUi>,
    locale: Locale,
    onOpenRoutine: (String) -> Unit,
    onStartRoutine: (String) -> Unit,
    onNewRoutine: () -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = PewcepsSpacing.l),
        horizontalArrangement = Arrangement.spacedBy(PewcepsSpacing.s),
        modifier = Modifier.padding(top = PewcepsSpacing.xs),
    ) {
        items(routines, key = { it.id }) { routine ->
            RoutineCard(routine, locale, onOpen = { onOpenRoutine(routine.id) }, onStart = { onStartRoutine(routine.id) })
        }
        item(key = "new") { NewRoutineCard(onNewRoutine) }
    }
}

@Composable
private fun RoutineCard(routine: RoutineCardUi, locale: Locale, onOpen: () -> Unit, onStart: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.width(CardWidth),
    ) {
        Column(Modifier.padding(PewcepsSpacing.m)) {
            Column(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
                Text(routine.name, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.home_exercise_count, routine.exerciseCount, routine.exerciseCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(top = PewcepsSpacing.xs),
                )
                Text(
                    routine.lastDone?.let { formatCardDate(it, locale) } ?: stringResource(R.string.home_not_done_yet),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = PewcepsSpacing.m),
                )
            }
            val startLabel = stringResource(R.string.home_routine_start_named, routine.name)
            NeutralButton(onClick = onStart, modifier = Modifier.fillMaxWidth().height(40.dp).semantics { contentDescription = startLabel }) {
                Text(stringResource(R.string.home_routine_start))
            }
        }
    }
}

@Composable
private fun NewRoutineCard(onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.width(NewCardWidth).heightIn(min = 96.dp),
    ) {
        Column(
            Modifier.fillMaxSize().padding(PewcepsSpacing.m),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = colors.primary)
            Text(
                stringResource(R.string.routines_new),
                style = MaterialTheme.typography.labelLarge,
                color = colors.primary,
                modifier = Modifier.padding(top = PewcepsSpacing.xs),
            )
        }
    }
}

@Composable
private fun EmptyRoutines(onNewRoutine: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s)) {
        Text(
            stringResource(R.string.routines_empty_title),
            style = MaterialTheme.typography.bodyLarge,
            color = colors.onSurface,
        )
        Text(
            stringResource(R.string.routines_empty_body),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = PewcepsSpacing.xs),
        )
        NeutralButton(onClick = onNewRoutine, modifier = Modifier.padding(top = PewcepsSpacing.m).height(48.dp)) {
            Text(stringResource(R.string.routines_new))
        }
    }
}

@Composable
private fun HistoryHeader(state: WorkoutsUiState, locale: Locale) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l).padding(top = PewcepsSpacing.xl, bottom = PewcepsSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.home_history_title),
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (state.loaded && state.grid != null) {
            Text(formatMonth(state.month, locale), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CalendarCard(
    grid: MonthGrid,
    state: WorkoutsUiState,
    locale: Locale,
    onSelectDay: (LocalDate) -> Unit,
    onPreviousMonth: () -> Unit,
    onNextMonth: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.padding(horizontal = PewcepsSpacing.l),
    ) {
        Column(Modifier.padding(horizontal = PewcepsSpacing.s, vertical = PewcepsSpacing.s)) {
            Row(Modifier.fillMaxWidth().padding(start = PewcepsSpacing.s), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    formatMonth(grid.month, locale),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (state.streak > 0) {
                    Text(
                        pluralStringResource(R.plurals.home_week_streak, state.streak, state.streak),
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(end = PewcepsSpacing.xs),
                    )
                }
                val previous = stringResource(R.string.home_previous_month)
                IconButton(onClick = onPreviousMonth, modifier = Modifier.size(40.dp).semantics { contentDescription = previous }) {
                    Icon(painterResource(PewcepsIcons.ChevronLeft), contentDescription = null, tint = colors.onSurfaceVariant)
                }
                val next = stringResource(R.string.home_next_month)
                IconButton(onClick = onNextMonth, modifier = Modifier.size(40.dp).semantics { contentDescription = next }) {
                    Icon(painterResource(PewcepsIcons.ChevronRight), contentDescription = null, tint = colors.onSurfaceVariant)
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xs)) {
                grid.weekdays.forEach { day ->
                    Text(
                        day.getDisplayName(TextStyle.NARROW, locale),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            grid.rows.forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.xs)) {
                    row.forEach { cell ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.TopCenter) {
                            if (cell != null) DayCellView(cell, cell.date == state.selectedDay, locale, onSelectDay)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCellView(cell: DayCell, selected: Boolean, locale: Locale, onSelect: (LocalDate) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val fill = when {
        selected -> colors.primary
        cell.trained -> colors.primaryContainer
        else -> null
    }
    val numberColor = when {
        selected -> colors.onPrimary
        cell.trained -> colors.onPrimaryContainer
        cell.isFuture -> colors.onSurfaceVariant.copy(alpha = 0.5f)
        else -> colors.onSurface
    }
    val description = cell.label?.let { stringResource(R.string.home_day_trained, formatChipDate(cell.date, locale), it) }
    val tap = if (cell.trained) {
        Modifier.clickable(role = Role.Button) { onSelect(cell.date) }.semantics { contentDescription = description.orEmpty() }
    } else {
        Modifier
    }
    Column(Modifier.then(tap).widthIn(min = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(DayCircle)
                .clip(CircleShape)
                .then(if (fill != null) Modifier.background(fill) else Modifier)
                .then(if (cell.isToday) Modifier.border(1.5.dp, colors.primary, CircleShape) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(cell.date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium, color = numberColor)
        }
        Text(
            text = cell.label.orEmpty(),
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.height(DayLabelHeight).widthIn(max = 48.dp),
        )
    }
}

@Composable
private fun DayChip(day: LocalDate, locale: Locale, onClear: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val clearLabel = stringResource(R.string.home_day_filter_clear, formatChipDate(day, locale))
    AssistChip(
        onClick = onClear,
        label = { Text(formatChipDate(day, locale)) },
        trailingIcon = {
            Icon(painterResource(PewcepsIcons.Close), contentDescription = null, modifier = Modifier.size(AssistChipDefaults.IconSize))
        },
        colors = AssistChipDefaults.assistChipColors(
            containerColor = colors.surfaceContainerHigh,
            labelColor = colors.onSurface,
            trailingIconContentColor = colors.onSurfaceVariant,
        ),
        border = null,
        modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.s).semantics { contentDescription = clearLabel },
    )
}

@Composable
private fun EmptyHistory(neverTrained: Boolean) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xl)) {
        if (neverTrained) {
            Text(stringResource(R.string.home_history_empty_title), style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text(
                stringResource(R.string.home_history_empty_body),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = PewcepsSpacing.xs),
            )
        } else {
            Text(stringResource(R.string.home_history_day_empty), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun WorkoutCard(workout: WorkoutHistoryItem, locale: Locale, onCopy: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val zone = java.time.ZoneId.systemDefault()
    Surface(
        color = colors.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, colors.outlineVariant),
        modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xs),
    ) {
        Column(Modifier.fillMaxWidth().padding(PewcepsSpacing.l)) {
            Text(workout.name, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                formatCardDate(workout.startedAt.atZone(zone).toLocalDate(), locale),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth().padding(top = PewcepsSpacing.m)) {
                Stat(stringResource(R.string.home_stat_time), formatDuration(workout.durationSeconds), Modifier.weight(1f))
                Stat(stringResource(R.string.home_stat_volume), formatVolume(workout.volumeKg, locale), Modifier.weight(1f))
                Stat(stringResource(R.string.home_stat_sets), workout.setCount.toString(), Modifier.weight(1f))
            }
            Column(Modifier.padding(top = PewcepsSpacing.m), verticalArrangement = Arrangement.spacedBy(PewcepsSpacing.xs)) {
                workout.exercises.take(MaxExerciseLines).forEach { line ->
                    Text(
                        pluralStringResource(R.plurals.home_exercise_line, line.setCount, line.setCount, line.name),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val more = workout.exercises.size - MaxExerciseLines
                if (more > 0) {
                    Text(
                        pluralStringResource(R.plurals.home_more_exercises, more, more),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant,
                    )
                }
            }
            val copyLabel = stringResource(R.string.home_copy_workout_named, workout.name)
            TextButton(
                onClick = { onCopy(workout.id) },
                contentPadding = PaddingValues(horizontal = PewcepsSpacing.s),
                modifier = Modifier.padding(top = PewcepsSpacing.xs).heightIn(min = 48.dp).semantics { contentDescription = copyLabel },
            ) {
                Text(stringResource(R.string.home_copy_workout))
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(modifier) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.titleSmall, color = colors.onSurface, maxLines = 1)
    }
}
