package me.chinmaysingh.pewceps.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** Colours Material 3 has no slot for (design system 2.1). */
@Immutable
class PewcepsColors(
    /** Grey hint inside an input: the last earlier value. Never used for saved data. */
    val textSuggested: Color,
    /** Disabled controls only, never data. */
    val textDisabled: Color,
    /** Done states: a product used, a dose taken (design system 2.3). Never a fill behind a body value. */
    val success: Color,
    /** Hints and stalled states (design system 2.3). Always icon + text, never a fill. */
    val warning: Color,
)

internal val PewcepsDarkExtraColors = PewcepsColors(
    textSuggested = Color(0xFF8F8F95),
    textDisabled = Color(0xFF5F5F65),
    success = Color(0xFF4CC38A),
    warning = Color(0xFFF0845C),
)

internal val PewcepsLightExtraColors = PewcepsColors(
    textSuggested = Color(0xFF66666D),
    textDisabled = Color(0xFFA1A1A8),
    success = Color(0xFF16803C),
    warning = Color(0xFFB9461A),
)

val LocalPewcepsColors = staticCompositionLocalOf { PewcepsDarkExtraColors }
