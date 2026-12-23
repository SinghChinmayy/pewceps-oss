package me.chinmaysingh.pewceps.feature.body.ui.log

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.KeyboardActionHandler
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.core.ui.theme.LocalPewcepsColors
import me.chinmaysingh.pewceps.feature.body.ui.format.MeasurementFormat

private const val NO_HINT = "—"

private val sanitizeInput = InputTransformation {
    val text = asCharSequence().toString()
    val clean = MeasurementFormat.sanitize(text)
    if (clean != text) replace(0, length, clean)
}

/**
 * The one input surface of the log and edit sheets (design spec 2.1 item 6). No box at rest. On focus
 * the "plate" (fill + amber border) is drawn in the draw phase from the focus state, so a focus change
 * redraws this node and recomposes nothing. An error keeps the plate with an error border.
 */
@Composable
internal fun ValueArea(
    state: TextFieldState,
    hint: String?,
    errorMessage: () -> String?,
    description: String,
    stateDescription: String?,
    focusRequester: FocusRequester,
    imeAction: ImeAction,
    onNext: () -> Unit,
    onFocused: () -> Unit,
    modifier: Modifier = Modifier,
    /** The Done action. Null closes the keyboard (the log sheet); the edit sheet saves. */
    onDone: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusManager = LocalFocusManager.current
    val message = errorMessage()
    val hasError = message != null

    val plateFill = colors.surfaceContainerHigh
    val focusBorder = colors.primary
    val errorBorder = colors.error

    LaunchedEffect(focused) {
        if (focused) state.edit { selectAll() }
    }

    BasicTextField(
        state = state,
        modifier = modifier
            .widthIn(min = 72.dp, max = 96.dp)
            .heightIn(min = 48.dp)
            .focusRequester(focusRequester)
            .onFocusChanged { if (it.isFocused) onFocused() }
            .drawBehind {
                if (focused || hasError) {
                    val plateHeight = 40.dp.toPx()
                    val top = (size.height - plateHeight) / 2f
                    val radius = CornerRadius(8.dp.toPx())
                    val stroke = 1.5.dp.toPx()
                    if (focused) {
                        drawRoundRect(plateFill, Offset(0f, top), Size(size.width, plateHeight), radius)
                    }
                    drawRoundRect(
                        color = if (hasError) errorBorder else focusBorder,
                        topLeft = Offset(stroke / 2f, top + stroke / 2f),
                        size = Size(size.width - stroke, plateHeight - stroke),
                        cornerRadius = radius,
                        style = Stroke(stroke),
                    )
                }
            }
            .semantics {
                contentDescription = description
                if (stateDescription != null && state.text.isEmpty()) this.stateDescription = stateDescription
                if (message != null) error(message)
            },
        inputTransformation = sanitizeInput,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = if (hasError) colors.error else colors.onSurface,
            textAlign = TextAlign.End,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = imeAction),
        onKeyboardAction = KeyboardActionHandler {
            when {
                imeAction == ImeAction.Next -> onNext()
                onDone != null -> onDone()
                else -> focusManager.clearFocus()
            }
        },
        lineLimits = TextFieldLineLimits.SingleLine,
        interactionSource = interaction,
        cursorBrush = SolidColor(colors.primary),
        decorator = { innerTextField ->
            // Hint and value share one cell: the hint never takes width from the value and never wraps.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 8.dp),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (state.text.isEmpty()) {
                    Text(
                        text = hint ?: NO_HINT,
                        style = MaterialTheme.typography.bodyLarge,
                        color = LocalPewcepsColors.current.textSuggested,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                innerTextField()
            }
        },
    )
}
