package me.chinmaysingh.pewceps.feature.body.data.bmt

import me.chinmaysingh.pewceps.core.common.CM_PER_IN
import me.chinmaysingh.pewceps.core.common.KG_PER_LB
import me.chinmaysingh.pewceps.core.profile.Sex
import me.chinmaysingh.pewceps.feature.body.data.Site
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BmtCsvParserTest {
    private val parser = BmtCsvParser()

    @Test
    fun `parses full BMT export including metadata, height in feet-as-inches, and all 51 measurements`() {
        val export = parser.parse(SAMPLE_BMT_CSV, "measurements_Guest_20261214_131052.csv")

        assertEquals("measurements_Guest_20261214_131052.csv", export.fileName)
        assertEquals(Sex.MALE, export.profileSex)
        assertEquals(70.0 * CM_PER_IN, export.profileHeightCm!!, 1e-6)
        assertEquals(51, export.entries.size)
        assertEquals(4, export.distinctDates)
        assertEquals(LocalDate.of(2026, 9, 20), export.startDate)
        assertEquals(LocalDate.of(2026, 12, 11), export.endDate)
        assertEquals(0, export.unmappedRowCount)
        assertEquals(0, export.invalidRowCount)

        val firstWeight = export.entries.first { it.site == Site.WEIGHT && it.date == LocalDate.of(2026, 9, 20) }
        assertEquals(80.10, firstWeight.valueSi, 1e-6)
        val leftThigh = export.entries.first { it.site == Site.THIGH_LEFT && it.date == LocalDate.of(2026, 11, 27) }
        assertEquals(59.0, leftThigh.valueSi, 1e-6)
        val rightForearm = export.entries.first { it.site == Site.FOREARM_RIGHT && it.date == LocalDate.of(2026, 12, 11) }
        assertEquals(29.0, rightForearm.valueSi, 1e-6)
    }

    @Test
    fun `converts imperial weights, lengths, body fat, shoulders, and quoted notes`() {
        val q = '"'
        val csv = """
            # BMT Measurement Export
            # Sex: female
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Height,2026-10-01,165,cm,"Note with, comma and ${q}${q}quotes${q}${q}",HEIGHT,height,none
            Weight,2026-10-01,150.0,lbs,,WEIGHT,weight,none
            Body Fat,2026-10-01,22.5,%,,BODY_FAT,percentage,none
            Shoulders,2026-10-01,42.0,in,,SHOULDERS,length,none
        """.trimIndent()

        val export = parser.parse("\uFEFF$csv", "imperial.csv")

        assertEquals(Sex.FEMALE, export.profileSex)
        assertEquals(165.0, export.profileHeightCm!!, 1e-6)
        assertEquals(3, export.entries.size)
        assertEquals(150.0 * KG_PER_LB, export.entries.first { it.site == Site.WEIGHT }.valueSi, 1e-6)
        assertEquals(22.5, export.entries.first { it.site == Site.BODY_FAT }.valueSi, 1e-6)
        assertEquals(42.0 * CM_PER_IN, export.entries.first { it.site == Site.SHOULDER }.valueSi, 1e-6)
    }

    @Test
    fun `skips unmapped custom measurements and out-of-range rows while deduplicating same site and date`() {
        val csv = """
            # BMT Measurement Export
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Weight,2026-10-01,80.0,kg,,WEIGHT,weight,none
            Weight,2026-10-01,80.5,kg,,WEIGHT,weight,none
            Weight,2026-10-02,5.0,kg,,WEIGHT,weight,none
            Wrist,2026-10-02,17.0,cm,,CUSTOM_1,length,none
            Bicep,2026-10-02,35.0,cm,,BICEPS,length,none
        """.trimIndent()

        val export = parser.parse(csv, "mixed.csv")

        assertEquals(1, export.entries.size)
        assertEquals(80.5, export.entries.single().valueSi, 1e-6)
        assertEquals(1, export.invalidRowCount)
        assertEquals(2, export.unmappedRowCount)
        assertEquals(listOf("Wrist", "Bicep"), export.unmappedNames)
    }

    @Test
    fun `falls back to measurement name when DefinedKey is empty`() {
        val csv = """
            # BMT Measurement Export
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Left Bicep,2026-10-01,34.5,cm,,,,none
            Right Bicep,2026-10-01,34.0,cm,,,,none
        """.trimIndent()

        val export = parser.parse(csv, "fallback.csv")

        assertEquals(2, export.entries.size)
        assertEquals(34.5, export.entries.first { it.site == Site.BICEPS_LEFT }.valueSi, 1e-6)
        assertEquals(34.0, export.entries.first { it.site == Site.BICEPS_RIGHT }.valueSi, 1e-6)
    }

    @Test
    fun `handles decimal feet height`() {
        val csv = """
            # BMT Measurement Export
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Height,2026-10-01,5.83,feet,,HEIGHT,height,none
            Weight,2026-10-01,80.0,kg,,WEIGHT,weight,none
        """.trimIndent()

        val export = parser.parse(csv, "feet.csv")
        assertEquals(5.83 * 12.0 * CM_PER_IN, export.profileHeightCm!!, 1e-4)
    }

    @Test
    fun `non-BMT file throws NotBmtFile`() {
        assertFailsWith<BmtParseException.NotBmtFile> {
            parser.parse("foo,bar,baz\n1,2,3\n", "random.csv")
        }
    }

    @Test
    fun `BMT header with no supported measurements throws EmptyExport`() {
        val csv = """
            # BMT Measurement Export
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Wrist,2026-10-01,17.0,cm,,CUSTOM_1,length,none
        """.trimIndent()

        assertFailsWith<BmtParseException.EmptyExport> {
            parser.parse(csv, "empty.csv")
        }
    }

    @Test
    fun `nullable profileSex remains null when omitted`() {
        val csv = """
            # BMT Measurement Export
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Weight,2026-10-01,80.0,kg,,WEIGHT,weight,none
        """.trimIndent()

        val export = parser.parse(csv, "nosex.csv")
        assertNull(export.profileSex)
        assertNull(export.profileHeightCm)
    }

    companion object {
        val SAMPLE_BMT_CSV = """
            # BMT Measurement Export
            # User Data
            # Name: Guest
            # Age: 22
            # Sex: male
            # MeasurementSystem: metric
            # BodyFatMethod: navy
            # ActivityLevel: light
            # WeightGoal: lose
            #
            Measurement,Date,Value,Unit,Notes,DefinedKey,MeasurementType,LeftRight
            Height,2026-09-20,70.00,feet,,HEIGHT,height,none
            Weight,2026-09-20,80.10,kg,,WEIGHT,weight,none
            Weight,2026-10-17,79.80,kg,,WEIGHT,weight,none
            Weight,2026-11-27,81.50,kg,,WEIGHT,weight,none
            Waist,2026-09-20,85.00,cm,,WAIST,length,none
            Waist,2026-10-17,86.00,cm,,WAIST,length,none
            Waist,2026-11-27,88.30,cm,,WAIST,length,none
            Waist,2026-12-11,90.00,cm,,WAIST,length,none
            Neck,2026-09-20,36.50,cm,,NECK,length,none
            Neck,2026-10-17,36.00,cm,,NECK,length,none
            Neck,2026-11-27,38.30,cm,,NECK,length,none
            Neck,2026-12-11,37.00,cm,,NECK,length,none
            Hips,2026-09-20,98.50,cm,,HIPS,length,none
            Hips,2026-10-17,101.00,cm,,HIPS,length,none
            Hips,2026-11-27,99.50,cm,,HIPS,length,none
            Hips,2026-12-11,100.30,cm,,HIPS,length,none
            Left Thigh,2026-09-20,58.50,cm,,THIGHS,length,left
            Left Thigh,2026-10-17,57.00,cm,,THIGHS,length,left
            Left Thigh,2026-11-27,59.00,cm,,THIGHS,length,left
            Left Thigh,2026-12-11,57.00,cm,,THIGHS,length,left
            Right Thigh,2026-09-20,57.20,cm,,THIGHS,length,right
            Right Thigh,2026-10-17,58.00,cm,,THIGHS,length,right
            Right Thigh,2026-11-27,59.00,cm,,THIGHS,length,right
            Right Thigh,2026-12-11,56.50,cm,,THIGHS,length,right
            Left Calf,2026-09-20,32.20,cm,,CALVES,length,left
            Left Calf,2026-10-17,34.29,cm,,CALVES,length,left
            Left Calf,2026-11-27,36.00,cm,,CALVES,length,left
            Left Calf,2026-12-11,36.00,cm,,CALVES,length,left
            Right Calf,2026-09-20,32.20,cm,,CALVES,length,right
            Right Calf,2026-10-17,34.29,cm,,CALVES,length,right
            Right Calf,2026-11-27,34.50,cm,,CALVES,length,right
            Right Calf,2026-12-11,35.50,cm,,CALVES,length,right
            Chest,2026-09-20,100.00,cm,,CHEST,length,none
            Chest,2026-10-17,101.60,cm,,CHEST,length,none
            Chest,2026-11-27,100.00,cm,,CHEST,length,none
            Chest,2026-12-11,103.30,cm,,CHEST,length,none
            Left Bicep,2026-09-20,34.50,cm,,BICEPS,length,left
            Left Bicep,2026-10-17,34.61,cm,,BICEPS,length,left
            Left Bicep,2026-11-27,34.10,cm,,BICEPS,length,left
            Left Bicep,2026-12-11,35.20,cm,,BICEPS,length,left
            Right Bicep,2026-09-20,34.50,cm,,BICEPS,length,right
            Right Bicep,2026-10-17,34.29,cm,,BICEPS,length,right
            Right Bicep,2026-11-27,35.20,cm,,BICEPS,length,right
            Right Bicep,2026-12-11,34.50,cm,,BICEPS,length,right
            Left Forearm,2026-09-20,29.50,cm,,FOREARMS,length,left
            Left Forearm,2026-10-17,29.21,cm,,FOREARMS,length,left
            Left Forearm,2026-11-27,29.00,cm,,FOREARMS,length,left
            Left Forearm,2026-12-11,28.70,cm,,FOREARMS,length,left
            Right Forearm,2026-09-20,29.50,cm,,FOREARMS,length,right
            Right Forearm,2026-10-17,29.21,cm,,FOREARMS,length,right
            Right Forearm,2026-11-27,30.00,cm,,FOREARMS,length,right
            Right Forearm,2026-12-11,29.00,cm,,FOREARMS,length,right
        """.trimIndent()
    }
}
