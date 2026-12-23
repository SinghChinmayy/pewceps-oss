package me.chinmaysingh.pewceps.feature.body.ui.measurements

import androidx.compose.runtime.Immutable
import me.chinmaysingh.pewceps.feature.body.ui.format.bodyRows

/** One metric chip: [key] is the body row key ("weight", "biceps"). */
@Immutable
data class MetricChip(val key: String, val name: String)

/** Key of the first chip: every metric, grouped by day. It is the default view. */
const val ALL_KEY = "all"

/** The chip row: "All", then one chip per body row, in display order. */
val metricChips: List<MetricChip> = listOf(MetricChip(ALL_KEY, "All")) + bodyRows.map { MetricChip(it.key, it.name) }

/** Everything the screen draws, already formatted. */
@Immutable
data class MeasurementsUiState(
    val metricKey: String,
    val metricName: String,
    val range: MeasurementRange,
    val body: MeasurementsBody,
) {
    /** "Weight History", or "History" for the all view. */
    val historyTitle: String get() = if (metricKey == ALL_KEY) "History" else "$metricName History"
}

sealed interface MeasurementsBody {
    /** Before the first emission. The frame is drawn, the chart area and the list stay blank. */
    data object Loading : MeasurementsBody

    data object Error : MeasurementsBody

    /** No entry at all for the metric. [line] is "No weight entries yet". */
    data class Empty(val line: String) : MeasurementsBody

    @Immutable
    data class Content(val chart: ChartModel, val history: HistoryModel) : MeasurementsBody

    /** The all view: no chart, every entry of every metric grouped by day, newest day first. */
    @Immutable
    data class Log(val days: List<DayModel>) : MeasurementsBody
}

/** One day of the all view. [label] is "Today", "Yesterday", "Tue 8 Dec". */
@Immutable
data class DayModel(val key: Long, val label: String, val entries: List<DayEntryModel>)

/** One entry in the all view. [id] is the measurement id. */
@Immutable
data class DayEntryModel(
    val id: String,
    /** "Weight", "Left biceps". */
    val name: String,
    /** "80.0 kg". */
    val value: String,
    /** "Weight, 80.0 kilograms." */
    val description: String,
)

/** A value on the chart scale or a day on the time scale, with its drawn text. */
@Immutable
data class AxisLabel(val position: Double, val label: String)

@Immutable
data class ChartPoint(val day: Long, val value: Double)

/** One line on the chart. [side] is "Left" or "Right" for a pair, null for a single metric. */
@Immutable
data class ChartSeries(val side: String?, val points: List<ChartPoint>)

/** One date on the chart, with the readout text for it: "79.8 kg" or "L 38.5 · R 38.1 cm", and "Oct 20". */
@Immutable
data class ChartColumn(val day: Long, val value: String, val date: String)

@Immutable
data class ChartModel(
    val series: List<ChartSeries>,
    /** Ascending by day. Empty when the range holds no entry. */
    val columns: List<ChartColumn>,
    val axis: YAxis,
    val yTicks: List<AxisLabel>,
    val xTicks: List<AxisLabel>,
    /** The days the x axis spans. */
    val minDay: Long,
    val maxDay: Long,
    /** Spoken description of the whole chart. */
    val summary: String,
) {
    val isPair: Boolean get() = series.size == 2
}

sealed interface HistoryModel {
    @Immutable
    data class Single(val rows: List<HistoryRowModel>) : HistoryModel

    @Immutable
    data class Pair(val rows: List<PairRowModel>) : HistoryModel
}

/** One entry of a single metric. [id] is the measurement id. */
@Immutable
data class HistoryRowModel(
    val id: String,
    /** Epoch day of the entry; rows of one day sit together under one header. */
    val dayKey: Long,
    /** "Today", "Sat 5 Dec": the day header over the rows of that day. */
    val date: String,
    /** "Weight". */
    val name: String,
    /** "80.0 kg". */
    val value: String,
    /** "Today, 80.0 kilograms, down 0.4 kilograms versus 5 Dec." */
    val description: String,
)

/** One side of a pair on one date. [id] is null when that side has no entry that day: the cell is a dash and is not clickable. */
@Immutable
data class PairCell(val id: String?, val text: String, val description: String)

/** One row of a pair, left and right side by side. A day with several entries has several rows: the n-th newest left with the n-th newest right. [key] is unique per row, [dayKey] is the epoch day. */
@Immutable
data class PairRowModel(val key: String, val dayKey: Long, val date: String, val left: PairCell, val right: PairCell)

/** The entry open in the edit sheet. */
@Immutable
data class EditorModel(
    val id: String,
    /** "Edit weight", "Edit left biceps". */
    val title: String,
    val dateLabel: String,
    /** "Weight (kg)", "Left biceps (cm)". */
    val rowLabel: String,
    /** "Weight, kilograms", "Biceps, left, centimetres". */
    val description: String,
)

@Immutable
data class DeleteConfirmModel(val title: String, val body: String, val extra: String?)

sealed interface MeasurementsEvent {
    data object DeleteFailed : MeasurementsEvent
}
