package gov.census.cspro.maps

import org.json.JSONObject
import java.net.URI

/** Reads layers and tokens out of the "arcgis" object of milsat.json, the same way for cases and frames. */
object MilsatArcGisLayers {
    const val DEFAULT_HOSTS = "arcgis.com"
    private val LAYER_ID = Regex("\\d{1,5}")

    /** A real JSON string, trimmed; a number, a boolean or a null is not read as text. */
    fun str(json: JSONObject, name: String): String? = (json.opt(name) as? String)?.trim()?.ifEmpty { null }

    /** The block's own `layerUrl`, else its `layer` id on `arcgis.serviceUrl`. Null when neither is given. */
    fun layerUrl(arcgis: JSONObject, block: JSONObject): String? {
        str(block, "layerUrl")?.let { return it }
        val service = str(arcgis, "serviceUrl")?.trimEnd('/') ?: return null
        val id = (block.opt("layer")?.toString() ?: return null).trim()
        return if (LAYER_ID.matches(id)) "$service/$id" else null
    }

    /**
     * The file's own token wins, block first; an empty `"token": ""` in the block or in `arcgis` means none. Only when the file gives no token
     * is the build's used, and only for a host in [buildHosts], so a form cannot send it to a server of its own.
     */
    fun token(arcgis: JSONObject, block: JSONObject, buildToken: String, layerUrl: String, buildHosts: String): String? {
        if (block.has("token") && block.opt("token") is String) return str(block, "token")
        if (arcgis.has("token") && arcgis.opt("token") is String) return str(arcgis, "token")
        return buildToken.trim().ifEmpty { null }?.takeIf { hostAllowed(layerUrl, buildHosts) }
    }

    fun hostAllowed(url: String, hosts: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return hosts.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.any { host == it || host.endsWith(".$it") }
    }
}
