package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisCredentials
import africa.milsat.loci.core.arcgis.ArcGisErrorKind
import africa.milsat.loci.core.arcgis.ArcGisException
import africa.milsat.loci.core.arcgis.ArcGisFeatureSource
import africa.milsat.loci.core.arcgis.ArcGisFilter
import africa.milsat.loci.core.arcgis.ArcGisQuery
import africa.milsat.loci.core.arcgis.ArcGisTransport
import africa.milsat.loci.core.arcgis.ArcGisValue
import africa.milsat.loci.core.workarea.MapWorkArea
import org.json.JSONObject
import java.io.File

/** Where frames are read from, the "arcgis.frames" object of milsat.json. Without it, frames come from LOCI. */
data class MilsatArcGisFrames(val layerUrl: String, val idField: String, val token: String?, val signIn: MilsatArcGisSignIn? = null) {
    override fun toString(): String = "MilsatArcGisFrames($layerUrl, $idField)"

    fun credentials(): ArcGisCredentials = ArcGisCredentials(layerUrl, token)

    fun transport(base: ArcGisTransport): ArcGisTransport = signIn?.transport(base, layerUrl) ?: base

    companion object {
        const val DEFAULT_ID_FIELD = "frame_id"
        private val FIELD_NAME = Regex("[A-Za-z_][A-Za-z0-9_]{0,63}")

        /** Null when "arcgis.frames" names no layer: a full `layerUrl`, or a `layer` id on `arcgis.serviceUrl`. */
        fun parse(text: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisFrames? {
            val arcgis = text?.let { runCatching { JSONObject(it) }.getOrNull() }?.optJSONObject("arcgis") ?: return null
            val frames = arcgis.optJSONObject("frames") ?: return null
            val layerUrl = MilsatArcGisLayers.layerUrl(arcgis, frames) ?: return null
            val idField = MilsatArcGisLayers.str(frames, "idField") ?: DEFAULT_ID_FIELD
            val signIn = MilsatArcGisLayers.signIn(arcgis, frames)
            val token = if (signIn != null) null else MilsatArcGisLayers.token(arcgis, frames, buildToken, layerUrl, buildHosts)
            return MilsatArcGisFrames(layerUrl, idField, token, signIn)
        }

        fun load(applicationDirectory: String?, buildToken: String, buildHosts: String = MilsatArcGisLayers.DEFAULT_HOSTS): MilsatArcGisFrames? {
            val file = applicationDirectory?.let { File(it, MilsatAddConfig.FILE_NAME) }
            return parse(file?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }, buildToken, buildHosts)
        }

        fun isFieldName(name: String): Boolean = FIELD_NAME.matches(name)
    }
}

/** The frames a layer holds for the IDs asked for. [missing] are the IDs the layer has no polygon for. */
class MilsatFramesResult(val workAreas: List<MapWorkArea>, val missing: List<String>)

object MilsatArcGisFramesLoader {
    private const val CHUNK = 200
    private const val MAX_DIGITS = 18

    /**
     * Blocking: call it off the main thread. The IDs are letters and digits only (see [MilsatFrames.parse]), so they go into the
     * query as they are, [CHUNK] at a time. A layer whose ID field is a number refuses quoted values, so the all-digit IDs of a
     * refused chunk are asked again unquoted and the rest are reported missing.
     */
    fun load(frames: MilsatArcGisFrames, ids: List<String>, transport: ArcGisTransport, cancelled: () -> Boolean = { false }): MilsatFramesResult {
        require(ids.all(MilsatAddValues::isValidFrameId)) { "A frame ID is letters and digits only." }
        require(MilsatArcGisFrames.isFieldName(frames.idField)) { "milsat.json arcgis.frames.idField is not a field name: ${frames.idField}" }
        val wanted = ids.distinct()
        if (wanted.isEmpty()) return MilsatFramesResult(emptyList(), emptyList())
        val source = ArcGisFeatureSource(frames.credentials(), frames.transport(transport))
        var numeric = false
        val areas = ArrayList<MapWorkArea>()
        for (chunk in wanted.chunked(CHUNK)) {
            if (cancelled()) break
            areas += ask(source, frames.idField, chunk, numeric) { numeric = true }
        }
        // The data id of a frame is the layer's own; a number column drops leading zeros and a text column may change case.
        val tagged = areas.map { MapWorkArea(it.id, it.type, it.polygons, it.properties + ("frameId" to it.id), it.initiallyVisible) }
        val found = tagged.map { same(it.id) }.toSet()
        return MilsatFramesResult(tagged, wanted.filter { same(it) !in found })
    }

    /** [numeric] is true once an earlier chunk showed the ID field is a number, so this one goes straight to unquoted. */
    private fun ask(source: ArcGisFeatureSource, field: String, chunk: List<String>, numeric: Boolean, foundNumeric: () -> Unit): List<MapWorkArea> {
        val numbers = chunk.filter { it.length <= MAX_DIGITS && it.all { c -> c in '0'..'9' } }
        // The column is checked once by the caller's field-name rule, so the per-query column check (one extra request) stays off.
        fun inList(values: List<ArcGisValue>) = source.queryWorkAreas(ArcGisQuery(ArcGisFilter.isIn(field, values)), field, checkColumns = false)
        fun asNumbers() = inList(numbers.map { ArcGisValue.Whole(it.toLong()) })
        if (numeric) return if (numbers.isEmpty()) emptyList() else asNumbers()
        try {
            return inList(chunk.map { ArcGisValue.Text(it) })
        } catch (first: ArcGisException) {
            if (first.kind != ArcGisErrorKind.REJECTED || numbers.isEmpty()) throw first
            try {
                return asNumbers().also { foundNumeric() }
            } catch (second: ArcGisException) {
                if (second.kind != ArcGisErrorKind.REJECTED) throw second
                first.addSuppressed(second)
                throw first
            }
        }
    }

    private fun same(id: String): String = if (id.isNotEmpty() && id.all { it in '0'..'9' }) id.trimStart('0').ifEmpty { "0" } else id.lowercase()
}
