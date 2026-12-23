package me.chinmaysingh.pewceps.feature.skincare.ui.product

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.DayOfWeek
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.ConfirmDialog
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PrimaryButton
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.component.TagChip
import me.chinmaysingh.pewceps.core.ui.component.ValueChip
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.feature.skincare.data.Category
import me.chinmaysingh.pewceps.feature.skincare.data.Period
import me.chinmaysingh.pewceps.feature.skincare.data.Step
import me.chinmaysingh.pewceps.feature.skincare.ui.common.full

private val ContentMaxWidth = 600.dp

/** Add products (no id) or edit one. */
@Composable
fun SkincareProduct(
    onClose: () -> Unit,
    onEdit: (String) -> Unit,
    viewModel: ProductViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHost = remember { SnackbarHostState() }
    val nameFocus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }

    val closeScreen = {
        focusManager.clearFocus(force = true)
        keyboard?.hide()
        onClose()
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is ProductEvent.Added -> {
                    nameFocus.requestFocus()
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Added ${event.name}")
                }
                ProductEvent.Close -> closeScreen()
                ProductEvent.WriteFailed -> {
                    snackbarHost.currentSnackbarData?.dismiss()
                    snackbarHost.showSnackbar("Couldn't save. Try again.")
                }
            }
        }
    }
    LaunchedEffect(viewModel) {
        snapshotFlow { viewModel.nameText.text.toString() }.collect { viewModel.onNameEdited() }
    }

    val leave = { if (viewModel.hasUnsavedInput()) confirmDiscard = true else closeScreen() }
    BackHandler(onBack = leave)

    ProductScreen(
        state = state,
        nameText = viewModel.nameText,
        nameFocus = nameFocus,
        snackbarHost = snackbarHost,
        actions = ProductActions(
            onBack = leave,
            onDone = viewModel::done,
            onStep = viewModel::chooseStep,
            onCategory = viewModel::chooseCategory,
            onMoreTypes = viewModel::toggleMoreTypes,
            onPeriod = viewModel::togglePeriod,
            onDay = viewModel::toggleDay,
            onEveryDay = viewModel::everyDay,
            onSaveAndAddAnother = viewModel::saveAndAddAnother,
            onSave = viewModel::save,
            onDelete = { confirmDelete = true },
            onEdit = onEdit,
        ),
    )

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            body = "What you entered won't be saved.",
            confirm = "Discard",
            dismiss = "Keep editing",
            onConfirm = {
                confirmDiscard = false
                closeScreen()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = "Delete this product?",
            body = "It leaves your plan. Days you already logged keep it.",
            confirm = "Delete",
            dismiss = "Cancel",
            onConfirm = {
                confirmDelete = false
                viewModel.delete()
            },
            onDismiss = { confirmDelete = false },
        )
    }
}

class ProductActions(
    val onBack: () -> Unit = {},
    val onDone: () -> Unit = {},
    val onStep: (Step) -> Unit = {},
    val onCategory: (Category) -> Unit = {},
    val onMoreTypes: () -> Unit = {},
    val onPeriod: (Period) -> Unit = {},
    val onDay: (DayOfWeek) -> Unit = {},
    val onEveryDay: () -> Unit = {},
    val onSaveAndAddAnother: () -> Unit = {},
    val onSave: () -> Unit = {},
    val onDelete: () -> Unit = {},
    val onEdit: (String) -> Unit = {},
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProductScreen(
    state: ProductUiState,
    nameText: TextFieldState,
    actions: ProductActions,
    nameFocus: FocusRequester = remember { FocusRequester() },
    snackbarHost: SnackbarHostState = remember { SnackbarHostState() },
) {
    val colors = MaterialTheme.colorScheme
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()
    val scrolled by remember { derivedStateOf { scrollState.canScrollBackward } }
    Box(Modifier.fillMaxSize().background(colors.background)) {
        Column(Modifier.fillMaxSize()) {
            PushedTopBar(if (state.editing) "Edit product" else "Add products", actions.onBack, scrolled = scrolled) {
                if (!state.editing) AccentTextButton("Done", actions.onDone)
            }
            if (!state.loaded) return@Column
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    Modifier
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxSize()
                        .imePadding()
                        .verticalScroll(scrollState)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                ) {
                    OutlinedTextField(
                        state = nameText,
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(nameFocus)
                            .semantics { state.nameError?.let { error(it) } },
                        label = { Text("Product name") },
                        placeholder = { Text("e.g. Retinol cream") },
                        textStyle = MaterialTheme.typography.bodyLarge,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                        onKeyboardAction = { focusManager.clearFocus() },
                        isError = state.nameError != null,
                        supportingText = state.nameError?.let { message -> { Text(message) } },
                        shape = RoundedCornerShape(8.dp),
                    )

                    FieldLabel("Step", meta = "Optional")
                    // One row of four. At large font scales the tiles would clip, so they wrap to two rows.
                    val rowSize = if (LocalDensity.current.fontScale > 1.15f) 2 else 4
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.steps.chunked(rowSize).forEach { group ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                group.forEach { tile ->
                                    ValueChip(
                                        label = tile.label,
                                        subtitle = tile.count,
                                        selected = tile.selected,
                                        onClick = { actions.onStep(tile.step) },
                                        modifier = Modifier.weight(1f),
                                        spoken = listOfNotNull(tile.label, tile.count).joinToString(", "),
                                        chipRole = Role.RadioButton,
                                        compact = rowSize == 4,
                                    )
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.stepHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        AccentTextButton(
                            text = if (state.showMoreTypes) "Fewer types" else "More types",
                            onClick = actions.onMoreTypes,
                            contentPadding = PaddingValues(horizontal = 4.dp),
                        )
                    }
                    if (state.showMoreTypes) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            state.categories.forEach { chip ->
                                TagChip(chip.label, chip.selected, { actions.onCategory(chip.category) })
                            }
                        }
                    }

                    FieldLabel("When", meta = if (state.copiedSchedule) "Same as last product" else null)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Period.entries.forEach { period ->
                            ValueChip(
                                label = period.label,
                                selected = period in state.periods,
                                onClick = { actions.onPeriod(period) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DayOfWeek.entries.forEach { day ->
                            DayToggle(day, day in state.days, { actions.onDay(day) }, Modifier.weight(1f))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = state.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        if (state.days.size < 7) {
                            AccentTextButton(
                                text = "Every day",
                                onClick = actions.onEveryDay,
                                contentPadding = PaddingValues(horizontal = 4.dp),
                            )
                        } else {
                            Spacer(Modifier.height(48.dp))
                        }
                    }
                    state.scheduleError?.let { message ->
                        Text(
                            text = message,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.error,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        )
                    }

                    Spacer(Modifier.height(16.dp))
                    if (state.editing) {
                        PrimaryButton("Save", actions.onSave)
                        TextButton(
                            onClick = actions.onDelete,
                            modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                            colors = ButtonDefaults.textButtonColors(contentColor = colors.error),
                        ) { Text("Delete product", style = MaterialTheme.typography.labelLarge) }
                    } else {
                        PrimaryButton("Save and add another", actions.onSaveAndAddAnother)
                        if (state.added.isNotEmpty()) {
                            FieldLabel("In your plan", meta = state.added.size.toString())
                            state.added.forEachIndexed { index, product ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(role = Role.Button, onClickLabel = "Edit", onClick = { actions.onEdit(product.id) })
                                        .heightIn(min = 56.dp)
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(product.name, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
                                        Text(product.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                    Icon(
                                        painter = painterResource(PewcepsIcons.ChevronRight),
                                        contentDescription = null,
                                        tint = colors.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                if (index < state.added.lastIndex) Hairline(inset = 0.dp)
                            }
                        }
                    }
                }
            }
        }
        SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 16.dp))
    }
}

/** Field label (`titleSmall`) with optional meta at the end. 24 above, 8 below. */
@Composable
private fun FieldLabel(text: String, meta: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        if (meta != null) {
            Text(meta, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** One weekday: a 40 dp stadium in a 48 dp target. Selected fills `primaryContainer`. */
@Composable
private fun DayToggle(day: DayOfWeek, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Surface(
            selected = selected,
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(40.dp)
                .semantics {
                    role = Role.Checkbox
                    this.selected = selected
                    contentDescription = day.full()
                },
            shape = CircleShape,
            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
            border = BorderStroke(1.dp, if (selected) colors.primaryContainer else colors.outlineVariant),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(day.full().take(1), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

