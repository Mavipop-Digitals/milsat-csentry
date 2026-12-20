package gov.census.cspro.maps

import org.junit.Assert.assertEquals
import org.junit.Test

class MilsatFramesTest {
    @Test fun commasSeparateFramesAndSpacesAreIgnored() {
        assertEquals(listOf("1889249", "1889250", "A7"), MilsatFrames.parse(" 1889249 ,1889250,, A7 ").ids)
    }

    @Test fun duplicatesAreDroppedAndOrderIsKept() {
        assertEquals(listOf("B2", "A1"), MilsatFrames.parse("B2, A1, B2").ids)
    }

    @Test fun badTokensAreReportedNotKept() {
        val parsed = MilsatFrames.parse("12, a-b, 34!")
        assertEquals(listOf("12"), parsed.ids)
        assertEquals(listOf("a-b", "34!"), parsed.invalid)
    }

    @Test fun emptyTextGivesNoFrames() {
        assertEquals(emptyList<String>(), MilsatFrames.parse(null).ids)
        assertEquals(emptyList<String>(), MilsatFrames.parse("  , ").ids)
    }

    @Test fun formatRoundTrips() {
        assertEquals(listOf("1", "2"), MilsatFrames.parse(MilsatFrames.format(listOf("1", "2"))).ids)
    }
}
