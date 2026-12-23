package me.chinmaysingh.pewceps.core.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Scrim behind a sheet: 60% black in dark, 32% in light (design spec 2.8). No shadow anywhere. */
@Composable
fun sheetScrim(): Color {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return Color.Black.copy(alpha = if (dark) 0.6f else 0.32f)
}
