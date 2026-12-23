package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.skincare.data.Feel
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Symptom
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DaySheet
import me.chinmaysingh.pewceps.feature.skincare.ui.day.DaySkinPhotos
import java.time.LocalDate

private val ContentMaxWidth = 600.dp

/**
 * Skincare home, top to bottom: a slim week strip, today's checklist with an AM | PM switch, the skin check-in card,
 * and "My products". The day sheet shows that day's skin photos from `:core:photos`. [onTakePhotos] opens the skin
 * camera, [onOpenPhoto] a photo's detail by id, [onOpenProduct] a product by id, and [onOpenCheckInSettings] the
 * "Skin check-in needs" screen.
 */
@Composable
fun SkincareToday(
    onBack: () -> Unit,
    onAddProduct: () -> Unit,
    onOpenProduct: (id: String) -> Unit,
    onEditPlan: () -> Unit,
    onOpenCheckIns: () -> Unit,
    onTakePhotos: () -> Unit,
    onOpenPhoto: (id: String) -> Unit,
    onOpenCheckInSettings: () -> Unit,
    viewModel: TodayViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                TodayEvent.WriteFailed -> {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Couldn't save. Try again.")
                }
            }
        }
    }
    Period.entries.forEach { period ->
        LaunchedEffect(viewModel, period) {
            snapshotFlow { viewModel.noteText(period).text.toString() }.collect { viewModel.onNoteEdited(period) }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { viewModel.flushNote() }
    // The app may have stayed open past midnight: "today" must be today.
    LifecycleEventEffect(Lifecycle.Event.ON_START) { viewModel.refreshDate() }

    TodayScreen(
        state = state,
        noteTexts = Period.entries.associateWith { viewModel.noteText(it) },
        snackbarHost = snackbarHost,
        skinPhotos = { date ->
            val photos by remember(date) { viewModel.skinPhotosOn(date) }.collectAsStateWithLifecycle(emptyList())
            DaySkinPhotos(photos, onOpenPhoto)
        },
        actions = TodayActions(
            onBack = onBack,
            onAddProduct = onAddProduct,
            onOpenProduct = onOpenProduct,
            onRetry = viewModel::retry,
            onEditPlan = onEditPlan,
            onOpenCheckIns = onOpenCheckIns,
            onOpenCheckInSettings = onOpenCheckInSettings,
            onTakePhotos = onTakePhotos,
            onOpenPhoto = onOpenPhoto,
            onSelectPeriod = viewModel::selectSkinPeriod,
            onPreviousWeek = viewModel::previousWeek,
            onNextWeek = viewModel::nextWeek,
            onThisWeek = viewModel::thisWeek,
            onOpenDay = viewModel::openDay,
            onCloseDay = viewModel::closeDay,
            onToggle = viewModel::toggle,
            onMarkAll = viewModel::markAllUsed,
            onSkip = viewModel::setSkipped,
            onFeel = viewModel::chooseFeel,
            onSymptom = viewModel::toggleSymptom,
            onFlushNote = viewModel::flushNote,
        ),
    )
}

/** Callbacks of [TodayScreen], gathered so the screen stays testable without a view model. */
class TodayActions(
    val onBack: () -> Unit = {},
    val onAddProduct: () -> Unit = {},
    val onOpenProduct: (String) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onEditPlan: () -> Unit = {},
    val onOpenCheckIns: () -> Unit = {},
    val onOpenCheckInSettings: () -> Unit = {},
    val onTakePhotos: () -> Unit = {},
    val onOpenPhoto: (String) -> Unit = {},
    val onSelectPeriod: (Period) -> Unit = {},
    val onPreviousWeek: () -> Unit = {},
    val onNextWeek: () -> Unit = {},
    val onThisWeek: () -> Unit = {},
    val onOpenDay: (LocalDate) -> Unit = {},
    val onCloseDay: () -> Unit = {},
    val onToggle: (Period, String) -> Unit = { _, _ -> },
    val onMarkAll: (Period) -> Unit = {},
    val onSkip: (Period, String, Boolean) -> Unit = { _, _, _ -> },
    val onFeel: (Period, Feel) -> Unit = { _, _ -> },
    val onSymptom: (Period, Symptom) -> Unit = { _, _ -> },
    val onFlushNote: () -> Unit = {},
)

@Composable
fun TodayScreen(
    state: TodayUiState,
    noteTexts: Map<Period, TextFieldState>,
    actions: TodayActions,
    snackbarHost: SnackbarHostState = remember { SnackbarHostState() },
    skinPhotos: @Composable (date: LocalDate) -> Unit = {},
) {
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.canScrollBackward } }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(Modifier.fillMaxSize()) {
            PushedTopBar("Skincare", actions.onBack, scrolled = scrolled) {
                OverflowAction(actions.onOpenCheckIns, actions.onEditPlan, actions.onOpenCheckInSettings)
            }
            when {
                !state.loaded -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.semantics { contentDescription = "Loading" })
                }
                state.failed -> Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp)) {
                    Text("Couldn't load your routine.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    AccentTextButton("Retry", actions.onRetry)
                }
                else -> Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        Modifier
                            .widthIn(max = ContentMaxWidth)
                            .fillMaxSize()
                            .verticalScroll(scrollState)
                            .navigationBarsPadding()
                            .padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.hasProducts && state.week != null) {
                            WeekStrip(
                                week = state.week,
                                onPreviousWeek = actions.onPreviousWeek,
                                onNextWeek = actions.onNextWeek,
                                onThisWeek = actions.onThisWeek,
                                onOpenDay = actions.onOpenDay,
                            )
                            RoutineChecklist(state, actions)
                            SkinCheckInCard(state, noteTexts, actions)
                            MyProductsSection(state.products, actions.onOpenProduct, actions.onAddProduct)
                        } else {
                            EmptyState(
                                icon = PewcepsIcons.Skincare,
                                title = "No products yet",
                                body = "Add the products you use, and when you use them.",
                                modifier = Modifier.padding(top = 8.dp),
                            )
                            AccentTextButton("Add product", actions.onAddProduct, modifier = Modifier.padding(start = 4.dp))
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }
    state.dayDetail?.let { detail -> DaySheet(detail, actions.onCloseDay, skinPhotos = skinPhotos) }
}

/** App-bar overflow (4.1): a 48 dp `more_vert` button that opens a menu of the screens that hang off this page. */
@Composable
private fun OverflowAction(onOpenCheckIns: () -> Unit, onEditPlan: () -> Unit, onOpenCheckInSettings: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.size(48.dp).semantics { contentDescription = "More options" }) {
            Icon(painterResource(PewcepsIcons.MoreVert), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            listOf(
                "Check-in history" to onOpenCheckIns,
                "Edit plan" to onEditPlan,
                "Check-in settings" to onOpenCheckInSettings,
            ).forEach { (label, action) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    onClick = {
                        open = false
                        action()
                    },
                )
            }
        }
    }
}
