package me.chinmaysingh.pewceps.feature.body.data.bmt

import me.chinmaysingh.pewceps.core.common.CM_PER_IN
import me.chinmaysingh.pewceps.core.common.LengthUnit
import me.chinmaysingh.pewceps.core.common.WeightUnit
import me.chinmaysingh.pewceps.core.common.toCm
import me.chinmaysingh.pewceps.core.common.toKg
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Site
import me.chinmaysingh.pewceps.feature.body.data.SiteKind
import me.chinmaysingh.pewceps.feature.body.data.isValid
import java.io.InputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

/**
 * Parses CSV files exported by Body Measurement Tracker (BMT).
 *
 * Expected format: optional `#` metadata header lines (`# BMT Measurement Export`, `# Sex: male`, ...),
 * followed by the CSV column header (`Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight`)
 * and measurement rows.
 */
class BmtCsvParser @Inject constructor() {
    fun parse(stream: InputStream, fileName: String): BmtExport {
        val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        return parse(text, fileName)
    }

    fun parse(rawText: String, fileName: String): BmtExport {
        val cleaned = rawText.removePrefix("\uFEFF")
        val lines = cleaned.lineSequence().toList()
        if (lines.isEmpty()) throw BmtParseException.NotBmtFile()

        var hasBmtBanner = false
        var profileSex: Sex? = null
        var headerIndex = -1

        for ((index, rawLine) in lines.withIndex()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                val comment = line.removePrefix("#").trim()
                if (comment.contains("BMT Measurement Export", ignoreCase = true)) {
                    hasBmtBanner = true
                }
                parseSexComment(comment)?.let { profileSex = it }
                continue
            }
            headerIndex = index
            break
        }

        if (headerIndex < 0) throw BmtParseException.NotBmtFile()

        val headerFields = parseCsvLine(lines[headerIndex]).map { it.trim().lowercase(Locale.ROOT) }
        val columns = ColumnIndex.fromHeader(headerFields) ?: throw BmtParseException.NotBmtFile()
        if (!hasBmtBanner && !columns.hasBmtColumns) {
            throw BmtParseException.NotBmtFile()
        }

        val dedupedEntries = LinkedHashMap<Pair<Site, LocalDate>, BmtEntry>()
        val unmappedNames = linkedSetOf<String>()
        var unmappedRowCount = 0
        var invalidRowCount = 0
        var bestHeight: Pair<LocalDate, Double>? = null

        for (i in (headerIndex + 1) until lines.size) {
            val line = lines[i].trim()
            if (line.isEmpty() || line.startsWith("#")) continue

            val row = parseCsvLine(line)
            val measurement = row.field(columns.measurement)
            val dateRaw = row.field(columns.date)
            val valueRaw = row.field(columns.value)
            val unit = row.field(columns.unit)
            val definedKey = row.field(columns.definedKey)
            val measurementType = row.field(columns.measurementType)
            val leftRight = row.field(columns.leftRight)

            val date = parseDate(dateRaw)
            val numericValue = parseNumber(valueRaw)
            if (date == null || numericValue == null) {
                invalidRowCount++
                continue
            }

            if (isHeightRow(definedKey, measurementType, measurement)) {
                val heightCm = convertHeightToCm(numericValue, unit)
                if (heightCm != null && heightCm in HEIGHT_CM_RANGE) {
                    val currentBest = bestHeight
                    if (currentBest == null || !date.isBefore(currentBest.first)) {
                        bestHeight = date to heightCm
                    }
                } else {
                    invalidRowCount++
                }
                continue
            }

            val site = mapToSite(definedKey, leftRight, measurement)
            if (site == null) {
                unmappedRowCount++
                if (measurement.isNotBlank()) unmappedNames += measurement
                continue
            }

            val valueSi = convertToSi(site.kind, numericValue, unit)
            if (valueSi == null || !site.isValid(valueSi)) {
                invalidRowCount++
                continue
            }

            dedupedEntries[site to date] = BmtEntry(site = site, date = date, valueSi = valueSi)
        }

        val entries = dedupedEntries.values.sortedWith(compareBy<BmtEntry> { it.date }.thenBy { it.site.ordinal })
        if (entries.isEmpty()) throw BmtParseException.EmptyExport()

        return BmtExport(
            fileName = fileName,
            entries = entries,
            profileSex = profileSex,
            profileHeightCm = bestHeight?.second,
            unmappedNames = unmappedNames.toList(),
            unmappedRowCount = unmappedRowCount,
            invalidRowCount = invalidRowCount,
        )
    }

    private fun parseSexComment(comment: String): Sex? {
        if (!comment.startsWith("Sex:", ignoreCase = true)) return null
        return when (comment.substringAfter(':').trim().lowercase(Locale.ROOT)) {
            "male", "m" -> Sex.MALE
            "female", "f" -> Sex.FEMALE
            else -> null
        }
    }

    private fun isHeightRow(definedKey: String, measurementType: String, measurement: String): Boolean =
        definedKey.equals("HEIGHT", ignoreCase = true) ||
            measurementType.equals("height", ignoreCase = true) ||
            measurement.trim().equals("height", ignoreCase = true)

    private fun mapToSite(definedKey: String, leftRight: String, measurement: String): Site? {
        val side = resolveSide(leftRight, measurement)
        val key = definedKey.trim().uppercase(Locale.ROOT)
        when (key) {
            "WEIGHT" -> return Site.WEIGHT
            "BODY_FAT", "BODYFAT", "BODY_FAT_PERCENTAGE" -> return Site.BODY_FAT
            "NECK" -> return Site.NECK
            "SHOULDERS", "SHOULDER" -> return Site.SHOULDER
            "CHEST" -> return Site.CHEST
            "WAIST" -> return Site.WAIST
            "HIPS", "HIP" -> return Site.HIP
            "BICEPS", "BICEP" -> return pairSite(side, Site.BICEPS_LEFT, Site.BICEPS_RIGHT)
            "FOREARMS", "FOREARM" -> return pairSite(side, Site.FOREARM_LEFT, Site.FOREARM_RIGHT)
            "THIGHS", "THIGH" -> return pairSite(side, Site.THIGH_LEFT, Site.THIGH_RIGHT)
            "CALVES", "CALF" -> return pairSite(side, Site.CALF_LEFT, Site.CALF_RIGHT)
        }

        val normalizedName = measurement.trim().lowercase(Locale.ROOT)
            .replace(Regex("""^(left|right|l|r)\s+"""), "")
            .trim()
        return when (normalizedName) {
            "weight", "body weight", "bodyweight" -> Site.WEIGHT
            "body fat", "bodyfat", "body fat %", "body fat percentage" -> Site.BODY_FAT
            "neck" -> Site.NECK
            "shoulder", "shoulders" -> Site.SHOULDER
            "chest" -> Site.CHEST
            "waist" -> Site.WAIST
            "hip", "hips" -> Site.HIP
            "bicep", "biceps" -> pairSite(side, Site.BICEPS_LEFT, Site.BICEPS_RIGHT)
            "forearm", "forearms" -> pairSite(side, Site.FOREARM_LEFT, Site.FOREARM_RIGHT)
            "thigh", "thighs" -> pairSite(side, Site.THIGH_LEFT, Site.THIGH_RIGHT)
            "calf", "calves" -> pairSite(side, Site.CALF_LEFT, Site.CALF_RIGHT)
            else -> null
        }
    }

    private fun resolveSide(leftRight: String, measurement: String): Side? =
        when (leftRight.trim().lowercase(Locale.ROOT)) {
            "left", "l" -> Side.LEFT
            "right", "r" -> Side.RIGHT
            else -> {
                val lower = measurement.trim().lowercase(Locale.ROOT)
                when {
                    lower.startsWith("left ") || lower.startsWith("l ") -> Side.LEFT
                    lower.startsWith("right ") || lower.startsWith("r ") -> Side.RIGHT
                    else -> null
                }
            }
        }

    private fun pairSite(side: Side?, left: Site, right: Site): Site? = when (side) {
        Side.LEFT -> left
        Side.RIGHT -> right
        null -> null
    }

    private fun convertToSi(kind: SiteKind, value: Double, unitRaw: String): Double? {
        val unit = unitRaw.trim().lowercase(Locale.ROOT)
        return when (kind) {
            SiteKind.MASS -> when (unit) {
                "kg", "kgs", "kilogram", "kilograms" -> value
                "lb", "lbs", "pound", "pounds" -> WeightUnit.LB.toKg(value)
                "g", "gram", "grams" -> value / 1000.0
                else -> null
            }
            SiteKind.PERCENT -> when (unit) {
                "%", "percent", "percentage", "" -> value
                else -> null
            }
            SiteKind.LENGTH -> when (unit) {
                "cm", "centimeter", "centimeters", "centimetre", "centimetres" -> value
                "in", "inch", "inches" -> LengthUnit.IN.toCm(value)
                "mm", "millimeter", "millimeters", "millimetre", "millimetres" -> value / 10.0
                "m", "meter", "meters", "metre", "metres" -> value * 100.0
                else -> null
            }
        }
    }

    private fun convertHeightToCm(value: Double, unitRaw: String): Double? {
        val unit = unitRaw.trim().lowercase(Locale.ROOT)
        return when (unit) {
            "cm", "centimeter", "centimeters", "centimetre", "centimetres" -> value
            "m", "meter", "meters", "metre", "metres" -> value * 100.0
            "in", "inch", "inches" -> LengthUnit.IN.toCm(value)
            "feet", "foot", "ft" -> when {
                // BMT exports total inches with unit "feet" when height was entered in ft/in (e.g., 70.00,feet = 5'10").
                value in 39.0..99.0 -> LengthUnit.IN.toCm(value)
                value in 3.0..8.5 -> value * 12.0 * CM_PER_IN
                value in HEIGHT_CM_RANGE -> value
                else -> null
            }
            else -> null
        }
    }

    private fun parseDate(raw: String): LocalDate? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return runCatching { LocalDate.parse(trimmed, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
            ?: runCatching { LocalDate.parse(trimmed, SLASH_DATE_FORMAT) }.getOrNull()
    }

    private fun parseNumber(raw: String): Double? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        return trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
    }

    private fun List<String>.field(index: Int): String =
        if (index in indices) this[index] else ""

    private enum class Side { LEFT, RIGHT }

    private data class ColumnIndex(
        val measurement: Int,
        val date: Int,
        val value: Int,
        val unit: Int,
        val notes: Int,
        val definedKey: Int,
        val measurementType: Int,
        val leftRight: Int,
    ) {
        val hasBmtColumns: Boolean get() = definedKey >= 0 && measurementType >= 0 && leftRight >= 0

        companion object {
            fun fromHeader(headers: List<String>): ColumnIndex? {
                val measurement = headers.indexOf("measurement")
                val date = headers.indexOf("date")
                val value = headers.indexOf("value")
                val unit = headers.indexOf("unit")
                if (measurement < 0 || date < 0 || value < 0 || unit < 0) return null
                return ColumnIndex(
                    measurement = measurement,
                    date = date,
                    value = value,
                    unit = unit,
                    notes = headers.indexOf("notes"),
                    definedKey = headers.indexOf("definedkey"),
                    measurementType = headers.indexOf("measurementtype"),
                    leftRight = headers.indexOf("leftright"),
                )
            }
        }
    }

    private companion object {
        val HEIGHT_CM_RANGE = 100.0..250.0
        val SLASH_DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)

        fun parseCsvLine(line: String): List<String> {
            val fields = mutableListOf<String>()
            val current = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val ch = line[i]
                if (inQuotes) {
                    if (ch == '"') {
                        if (i + 1 < line.length && line[i + 1] == '"') {
                            current.append('"')
                            i++
                        } else {
                            inQuotes = false
                        }
                    } else {
                        current.append(ch)
                    }
                } else {
                    when (ch) {
                        '"' -> inQuotes = true
                        ',' -> {
                            fields += current.toString()
                            current.clear()
                        }
                        else -> current.append(ch)
                    }
                }
                i++
            }
            fields += current.toString()
            return fields
        }
    }
}
