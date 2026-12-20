package gov.census.cspro.maps

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * The shapes the map step has captured for a form, kept per application folder. A case is tied to its shape by
 * its key: the form takes its case ID from the record number the map step hands over.
 */
object MilsatRecords {
    data class Record(val id: Int, val frameId: String, val geometry: String)

    /** A case as the case list knows it; the location is only set for forms that keep one in the case list. */
    data class CaseRef(val key: String, val label: String, val latitude: Double?, val longitude: Double?)

    /** What the records map draws for one case. */
    data class Shown(val key: String, val label: String, val geoJson: String)

    fun nextId(records: List<Record>): Int = (records.maxOfOrNull { it.id } ?: 0) + 1

    /** Case keys are padded ("0007"); a record is numbered "7". */
    fun normalizeKey(key: String): String = key.trim().trimStart('0').ifEmpty { "0" }

    fun resolve(records: List<Record>, cases: List<CaseRef>): List<Shown> {
        val byKey = records.associateBy { it.id.toString() }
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
        records.forEach { array.put(JSONObject().put("id", it.id).put("frameId", it.frameId).put("geometry", it.geometry)) }
    }.toString()

    fun parse(text: String?): List<Record> {
        val array = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val geometry = item.optString("geometry")
            if (!item.has("id") || geometry.isEmpty()) null else Record(item.getInt("id"), item.optString("frameId"), geometry)
        }
    }

    fun casesToJson(cases: List<CaseRef>): String = JSONArray().also { array ->
        for (case in cases) {
            val item = JSONObject().put("key", case.key).put("label", case.label)
            case.latitude?.takeIf { it.isFinite() }?.let { item.put("lat", it) }
            case.longitude?.takeIf { it.isFinite() }?.let { item.put("lon", it) }
            array.put(item)
        }
    }.toString()

    fun casesFromJson(text: String?): List<CaseRef> {
        val array = text?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            CaseRef(
                item.optString("key"),
                item.optString("label"),
                item.takeIf { it.has("lat") }?.optDouble("lat"),
                item.takeIf { it.has("lon") }?.optDouble("lon"),
            )
        }
    }

    fun load(context: Context, applicationDirectory: String?): List<Record> = parse(prefs(context).getString(key(applicationDirectory), null))

    fun add(context: Context, applicationDirectory: String?, frameId: String, geometry: String): Record {
        val records = load(context, applicationDirectory)
        val record = Record(nextId(records), frameId, geometry)
        save(context, applicationDirectory, records + record)
        return record
    }

    /** Drops the shapes whose case is gone, so a case that was never saved or was deleted leaves no shape on the map. */
    fun keepOnly(context: Context, applicationDirectory: String?, caseKeys: List<String>) {
        val records = load(context, applicationDirectory)
        val kept = withoutMissing(records, caseKeys)
        if (kept.size != records.size) save(context, applicationDirectory, kept)
    }

    private fun save(context: Context, applicationDirectory: String?, records: List<Record>) {
        prefs(context).edit().putString(key(applicationDirectory), format(records)).apply()
    }

    private fun key(applicationDirectory: String?) = "records:" + (applicationDirectory ?: "")

    private fun prefs(context: Context) = context.getSharedPreferences("milsat_records", Context.MODE_PRIVATE)
}
