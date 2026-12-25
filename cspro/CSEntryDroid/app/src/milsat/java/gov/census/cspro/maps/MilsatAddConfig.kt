package gov.census.cspro.maps

import africa.milsat.loci.core.model.DrawGeometry
import org.json.JSONObject
import java.io.File

/** What the map step asks of the user, read from milsat.json beside the application. Missing or bad values keep the defaults. */
data class MilsatAddConfig(
    val geometry: DrawGeometry = DrawGeometry.POINT,
    val enforceGeofencing: Boolean = true,
    val caseIdIsRecordNumber: Boolean = false,
) {
    companion object {
        const val FILE_NAME = "milsat.json"

        fun parse(text: String?): MilsatAddConfig {
            val json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return MilsatAddConfig()
            val geometry = DrawGeometry.parse(json.optString("geometry")).takeIf { it != DrawGeometry.NONE } ?: DrawGeometry.POINT
            return MilsatAddConfig(geometry, json.optBoolean("enforceGeofencing", true), json.optBoolean("caseIdIsRecordNumber", false))
        }

        fun load(applicationDirectory: String?): MilsatAddConfig {
            val file = applicationDirectory?.let { File(it, FILE_NAME) }
            return parse(file?.takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() })
        }
    }
}
