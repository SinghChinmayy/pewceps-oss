package me.chinmaysingh.pewceps.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider

/** App theme. Follows the system dark/light setting. Dynamic colour is deliberately off. */
@Composable
fun PewcepsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) PewcepsDarkColorScheme else PewcepsLightColorScheme,
        typography = PewcepsTypography,
        shapes = PewcepsShapes,
    ) {
        CompositionLocalProvider(
            LocalPewcepsSpacing provides PewcepsSpacing,
            LocalPewcepsColors provides if (darkTheme) PewcepsDarkExtraColors else PewcepsLightExtraColors,
            content = content,
        )
    }
}
