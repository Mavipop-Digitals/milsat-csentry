package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisCaseEdit
import africa.milsat.loci.core.arcgis.ArcGisCredentials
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
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Where the cases go, from the "arcgis" object of milsat.json. The token is the file's own, or else the build's. */
data class MilsatArcGisConfig(val layerUrl: String, val token: String?, val fields: ArcGisFieldMap) {
    override fun toString(): String = "MilsatArcGisConfig($layerUrl)"

    fun credentials(): ArcGisCredentials = ArcGisCredentials(layerUrl, token)

    companion object {
        /**
         * Null when the file has no "arcgis" object that names a layer for cases: an "arcgis.cases" object, else "arcgis" itself, with
         * a full `layerUrl` or a `layer` id on `arcgis.serviceUrl`. The build's token goes only to hosts in [buildHosts].
         */
        fun parse(text: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisConfig? {
            val arcgis = text?.let { runCatching { JSONObject(it) }.getOrNull() }?.optJSONObject("arcgis") ?: return null
            val section = arcgis.optJSONObject("cases") ?: arcgis
            val layerUrl = MilsatArcGisLayers.layerUrl(arcgis, section) ?: return null
            val token = MilsatArcGisLayers.token(arcgis, section, buildToken, layerUrl, buildHosts)
            fun field(name: String) = MilsatArcGisLayers.str(section, name)
            val fields = ArcGisFieldMap(
                keyField = field("keyField") ?: "CASE_KEY",
                frameIdField = field("frameIdField"),
                areaField = field("areaField"),
                lengthField = field("lengthField"),
                objectIdField = field("objectIdField") ?: "OBJECTID",
            )
            return MilsatArcGisConfig(layerUrl, token, fields)
        }

        fun load(applicationDirectory: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisConfig? {
            val file = applicationDirectory?.let { File(it, MilsatAddConfig.FILE_NAME) }
            return parse(file?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }, buildToken, buildHosts)
        }
    }
}

/**
 * Sends the shapes of saved cases to an ArcGIS feature layer when the case list loads. A shape counts as saved when
 * a case with its record number exists; each is sent once, and the result is remembered per application folder.
 */
object MilsatArcGis {
    const val SENT = "sent"
    const val REJECTED = "rejected"

    /** The records with a saved case that the layer has not answered yet. */
    fun pending(records: List<MilsatRecords.Record>, caseKeys: List<String>, done: Map<Int, String>): List<MilsatRecords.Record> {
        val present = caseKeys.map(MilsatRecords::normalizeKey).toSet()
        return records.filter { it.id.toString() in present && it.id !in done }
    }

    /** The key is unique across phones: record numbers repeat from phone to phone, the install id does not. */
    fun edit(record: MilsatRecords.Record, installId: String) = ArcGisCaseEdit(
        key = "$installId-${record.id}",
        geoJson = record.geometry,
        frameId = record.frameId.ifEmpty { null },
        area = record.area,
        length = MilsatAddValues.lengthOf(record.geometry),
    )

    fun summary(sent: Int, rejected: Int, waiting: Int, tokenRefused: Boolean): String? = when {
        tokenRefused -> "ArcGIS refused the token. Cases wait until it is replaced."
        sent == 0 && rejected == 0 && waiting == 0 -> null
        else -> listOfNotNull(
            "$sent sent to ArcGIS".takeIf { sent > 0 },
            "$rejected refused by the layer".takeIf { rejected > 0 },
            "$waiting waiting for a connection".takeIf { waiting > 0 },
        ).joinToString(", ")
    }

    fun parseDone(text: String?): Map<Int, String> {
        val json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyMap()
        return json.keys().asSequence().mapNotNull { key -> key.toIntOrNull()?.let { it to json.optString(key) } }.toMap()
    }

    fun formatDone(done: Map<Int, String>): String = JSONObject().also { json -> done.forEach { (id, state) -> json.put(id.toString(), state) } }.toString()

    private class Request(val context: Context, val applicationDirectory: String?, val caseKeys: List<String>, val transport: ArcGisTransport)

    private val worker = Executors.newSingleThreadExecutor { Thread(it, "milsat-arcgis").also { thread -> thread.isDaemon = true } }
    private val lock = Any()
    private var running = false
    private var next: Request? = null

    /** Starts a send in the background. One runs at a time; a request that arrives meanwhile runs right after, and only the latest is kept. */
    @JvmStatic
    fun send(context: Context, applicationDirectory: String?, caseKeys: List<String>) {
        send(context, applicationDirectory, caseKeys, HttpArcGisTransport())
    }

    fun send(context: Context, applicationDirectory: String?, caseKeys: List<String>, transport: ArcGisTransport) {
        val request = Request(context.applicationContext, applicationDirectory, caseKeys.toList(), transport)
        synchronized(lock) {
            if (running) { next = request; return }
            running = true
        }
        worker.execute {
            var current: Request? = request
            while (current != null) {
                val message = try { execute(current) } catch (e: Exception) { "ArcGIS sending failed: ${e.javaClass.simpleName}" }
                if (message != null) Handler(Looper.getMainLooper()).post { Toast.makeText(current!!.context, message, Toast.LENGTH_LONG).show() }
                current = synchronized(lock) {
                    val queued = next
                    next = null
                    if (queued == null) running = false
                    queued
                }
            }
        }
    }

    private fun execute(request: Request): String? {
        val config = MilsatArcGisConfig.load(request.applicationDirectory, BuildConfig.ARCGIS_TOKEN, BuildConfig.ARCGIS_HOSTS) ?: return null
        return run(request.context, request.applicationDirectory, config, request.caseKeys, request.transport)
    }

    private fun run(context: Context, applicationDirectory: String?, config: MilsatArcGisConfig, caseKeys: List<String>, transport: ArcGisTransport): String? {
        val prefs = context.getSharedPreferences("milsat_arcgis", Context.MODE_PRIVATE)
        val stateKey = "done:" + (applicationDirectory ?: "")
        val installKey = "install:" + (applicationDirectory ?: "")
        val done = parseDone(prefs.getString(stateKey, null)).toMutableMap()
        val todo = pending(MilsatRecords.load(context, applicationDirectory), caseKeys, done)
        if (todo.isEmpty()) return null
        val credentials = try { config.credentials() } catch (e: IllegalArgumentException) { return "milsat.json arcgis: ${e.message}" }
        val installId = prefs.getString(installKey, null) ?: UUID.randomUUID().toString().take(8).also { prefs.edit().putString(installKey, it).commit() }
        val editor = ArcGisEditor(credentials, transport, config.fields)
        val latest = HashMap<String, ArcGisPushStatus>()
        var sent = 0
        var rejected = 0
        for (record in todo) {
            editor.submit(edit(record, installId)).forEach { latest[it.key] = it.status }
            var changed = false
            for (other in todo) {
                if (other.id in done) continue
                when (latest["$installId-${other.id}"]) {
                    ArcGisPushStatus.SENT -> { done[other.id] = SENT; sent++; changed = true }
                    ArcGisPushStatus.REJECTED -> { done[other.id] = REJECTED; rejected++; changed = true }
                    else -> Unit
                }
            }
            // Saved after every answer, so a killed process does not send the same case twice.
            if (changed) prefs.edit().putString(stateKey, formatDone(done)).commit()
            if (ArcGisPushStatus.TOKEN_EXPIRED in latest.values) break
        }
        val tokenRefused = ArcGisPushStatus.TOKEN_EXPIRED in latest.values
        val waiting = todo.count { it.id !in done } .takeUnless { tokenRefused } ?: 0
        return summary(sent, rejected, waiting, tokenRefused)
    }
}
