package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisCaseEdit
import africa.milsat.loci.core.arcgis.ArcGisCheckReport
import africa.milsat.loci.core.arcgis.ArcGisChecker
import africa.milsat.loci.core.arcgis.ArcGisFeatureSource
import africa.milsat.loci.core.arcgis.ArcGisSeverity
import africa.milsat.loci.core.arcgis.ArcGisValue
import africa.milsat.loci.core.arcgis.ArcGisCredentials
import africa.milsat.loci.core.arcgis.ArcGisErrorKind
import africa.milsat.loci.core.arcgis.ArcGisException
import africa.milsat.loci.core.arcgis.ArcGisEditor
import africa.milsat.loci.core.arcgis.ArcGisFieldMap
import africa.milsat.loci.core.arcgis.ArcGisPushStatus
import africa.milsat.loci.core.arcgis.ArcGisTransport
import africa.milsat.loci.core.arcgis.HttpArcGisTransport
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import gov.census.cspro.csentry.BuildConfig
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Where the cases go, from the "arcgis" object of milsat.json. The token is the file's own, or else the build's. */
data class MilsatArcGisConfig(
    val layerUrl: String,
    val token: String?,
    val fields: ArcGisFieldMap,
    /** Form item name to layer column, for items whose name differs. Everything else matches by name. */
    val columns: Map<String, String> = emptyMap(),
    /** Check and report only: nothing is sent. */
    val dryRun: Boolean = false,
    /** A client id and secret, used in place of a token. */
    val signIn: MilsatArcGisSignIn? = null,
) {
    override fun toString(): String = "MilsatArcGisConfig($layerUrl)"

    fun credentials(): ArcGisCredentials = ArcGisCredentials(layerUrl, token)

    fun transport(base: ArcGisTransport): ArcGisTransport = signIn?.transport(base, layerUrl) ?: base

    companion object {
        /**
         * Null when the file has no "arcgis" object that names a layer for cases: an "arcgis.cases" object, else "arcgis" itself, with
         * a full `layerUrl` or a `layer` id on `arcgis.serviceUrl`. The build's token goes only to hosts in [buildHosts].
         */
        fun parse(text: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisConfig? {
            val arcgis = text?.let { runCatching { JSONObject(it) }.getOrNull() }?.optJSONObject("arcgis") ?: return null
            val section = arcgis.optJSONObject("cases") ?: arcgis
            val layerUrl = MilsatArcGisLayers.layerUrl(arcgis, section) ?: return null
            val signIn = MilsatArcGisLayers.signIn(arcgis, section)
            val token = if (signIn != null) null else MilsatArcGisLayers.token(arcgis, section, buildToken, layerUrl, buildHosts)
            fun field(name: String) = MilsatArcGisLayers.str(section, name)
            val fields = ArcGisFieldMap(
                keyField = field("keyField") ?: "CASE_KEY",
                frameIdField = field("frameIdField"),
                areaField = field("areaField"),
                lengthField = field("lengthField"),
                objectIdField = field("objectIdField") ?: "OBJECTID",
            )
            val columns = section.optJSONObject("columns")?.let { o -> o.keys().asSequence().mapNotNull { k -> MilsatArcGisLayers.str(o, k)?.let { v -> k.trim().takeIf { it.isNotEmpty() }?.let { key -> key to v } } }.toMap() } ?: emptyMap()
            return MilsatArcGisConfig(layerUrl, token, fields, columns, section.optBoolean("dryRun", false), signIn)
        }

        fun load(applicationDirectory: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisConfig? {
            val file = applicationDirectory?.let { File(it, MilsatAddConfig.FILE_NAME) }
            return parse(file?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }, buildToken, buildHosts)
        }
    }
}

/** What is remembered per application folder: the layer's answer for each case, and the id that keeps this phone's keys apart. */
interface MilsatArcGisStore {
    fun answers(): Map<Int, MilsatArcGis.Answer>
    fun save(answers: Map<Int, MilsatArcGis.Answer>)
    fun installId(): String
}

/**
 * Sends saved cases to an ArcGIS feature layer when the case list loads. A shape counts as saved when a case with its
 * record number exists. A case is sent again when its answers, its shape or the layer it goes to has changed since.
 */
object MilsatArcGis {
    const val SENT = "sent"
    const val REJECTED = "rejected"

    /** The layer's last answer for a case. [fingerprint] is of what was sent; null for an answer an older version saved. */
    data class Answer(val state: String, val fingerprint: String? = null)

    private class Change(val record: MilsatRecords.Record, val values: Map<String, ArcGisValue>, val fingerprint: String)

    /** The records that have a saved case. */
    fun saved(records: List<MilsatRecords.Record>, caseKeys: List<String>): List<MilsatRecords.Record> = MilsatRecords.withoutMissing(records, caseKeys)

    /** The same for the same case sent to the same place, whatever order the answers come in. */
    fun fingerprint(config: MilsatArcGisConfig, record: MilsatRecords.Record, values: Map<String, ArcGisValue>): String {
        val parts = listOf(config.layerUrl, config.fields.toString(), record.geometry, record.frameId, record.area?.toString().orEmpty()) +
            values.toSortedMap().flatMap { (column, value) -> listOf(column, value.toString()) }
        val text = parts.joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    /** The key is unique across phones: record numbers repeat from phone to phone, the install id does not. */
    fun edit(record: MilsatRecords.Record, installId: String, values: Map<String, ArcGisValue> = emptyMap(), clear: Set<String> = emptySet()) = ArcGisCaseEdit(
        key = "$installId-${record.id}",
        geoJson = record.geometry,
        frameId = record.frameId.ifEmpty { null },
        area = record.area,
        length = MilsatAddValues.lengthOf(record.geometry),
        extra = values,
        clear = clear,
    )

    /** What a failed dry run says: the first few errors, plainly, so the form's author knows which item or column to change. */
    fun checkSummary(report: ArcGisCheckReport): String {
        val errors = report.problems.filter { it.severity == ArcGisSeverity.ERROR }
        return (listOf("ArcGIS check failed, nothing sent" + (if (errors.size > 3) ", first 3 of ${errors.size} problems:" else ":")) + errors.take(3).map { it.message }).joinToString("\n")
    }

    /** Names the form items that reach no column, so a misspelled name is seen. Null when every item has one. */
    fun unmatchedSummary(items: List<String>): String? = items.takeIf { it.isNotEmpty() }?.let {
        "${it.size} not sent, no column: " + it.take(3).joinToString(", ") + (if (it.size > 3) " (+${it.size - 3} more)" else "")
    }

    /** The case keys the engine knows, by record number: keys are padded ("0007"), a record is numbered "7". The first of two wins. */
    fun keysByRecord(caseKeys: List<String>): Map<String, String> = caseKeys.asReversed().associateBy(MilsatRecords::normalizeKey)

    fun summary(sent: Int, rejected: Int, waiting: Int, tokenRefused: Boolean): String? = when {
        tokenRefused -> "ArcGIS refused the sign-in. Cases wait until the token or client secret is replaced."
        sent == 0 && rejected == 0 && waiting == 0 -> null
        else -> listOfNotNull(
            "$sent sent to ArcGIS".takeIf { sent > 0 },
            "$rejected refused by the layer".takeIf { rejected > 0 },
            "$waiting waiting for a connection".takeIf { waiting > 0 },
        ).joinToString(", ")
    }

    /** Older versions saved only the state, as plain text. */
    fun parseAnswers(text: String?): Map<Int, Answer> {
        val json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return json.keys().asSequence().mapNotNull { key ->
            val id = key.toIntOrNull() ?: return@mapNotNull null
            val answer = json.optJSONObject(key)
            id to if (answer == null) Answer(json.optString(key)) else Answer(answer.optString("s"), answer.optString("h").ifEmpty { null })
        }.toMap()
    }

    fun formatAnswers(answers: Map<Int, Answer>): String = JSONObject().also { json ->
        answers.forEach { (id, answer) -> json.put(id.toString(), JSONObject().put("s", answer.state).put("h", answer.fingerprint)) }
    }.toString()

    private class Request(val context: Context, val applicationDirectory: String?, val caseKeys: List<String>, val transport: ArcGisTransport, val source: MilsatCaseSource?)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "milsat-arcgis").also { thread -> thread.isDaemon = true } }
    private val lock = Any()
    private var running = false
    private var next: Request? = null

    /** Starts a send in the background. One runs at a time; a request that arrives meanwhile runs right after, and only the latest is kept. */
    @JvmStatic
    fun send(context: Context, applicationDirectory: String?, caseKeys: List<String>) {
        send(context, applicationDirectory, caseKeys, HttpArcGisTransport())
    }

    fun send(context: Context, applicationDirectory: String?, caseKeys: List<String>, transport: ArcGisTransport, source: MilsatCaseSource? = null) {
        val request = Request(context.applicationContext, applicationDirectory, caseKeys.toList(), transport, source)
        synchronized(lock) {
            if (running) { next = request; return }
            running = true
        }
        worker.execute {
            var current: Request? = request
            while (current != null) {
                val job = current
                val message = try { execute(job) } catch (e: Exception) { "ArcGIS sending failed: ${e.javaClass.simpleName}" }
                // `current` is reassigned below before the toast runs, so the toast keeps its own copy of the context.
                // One toast per line: Android cuts a toast at two lines, which would hide the last parts.
                if (message != null) Handler(Looper.getMainLooper()).post { message.lines().filter { it.isNotBlank() }.forEach { Toast.makeText(job.context, it, Toast.LENGTH_LONG).show() } }
                current = synchronized(lock) {
                    val queued = next
                    next = null
                    if (queued == null) running = false
                    queued
                }
            }
        }
    }

    private var engine: MilsatCaseEngine? = null

    /** One engine bridge for the process: each one allocates a WebView and a native controller that are never released. */
    @Synchronized private fun engineFor(context: Context): MilsatCaseEngine = engine ?: MilsatCaseEngine(context).also { engine = it }

    private fun execute(request: Request): String? {
        val config = MilsatArcGisConfig.load(request.applicationDirectory, BuildConfig.ARCGIS_TOKEN, BuildConfig.ARCGIS_HOSTS) ?: return null
        val store = PreferencesStore(request.context, request.applicationDirectory)
        return sync(MilsatRecords.load(request.context, request.applicationDirectory), config, request.caseKeys, request.transport, request.source ?: engineFor(request.context).forForm(request.applicationDirectory), store, refusedThisRun)
    }

    private class PreferencesStore(context: Context, applicationDirectory: String?) : MilsatArcGisStore {
        private val prefs = context.getSharedPreferences("milsat_arcgis", Context.MODE_PRIVATE)
        private val answersKey = "done:" + (applicationDirectory ?: "")
        private val installKey = "install:" + (applicationDirectory ?: "")
        override fun answers() = parseAnswers(prefs.getString(answersKey, null))
        override fun save(answers: Map<Int, Answer>) { prefs.edit().putString(answersKey, formatAnswers(answers)).commit() }
        override fun installId(): String = prefs.getString(installKey, null) ?: UUID.randomUUID().toString().take(8).also { prefs.edit().putString(installKey, it).commit() }
    }

    /** What the layer refused since the app started. It is tried again at the next start, when the layer may have been put right. */
    private val refusedThisRun = HashSet<String>()

    /** One pass over the saved cases. Without a new or changed case it asks the engine only, not the network. Returns what to tell the user. */
    fun sync(
        records: List<MilsatRecords.Record>, config: MilsatArcGisConfig, caseKeys: List<String>, transport: ArcGisTransport,
        source: MilsatCaseSource, store: MilsatArcGisStore, refused: MutableSet<String>,
    ): String? {
        val saved = saved(records, caseKeys)
        if (saved.isEmpty() && !config.dryRun) return null
        val credentials: ArcGisCredentials
        val signed: ArcGisTransport
        try {
            credentials = config.credentials()
            signed = config.transport(transport)
        } catch (e: IllegalArgumentException) { return "milsat.json arcgis: ${e.message}" }
        val answers = store.answers().toMutableMap()
        fun unsent(record: MilsatRecords.Record) = answers[record.id]?.state != SENT
        val dictionary = try { source.dictionary() } catch (e: MilsatEngineBusyException) { null }
        if (!MilsatCaseValues.readable(dictionary)) return "ArcGIS: the form could not be read, nothing sent.".takeIf { config.dryRun || saved.any(::unsent) }
        val items = MilsatCaseValues.items(dictionary)

        val installId = if (config.dryRun) "" else store.installId()
        val changes = ArrayList<Change>()
        var unread = 0
        if (!config.dryRun) {
            var busy = false
            val keys = keysByRecord(caseKeys)
            for (record in saved) {
                val caseJson = if (busy) null else try { keys[record.id.toString()]?.let { source.readCase(it) } } catch (e: MilsatEngineBusyException) { busy = true; null }
                if (!MilsatCaseValues.readable(caseJson)) { if (unsent(record)) unread++; continue }
                val values = MilsatCaseValues.values(items, caseJson, config.columns)
                val fingerprint = fingerprint(config, record, values)
                val last = answers[record.id]
                val same = last?.fingerprint == fingerprint
                if (same && (last?.state == SENT || "$installId-${record.id}:$fingerprint" in refused)) continue
                changes += Change(record, values, fingerprint)
            }
            if (changes.isEmpty()) return unreadSummary(unread)
        }

        val info = try { ArcGisFeatureSource(credentials, signed).layerInfo() } catch (e: ArcGisException) {
            return if (e.kind == ArcGisErrorKind.TOKEN) summary(0, 0, 0, true) else "ArcGIS: ${e.message?.takeIf { it.isNotBlank() } ?: "the layer could not be read"}"
        } catch (e: IOException) {
            return if (config.dryRun) "ArcGIS: no connection, nothing checked." else listOfNotNull(summary(0, 0, changes.size, false), unreadSummary(unread)).joinToString("\n")
        }
        val checker = ArcGisChecker(info, config.fields)
        val report = checker.checkForm(MilsatCaseValues.formFields(items, config.columns))
        if (!report.ok) return checkSummary(report)
        if (config.dryRun) return listOfNotNull("ArcGIS check passed: ${report.matched.size} form items match a column. Dry run, nothing sent.", unmatchedSummary(report.unmatched)).joinToString("\n")

        val editor = ArcGisEditor(credentials, signed, config.fields, checker = checker)
        val byKey = changes.associateBy { "$installId-${it.record.id}" }
        var firstRefusal: String? = null
        var sent = 0
        var rejected = 0
        var tokenRefused = false
        for (change in changes) {
            // The check refuses a value that has no column, so only matched items go in.
            val values = change.values.filterKeys { it in report.matched }
            val outcomes = editor.submit(edit(change.record, installId, values, report.matched.keys - values.keys))
            var answered = false
            for (outcome in outcomes) {
                val of = byKey[outcome.key] ?: continue
                when (outcome.status) {
                    ArcGisPushStatus.SENT -> { answers[of.record.id] = Answer(SENT, of.fingerprint); sent++; answered = true }
                    ArcGisPushStatus.REJECTED, ArcGisPushStatus.CHECK_FAILED -> {
                        answers[of.record.id] = Answer(REJECTED, of.fingerprint)
                        refused += "${outcome.key}:${of.fingerprint}"
                        rejected++
                        answered = true
                        if (firstRefusal == null) firstRefusal = outcome.message?.takeIf { it.isNotBlank() }
                    }
                    ArcGisPushStatus.TOKEN_EXPIRED -> tokenRefused = true
                    ArcGisPushStatus.PENDING -> Unit
                }
            }
            // Saved after every answer, so a killed process does not send the same case twice.
            if (answered) store.save(answers)
            if (tokenRefused) break
        }
        val waiting = if (tokenRefused) 0 else changes.size - sent - rejected
        return listOfNotNull(summary(sent, rejected, waiting, tokenRefused), unreadSummary(unread), firstRefusal?.let { "First refusal: $it" }, unmatchedSummary(report.unmatched)).joinToString("\n").ifEmpty { null }
    }

    private fun unreadSummary(unread: Int): String? = "$unread cases could not be read, left for next time".takeIf { unread > 0 }
}
