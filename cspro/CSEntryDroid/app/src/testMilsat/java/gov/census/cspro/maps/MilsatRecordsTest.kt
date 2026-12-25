package gov.census.cspro.maps

import gov.census.cspro.maps.MilsatRecords.CaseRef
import gov.census.cspro.maps.MilsatRecords.Record
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MilsatRecordsTest {
    private val point = """{"type":"Point","coordinates":[3.3,6.5]}"""
    private val line = """{"type":"LineString","coordinates":[[3.3,6.5],[3.4,6.6]]}"""

    @Test fun nextIdContinuesAfterTheHighest() {
        assertEquals(1, MilsatRecords.nextId(emptyList(), 0))
        assertEquals(8, MilsatRecords.nextId(listOf(Record(2, "f", point), Record(7, "f", point)), 0))
    }

    @Test fun nextIdDoesNotGoBackAfterShapesAreDropped() {
        assertEquals(10, MilsatRecords.nextId(listOf(Record(2, "f", point)), 9))
    }

    @Test fun highestNumberCountsPaddedKeysAndIgnoresOthers() {
        assertEquals(12, MilsatRecords.highestNumber(listOf("0007", "0012", "ab-3", "")))
    }

    @Test fun recordsSurviveTheRoundTrip() {
        val records = listOf(Record(1, "1889249", point), Record(2, "1889249", line))
        assertEquals(records, MilsatRecords.parse(MilsatRecords.format(records)))
    }

    @Test fun badStoredTextGivesNoRecords() {
        assertEquals(emptyList<Record>(), MilsatRecords.parse(null))
        assertEquals(emptyList<Record>(), MilsatRecords.parse("not json"))
    }

    @Test fun aPaddedCaseKeyFindsItsRecord() {
        val shown = MilsatRecords.resolve(listOf(Record(7, "f", line)), listOf(CaseRef("0007", "Case 7", null, null)), linked = true)
        assertEquals(listOf(MilsatRecords.Shown("0007", "Case 7", line)), shown)
    }

    @Test fun aCaseWithoutARecordFallsBackToItsLocation() {
        val shown = MilsatRecords.resolve(emptyList(), listOf(CaseRef("12", "Old", 6.5, 3.3)), linked = true)
        assertEquals(1, shown.size)
        assertEquals(3.3 to 6.5, MilsatAddValues.pointOf(shown[0].geoJson))
    }

    @Test fun aCaseWithNoShapeAndNoLocationIsLeftOut() {
        val cases = listOf(CaseRef("1", "a", null, null), CaseRef("2", "b", Double.NaN, Double.NaN), CaseRef("3", "c", 0.0, 0.0))
        assertEquals(emptyList<MilsatRecords.Shown>(), MilsatRecords.resolve(emptyList(), cases, linked = true))
    }

    @Test fun shapesWhoseCaseIsGoneAreDropped() {
        val records = listOf(Record(1, "f", point), Record(2, "f", point), Record(3, "f", point))
        assertEquals(listOf(1, 3), MilsatRecords.withoutMissing(records, listOf("0001", "0003")).map { it.id })
    }

    @Test fun aFormThatDoesNotLinkShapesNeverMatchesByKey() {
        val shown = MilsatRecords.resolve(listOf(Record(7, "f", line)), listOf(CaseRef("0007", "Case 7", null, null)), linked = false)
        assertEquals(emptyList<MilsatRecords.Shown>(), shown)
    }

    @Test fun anEmptyKeyIsNotCaseZero() {
        assertEquals("", MilsatRecords.normalizeKey("   "))
        assertEquals("0", MilsatRecords.normalizeKey("0000"))
    }

    @Test fun aStoredShapeWithABadIdIsSkipped() {
        val text = """[{"id":"x","geometry":"g"},{"id":3,"frameId":"f","geometry":"g"}]"""
        assertEquals(listOf(3), MilsatRecords.parse(text).map { it.id })
    }

    @Test fun aLineHasALengthAndAPointDoesNot() {
        val metres = MilsatAddValues.lengthOf(line)
        assertEquals(15_700.0, metres ?: 0.0, 300.0)
        assertNull(MilsatAddValues.lengthOf(point))
        assertNull(MilsatAddValues.lengthOf("""{"type":"LineString","coordinates":[[3.3],[3.4,6.6]]}"""))
    }
}
