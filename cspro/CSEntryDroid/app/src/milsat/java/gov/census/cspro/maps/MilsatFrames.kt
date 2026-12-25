package gov.census.cspro.maps

import android.content.Context

/** The frames a form works in. Typed as comma separated IDs, kept per application folder and per frames source (LOCI, or one ArcGIS layer and ID field). */
object MilsatFrames {
    data class Parsed(val ids: List<String>, val invalid: List<String>)

    fun parse(text: CharSequence?): Parsed {
        val ids = linkedSetOf<String>()
        val invalid = mutableListOf<String>()
        for (token in (text ?: "").split(',').map { it.trim() }.filter { it.isNotEmpty() }) {
            if (MilsatAddValues.isValidFrameId(token)) ids.add(token) else invalid.add(token)
        }
        return Parsed(ids.toList(), invalid)
    }

    fun format(ids: List<String>): String = ids.joinToString(", ")

    const val LOCI = "loci"

    /** Which service the IDs belong to. LOCI IDs are numbers, ArcGIS IDs are values of one layer's column, so one list must never be sent to the other. */
    fun sourceOf(arcgis: MilsatArcGisFrames?): String = if (arcgis == null) LOCI else "arcgis:" + arcgis.layerUrl + "#" + arcgis.idField

    /** The source the form's milsat.json names now. The token plays no part in it. */
    fun sourceFor(applicationDirectory: String?): String = sourceOf(MilsatArcGisFrames.load(applicationDirectory, ""))

    fun load(context: Context, applicationDirectory: String?): List<String> =
        parse(prefs(context).getString(key(applicationDirectory, sourceFor(applicationDirectory)), null)).ids

    fun save(context: Context, applicationDirectory: String?, ids: List<String>) {
        prefs(context).edit().putString(key(applicationDirectory, sourceFor(applicationDirectory)), ids.joinToString(",")).apply()
    }

    /** LOCI keeps the key it always had, so lists saved before sources existed are still found. */
    internal fun key(applicationDirectory: String?, source: String): String =
        if (source == LOCI) "frames:" + (applicationDirectory ?: "") else "frames-" + source + "|" + (applicationDirectory ?: "")

    private fun prefs(context: Context) = context.getSharedPreferences("milsat_frames", Context.MODE_PRIVATE)
}
