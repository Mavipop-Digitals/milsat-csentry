package gov.census.cspro.maps

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The shapes the map step has captured for a form, kept per application folder. When the form's milsat.json says
 * caseIdIsRecordNumber, a case is tied to its shape by its key.
 */
object MilsatRecords {
    data class Record(val id: Int, val frameId: String, val geometry: String, val area: Double? = null)

    data class CaseRef(val key: String, val label: String, val latitude: Double?, val longitude: Double?)

    data class Shown(val key: String, val label: String, val geoJson: String)

    /** Never goes back down, so a number is not handed out twice after shapes are dropped or cases are deleted. */
    fun nextId(records: List<Record>, issued: Int): Int = maxOf(issued, records.maxOfOrNull { it.id } ?: 0) + 1

    /** Case keys are padded ("0007"); a record is numbered "7". */
    fun normalizeKey(key: String): String {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.trimStart('0').ifEmpty { "0" }
    }

    fun highestNumber(caseKeys: List<String>): Int = caseKeys.mapNotNull { normalizeKey(it).toIntOrNull() }.maxOrNull() ?: 0

    fun resolve(records: List<Record>, cases: List<CaseRef>, linked: Boolean): List<Shown> {
        val byKey = if (linked) records.associateBy { it.id.toString() } else emptyMap()
        return cases.mapNotNull { case ->
            val geoJson = byKey[normalizeKey(case.key)]?.geometry ?: pointJson(case.latitude, case.longitude)
            geoJson?.let { Shown(case.key, case.label, it) }
        }
    }

    fun withoutMissing(records: List<Record>, caseKeys: List<String>): List<Record> {
        val present = caseKeys.map(::normalizeKey).toSet()
        return records.filter { it.id.toString() in present }
    }

    private fun pointJson(latitude: Double?, longitude: Double?): String? {
        if (latitude == null || longitude == null || !latitude.isFinite() || !longitude.isFinite()) return null
        if (latitude == 0.0 && longitude == 0.0) return null
        return JSONObject().put("type", "Point").put("coordinates", JSONArray().put(longitude).put(latitude)).toString()
    }

    fun format(records: List<Record>): String = JSONArray().also { array ->
        records.forEach { array.put(JSONObject().put("id", it.id).put("frameId", it.frameId).put("geometry", it.geometry).also { json -> it.area?.takeIf { area -> area.isFinite() }?.let { area -> json.put("area", area) } }) }
    }.toString()

    fun parse(text: String?): List<Record> {
        val array = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val id = item.optInt("id", 0)
            val geometry = item.optString("geometry")
            if (id <= 0 || geometry.isEmpty()) null else Record(id, item.optString("frameId"), geometry, item.optDouble("area").takeIf { it.isFinite() })
        }
    }

    fun load(context: Context, applicationDirectory: String?): List<Record> = parse(prefs(context).getString(key("records", applicationDirectory), null))

    fun add(context: Context, applicationDirectory: String?, frameId: String, geometry: String, area: Double? = null): Record {
        val records = load(context, applicationDirectory)
        val record = Record(nextId(records, issued(context, applicationDirectory)), frameId, geometry, area)
        prefs(context).edit()
            .putString(key("records", applicationDirectory), format(records + record))
            .putInt(key("issued", applicationDirectory), record.id)
            .apply()
        return record
    }

    /** Drops the shapes whose case is gone and keeps new numbers above every case already in the form. */
    fun syncWithCases(context: Context, applicationDirectory: String?, caseKeys: List<String>) {
        val records = load(context, applicationDirectory)
        val kept = withoutMissing(records, caseKeys)
        val edit = prefs(context).edit()
        if (kept.size != records.size) edit.putString(key("records", applicationDirectory), format(kept))
        val floor = maxOf(issued(context, applicationDirectory), highestNumber(caseKeys))
        edit.putInt(key("issued", applicationDirectory), floor).apply()
    }

    private fun issued(context: Context, applicationDirectory: String?): Int = prefs(context).getInt(key("issued", applicationDirectory), 0)

    private fun key(kind: String, applicationDirectory: String?) = kind + ":" + (applicationDirectory ?: "")

    private fun prefs(context: Context) = context.getSharedPreferences("milsat_records", Context.MODE_PRIVATE)
}
