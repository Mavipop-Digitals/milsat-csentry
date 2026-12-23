package gov.census.cspro.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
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

    private val layer = "https://services.example.com/arcgis/rest/services/Frames/FeatureServer/0"
    private fun frames(url: String = layer, field: String = "frame_id") = MilsatArcGisFrames(url, field, null)

    @Test fun loci_keepsTheKeyItAlwaysHadSoSavedListsAreStillFound() {
        assertEquals("frames:/data/app/", MilsatFrames.key("/data/app/", MilsatFrames.sourceOf(null)))
        assertEquals("frames:", MilsatFrames.key(null, MilsatFrames.LOCI))
    }

    @Test fun anArcGisLayerHasItsOwnList() {
        val loci = MilsatFrames.key("/a/", MilsatFrames.LOCI)
        val arcgis = MilsatFrames.key("/a/", MilsatFrames.sourceOf(frames()))
        assertNotEquals(loci, arcgis)
        assertTrue(arcgis, arcgis.startsWith("frames-arcgis:"))
    }

    @Test fun anotherLayerAnotherIdFieldOrAnotherFolderIsAnotherList() {
        val base = MilsatFrames.key("/a/", MilsatFrames.sourceOf(frames()))
        assertNotEquals(base, MilsatFrames.key("/a/", MilsatFrames.sourceOf(frames(url = "https://services.example.com/arcgis/rest/services/Other/FeatureServer/0"))))
        assertNotEquals(base, MilsatFrames.key("/a/", MilsatFrames.sourceOf(frames(field = "EA_CODE"))))
        assertNotEquals(base, MilsatFrames.key("/b/", MilsatFrames.sourceOf(frames())))
        assertEquals(base, MilsatFrames.key("/a/", MilsatFrames.sourceOf(MilsatArcGisFrames(layer, "frame_id", "a-token"))))
    }

    @Test fun aFolderNamedLikeASourceCannotReachAnotherSourcesList() {
        // A LOCI list for a folder literally named "arcgis:..." must not collide with an ArcGIS list.
        val tricky = MilsatFrames.key("arcgis:$layer#frame_id|/a/", MilsatFrames.LOCI)
        assertNotEquals(tricky, MilsatFrames.key("/a/", MilsatFrames.sourceOf(frames())))
    }

    @Test fun theSourceFollowsTheFormsConfig() {
        val dir = java.nio.file.Files.createTempDirectory("milsat").toFile()
        try {
            assertEquals(MilsatFrames.LOCI, MilsatFrames.sourceFor(dir.path + "/"))
            java.io.File(dir, "milsat.json").writeText("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""")
            assertEquals("arcgis:$layer#frame_id", MilsatFrames.sourceFor(dir.path + "/"))
            java.io.File(dir, "milsat.json").writeText("""{"geometry":"point"}""")
            assertEquals(MilsatFrames.LOCI, MilsatFrames.sourceFor(dir.path + "/"))
            assertEquals(MilsatFrames.LOCI, MilsatFrames.sourceFor(null))
        } finally { dir.deleteRecursively() }
    }
}
