package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Value chip (4.15): 40 tall in a 48 target, radius 8. Selected fills `primaryContainer`. [subtitle] adds a
 * second line (the step tiles), and the chip grows to fit it.
 */
@Composable
fun ValueChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    spoken: String? = null,
    /** [Role.RadioButton] for a one-of-many choice (steps, skin feel); [Role.Checkbox] when several can be on. */
    chipRole: Role = Role.Checkbox,
    /** Tighter side padding, for four tiles in one row. */
    compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp)
            .semantics {
                role = chipRole
                this.selected = selected
                if (spoken != null) contentDescription = spoken
            },
        shape = RoundedCornerShape(8.dp),
        color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
        contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
        border = BorderStroke(1.dp, if (selected) colors.primaryContainer else colors.outlineVariant),
    ) {
        Column(
            modifier = Modifier.heightIn(min = 40.dp).padding(horizontal = if (compact) 4.dp else 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** Tag chip (4.15): 32 tall stadium in a 48 target, multi-select, no check mark. */
@Composable
fun TagChip(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, spoken: String? = null) {
    val colors = MaterialTheme.colorScheme
    Box(modifier.heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
        Surface(
            selected = selected,
            onClick = onClick,
            modifier = Modifier.semantics {
                role = Role.Checkbox
                this.selected = selected
                if (spoken != null) contentDescription = spoken
            },
            shape = CircleShape,
            color = if (selected) colors.primaryContainer else colors.surfaceContainerHigh,
            contentColor = if (selected) colors.onPrimaryContainer else colors.onSurface,
            border = BorderStroke(1.dp, if (selected) colors.primaryContainer else colors.outlineVariant),
        ) {
            Box(Modifier.heightIn(min = 32.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.Center) {
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
    }
}
