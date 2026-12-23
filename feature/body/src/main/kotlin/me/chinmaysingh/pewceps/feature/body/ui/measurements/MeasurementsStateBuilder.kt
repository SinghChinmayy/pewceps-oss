package me.chinmaysingh.pewceps.feature.body.ui.measurements

import me.chinmaysingh.pewceps.core.profile.Profile
import me.chinmaysingh.pewceps.feature.body.data.Measurement
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.SiteKind
import me.chinmaysingh.pewceps.feature.body.ui.format.BodyRow
import me.chinmaysingh.pewceps.feature.body.ui.format.MeasurementFormat
import me.chinmaysingh.pewceps.feature.body.ui.format.fullName
import me.chinmaysingh.pewceps.feature.body.ui.format.sideName
import java.time.Clock
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private const val DASH = "—"
private const val X_TICK_COUNT = 4
private val chartDay = DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH)
private val chartDayOtherYear = DateTimeFormatter.ofPattern("MMM d ''yy", Locale.ENGLISH)

/**
 * Builds the whole screen body for one metric from stored SI data. Pure: runs on a background dispatcher.
 * [lists] holds one list per site of [row] (left, then right), each newest first, every entry of the site.
 * The chart plots one point per day, the newest entry of that day; the history lists every entry.
 */
internal fun buildMeasurementsState(
    row: BodyRow,
    range: MeasurementRange,
    lists: List<List<Measurement>>,
    profile: Profile,
    clock: Clock,
): MeasurementsUiState {
    val body = if (lists.all { it.isEmpty() }) {
        MeasurementsBody.Empty("No ${row.name.lowercase()} entries yet")
    } else {
        val cutoff = range.cutoff(LocalDate.now(clock))
        val daily = lists.map { list -> list.distinctBy { it.date } }
        val visible = daily.map { list -> if (cutoff == null) list else list.filter { it.date >= cutoff } }
        MeasurementsBody.Content(
            chart = buildChart(row, visible, profile, clock),
            history = buildHistory(row, lists, profile, clock),
        )
    }
    return MeasurementsUiState(row.key, row.name, range, body)
}

private fun chartDate(date: LocalDate, clock: Clock): String =
    (if (date.year == LocalDate.now(clock).year) chartDay else chartDayOtherYear).format(date)

private fun chartDate(epochDay: Long, clock: Clock): String = chartDate(LocalDate.ofEpochDay(epochDay), clock)

private fun buildChart(row: BodyRow, lists: List<List<Measurement>>, profile: Profile, clock: Clock): ChartModel {
    val sites = row.sites
    val series = sites.mapIndexed { index, site ->
        ChartSeries(
            side = if (row.isPair) site.sideName else null,
            points = lists[index].asReversed().map { ChartPoint(it.date.toEpochDay(), MeasurementFormat.displayValue(site, it.valueSi, profile)) },
        )
    }
    val days = lists.flatten().map { it.date.toEpochDay() }.distinct().sorted()
    if (days.isEmpty()) {
        return ChartModel(series, emptyList(), yAxis(0.0, 0.0), emptyList(), emptyList(), 0, 0, "${row.name}, no entries in this period")
    }
    val minDay = days.first()
    val maxDay = days.last()
    val bySite = lists.map { list -> list.associateBy { it.date.toEpochDay() } }
    val unit = MeasurementFormat.unitLabel(sites.first(), profile)
    val columns = days.map { day ->
        val value = if (row.isPair) {
            val left = bySite[0][day]?.let { MeasurementFormat.inputText(sites[0], it.valueSi, profile) }
            val right = bySite[1][day]?.let { MeasurementFormat.inputText(sites[1], it.valueSi, profile) }
            "L ${left ?: DASH} · R ${right ?: DASH} $unit"
        } else {
            MeasurementFormat.display(sites[0], bySite[0].getValue(day).valueSi, profile)
        }
        ChartColumn(day, value, chartDate(day, clock))
    }
    val values = series.flatMap { it.points }.map { it.value }
    val axis = yAxis(values.min(), values.max())
    val decimals = tickDecimals(axis.ticks)
    val yTicks = axis.ticks.map { AxisLabel(it, tickText(it, decimals, sites.first(), unit)) }
    val xTicks = xTickDays(minDay, maxDay, X_TICK_COUNT).map { AxisLabel(it.toDouble(), chartDate(it, clock)) }
    val first = columns.first()
    val last = columns.last()
    val count = if (columns.size == 1) "1 entry" else "${columns.size} entries"
    val summary = if (columns.size == 1) {
        "${row.name}, $count, ${first.value} on ${first.date}"
    } else {
        "${row.name}, $count, from ${first.value} on ${first.date} to ${last.value} on ${last.date}"
    }
    return ChartModel(series, columns, axis, yTicks, xTicks, minDay, maxDay, summary)
}

/** 0 when every tick is whole, else 1, else 2. */
private fun tickDecimals(ticks: List<Double>): Int = when {
    ticks.all { it == Math.rint(it) } -> 0
    ticks.all { Math.rint(it * 10) / 10 == it } -> 1
    else -> 2
}

private fun tickText(value: Double, decimals: Int, site: Site, unit: String): String {
    val number = String.format(Locale.ROOT, "%.${decimals}f", value)
    return if (site.kind == SiteKind.PERCENT) "$number%" else "$number $unit"
}

private fun buildHistory(row: BodyRow, lists: List<List<Measurement>>, profile: Profile, clock: Clock): HistoryModel =
    if (row.isPair) {
        val cells = row.sites.indices.map { sideCells(row.sites[it], lists[it], profile, clock) }
        val days = cells.flatMap { it.keys }.distinct().sortedDescending()
        HistoryModel.Pair(
            days.flatMap { day ->
                val date = MeasurementFormat.dateLabel(LocalDate.ofEpochDay(day), clock)
                val left = cells[0][day].orEmpty()
                val right = cells[1][day].orEmpty()
                (0 until maxOf(left.size, right.size)).map { index ->
                    PairRowModel(
                        key = "$day:$index",
                        dayKey = day,
                        date = date,
                        left = left.getOrNull(index) ?: missingCell(date, "left"),
                        right = right.getOrNull(index) ?: missingCell(date, "right"),
                    )
                }
            },
        )
    } else {
        val site = row.sites.single()
        HistoryModel.Single(
            lists.single().mapIndexed { index, entry ->
                val older = lists.single().getOrNull(index + 1)
                val date = MeasurementFormat.dateLabel(entry.date, clock)
                HistoryRowModel(
                    id = entry.id,
                    dayKey = entry.date.toEpochDay(),
                    date = date,
                    name = site.fullName,
                    value = MeasurementFormat.display(site, entry.valueSi, profile),
                    description = "$date, ${spokenEntry(site, entry, older, profile, clock)}.",
                )
            },
        )
    }

private fun missingCell(date: String, side: String) = PairCell(id = null, text = DASH, description = "$date, $side, no entry.")

/** Cells of one side grouped by epoch day, newest first within a day; each is described against the next older entry. */
private fun sideCells(site: Site, list: List<Measurement>, profile: Profile, clock: Clock): Map<Long, List<PairCell>> =
    list.mapIndexed { index, entry ->
        val date = MeasurementFormat.dateLabel(entry.date, clock)
        val side = site.sideName.orEmpty().lowercase()
        entry.date.toEpochDay() to PairCell(
            id = entry.id,
            text = MeasurementFormat.display(site, entry.valueSi, profile),
            description = "$date, $side, ${spokenEntry(site, entry, list.getOrNull(index + 1), profile, clock)}.",
        )
    }.groupBy({ it.first }, { it.second })

/** The all view: every entry of every site grouped by day. [all] is newest day first, newest first within a day. */
internal fun buildLogState(all: List<Measurement>, range: MeasurementRange, profile: Profile, clock: Clock): MeasurementsUiState {
    val body = if (all.isEmpty()) {
        MeasurementsBody.Empty("No measurements yet")
    } else {
        MeasurementsBody.Log(
            all.groupBy { it.date.toEpochDay() }.map { (day, entries) ->
                DayModel(
                    key = day,
                    label = MeasurementFormat.dateLabel(LocalDate.ofEpochDay(day), clock),
                    entries = entries.map { entry ->
                        val name = entry.site.fullName
                        DayEntryModel(
                            id = entry.id,
                            name = name,
                            value = MeasurementFormat.display(entry.site, entry.valueSi, profile),
                            description = "$name, ${MeasurementFormat.inputText(entry.site, entry.valueSi, profile)} " +
                                "${MeasurementFormat.spokenUnit(entry.site, profile)}.",
                        )
                    },
                )
            },
        )
    }
    return MeasurementsUiState(ALL_KEY, "All", range, body)
}

/** "80.0 kilograms, down 0.4 kilograms versus 5 Dec" or "80.0 kilograms, first entry". */
private fun spokenEntry(site: Site, entry: Measurement, older: Measurement?, profile: Profile, clock: Clock): String {
    val value = "${MeasurementFormat.inputText(site, entry.valueSi, profile)} ${MeasurementFormat.spokenUnit(site, profile)}"
    if (older == null) return "$value, first entry"
    val change = spokenChange(site, entry.valueSi - older.valueSi, profile)
    return "$value, $change versus ${MeasurementFormat.shortDate(older.date, clock)}"
}

/** "down 0.4 kilograms", "up 0.2 centimetres", "no change". */
internal fun spokenChange(site: Site, delta: Double, profile: Profile): String {
    val number = MeasurementFormat.signedNumber(site, delta, profile) ?: return "no change"
    val direction = if (delta > 0) "up" else "down"
    return "$direction ${number.drop(1)} ${MeasurementFormat.spokenDeltaUnit(site, profile)}"
}
