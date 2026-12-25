package gov.census.cspro.maps

import africa.milsat.loci.core.model.DrawGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MilsatAddConfigTest {
    @Test fun readsGeometryAndEnforcement() {
        val config = MilsatAddConfig.parse("""{"geometry":"polygon","enforceGeofencing":false}""")
        assertEquals(DrawGeometry.POLYGON, config.geometry)
        assertFalse(config.enforceGeofencing)
    }

    @Test fun missingFileOrBadJsonKeepsDefaults() {
        for (text in listOf(null, "", "not json", "{}", """{"geometry":"circle"}""")) {
            val config = MilsatAddConfig.parse(text)
            assertEquals(DrawGeometry.POINT, config.geometry)
            assertTrue(config.enforceGeofencing)
        }
    }

    @Test fun caseIdLinkIsOffUnlessAskedFor() {
        assertFalse(MilsatAddConfig.parse("""{"geometry":"polygon"}""").caseIdIsRecordNumber)
        assertTrue(MilsatAddConfig.parse("""{"caseIdIsRecordNumber":true}""").caseIdIsRecordNumber)
    }
}
