package gov.census.cspro.maps

import africa.milsat.loci.core.model.DataFromMap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MilsatAddValuesTest {
    private fun data(geometry: String, area: Double? = null, props: Map<String, Any?> = emptyMap()) =
        DataFromMap(featureGeometry = geometry, userLong = 3.0, userLat = 6.0, userDistance = 12.5, frameProperties = props, area = area)

    @Test fun pointGivesLonAndLat() {
        val values = MilsatAddValues.from("F1", data("""{"type":"Point","coordinates":[3.49,6.61]}"""))
        assertEquals("F1", values["milsat.frameId"])
        assertEquals("3.49", values["milsat.lon"])
        assertEquals("6.61", values["milsat.lat"])
        assertEquals("12.5", values["milsat.distance"])
    }

    @Test fun frameScalarsAreKeptAndNestedValuesDropped() {
        val values = MilsatAddValues.from("F1", data("""{"type":"Point","coordinates":[1,2]}""",
            props = mapOf("name" to "Ward 4", "count" to 7, "nested" to mapOf("a" to 1), "none" to null)))
        assertEquals("Ward 4", values["milsat.frame.name"])
        assertEquals("7", values["milsat.frame.count"])
        assertFalse(values.containsKey("milsat.frame.nested"))
        assertFalse(values.containsKey("milsat.frame.none"))
    }

    @Test fun nonPointHasNoCoordinates() {
        val values = MilsatAddValues.from("F1", data("""{"type":"Polygon","coordinates":[]}""", area = 90.0))
        assertNull(values["milsat.lat"])
        assertEquals("90.0", values["milsat.area"])
    }

    @Test fun badGeoJsonDoesNotThrow() {
        assertNull(MilsatAddValues.pointOf("not json"))
    }

    @Test fun frameIdAcceptsLettersAndDigitsOnly() {
        assertTrue(MilsatAddValues.isValidFrameId("1889249"))
        assertTrue(MilsatAddValues.isValidFrameId("Ab12"))
        assertFalse(MilsatAddValues.isValidFrameId(""))
        assertFalse(MilsatAddValues.isValidFrameId("12-3"))
        assertFalse(MilsatAddValues.isValidFrameId("bbox:3.4,6.6"))
        assertFalse(MilsatAddValues.isValidFrameId("12 3"))
    }

    @Test fun filterStripsSigns() {
        assertEquals("bbox3463466", MilsatAddValues.onlyLettersAndDigits("bbox:3.4,6.3-466"))
    }

    @Test fun theFrameThePointFellInIsReported() {
        val d = data("""{"type":"Point","coordinates":[1,2]}""", props = mapOf("frameId" to "F2"))
        assertEquals("F2", MilsatAddValues.frameIdOf(d, "F1"))
    }

    @Test fun withoutAFrameIdInThePropertiesTheFallbackIsUsed() {
        assertEquals("F1", MilsatAddValues.frameIdOf(data("""{"type":"Point","coordinates":[1,2]}"""), "F1"))
    }
}
