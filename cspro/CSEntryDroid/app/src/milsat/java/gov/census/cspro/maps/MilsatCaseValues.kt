package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisFormField
import africa.milsat.loci.core.arcgis.ArcGisFormType
import africa.milsat.loci.core.arcgis.ArcGisValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads the form's items from the engine's dictionary and a case's answers from its case JSON. An item named like a layer column
 * lands in that column (case ignored); [columns] renames an item to another column and wins over the name.
 */
object MilsatCaseValues {
    enum class Kind { TEXT, WHOLE, DECIMAL }

    data class Item(val name: String, val kind: Kind, val length: Int)

    /** The engine wraps every answer as {"type":"json","value":{...}}. */
    private fun value(text: String?): JSONObject? {
        val json = text?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return null
        if (json.opt("type") == "exception") return null
        return json.optJSONObject("value") ?: json.takeIf { it.has("name") || it.has("key") }
    }

    /** False when the engine's answer is missing, not JSON, or an error. */
    fun readable(json: String?): Boolean = value(json) != null

    fun dictionaryName(dictionaryJson: String?): String? = value(dictionaryJson)?.optString("name")?.takeIf { it.isNotEmpty() }

    /** Items that hold one answer per case, as text, whole or decimal numbers. Repeating items and other kinds are left out. */
    fun items(dictionaryJson: String?): List<Item> {
        val levels = value(dictionaryJson)?.optJSONArray("levels") ?: return emptyList()
        val out = LinkedHashMap<String, Item>()
        fun take(items: JSONArray?) {
            for (i in 0 until (items?.length() ?: 0)) {
                val item = items?.optJSONObject(i) ?: continue
                val name = item.optString("name").takeIf { it.isNotEmpty() } ?: continue
                if (item.optJSONObject("occurrences")?.optInt("maximum", 1)?.let { it > 1 } == true) continue
                val length = item.optInt("length", 0).takeIf { it > 0 } ?: 1
                val kind = when (item.optString("contentType")) {
                    "alpha" -> Kind.TEXT
                    "numeric" -> if (item.optInt("decimals", 0) > 0) Kind.DECIMAL else Kind.WHOLE
                    else -> continue
                }
                out.putIfAbsent(name.uppercase(), Item(name, kind, length))
            }
        }
        // Only the first level holds one answer per case; deeper levels repeat.
        for (l in 0 until minOf(1, levels.length())) {
            val level = levels.optJSONObject(l) ?: continue
            take(level.optJSONObject("ids")?.optJSONArray("items"))
            val records = level.optJSONArray("records") ?: continue
            for (r in 0 until records.length()) {
                val record = records.optJSONObject(r) ?: continue
                if (record.optJSONObject("occurrences")?.optInt("maximum", 1)?.let { it > 1 } == true) continue
                take(record.optJSONArray("items"))
            }
        }
        return out.values.toList()
    }

    private fun column(columns: Map<String, String>, name: String): String =
        columns.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value ?: name

    /** One item per column: a renamed item beats an item that merely carries the column's name; otherwise the first wins. */
    private fun winners(items: List<Item>, columns: Map<String, String>): List<Item> =
        items.sortedBy { if (renamed(columns, it.name)) 0 else 1 }.distinctBy { column(columns, it.name).uppercase() }.let { won -> items.filter { it in won } }

    fun formFields(items: List<Item>, columns: Map<String, String> = emptyMap()): List<ArcGisFormField> =
        winners(items, columns).map {
            ArcGisFormField(column(columns, it.name), when (it.kind) {
                Kind.TEXT -> ArcGisFormType.TEXT
                Kind.WHOLE -> ArcGisFormType.WHOLE
                Kind.DECIMAL -> ArcGisFormType.DECIMAL
            }, it.length)
        }

    private fun renamed(columns: Map<String, String>, name: String): Boolean = columns.keys.any { it.equals(name, ignoreCase = true) }

    /** The answers of one case by column name. A blank or not-applicable answer is left out. */
    fun values(items: List<Item>, caseJson: String?, columns: Map<String, String> = emptyMap()): Map<String, ArcGisValue> {
        val root = value(caseJson) ?: return emptyMap()
        val byName = winners(items, columns).associateBy { it.name.uppercase() }
        val out = LinkedHashMap<String, ArcGisValue>()
        fun take(node: JSONObject) {
            for (key in node.keys()) {
                val item = byName[key.uppercase()] ?: continue
                convert(item, node.optJSONObject(key)?.opt("code"))?.let { out.putIfAbsent(column(columns, item.name), it) }
            }
        }
        // Answers sit on the level itself (its ids) or in one of its records. Anything deeper is not a single answer.
        for (levelName in root.keys()) {
            val level = root.optJSONObject(levelName) ?: continue
            take(level)
            for (name in level.keys()) when (val record = level.opt(name)) {
                is JSONObject -> take(record)
                is JSONArray -> for (i in 0 until record.length()) record.optJSONObject(i)?.let { take(it) }
            }
        }
        return out
    }

    private fun convert(item: Item, code: Any?): ArcGisValue? = when {
        code == null || code == JSONObject.NULL -> null
        item.kind == Kind.TEXT -> code.toString().takeIf { it.isNotBlank() }?.let { ArcGisValue.Text(it) }
        code is Number -> {
            val d = code.toDouble()
            when {
                !d.isFinite() -> null
                item.kind == Kind.WHOLE && d == Math.rint(d) && Math.abs(d) < 9.0E18 -> ArcGisValue.Whole(code.toLong())
                else -> ArcGisValue.Decimal(d)
            }
        }
        else -> null
    }
}
