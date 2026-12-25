package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisRequest
import africa.milsat.loci.core.arcgis.ArcGisResponse
import africa.milsat.loci.core.arcgis.ArcGisTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MilsatArcGisFramesTest {
    private val layer = "https://services.example.com/arcgis/rest/services/Frames/FeatureServer/0"

    private fun feature(id: String, asNumber: Boolean = false) =
        """{"attributes":{"frame_id":${if (asNumber) id else "\"$id\""},"name":"n"},"geometry":{"rings":[[[3,6],[3,7],[4,7],[4,6],[3,6]]]}}"""

    private fun page(vararg ids: String, asNumber: Boolean = false) =
        """{"spatialReference":{"wkid":4326},"features":[${ids.joinToString(",") { feature(it, asNumber) }}]}"""

    private class Fake(val answer: (ArcGisRequest) -> ArcGisResponse) : ArcGisTransport {
        val seen = ArrayList<ArcGisRequest>()
        override fun post(request: ArcGisRequest): ArcGisResponse { seen += request; return answer(request) }
    }

    @Test fun noFramesObjectMeansFramesComeFromLoci() {
        for (text in listOf(null, "", "not json", "{}", """{"arcgis":{"layerUrl":"$layer"}}""", """{"arcgis":{"frames":{}}}""", """{"arcgis":{"frames":{"layerUrl":" "}}}""")) {
            assertNull(text, MilsatArcGisFrames.parse(text, "build"))
        }
    }

    @Test fun theIdFieldDefaultsToFrameIdAndFramesNeedNoCaseLayer() {
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        assertEquals("frame_id", frames.idField)
        assertEquals(layer, frames.layerUrl)
        assertEquals("FID", MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","idField":"FID"}}}""", "")!!.idField)
        assertEquals("frame_id", MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","idField":null}}}""", "")!!.idField)
    }

    @Test fun tokenComesFromFramesThenArcgisThenTheBuild() {
        assertEquals("f", MilsatArcGisFrames.parse("""{"arcgis":{"token":"a","frames":{"layerUrl":"$layer","token":"f"}}}""", "b")!!.token)
        assertEquals("a", MilsatArcGisFrames.parse("""{"arcgis":{"token":"a","frames":{"layerUrl":"$layer"}}}""", "b")!!.token)
        assertEquals("b", MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "b", "example.com")!!.token)
        assertNull("the build token stays off hosts it does not name", MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "b")!!.token)
        assertNull(MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", " ", "example.com")!!.token)
        assertNull("an empty token opts out", MilsatArcGisFrames.parse("""{"arcgis":{"token":"a","frames":{"layerUrl":"$layer","token":""}}}""", "b", "example.com")!!.token)
        assertNull("a non-string token is not text", MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","token":false}}}""", "")!!.token)
        assertTrue("s3cr3t" !in MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","token":"s3cr3t"}}}""", "")!!.toString())
    }

    @Test fun loadsTheFramesAskedForAndReportsTheOnesTheLayerLacks() {
        val transport = Fake { ArcGisResponse(200, page("1889249")) }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","token":"T"}}}""", "")!!
        val result = MilsatArcGisFramesLoader.load(frames, listOf("1889249", "77x"), transport)
        assertEquals(listOf("1889249"), result.workAreas.map { it.id })
        assertEquals(listOf("77x"), result.missing)
        assertEquals("1889249", result.workAreas.single().properties["frameId"])
        val request = transport.seen.single()
        assertEquals("frame_id IN ('1889249','77x')", request.form["where"])
        assertEquals("Bearer T", request.headers["X-Esri-Authorization"])
    }

    @Test fun aNumericIdFieldIsAskedAgainUnquoted() {
        val transport = Fake { request ->
            if ("'" in request.form.getValue("where")) ArcGisResponse(200, """{"error":{"code":400,"message":"Unable to complete operation."}}""")
            else ArcGisResponse(200, page("1889249", asNumber = true))
        }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        val result = MilsatArcGisFramesLoader.load(frames, listOf("1889249"), transport)
        assertEquals(listOf("1889249"), result.workAreas.map { it.id })
        assertEquals(listOf("frame_id IN ('1889249')", "frame_id IN (1889249)"), transport.seen.map { it.form["where"] })
        assertTrue(result.missing.isEmpty())
        assertEquals("1889249", result.workAreas.single().properties["frameId"])
    }

    @Test fun onANumericLayerTheNumericIdsLoadAndTheOthersAreMissing() {
        val transport = Fake { request ->
            if ("'" in request.form.getValue("where")) ArcGisResponse(200, """{"error":{"code":400,"message":"bad"}}""") else ArcGisResponse(200, page("1889249", asNumber = true))
        }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        val result = MilsatArcGisFramesLoader.load(frames, listOf("1889249", "77x", "1889249"), transport)
        assertEquals(listOf("1889249"), result.workAreas.map { it.id })
        assertEquals(listOf("77x"), result.missing)
        assertEquals("frame_id IN (1889249)", transport.seen.last().form["where"])
    }

    @Test fun aLeadingZeroOrADifferentCaseIsNotReportedMissing() {
        val zeros = Fake { ArcGisResponse(200, page("1889249", asNumber = true)) }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        assertTrue(MilsatArcGisFramesLoader.load(frames, listOf("001889249"), zeros).missing.isEmpty())
        val cased = Fake { ArcGisResponse(200, page("AB12")) }
        assertTrue(MilsatArcGisFramesLoader.load(frames, listOf("ab12"), cased).missing.isEmpty())
    }

    @Test fun aFailedRetryShowsItsOwnErrorUnlessItWasRefusedToo() {
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        val timedOut = Fake { request ->
            if ("'" in request.form.getValue("where")) ArcGisResponse(200, """{"error":{"code":400,"message":"bad"}}""") else ArcGisResponse(503, "down")
        }
        try { MilsatArcGisFramesLoader.load(frames, listOf("1"), timedOut); fail("expected an error") } catch (e: africa.milsat.loci.core.arcgis.ArcGisException) {
            assertEquals(africa.milsat.loci.core.arcgis.ArcGisErrorKind.SERVER, e.kind)
        }
    }

    @Test fun manyIdsGoInBoundedChunks() {
        val transport = Fake { ArcGisResponse(200, page()) }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        val ids = (1..450).map { "A$it" }
        val result = MilsatArcGisFramesLoader.load(frames, ids, transport)
        assertEquals(3, transport.seen.size)
        assertEquals(450, result.missing.size)
        assertTrue(MilsatArcGisFramesLoader.load(frames, emptyList(), Fake { error("no request") }).workAreas.isEmpty())
    }

    @Test fun framesCanNameALayerOnTheServiceAndAnotherFieldName() {
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"serviceUrl":"https://services.example.com/arcgis/rest/services/S/FeatureServer","frames":{"layer":"0","idField":"EA_CODE"}}}""", "")!!
        assertEquals("https://services.example.com/arcgis/rest/services/S/FeatureServer/0", frames.layerUrl)
        val transport = Fake { ArcGisResponse(200, page()) }
        MilsatArcGisFramesLoader.load(frames, listOf("5"), transport)
        assertEquals("EA_CODE IN ('5')", transport.seen.single().form["where"])
        assertNull(MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layer":"0"}}}""", ""))
    }

    @Test fun anIdWithLettersIsNotRetriedUnquoted() {
        val transport = Fake { ArcGisResponse(200, """{"error":{"code":400,"message":"bad"}}""") }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        try { MilsatArcGisFramesLoader.load(frames, listOf("A1"), transport); fail("expected an error") } catch (_: africa.milsat.loci.core.arcgis.ArcGisException) {}
        assertEquals(1, transport.seen.size)
    }

    @Test fun anIdFieldThatIsNotAFieldNameOrAnIdWithQuotesNeverReachesTheQuery() {
        val transport = Fake { ArcGisResponse(200, page()) }
        val bad = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer","idField":"x) OR 1=1 --"}}}""", "")!!
        try { MilsatArcGisFramesLoader.load(bad, listOf("1"), transport); fail("expected a refusal") } catch (_: IllegalArgumentException) {}
        val good = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        try { MilsatArcGisFramesLoader.load(good, listOf("1' OR '1'='1"), transport); fail("expected a refusal") } catch (_: IllegalArgumentException) {}
        assertTrue(transport.seen.isEmpty())
    }

    @Test fun anEmptyTokenInArcgisOptsOutOfTheBuildTokenForNestedBlocks() {
        assertNull(MilsatArcGisFrames.parse("""{"arcgis":{"token":"","frames":{"layerUrl":"$layer"}}}""", "b", "example.com")!!.token)
        assertNull(MilsatArcGisConfig.parse("""{"arcgis":{"token":"","cases":{"layerUrl":"$layer"}}}""", "b", "example.com")!!.token)
    }

    @Test fun onceALayerIsKnownNumericLaterChunksSkipTheQuotedAskAndNeverFailOnLetters() {
        val transport = Fake { request ->
            if ("'" in request.form.getValue("where")) ArcGisResponse(200, """{"error":{"code":400,"message":"bad"}}""") else ArcGisResponse(200, page("1", asNumber = true))
        }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        val ids = (1..200).map { "$it" } + (1..200).map { "L$it" }
        val result = MilsatArcGisFramesLoader.load(frames, ids, transport)
        assertEquals("quoted then unquoted for the first chunk, nothing for the letters", 2, transport.seen.size)
        assertEquals(200, result.missing.count { it.startsWith("L") })
    }

    @Test fun cancellingStopsBeforeTheNextChunk() {
        val transport = Fake { ArcGisResponse(200, page()) }
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"frames":{"layerUrl":"$layer"}}}""", "")!!
        var calls = 0
        MilsatArcGisFramesLoader.load(frames, (1..450).map { "A$it" }, transport) { calls++ >= 1 }
        assertEquals(1, transport.seen.size)
    }
}
