package gov.census.cspro.maps

import africa.milsat.loci.core.model.MapFeature
import com.google.android.gms.maps.model.LatLng
import gov.census.cspro.maps.geojson.Polygon
import org.json.JSONArray
import org.json.JSONObject

/** One position in degrees. GeoJSON stores it as [longitude, latitude]; this type keeps the names apart. */
data class GeoPoint(val lat: Double, val lng: Double)

object MilsatGeo {

    private const val MIN_VERTICES = 3

    /**
     * The outer ring of the Polygon in [geoJson], closed (first point repeated last), or null when it is not a
     * polygon or has fewer than three distinct vertices.
     */
    fun ringFromGeoJson(geoJson: String): List<GeoPoint>? {
        val ring = try {
            val shape = JSONObject(geoJson)
            if (shape.optString("type") != "Polygon") return null
            val outer = shape.getJSONArray("coordinates").getJSONArray(0)
            (0 until outer.length()).map { i ->
                val position = outer.getJSONArray(i)
                GeoPoint(lat = position.getDouble(1), lng = position.getDouble(0))
            }
        } catch (_: Exception) {
            return null
        }
        return closeRing(ring)
    }

    /** [ring] closed, or null when it has fewer than three distinct vertices. */
    fun closeRing(ring: List<GeoPoint>): List<GeoPoint>? {
        val open = if (ring.size > 1 && ring.first() == ring.last()) ring.dropLast(1) else ring
        if (open.distinct().size < MIN_VERTICES) return null
        return open + open.first()
    }

    /** The closed ring the way CSEntry's polygon capture returns it. */
    fun toLatLngList(ring: List<GeoPoint>): ArrayList<LatLng> =
        ArrayList(ring.map { LatLng(it.lat, it.lng) })

    /** A GeoJSON Polygon with [ring] as its only ring, closed when it is not already. */
    fun ringToGeoJson(ring: List<GeoPoint>): String? {
        val closed = closeRing(ring) ?: return null
        val positions = JSONArray()
        closed.forEach { positions.put(JSONArray(listOf(it.lng, it.lat))) }
        return JSONObject()
            .put("type", "Polygon")
            .put("coordinates", JSONArray().put(positions))
            .toString()
    }

    /** CSEntry's polygon as the map's feature input, or null when its outer ring is not a polygon. */
    fun toMapFeature(polygon: Polygon, id: Int): MapFeature? {
        val outer = polygon.coordinates.firstOrNull() ?: return null
        val geoJson = ringToGeoJson(outer.map { GeoPoint(it.latitude, it.longitude) }) ?: return null
        return MapFeature(id = id, geoJson = geoJson)
    }
}
