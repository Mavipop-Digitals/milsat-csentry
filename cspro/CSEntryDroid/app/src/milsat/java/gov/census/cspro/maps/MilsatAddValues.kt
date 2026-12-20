package gov.census.cspro.maps

import africa.milsat.loci.core.model.DataFromMap
import org.json.JSONObject

/** The settings a form reads with loadsetting after the map step. Values are strings, as the settings store keeps them. */
object MilsatAddValues {
    const val PREFIX = "milsat."

    /** A frame ID is letters and digits only. */
    fun isValidFrameId(id: String): Boolean = id.isNotEmpty() && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }

    fun onlyLettersAndDigits(text: CharSequence): String = text.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }.toString()

    /** The frame the point fell in; the work area carries its frame ID, and [fallback] covers a build that does not. */
    fun frameIdOf(data: DataFromMap, fallback: String): String = (data.frameProperties["frameId"] as? String)?.takeIf { it.isNotEmpty() } ?: fallback

    fun from(frameId: String, data: DataFromMap): Map<String, String> {
        val values = linkedMapOf(
            "${PREFIX}frameId" to frameId,
            "${PREFIX}geometry" to data.featureGeometry,
            "${PREFIX}distance" to data.userDistance.toString(),
        )
        pointOf(data.featureGeometry)?.let { (lon, lat) ->
            values["${PREFIX}lon"] = lon.toString()
            values["${PREFIX}lat"] = lat.toString()
        }
        data.area?.let { values["${PREFIX}area"] = it.toString() }
        for ((key, value) in data.frameProperties) {
            if (value is String || value is Number || value is Boolean) values["${PREFIX}frame.$key"] = value.toString()
        }
        return values
    }

    /** [longitude, latitude] of a GeoJSON Point, or null for any other shape. */
    fun pointOf(geoJson: String): Pair<Double, Double>? {
        val json = runCatching { JSONObject(geoJson) }.getOrNull() ?: return null
        if (json.optString("type") != "Point") return null
        val coordinates = json.optJSONArray("coordinates") ?: return null
        if (coordinates.length() < 2) return null
        return coordinates.getDouble(0) to coordinates.getDouble(1)
    }
}
