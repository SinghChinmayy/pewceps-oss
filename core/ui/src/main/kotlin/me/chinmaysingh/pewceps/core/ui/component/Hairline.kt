package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 1 dp separator in the hairline colour. [inset] is the start inset (16 between rows, 0 for bars). */
@Composable
fun Hairline(modifier: Modifier = Modifier, inset: Dp = 16.dp) {
    HorizontalDivider(
        modifier = modifier.padding(start = inset),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}
