package me.chinmaysingh.pewceps.feature.skincare.ui.today

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.component.AccentTextButton
import me.chinmaysingh.pewceps.core.ui.component.SectionHeader

/**
 * "My products": a header with the count and an Add action, then one chip per product in a row that scrolls sideways.
 * Tapping a chip opens that product.
 */
@Composable
internal fun MyProductsSection(
    products: List<ProductChipState>,
    onOpenProduct: (id: String) -> Unit,
    onAddProduct: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        SectionHeader(
            title = "My products",
            meta = products.size.takeIf { it > 0 }?.toString(),
            top = 0.dp,
            action = { AccentTextButton("Add", onAddProduct, modifier = Modifier.semantics { contentDescription = "Add product" }) },
        )
        if (products.isEmpty()) {
            Text(
                text = "No products yet",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                products.forEach { product -> ProductChip(product, onClick = { onOpenProduct(product.id) }) }
            }
        }
    }
}

@Composable
private fun ProductChip(product: ProductChipState, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = "Product: ${product.name}" },
        shape = MaterialTheme.shapes.small,
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        border = BorderStroke(1.dp, colors.outlineVariant),
    ) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = product.name,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 160.dp),
            )
        }
    }
}
