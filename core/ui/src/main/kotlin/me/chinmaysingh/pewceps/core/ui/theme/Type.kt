package me.chinmaysingh.pewceps.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import me.chinmaysingh.pewceps.core.ui.R

/**
 * Inter, one variable TTF in res/font (design system 2.5). Weights come from variation settings, so
 * both files in the family are the same font. Created once.
 */
@OptIn(ExperimentalTextApi::class)
internal val InterFamily = FontFamily(
    Font(
        resId = R.font.inter_variable,
        weight = FontWeight.Normal,
        variationSettings = FontVariation.Settings(FontVariation.weight(400)),
    ),
    Font(
        resId = R.font.inter_variable,
        weight = FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(500)),
    ),
)

private val Regular = FontWeight.Normal
private val Medium = FontWeight.Medium

private val lineHeightStyle = LineHeightStyle(
    alignment = LineHeightStyle.Alignment.Center,
    trim = LineHeightStyle.Trim.None,
)

/** Letter spacing 0, tabular numbers, no colour (call sites pass colour). */
private fun style(size: Int, lineHeight: Int, weight: FontWeight) = TextStyle(
    fontFamily = InterFamily,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = 0.sp,
    fontFeatureSettings = "tnum",
    lineHeightStyle = lineHeightStyle,
)

/** The scale from design system 2.5. Unused display and headline slots copy the next size down. */
internal val PewcepsTypography = Typography(
    displayLarge = style(36, 40, Medium),
    displayMedium = style(36, 40, Medium),
    displaySmall = style(36, 40, Medium),
    headlineLarge = style(28, 34, Medium),
    headlineMedium = style(28, 34, Medium),
    headlineSmall = style(24, 28, Medium),
    titleLarge = style(20, 26, Medium),
    titleMedium = style(16, 22, Medium),
    titleSmall = style(14, 20, Medium),
    bodyLarge = style(16, 24, Regular),
    bodyMedium = style(14, 20, Regular),
    bodySmall = style(13, 18, Regular),
    labelLarge = style(14, 20, Medium),
    labelMedium = style(13, 16, Medium),
    labelSmall = style(12, 16, Medium),
)
