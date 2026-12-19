package gov.census.cspro.maps

import africa.milsat.loci.core.layers.MapLayer
import africa.milsat.loci.core.model.MapBaseMap
import africa.milsat.loci.core.model.MapFeature
import africa.milsat.loci.core.style.ArgbColor
import africa.milsat.loci.core.style.LayerStyle
import africa.milsat.loci.core.style.MarkerShape
import africa.milsat.loci.core.style.MarkerStyle
import africa.milsat.loci.core.workarea.MapWorkArea
import africa.milsat.loci.core.workarea.PolygonGeometryType
import gov.census.cspro.maps.geojson.Feature
import gov.census.cspro.maps.geojson.FeatureCollection
import gov.census.cspro.maps.geojson.Geometry
import gov.census.cspro.maps.geojson.GeometryCollection
import gov.census.cspro.maps.geojson.LineString
import gov.census.cspro.maps.geojson.MultiLineString
import gov.census.cspro.maps.geojson.MultiPoint
import gov.census.cspro.maps.geojson.MultiPolygon
import gov.census.cspro.maps.geojson.Point
import gov.census.cspro.maps.geojson.Polygon
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import africa.milsat.loci.core.geo.LatLng as GeoLatLng
import com.google.android.gms.maps.model.LatLng as GmsLatLng

/** A CSPro map marker without the Android types, so it can be compared and tested. */
data class MarkerSpec(
    val id: Int,
    val latitude: Double,
    val longitude: Double,
    val text: String?,
    val textColor: Int,
    val backgroundColor: Int,
    val imageUrlOrFilePath: String?,
    val description: String?,
    val onClickCallback: Int,
    val onClickInfoWindowCallback: Int,
    val onDragCallback: Int,
)

/** A CSPro map button: a text label, or an image from a path, a url or a resource. */
data class ButtonSpec(
    val id: Int,
    val label: String?,
    val imageUrlOrFilePath: String?,
    val imageResourceId: Int,
    val onClickCallback: Int,
)

data class CameraSpec(val latitude: Double, val longitude: Double, val zoom: Float, val bearing: Float) {
    /** CSPro hands back a camera of 0, 0 at zoom 0 when it never saw one. */
    val isKnown: Boolean get() = !(latitude == 0.0 && longitude == 0.0 && zoom == 0f)
}

/** What a marker looks like. Markers that look the same share one SDK layer. */
sealed interface MarkerLook {
    data class Pin(val color: Int) : MarkerLook
    data class Text(val text: String, val background: Int, val foreground: Int) : MarkerLook
    data class Image(val source: String) : MarkerLook
}

/** The map's size in dp. */
data class ViewSize(val width: Double, val height: Double)

/** The smallest box around some positions. */
data class GeoBox(val minLat: Double, val maxLat: Double, val minLng: Double, val maxLng: Double) {
    val centre: GeoLatLng get() = GeoLatLng((minLat + maxLat) / 2, (minLng + maxLng) / 2)
    val latSpan: Double get() = maxLat - minLat
    val lngSpan: Double get() = maxLng - minLng
    val maxSpan: Double get() = maxOf(latSpan, lngSpan)
}

sealed interface CameraPlan {
    /** Nothing to show and nothing asked for: leave the camera where it is. */
    data object None : CameraPlan

    /** Let the map fit itself to the markers and shapes, which it does tightly for a small area. */
    data class FitContent(val content: GeoBox) : CameraPlan

    /** Frame [box] with the work-area fit, the only camera call that takes an area. */
    data class Frame(val box: GeoBox) : CameraPlan
}

data class BaseMapChoice(val baseMap: MapBaseMap, val approximate: Boolean)

/** CSPro Map data turned into what the Milsat map takes. Nothing here touches Android. */
object MilsatMapData {
    const val MARKER_LAYER_PREFIX = "marker-"
    const val GEOMETRY_LAYER_PREFIX = "geometry-"
    const val FRAME_AREA_ID = "camera-frame"

    /** Marker ids are small; shapes count up from here so an id never means two things. */
    private const val GEOMETRY_ID_BASE = 1_000_000

    /** The SDK scales an icon to a square this size, so a text bubble is drawn at the bottom of a square of it. */
    const val ICON_SIZE_DP = 72f

    private const val DEFAULT_ZOOM = 15f
    private const val MIN_FRAME_ZOOM = 13.0
    private const val MAX_FRAME_ZOOM = 15.0
    private const val MAX_PADDING_PCT = 0.4
    private const val TILE_POINTS = 512.0
    private const val FIT_USED = 0.9

    // A transparent pixel keeps the SDK from drawing its own centre or start marker on a shape.
    private val transparentPng: ByteArray = intArrayOf(137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0, 31, 21, 196, 137, 0, 0, 0, 11, 73, 68, 65, 84, 120, 156, 99, 96, 0, 2, 0, 0, 5, 0, 1, 122, 94, 171, 63, 0, 0, 0, 0, 73, 69, 78, 68, 174, 66, 96, 130).map { it.toByte() }.toByteArray()

    // ------------------------------------------------------------------ markers

    /** A marker with no colour of its own has an alpha of 0 in CSPro, which Google ignores, so it is made opaque. */
    fun opaque(color: Int): Int = if ((color ushr 24) == 0) color or 0xFF000000.toInt() else color

    fun lookOf(marker: MarkerSpec): MarkerLook = when {
        !marker.imageUrlOrFilePath.isNullOrEmpty() -> MarkerLook.Image(marker.imageUrlOrFilePath)
        !marker.text.isNullOrEmpty() -> MarkerLook.Text(marker.text, opaque(marker.backgroundColor), opaque(marker.textColor))
        else -> MarkerLook.Pin(opaque(marker.backgroundColor))
    }

    /** One layer per distinct look; each feature carries the CSPro marker id. [iconFor] draws a text or image icon, or null while it is not ready. */
    fun markerLayers(markers: List<MarkerSpec>, iconFor: (MarkerLook) -> ByteArray?): List<MapLayer> =
        markers.groupBy { lookOf(it) }.entries.mapIndexed { index, (look, group) ->
            MapLayer(
                id = "$MARKER_LAYER_PREFIX$index",
                label = "Markers",
                features = group.map { MapFeature(id = it.id, geoJson = pointJson(it.latitude, it.longitude)) },
                style = LayerStyle(point = markerStyle(look, iconFor(look))),
            )
        }

    private fun markerStyle(look: MarkerLook, icon: ByteArray?): MarkerStyle {
        val color = when (look) {
            is MarkerLook.Pin -> look.color
            is MarkerLook.Text -> look.background
            is MarkerLook.Image -> MarkerStyle.DEFAULT_COLOR
        }
        return MarkerStyle(
            shape = MarkerShape.PIN,
            color = color,
            sizeDp = if (icon != null) ICON_SIZE_DP else MarkerStyle.DEFAULT_SIZE_DP,
            showLabel = false,
            iconPng = icon,
        )
    }

    /** The CSPro marker id behind a tapped SDK feature, or null when it is a shape. */
    fun markerIdOf(layerId: String?, featureId: Int): Int? =
        if (layerId?.startsWith(MARKER_LAYER_PREFIX) == true) featureId else null

    /** The title and body of a marker's popup; the text only shows with an image, as on the Google map. Null when there is nothing to show. */
    fun popupOf(marker: MarkerSpec): Pair<String?, String?>? {
        val text = if (marker.imageUrlOrFilePath.isNullOrEmpty()) null else marker.text?.takeIf { it.isNotEmpty() }
        val description = marker.description?.takeIf { it.isNotEmpty() }
        return if (text == null && description == null) null else text to description
    }

    // ----------------------------------------------------------------- geometry

    private enum class Kind { POINT, LINE, POLYGON }

    private data class Shape(val kind: Kind, val geoJson: String, val style: ShapeStyle)

    private data class ShapeStyle(val stroke: Int?, val width: Double?, val fill: Int?, val fillOpacity: Double?)

    /** One layer per collection, kind of shape and look, so the per-feature colours of GeoJSON survive a per-layer style. */
    fun geometryLayers(collections: List<FeatureCollection>): List<MapLayer> {
        var nextId = GEOMETRY_ID_BASE
        return collections.flatMapIndexed { index, collection ->
            val shapes = collection.features.flatMap { feature -> feature.geometry?.let { shapesOf(it, styleOf(feature)) }.orEmpty() }
            shapes.groupBy { it.kind to it.style }.entries.mapIndexed { n, (key, group) ->
                MapLayer(
                    id = "$GEOMETRY_LAYER_PREFIX$index-$n",
                    label = "Geometry",
                    features = group.map { MapFeature(id = nextId++, geoJson = it.geoJson) },
                    style = layerStyle(key.first, key.second),
                )
            }
        }
    }

    private fun layerStyle(kind: Kind, style: ShapeStyle): LayerStyle {
        val base = LayerStyle()
        val hidden = MarkerStyle(shape = MarkerShape.PIN, sizeDp = MarkerStyle.MIN_SIZE_DP, showLabel = false, iconPng = transparentPng)
        return base.copy(
            point = if (kind == Kind.POINT) MarkerStyle(shape = MarkerShape.PIN, showLabel = false) else hidden,
            polygonCentre = hidden,
            lineColor = style.stroke ?: base.lineColor,
            lineWidth = style.width?.takeIf { it > 0.0 } ?: base.lineWidth,
            fillColor = style.fill ?: base.fillColor,
            fillOpacity = style.fillOpacity?.takeIf { it in 0.0..1.0 } ?: base.fillOpacity,
        )
    }

    private fun styleOf(feature: Feature): ShapeStyle {
        val p = feature.properties
        return ShapeStyle(
            stroke = ArgbColor.parse(p["stroke"]),
            width = numberOf(p["stroke-width"]),
            fill = ArgbColor.parse(p["fill"]),
            fillOpacity = numberOf(p["fill-opacity"]),
        )
    }

    private fun numberOf(value: Any?): Double? = when (value) {
        is Number -> value.toDouble()
        is String -> value.toDoubleOrNull()
        else -> null
    }

    private fun shapesOf(geometry: Geometry, style: ShapeStyle): List<Shape> = when (geometry) {
        is Point -> listOf(Shape(Kind.POINT, pointJson(geometry.coordinates.latitude, geometry.coordinates.longitude), style))
        is MultiPoint -> geometry.coordinates.map { Shape(Kind.POINT, pointJson(it.latitude, it.longitude), style) }
        is LineString -> listOfNotNull(lineShape(geometry.coordinates, style))
        is MultiLineString -> geometry.coordinates.mapNotNull { lineShape(it, style) }
        is Polygon -> listOfNotNull(polygonShape(geometry.coordinates, style))
        is MultiPolygon -> geometry.coordinates.mapNotNull { polygonShape(it, style) }
        is GeometryCollection -> geometry.geometries.flatMap { shapesOf(it, style) }
    }

    private fun lineShape(points: List<GmsLatLng>, style: ShapeStyle): Shape? {
        if (points.size < 2) return null
        val json = JSONObject().put("type", "LineString").put("coordinates", positions(points))
        return Shape(Kind.LINE, json.toString(), style)
    }

    private fun polygonShape(rings: List<List<GmsLatLng>>, style: ShapeStyle): Shape? {
        val closed = rings.map { closed(it) }
        if (closed.firstOrNull()?.let { it.size >= 4 } != true) return null
        val json = JSONObject().put("type", "Polygon").put("coordinates", JSONArray().also { out -> closed.filter { it.size >= 4 }.forEach { out.put(positions(it)) } })
        return Shape(Kind.POLYGON, json.toString(), style)
    }

    private fun closed(ring: List<GmsLatLng>): List<GmsLatLng> =
        if (ring.size > 1 && ring.first() != ring.last()) ring + ring.first() else ring

    /** GeoJSON order: longitude first. */
    private fun positions(points: List<GmsLatLng>): JSONArray =
        JSONArray().also { out -> points.forEach { out.put(JSONArray(listOf(it.longitude, it.latitude))) } }

    private fun pointJson(latitude: Double, longitude: Double): String =
        JSONObject().put("type", "Point").put("coordinates", JSONArray(listOf(longitude, latitude))).toString()

    /** The box around every marker and shape, or null when there are none. */
    fun contentBounds(markers: List<MarkerSpec>, collections: List<FeatureCollection>): GeoBox? {
        val points = markers.map { GeoLatLng(it.latitude, it.longitude) } +
            collections.flatMap { c -> c.features.flatMap { f -> f.geometry?.let { pointsOf(it) }.orEmpty() } }
        return boundsOf(points)
    }

    private fun pointsOf(geometry: Geometry): List<GeoLatLng> = when (geometry) {
        is Point -> listOf(geometry.coordinates.toGeo())
        is MultiPoint -> geometry.coordinates.map { it.toGeo() }
        is LineString -> geometry.coordinates.map { it.toGeo() }
        is MultiLineString -> geometry.coordinates.flatten().map { it.toGeo() }
        is Polygon -> geometry.coordinates.flatten().map { it.toGeo() }
        is MultiPolygon -> geometry.coordinates.flatten().flatten().map { it.toGeo() }
        is GeometryCollection -> geometry.geometries.flatMap { pointsOf(it) }
    }

    private fun GmsLatLng.toGeo() = GeoLatLng(latitude, longitude)

    // ------------------------------------------------------------------- camera

    /**
     * What the camera should do when the map first shows or the logic asks for a new view. The map has no call that
     * takes a centre and zoom or a box, so those frame a work area, which gives a zoom between 13 and 15 only.
     */
    fun cameraPlan(
        saved: CameraSpec?,
        zoomTo: CameraSpec?,
        zoomToBounds: GeoBox?,
        paddingPct: Double,
        content: GeoBox?,
        view: ViewSize,
    ): CameraPlan {
        val point = saved?.takeIf { it.isKnown } ?: zoomTo
        return when {
            point != null -> CameraPlan.Frame(boxAround(point.latitude, point.longitude, if (point.zoom >= 0f) point.zoom.toDouble() else DEFAULT_ZOOM.toDouble(), view))
            zoomToBounds != null -> CameraPlan.Frame(pad(zoomToBounds, paddingPct))
            content == null -> CameraPlan.None
            zoomToFit(content, view, MIN_FRAME_ZOOM, MAX_FRAME_ZOOM) >= MAX_FRAME_ZOOM -> CameraPlan.FitContent(content)
            else -> CameraPlan.Frame(content)
        }
    }

    /** A box that the work-area fit turns into [zoom] (kept between 13 and 15) centred on the point. */
    fun boxAround(latitude: Double, longitude: Double, zoom: Double, view: ViewSize): GeoBox {
        val z = zoom.coerceIn(MIN_FRAME_ZOOM, MAX_FRAME_ZOOM)
        val world = TILE_POINTS * 2.0.pow(z)
        val lngSpan = view.width * FIT_USED * 360 / world * SHRINK
        val latSpan = view.height * FIT_USED * 360 * cos(Math.toRadians(latitude)) / world * SHRINK
        return GeoBox(latitude - latSpan / 2, latitude + latSpan / 2, longitude - lngSpan / 2, longitude + lngSpan / 2)
    }

    // The SDK's own fit arithmetic, which is not public, so the box above frames at the zoom it is built for.
    fun zoomToFit(box: GeoBox, view: ViewSize, min: Double, max: Double): Double {
        val width = view.width * FIT_USED
        val height = view.height * FIT_USED
        val across = if (box.lngSpan > 0) log2(width * 360 / (TILE_POINTS * box.lngSpan)) else max
        val down = if (box.latSpan > 0) log2(height * 360 * cos(Math.toRadians(box.centre.lat)) / (TILE_POINTS * box.latSpan)) else max
        return (floor(minOf(across, down) * 10) / 10).coerceIn(min, max)
    }

    private fun log2(x: Double) = ln(x) / ln(2.0)

    /** The zoom the map picks when it fits itself to markers that span [maxSpan] degrees. */
    fun zoomForEntriesSpan(maxSpan: Double): Double = when {
        maxSpan > 0.1 -> 13.0
        maxSpan > 0.01 -> 14.0
        maxSpan > 0.001 -> 16.0
        else -> 18.0
    }

    private fun boundsOf(points: List<GeoLatLng>): GeoBox? =
        if (points.isEmpty()) null else GeoBox(points.minOf { it.lat }, points.maxOf { it.lat }, points.minOf { it.lng }, points.maxOf { it.lng })

    // Slightly smaller than exact, so rounding down to a tenth of a zoom level cannot land below the zoom asked for.
    private const val SHRINK = 0.99

    /** [box] widened so that [paddingPct] of the screen width is left free on each side. */
    fun pad(box: GeoBox, paddingPct: Double): GeoBox {
        val factor = 1 / (1 - 2 * paddingPct.coerceIn(0.0, MAX_PADDING_PCT))
        val dLat = box.latSpan * (factor - 1) / 2
        val dLng = box.lngSpan * (factor - 1) / 2
        return GeoBox(box.minLat - dLat, box.maxLat + dLat, box.minLng - dLng, box.maxLng + dLng)
    }

    /** The work area whose fit frames [box]. A box with no size is given a hair of one so it is still a polygon. */
    fun frameArea(box: GeoBox): MapWorkArea {
        val dLat = maxOf(box.latSpan, MIN_SPAN) / 2
        val dLng = maxOf(box.lngSpan, MIN_SPAN) / 2
        val c = box.centre
        val ring = listOf(
            GeoLatLng(c.lat - dLat, c.lng - dLng), GeoLatLng(c.lat - dLat, c.lng + dLng),
            GeoLatLng(c.lat + dLat, c.lng + dLng), GeoLatLng(c.lat + dLat, c.lng - dLng),
            GeoLatLng(c.lat - dLat, c.lng - dLng),
        )
        return MapWorkArea(id = FRAME_AREA_ID, type = PolygonGeometryType.POLYGON, polygons = listOf(listOf(ring)))
    }

    private const val MIN_SPAN = 1e-6

    /** The camera to report back to CSPro. The map cannot say where the user panned, so this is where the app last put it. */
    fun reportedCamera(plan: CameraPlan, view: ViewSize, previous: CameraSpec): CameraSpec = when (plan) {
        CameraPlan.None -> previous
        is CameraPlan.FitContent -> plan.content.centre.let { CameraSpec(it.lat, it.lng, zoomForEntriesSpan(plan.content.maxSpan).toFloat(), 0f) }
        is CameraPlan.Frame -> plan.box.centre.let { CameraSpec(it.lat, it.lng, zoomToFit(plan.box, view, MIN_FRAME_ZOOM, MAX_FRAME_ZOOM).toFloat(), 0f) }
    }

    // ----------------------------------------------------------------- base map

    /** The nearest of the three imagery maps. Offline MBTiles and TPK files, and a blank map, have no equivalent. */
    fun baseMapFor(type: Int): BaseMapChoice = when (type) {
        MapData.BASE_MAP_NORMAL -> BaseMapChoice(MapBaseMap.IMAGERY_3, approximate = false)
        MapData.BASE_MAP_SATELLITE -> BaseMapChoice(MapBaseMap.IMAGERY_2, approximate = false)
        MapData.BASE_MAP_HYBRID -> BaseMapChoice(MapBaseMap.IMAGERY_1, approximate = true)
        MapData.BASE_MAP_TERRAIN -> BaseMapChoice(MapBaseMap.IMAGERY_3, approximate = true)
        else -> BaseMapChoice(MapBaseMap.IMAGERY_1, approximate = true)
    }
}
