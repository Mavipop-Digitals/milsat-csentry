package gov.census.cspro.maps

import android.content.Context

/** The frames a form works in. Typed as comma separated IDs, kept per application folder. */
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

    fun load(context: Context, applicationDirectory: String?): List<String> =
        parse(prefs(context).getString(key(applicationDirectory), null)).ids

    fun save(context: Context, applicationDirectory: String?, ids: List<String>) {
        prefs(context).edit().putString(key(applicationDirectory), ids.joinToString(",")).apply()
    }

    private fun key(applicationDirectory: String?) = "frames:" + (applicationDirectory ?: "")

    private fun prefs(context: Context) = context.getSharedPreferences("milsat_frames", Context.MODE_PRIVATE)
}
