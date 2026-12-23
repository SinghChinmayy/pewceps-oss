package me.chinmaysingh.pewceps.feature.body.ui.measurements

import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.feature.body.ui.common.SheetTopBar
import me.chinmaysingh.pewceps.feature.body.ui.log.ValueArea

private const val SHEET_SETTLE_MS = 300L

/** Content-height sheet with the same top bar, rows and value area as the log sheet (design spec 3.3). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun EditSheet(model: EditorModel, viewModel: MeasurementsViewModel) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val focus = remember { FocusRequester() }
    val colors = MaterialTheme.colorScheme

    LaunchedEffect(model.id) {
        delay(SHEET_SETTLE_MS)
        runCatching { focus.requestFocus() }
    }

    fun save() {
        focusManager.clearFocus()
        viewModel.saveEdit()
    }

    ModalBottomSheet(
        onDismissRequest = viewModel::cancelEdit,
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
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()) {
            SheetTopBar(
                title = model.title,
                saveEnabled = viewModel.editCanSave,
                onCancel = {
                    focusManager.clearFocus()
                    scope.launch { sheetState.hide() }.invokeOnCompletion { viewModel.cancelEdit() }
                },
                onSave = ::save,
            )
            Hairline(inset = 0.dp)
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clearAndSetSemantics {
                contentDescription = "Date, ${model.dateLabel}. To change the date, delete this entry and log it again."
            }) {
                Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Date", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                    Text(
                        model.dateLabel,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
                Text(
                    "To change the date, delete this entry and log it again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
            Hairline()
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = model.rowLabel,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).clearAndSetSemantics { },
                )
                ValueArea(
                    state = viewModel.editText,
                    hint = null,
                    errorMessage = { viewModel.editError },
                    description = model.description,
                    stateDescription = null,
                    focusRequester = focus,
                    imeAction = ImeAction.Done,
                    onNext = {},
                    onFocused = {},
                    onDone = ::save,
                )
            }
            viewModel.editError?.let { message ->
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                )
            }
            Hairline()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .clickable(role = Role.Button, onClick = viewModel::requestDelete)
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text("Delete entry", style = MaterialTheme.typography.bodyLarge, color = colors.error)
            }
        }
    }
}

@Composable
internal fun DeleteDialog(model: DeleteConfirmModel, onCancel: () -> Unit, onDelete: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(model.title) },
        text = {
            Column {
                Text(model.body)
                model.extra?.let { Text(it, modifier = Modifier.padding(top = 8.dp)) }
            }
        },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        confirmButton = {
            Button(
                onClick = onDelete,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError,
                ),
            ) {
                Text("Delete")
            }
        },
    )
}
