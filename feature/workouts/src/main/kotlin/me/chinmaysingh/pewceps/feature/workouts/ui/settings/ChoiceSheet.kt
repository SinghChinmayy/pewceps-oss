package me.chinmaysingh.pewceps.feature.workouts.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.chinmaysingh.pewceps.core.ui.component.sheetScrim
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.PewcepsSpacing

/** One line of a [ChoiceSheet]. */
data class ChoiceOption<T>(val value: T, val label: String)

/**
 * The one choice sheet for every value row: a title, one line of explanation and a radio list with a check on the current
 * option. Selecting applies the choice and closes the sheet; swiping it away changes nothing.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> ChoiceSheet(
    title: String,
    explanation: String,
    options: List<ChoiceOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
) {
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
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                modifier = Modifier.padding(horizontal = PewcepsSpacing.l).semantics { heading() },
            )
            Text(
                explanation,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = PewcepsSpacing.l, vertical = PewcepsSpacing.xs),
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).selectableGroup().padding(top = PewcepsSpacing.s)) {
                options.forEach { option ->
                    val isSelected = option.value == selected
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .selectable(
                                selected = isSelected,
                                role = Role.RadioButton,
                                onClick = {
                                    onSelect(option.value)
                                    scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
                                },
                            )
                            .padding(horizontal = PewcepsSpacing.l),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(option.label, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface, modifier = Modifier.weight(1f))
                        if (isSelected) {
                            Icon(painterResource(PewcepsIcons.Check), contentDescription = null, tint = colors.primary, modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}
