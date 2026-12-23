package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons

/**
 * Pushed-screen app bar (design system 4.1): back arrow, left-aligned title, actions at the end.
 * Switches to `surfaceContainer` with a bottom hairline when content scrolls under it.
 */
@Composable
fun PushedTopBar(
    title: String,
    onBack: () -> Unit,
    scrolled: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (scrolled) colors.surfaceContainer else colors.background,
        animationSpec = tween(200),
        label = "pushedTopBar",
    )
    Column(Modifier.fillMaxWidth().background(container).statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).semantics { contentDescription = "Back" }) {
                Icon(painterResource(PewcepsIcons.ArrowBack), contentDescription = null, tint = colors.onSurface)
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            )
            actions()
        }
        if (scrolled) Hairline(inset = 0.dp)
    }
}

/** App-bar `add` icon button (48 target, 24 icon, `onSurfaceVariant`). */
@Composable
fun AddAction(label: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp).semantics { contentDescription = label }) {
        Icon(painterResource(PewcepsIcons.Add), contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
