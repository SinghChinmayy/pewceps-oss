package me.chinmaysingh.pewceps.feature.skincare.ui.routine

import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import me.chinmaysingh.pewceps.core.ui.component.AddAction
import me.chinmaysingh.pewceps.core.ui.component.EmptyState
import me.chinmaysingh.pewceps.core.ui.component.Hairline
import me.chinmaysingh.pewceps.core.ui.component.PushedTopBar
import me.chinmaysingh.pewceps.core.ui.component.SectionHeader
import me.chinmaysingh.pewceps.core.ui.icon.PewcepsIcons

private val ContentMaxWidth = 600.dp

@Composable
fun SkincareRoutine(
    onBack: () -> Unit,
    onAddProduct: () -> Unit,
    onEditProduct: (String) -> Unit,
    viewModel: RoutineViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    RoutineScreen(state, onBack, onAddProduct, onEditProduct)
}

@Composable
fun RoutineScreen(state: RoutineUiState, onBack: () -> Unit, onAddProduct: () -> Unit, onEditProduct: (String) -> Unit) {
    val listState = rememberLazyListState()
    val scrolled by remember { derivedStateOf { listState.canScrollBackward } }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        PushedTopBar("Plan", onBack, scrolled = scrolled) { AddAction("Add product", onAddProduct) }
        if (!state.loaded) return@Column
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            if (state.sections.isEmpty()) {
                EmptyState(
                    icon = PewcepsIcons.Skincare,
                    title = "No products yet",
                    body = "Tap + to add the products you use, and when you use them.",
                    modifier = Modifier.widthIn(max = ContentMaxWidth).padding(top = 8.dp),
                )
                return@Box
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize().navigationBarsPadding(),
            ) {
                state.sections.forEachIndexed { sectionIndex, section ->
                    item(key = "header-${section.period.key}", contentType = "header") {
                        SectionHeader(
                            title = section.period.label,
                            meta = section.rows.size.toString(),
                            top = if (sectionIndex == 0) 8.dp else 24.dp,
                        )
                    }
                    itemsIndexed(section.rows, key = { _, row -> "${section.period.key}-${row.id}" }, contentType = { _, _ -> "row" }) { index, row ->
                        PlanRowItem(row) { onEditProduct(row.id) }
                        if (index < section.rows.lastIndex) Hairline()
                    }
                }
            }
        }
    }
}

/** Two-line list row (4.3) with a chevron; opens the product. */
@Composable
private fun PlanRowItem(row: PlanRow, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = "Edit", onClick = onClick)
            .heightIn(min = 64.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(row.name, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
            Text(row.detail, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Icon(painterResource(PewcepsIcons.ChevronRight), contentDescription = null, tint = colors.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}
