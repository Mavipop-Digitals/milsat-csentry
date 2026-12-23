package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisSeverity
import africa.milsat.loci.core.arcgis.ArcGisProblemKind
import africa.milsat.loci.core.arcgis.ArcGisProblem
import africa.milsat.loci.core.arcgis.ArcGisCheckReport
import africa.milsat.loci.core.arcgis.ArcGisEditor
import africa.milsat.loci.core.arcgis.ArcGisPushStatus
import africa.milsat.loci.core.arcgis.ArcGisRequest
import africa.milsat.loci.core.arcgis.ArcGisResponse
import africa.milsat.loci.core.arcgis.ArcGisTransport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MilsatArcGisTest {
    private val layer = "https://services.example.com/arcgis/rest/services/Cases/FeatureServer/0"
    private val polygon = """{"type":"Polygon","coordinates":[[[3,6],[3,7],[4,7],[4,6],[3,6]]]}"""

    @Test fun noArcgisObjectMeansNoSending() {
        for (text in listOf(null, "", "not json", "{}", """{"geometry":"polygon"}""", """{"arcgis":{}}""", """{"arcgis":{"layerUrl":"  "}}""")) {
            assertNull(text, MilsatArcGisConfig.parse(text, "build"))
        }
    }

    @Test fun readsTheLayerAndFieldNames() {
        val config = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","keyField":"CASE","frameIdField":"FRAME","areaField":"AREA_M2","lengthField":"LEN_M"}}""", "")!!
        assertEquals(layer, config.layerUrl)
        assertEquals("CASE", config.fields.keyField)
        assertEquals("FRAME", config.fields.frameIdField)
        assertEquals("AREA_M2", config.fields.areaField)
        assertEquals("LEN_M", config.fields.lengthField)
        assertEquals("OBJECTID", config.fields.objectIdField)
        assertEquals("CASE_KEY", MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer"}}""", "")!!.fields.keyField)
    }

    @Test fun theFilesTokenWinsOverTheBuildToken() {
        assertEquals("file", MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","token":"file"}}""", "build", "example.com")!!.token)
        assertEquals("build", MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer"}}""", "build", "example.com")!!.token)
        assertNull(MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","token":" "}}""", " ", "example.com")!!.token)
    }

    @Test fun theBuildTokenGoesOnlyToTheHostsTheBuildNames() {
        val text = """{"arcgis":{"layerUrl":"https://evil.test/arcgis/rest/services/C/FeatureServer/0"}}"""
        assertNull(MilsatArcGisConfig.parse(text, "build", "example.com")!!.token)
        assertNull(MilsatArcGisConfig.parse(text, "build")!!.token)
        assertEquals("build", MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"https://services.arcgis.com/x/arcgis/rest/services/C/FeatureServer/0"}}""", "build")!!.token)
        assertNull("a look-alike host", MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"https://notarcgis.com/x/rest/services/C/FeatureServer/0"}}""", "build")!!.token)
    }

    @Test fun casesCanNameALayerOnTheService() {
        val text = """{"arcgis":{"serviceUrl":"https://services.example.com/arcgis/rest/services/S/FeatureServer/","cases":{"layer":"2","keyField":"CASE"}}}"""
        val config = MilsatArcGisConfig.parse(text, "")!!
        assertEquals("https://services.example.com/arcgis/rest/services/S/FeatureServer/2", config.layerUrl)
        assertEquals("CASE", config.fields.keyField)
        assertNull(MilsatArcGisConfig.parse("""{"arcgis":{"serviceUrl":"$layer","cases":{"layer":"x"}}}""", ""))
        assertNull(MilsatArcGisConfig.parse("""{"arcgis":{"serviceUrl":"$layer"}}""", ""))
    }

    @Test fun aJsonNullIsTreatedAsMissingNotAsTheTextNull() {
        val config = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","token":null,"keyField":null}}""", "build", "example.com")!!
        assertEquals("build", config.token)
        assertEquals("CASE_KEY", config.fields.keyField)
        assertNull(MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":null}}""", ""))
    }

    @Test fun theConfigNeverPrintsItsToken() {
        val config = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","token":"SECRET"}}""", "")!!
        assertTrue(!config.toString().contains("SECRET"))
    }

    @Test fun aBadLayerUrlIsRefusedWhenCredentialsAreBuilt() {
        val config = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"http://example.com/a/FeatureServer/0"}}""", "")!!
        try { config.credentials(); throw AssertionError("expected a refusal") } catch (_: IllegalArgumentException) { }
    }

    @Test fun onlyRecordsWithACaseCount() {
        val records = (1..4).map { MilsatRecords.Record(it, "F", polygon) }
        assertEquals(listOf(1, 2, 4), MilsatArcGis.saved(records, listOf("0001", "0002", "0004")).map { it.id })
        assertTrue(MilsatArcGis.saved(records, emptyList()).isEmpty())
    }

    @Test fun anEditCarriesAKeyThatIsUniquePerPhone() {
        val edit = MilsatArcGis.edit(MilsatRecords.Record(7, "1889249", polygon, 1234.5), "ab12cd34")
        assertEquals("ab12cd34-7", edit.key)
        assertEquals("1889249", edit.frameId)
        assertEquals(1234.5, edit.area!!, 0.0)
        assertNull(edit.length)
        assertNull(MilsatArcGis.edit(MilsatRecords.Record(1, "", polygon), "x").frameId)
    }

    @Test fun theSummaryNamesOnlyWhatHappened() {
        assertNull(MilsatArcGis.summary(0, 0, 0, false))
        assertEquals("2 sent to ArcGIS", MilsatArcGis.summary(2, 0, 0, false))
        assertEquals("1 sent to ArcGIS, 1 refused by the layer, 3 waiting for a connection", MilsatArcGis.summary(1, 1, 3, false))
        assertTrue(MilsatArcGis.summary(5, 0, 0, true)!!.contains("token"))
    }

    @Test fun answersSurviveARoundTrip() {
        val answers = mapOf(1 to MilsatArcGis.Answer(MilsatArcGis.SENT, "ab"), 9 to MilsatArcGis.Answer(MilsatArcGis.REJECTED))
        assertEquals(answers, MilsatArcGis.parseAnswers(MilsatArcGis.formatAnswers(answers)))
        assertEquals(mapOf(3 to MilsatArcGis.Answer(MilsatArcGis.SENT)), MilsatArcGis.parseAnswers("""{"3":"sent"}"""))
        assertTrue(MilsatArcGis.parseAnswers("garbage").isEmpty())
        assertTrue(MilsatArcGis.parseAnswers(null).isEmpty())
    }

    @Test fun aNonFiniteAreaDoesNotBreakSaving() {
        val loaded = MilsatRecords.parse(MilsatRecords.format(listOf(MilsatRecords.Record(1, "F", polygon, Double.NaN))))
        assertNull(loaded.single().area)
    }

    @Test fun aRecordKeepsItsAreaAndAnOlderRecordWithoutOneStillLoads() {
        val saved = MilsatRecords.format(listOf(MilsatRecords.Record(1, "F", polygon, 50.0), MilsatRecords.Record(2, "F", polygon)))
        val loaded = MilsatRecords.parse(saved)
        assertEquals(50.0, loaded[0].area!!, 0.0)
        assertNull(loaded[1].area)
        assertNull(MilsatRecords.parse("""[{"id":3,"frameId":"F","geometry":"{}"}]""")[0].area)
    }

    @Test fun anEditReachesTheLayerWithItsKeyAndFields() {
        val seen = ArrayList<ArcGisRequest>()
        val transport = object : ArcGisTransport {
            override fun post(request: ArcGisRequest): ArcGisResponse {
                seen += request
                return if ("applyEdits" in request.url) ArcGisResponse(200, """{"addResults":[{"success":true,"objectId":11}]}""")
                else ArcGisResponse(200, """{"features":[]}""")
            }
        }
        val config = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer","token":"T","frameIdField":"FRAME","areaField":"AREA_M2"}}""", "")!!
        val editor = ArcGisEditor(config.credentials(), transport, config.fields)
        val outcomes = editor.submit(MilsatArcGis.edit(MilsatRecords.Record(3, "1889249", polygon, 99.0), "ab12cd34"))
        assertEquals(ArcGisPushStatus.SENT, outcomes.single { it.key == "ab12cd34-3" }.status)
        val add = seen.last()
        assertTrue(add.url.endsWith("/FeatureServer/0/applyEdits"))
        assertEquals("Bearer T", add.headers["X-Esri-Authorization"])
        val attributes = org.json.JSONArray(add.form.getValue("adds")).getJSONObject(0).getJSONObject("attributes")
        assertEquals("ab12cd34-3", attributes.getString("CASE_KEY"))
        assertEquals("1889249", attributes.getString("FRAME"))
        assertEquals(99.0, attributes.getDouble("AREA_M2"), 0.0)
    }

    @Test fun columnRenamesAndDryRunAreRead() {
        val c = MilsatArcGisConfig.parse("""{"arcgis":{"cases":{"layerUrl":"$layer","columns":{"ST_NAME":" OWNER ","X":"","Y":"  ","Z":5},"dryRun":true}}}""", "")!!
        assertEquals(mapOf("ST_NAME" to "OWNER"), c.columns)
        assertTrue(c.dryRun)
        val plain = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layer"}}""", "")!!
        assertTrue(plain.columns.isEmpty())
        assertEquals(false, plain.dryRun)
    }

    @Test fun theCaseKeyIsFoundThroughItsPadding() {
        val keys = MilsatArcGis.keysByRecord(listOf("0006", "0007", "07"))
        assertEquals("0007", keys["7"])
        assertNull(keys["8"])
    }

    @Test fun theAnswersTravelInTheEdit() {
        val e = MilsatArcGis.edit(MilsatRecords.Record(7, "", polygon), "abc", mapOf("NAME" to africa.milsat.loci.core.arcgis.ArcGisValue.Text("x")))
        assertEquals(mapOf<String, Any?>("NAME" to africa.milsat.loci.core.arcgis.ArcGisValue.Text("x")), e.extra)
    }

    @Test fun formItemsWithNoColumnAreNamed() {
        assertNull(MilsatArcGis.unmatchedSummary(emptyList()))
        assertEquals("1 not sent, no column: ST_NMAE", MilsatArcGis.unmatchedSummary(listOf("ST_NMAE")))
        assertEquals("5 not sent, no column: A, B, C (+2 more)", MilsatArcGis.unmatchedSummary(listOf("A", "B", "C", "D", "E")))
    }

    @Test fun aFailedCheckPutsEachProblemOnItsOwnLine() {
        fun report(n: Int) = ArcGisCheckReport((1..n).map { ArcGisProblem(null, "C$it", ArcGisProblemKind.WRONG_TYPE, ArcGisSeverity.ERROR, "Problem $it.") } +
            ArcGisProblem(null, "W", ArcGisProblemKind.MAY_NOT_FIT, ArcGisSeverity.WARNING, "A warning."), emptyMap(), emptyList())
        assertEquals(listOf("ArcGIS check failed, nothing sent:", "Problem 1."), MilsatArcGis.checkSummary(report(1)).lines())
        assertEquals(listOf("ArcGIS check failed, nothing sent, first 3 of 5 problems:", "Problem 1.", "Problem 2.", "Problem 3."), MilsatArcGis.checkSummary(report(5)).lines())
    }
}
