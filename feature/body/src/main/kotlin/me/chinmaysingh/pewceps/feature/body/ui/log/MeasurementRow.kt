package me.chinmaysingh.pewceps.feature.body.ui.log

import me.chinmaysingh.pewceps.core.ui.component.Hairline
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import me.chinmaysingh.pewceps.feature.body.data.Site

/** What the form rows need from the sheet: the view model, one focus requester per site, the last focus. */
@Stable
internal class LogForm(val viewModel: LogSheetViewModel) {
    val requesters: Map<Site, FocusRequester> = Site.entries.associateWith { FocusRequester() }
    var lastFocused: Site? = null

    fun focus(site: Site) {
        runCatching { requesters.getValue(site).requestFocus() }
    }

    fun focusNext(site: Site) {
        Site.entries.getOrNull(site.ordinal + 1)?.let(::focus)
    }
}

/** Font scale at which a pair stacks into three lines (design spec 2.1 item 7). */
private const val STACK_FONT_SCALE = 1.3f

@Composable
internal fun MeasurementRow(row: LogRowModel, form: LogForm, showHairline: Boolean, modifier: Modifier = Modifier) {
    val stacked = row.sides.size == 2 && LocalDensity.current.fontScale >= STACK_FONT_SCALE
    Column(modifier.fillMaxWidth()) {
        when {
            row.sides.size == 1 -> SingleRow(row, form)
            stacked -> StackedPairRow(row, form)
            else -> PairRow(row, form)
        }
        RowNotes(row, form)
        if (showHairline) Hairline()
    }
}

@Composable
private fun SingleRow(row: LogRowModel, form: LogForm) {
    val side = row.sides.single()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 16.dp)
            .tapToFocus { form.focus(side.site) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowLabel(row, Modifier.weight(1f))
        Input(side, form)
    }
}

@Composable
private fun PairRow(row: LogRowModel, form: LogForm) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, end = 16.dp)
            .tapToFocus { form.focus(row.sides.first().site) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowLabel(row, Modifier.weight(1f))
        row.sides.forEachIndexed { index, side ->
            if (index > 0) Spacer(Modifier.width(24.dp))
            Row(
                modifier = Modifier.tapToFocus { form.focus(side.site) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SideLetter(side.letter.orEmpty())
                Input(side, form)
            }
        }
    }
}

@Composable
private fun StackedPairRow(row: LogRowModel, form: LogForm) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        RowLabel(row, Modifier.heightIn(min = 48.dp).padding(top = 8.dp))
        row.sides.forEach { side ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(start = 16.dp)
                    .tapToFocus { form.focus(side.site) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = side.sideName.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f).clearAndSetSemantics { },
                )
                Input(side, form)
            }
        }
    }
}

/** "Weight (kg)": the unit once, in brackets, in the secondary colour. Hidden from TalkBack (the input says it). */
@Composable
private fun RowLabel(row: LogRowModel, modifier: Modifier = Modifier) {
    Row(modifier.clearAndSetSemantics { }, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = row.name,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = " (${row.unit})",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SideLetter(letter: String) {
    Text(
        text = letter,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.clearAndSetSemantics { },
    )
}

@Composable
private fun Input(side: LogSideModel, form: LogForm) {
    val site = side.site
    ValueArea(
        state = form.viewModel.fields.getValue(site),
        hint = side.hint,
        errorMessage = { form.viewModel.errorFor(site) },
        description = side.description,
        stateDescription = side.stateDescription,
        focusRequester = form.requesters.getValue(site),
        imeAction = if (site == Site.entries.last()) ImeAction.Done else ImeAction.Next,
        onNext = { form.focusNext(site) },
        onFocused = { form.lastFocused = site },
    )
}

/** Error lines under a row. They appear in place, no animation. */
@Composable
private fun RowNotes(row: LogRowModel, form: LogForm) {
    val vm = form.viewModel
    val lines = row.sides.mapNotNull { side -> vm.errorFor(side.site)?.let { it to true } }
    if (lines.isEmpty()) return
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { (text, isError) ->
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { if (isError) liveRegion = LiveRegionMode.Polite },
            )
        }
    }
}

/** A tap anywhere on the row focuses its input. No ripple and no semantics: the input is the accessible node. */
private fun Modifier.tapToFocus(onTap: () -> Unit): Modifier =
    pointerInput(Unit) { detectTapGestures { onTap() } }
