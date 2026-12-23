package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisRequest
import africa.milsat.loci.core.arcgis.ArcGisResponse
import africa.milsat.loci.core.arcgis.ArcGisTransport
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class MilsatArcGisSyncTest {
    private val layerUrl = "https://services.example.com/arcgis/rest/services/Cases/FeatureServer/0"
    private val point = """{"type":"Point","coordinates":[3.4,6.5]}"""

    /** A feature layer in memory: it adds, finds by key, updates, and can refuse a name, a token or the network. */
    private inner class Layer : ArcGisTransport {
        val rows = LinkedHashMap<Long, JSONObject>()
        val calls = ArrayList<String>()
        var offline = false
        var refuseName: String? = null
        var goodToken: String? = null
        var nameLength = 40
        var tokensGiven = 0

        override fun post(request: ArcGisRequest): ArcGisResponse {
            if (offline) throw IOException("offline")
            if (request.url.endsWith("/oauth2/token")) {
                calls += "token"
                if (request.form["client_secret"] != "s3cret") return ArcGisResponse(200, """{"error":{"code":400,"message":"Invalid client_secret"}}""")
                goodToken = "T${++tokensGiven}"
                return ArcGisResponse(200, """{"access_token":"$goodToken","expires_in":7200}""")
            }
            if (goodToken != null && request.headers["X-Esri-Authorization"] != "Bearer $goodToken") return ArcGisResponse(200, """{"error":{"code":498,"message":"Invalid token"}}""")
            return ArcGisResponse(200, when {
                request.url.endsWith("/applyEdits") -> edits(request).toString()
                request.url.endsWith("/query") -> { calls += "query"; find(request.form.getValue("where")).toString() }
                else -> { calls += "info"; info() }
            })
        }

        private fun info() = """{"name":"Cases","objectIdField":"OBJECTID","capabilities":"Query,Create,Update","geometryType":"esriGeometryPoint","fields":[
            {"name":"OBJECTID","type":"esriFieldTypeOID","editable":false,"nullable":false},
            {"name":"CASE_KEY","type":"esriFieldTypeString","length":50,"editable":true,"nullable":true},
            {"name":"NAME","type":"esriFieldTypeString","length":$nameLength,"editable":true,"nullable":true},
            {"name":"AGE","type":"esriFieldTypeInteger","editable":true,"nullable":true}]}"""

        private fun find(where: String) = JSONObject().put("features", JSONArray().also { out ->
            rows.filterValues { "'${it.optString("CASE_KEY")}'" in where }.forEach { (id, row) -> out.put(JSONObject().put("attributes", JSONObject().put("OBJECTID", id).put("CASE_KEY", row.optString("CASE_KEY")))) }
        })

        private fun edits(request: ArcGisRequest): JSONObject {
            val adding = request.form.containsKey("adds")
            val attributes = JSONArray(request.form[if (adding) "adds" else "updates"]).getJSONObject(0).getJSONObject("attributes")
            calls += if (adding) "add" else "update"
            val answer = if (refuseName != null && attributes.opt("NAME") == refuseName) JSONObject().put("success", false).put("error", JSONObject().put("code", 1000).put("description", "Not allowed here"))
            else {
                val id = if (adding) rows.size + 1L else attributes.getLong("OBJECTID")
                val row = rows.getOrPut(id) { JSONObject() }
                attributes.keys().forEach { row.put(it, attributes.get(it)) }
                JSONObject().put("success", true).put("objectId", id)
            }
            return JSONObject().put(if (adding) "addResults" else "updateResults", JSONArray().put(answer))
        }
    }

    private class Form : MilsatCaseSource {
        val cases = LinkedHashMap<String, String>()
        var readable = true
        var busyAfter = Int.MAX_VALUE
        var reads = 0
        fun answer(key: String, name: String?, age: Int?, extra: String = "x") {
            fun code(value: Any?) = JSONObject().put("code", value ?: JSONObject.NULL)
            cases[key] = JSONObject().put("type", "json").put("value", JSONObject().put("key", key).put("L", JSONObject().put("ID", code(key.toInt()))
                .put("REC", JSONObject().put("NAME", code(name)).put("AGE", code(age)).put("NO_COLUMN", code(extra))))).toString()
        }
        override fun dictionary() = if (!readable) null else """{"type":"json","value":{"name":"D","levels":[{"ids":{"items":[{"name":"ID","contentType":"numeric","length":3}]},"records":[{"items":[
            {"name":"NAME","contentType":"alpha","length":20},{"name":"AGE","contentType":"numeric","length":3},{"name":"NO_COLUMN","contentType":"alpha","length":5}]}]}]}}"""
        override fun readCase(key: String): String? {
            if (reads++ >= busyAfter) throw MilsatEngineBusyException()
            return cases[key]
        }
    }

    private class Store : MilsatArcGisStore {
        var text: String? = null
        override fun answers() = MilsatArcGis.parseAnswers(text)
        override fun save(answers: Map<Int, MilsatArcGis.Answer>) { text = MilsatArcGis.formatAnswers(answers) }
        override fun installId() = "phone"
    }

    private val layer = Layer()
    private val form = Form()
    private val store = Store()
    private var refused = HashSet<String>()
    private var records = listOf(MilsatRecords.Record(1, "", point), MilsatRecords.Record(2, "", point))

    private fun config(more: String = "") = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layerUrl"$more}}""", "")!!
    private fun pass(config: MilsatArcGisConfig = config()): String? {
        layer.calls.clear()
        return MilsatArcGis.sync(records, config, form.cases.keys.toList(), layer, form, store, refused)
    }

    @Test fun aFormWithAnItemThatHasNoColumnStillSendsItsCases() {
        form.answer("001", "Ada", 30)
        val said = pass()!!
        assertEquals("Ada", layer.rows.getValue(1).getString("NAME"))
        assertFalse(layer.rows.getValue(1).has("NO_COLUMN"))
        assertEquals(listOf("1 sent to ArcGIS", "2 not sent, no column: ID, NO_COLUMN"), said.lines())
    }

    @Test fun anUnchangedCaseIsNotSentAgainAndAsksNoServer() {
        form.answer("001", "Ada", 30)
        pass()
        assertNull(pass())
        assertTrue(layer.calls.isEmpty())
    }

    @Test fun anEditedCaseUpdatesItsOwnRowAndLeavesTheOthersAlone() {
        form.answer("001", "Ada", 30)
        form.answer("002", "Bola", 40)
        pass()
        form.answer("002", "Bola", 41)
        assertEquals("1 sent to ArcGIS", pass()!!.lines().first())
        assertEquals(listOf("info", "query", "update"), layer.calls)
        assertEquals(2, layer.rows.size)
        assertEquals(41, layer.rows.getValue(2).getInt("AGE"))
    }

    @Test fun anAnswerThatWasBlankedIsEmptiedOnTheLayer() {
        form.answer("001", "Ada", 30)
        pass()
        form.answer("001", "Ada", null)
        pass()
        assertTrue(layer.rows.getValue(1).isNull("AGE"))
        assertEquals("Ada", layer.rows.getValue(1).getString("NAME"))
    }

    @Test fun aMovedShapeIsSentAgain() {
        form.answer("001", "Ada", 30)
        pass()
        records = listOf(MilsatRecords.Record(1, "", """{"type":"Point","coordinates":[3.5,6.6]}"""))
        pass()
        assertEquals("update", layer.calls.last())
    }

    @Test fun aRefusedCaseIsSentOnceItIsCorrected() {
        layer.refuseName = "Bad"
        form.answer("001", "Bad", 30)
        assertTrue(pass()!!.lines().containsAll(listOf("1 refused by the layer", "First refusal: Not allowed here")))
        assertNull("the same refusal is not repeated while the app runs", pass())
        form.answer("001", "Good", 30)
        assertEquals("1 sent to ArcGIS", pass()!!.lines().first())
        assertEquals("Good", layer.rows.getValue(1).getString("NAME"))
    }

    @Test fun aRefusedCaseIsTriedAgainAtTheNextStart() {
        layer.nameLength = 20
        layer.refuseName = "Ada"
        form.answer("001", "Ada", 30)
        pass()
        layer.refuseName = null
        assertNull(pass())
        refused = HashSet()
        assertEquals("1 sent to ArcGIS", pass()!!.lines().first())
    }

    @Test fun anAnswerSavedByAnOlderVersionIsSentOnceMoreAsAnUpdate() {
        form.answer("001", "Ada", 30)
        pass()
        store.text = """{"1":"sent"}"""
        pass()
        assertEquals("update", layer.calls.last())
        assertEquals(1, layer.rows.size)
        assertNull(pass())
    }

    @Test fun anotherLayerGetsEveryCase() {
        form.answer("001", "Ada", 30)
        pass()
        val other = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"${layerUrl.replace("/0", "/1")}"}}""", "")!!
        assertEquals("1 sent to ArcGIS", pass(other)!!.lines().first())
    }

    @Test fun offlineKeepsTheCaseForLater() {
        layer.offline = true
        form.answer("001", "Ada", 30)
        assertEquals("1 waiting for a connection", pass())
        assertTrue(store.answers().isEmpty())
        layer.offline = false
        assertEquals("1 sent to ArcGIS", pass()!!.lines().first())
    }

    @Test fun aBusyEngineStopsTheReadingButSendsWhatWasRead() {
        form.answer("001", "Ada", 30)
        form.answer("002", "Bola", 40)
        form.busyAfter = 1
        val said = pass()!!.lines()
        assertEquals(listOf("1 sent to ArcGIS", "1 cases could not be read, left for next time"), said.take(2))
        form.busyAfter = Int.MAX_VALUE
        assertEquals("1 sent to ArcGIS", pass()!!.lines().first())
        assertEquals(2, layer.rows.size)
    }

    @Test fun anUnreadableFormIsReportedOnlyWhileACaseIsUnsent() {
        form.answer("001", "Ada", 30)
        form.readable = false
        assertEquals("ArcGIS: the form could not be read, nothing sent.", pass())
        form.readable = true
        pass()
        form.readable = false
        assertNull(pass())
    }

    @Test fun aClientIdAndSecretSignInByThemselves() {
        val app = config(""","clientId":"app","clientSecret":"s3cret","tokenUrl":"https://services.example.com/portal/sharing/rest/oauth2/token"""")
        form.answer("001", "Ada", 30)
        assertEquals("1 sent to ArcGIS", pass(app)!!.lines().first())
        assertEquals(listOf("token", "info", "query", "add"), layer.calls)
    }

    @Test fun aWrongSecretLeavesTheCaseWaitingAndIsNeverShown() {
        val app = config(""","clientId":"app","clientSecret":"WRONG","tokenUrl":"https://services.example.com/portal/sharing/rest/oauth2/token"""")
        form.answer("001", "Ada", 30)
        val said = pass(app)!!
        assertTrue(said, "sign-in" in said)
        assertFalse("WRONG" in said || "WRONG" in app.toString() || "WRONG" in app.signIn.toString())
        assertTrue(store.answers().isEmpty())
    }

    @Test fun aClientIdWithoutItsSecretIsReportedAndSendsNothing() {
        form.answer("001", "Ada", 30)
        assertTrue(pass(config(""","clientId":"app""""))!!.startsWith("milsat.json arcgis: "))
        assertTrue(layer.calls.isEmpty())
    }

    @Test fun theSignInNearestTheLayerWins() {
        fun parse(arcgis: String) = MilsatArcGisConfig.parse("""{"arcgis":{"clientId":"outer","clientSecret":"o",$arcgis}}""", "build")!!
        assertEquals("outer", parse(""""cases":{"layerUrl":"$layerUrl"}""").signIn?.clientId)
        assertEquals("inner", parse(""""cases":{"layerUrl":"$layerUrl","clientId":"inner","clientSecret":"i"}""").signIn?.clientId)
        val token = parse(""""cases":{"layerUrl":"$layerUrl","token":"T"}""")
        assertNull(token.signIn)
        assertEquals("T", token.token)
        val portal = "https://gis.example.com/portal/sharing/rest/oauth2/token"
        assertEquals("a shared token URL holds for a block's own secret", portal, parse(""""tokenUrl":"$portal","cases":{"layerUrl":"$layerUrl","clientId":"i","clientSecret":"i"}""").signIn?.tokenUrl)
        val none = MilsatArcGisConfig.parse("""{"arcgis":{"layerUrl":"$layerUrl","clientId":null,"clientSecret":null,"token":"T"}}""", "")!!
        assertNull(none.signIn)
        assertEquals("T", none.token)
        assertNull("a build token is not mixed in", parse(""""cases":{"layerUrl":"$layerUrl"}""").token)
        val frames = MilsatArcGisFrames.parse("""{"arcgis":{"clientId":"outer","clientSecret":"o","frames":{"layerUrl":"$layerUrl"}}}""", "build")!!
        assertEquals("outer", frames.signIn?.clientId)
    }

    @Test fun aDryRunReadsNoCaseAndSendsNothing() {
        form.answer("001", "Ada", 30)
        assertTrue(pass(config(""","dryRun":true"""))!!.startsWith("ArcGIS check passed"))
        assertEquals(listOf("info"), layer.calls)
        assertEquals(0, form.reads)
    }
}
