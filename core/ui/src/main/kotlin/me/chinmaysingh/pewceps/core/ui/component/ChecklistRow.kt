package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors

/** The state of one checklist row: not answered yet, done (used, taken), or skipped on purpose. */
enum class ChecklistState { Open, Done, Skipped }

/**
 * Checklist row (design system 4.17): the checkbox and name toggle the item; "Skip" sits on the right in plain sight.
 * A skipped item hides its checkbox, shows a dash, [skippedDetail] and "Undo skip". Used by skincare routines and
 * meds doses, so both read the same.
 *
 * [description] is the whole row's TalkBack sentence. [onToggle] flips Open and Done; [onSkip] gets `true` to skip
 * and `false` to undo.
 */
@Composable
fun ChecklistRow(
    name: String,
    detail: String,
    state: ChecklistState,
    description: String,
    onToggle: () -> Unit,
    onSkip: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    skippedDetail: String = "Skipped today",
) {
    val colors = MaterialTheme.colorScheme
    val done = state == ChecklistState.Done
    val skipped = state == ChecklistState.Skipped
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        val label: @Composable () -> Unit = {
            Column(Modifier.weight(1f, fill = true).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (skipped) colors.onSurfaceVariant else colors.onSurface,
                )
                Text(
                    text = if (skipped) skippedDetail else detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        if (skipped) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Icon(painterResource(PewcepsIcons.Remove), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(24.dp))
                }
                label()
            }
        } else {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 56.dp)
                    .toggleable(value = done, role = Role.Checkbox, onValueChange = { onToggle() })
                    .semantics(mergeDescendants = true) { contentDescription = description }
                    .padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    Checkbox(
                        checked = done,
                        onCheckedChange = null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = LocalPewcepsColors.current.success,
                            uncheckedColor = colors.outline,
                            checkmarkColor = colors.surface,
                        ),
                    )
                }
                label()
            }
        }
        TextButton(
            onClick = { onSkip(!skipped) },
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = if (skipped) "Undo skip: $name" else "Skip today: $name" },
            colors = ButtonDefaults.textButtonColors(contentColor = if (skipped) colors.primary else colors.onSurfaceVariant),
        ) {
            Text(if (skipped) "Undo skip" else "Skip", style = MaterialTheme.typography.labelLarge)
        }
        // The button's own 12 dp padding plus this puts its text on the 16 dp gutter.
        Spacer(Modifier.width(4.dp))
    }
}
