package gov.census.cspro.maps

import africa.milsat.loci.core.arcgis.ArcGisApp
import africa.milsat.loci.core.arcgis.ArcGisAppTransport
import africa.milsat.loci.core.arcgis.ArcGisTransport
import org.json.JSONObject
import java.net.URI

/** The client id and secret of an app registered with ArcGIS, from milsat.json. Either may still be missing here; [transport] refuses that. */
class MilsatArcGisSignIn(val clientId: String, private val clientSecret: String, val tokenUrl: String?) {
    override fun toString(): String = "MilsatArcGisSignIn(${tokenUrl ?: ArcGisApp.ONLINE_TOKEN_URL})"

    /** The form names both the layer and the secret, so its layer's host may have the token. */
    fun transport(base: ArcGisTransport, layerUrl: String): ArcGisTransport =
        ArcGisAppTransport(ArcGisApp(clientId, clientSecret, tokenUrl ?: ArcGisApp.ONLINE_TOKEN_URL, setOfNotNull(runCatching { URI(layerUrl).host }.getOrNull())), base)
}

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

    /** The block's own client id and secret, else those of `arcgis` unless the block has a token of its own. Null when neither names one. */
    fun signIn(arcgis: JSONObject, block: JSONObject): MilsatArcGisSignIn? {
        fun names(json: JSONObject) = json.opt("clientId") is String || json.opt("clientSecret") is String
        val from = when {
            names(block) -> block
            block.opt("token") is String -> return null
            names(arcgis) -> arcgis
            else -> return null
        }
        return MilsatArcGisSignIn(str(from, "clientId").orEmpty(), str(from, "clientSecret").orEmpty(), str(from, "tokenUrl") ?: str(arcgis, "tokenUrl"))
    }

    fun hostAllowed(url: String, hosts: String): Boolean {
        val host = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
        return hosts.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.any { host == it || host.endsWith(".$it") }
    }
}
