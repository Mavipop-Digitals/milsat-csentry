package gov.census.cspro.maps

import africa.milsat.loci.core.model.MapBaseMap
import africa.milsat.loci.core.style.MarkerShape
import com.google.android.gms.maps.model.LatLng
import gov.census.cspro.maps.geojson.Feature
import gov.census.cspro.maps.geojson.FeatureCollection
import gov.census.cspro.maps.geojson.GeometryCollection
import gov.census.cspro.maps.geojson.LineString
import gov.census.cspro.maps.geojson.MultiPoint
import gov.census.cspro.maps.geojson.Point
import gov.census.cspro.maps.geojson.Polygon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MilsatMapDataTest {
    private val view = ViewSize(width = 400.0, height = 800.0)

    private fun marker(
        id: Int,
        lat: Double = 6.5,
        lng: Double = 3.4,
        text: String? = null,
        image: String? = null,
        background: Int = 0xFFF44343.toInt(),
        description: String? = null,
    ) = MarkerSpec(id, lat, lng, text, 0xFF000000.toInt(), background, image, description, -1, -1, -1)

    private fun collection(vararg features: Feature) = FeatureCollection(features.toList(), null)

    private fun feature(geometry: gov.census.cspro.maps.geojson.Geometry, props: Map<String, Any> = emptyMap()) = Feature(geometry, props)

    // ---- markers

    @Test
    fun markerWithoutAlphaBecomesOpaque() {
        assertEquals(0xFFF44343.toInt(), MilsatMapData.opaque(0x00F44343))
        assertEquals(0x80F44343.toInt(), MilsatMapData.opaque(0x80F44343.toInt()))
    }

    @Test
    fun lookIsImageThenTextThenPin() {
        assertTrue(MilsatMapData.lookOf(marker(1, image = "a.png", text = "x")) is MarkerLook.Image)
        assertTrue(MilsatMapData.lookOf(marker(1, text = "x")) is MarkerLook.Text)
        assertTrue(MilsatMapData.lookOf(marker(1)) is MarkerLook.Pin)
    }

    @Test
    fun markersWithTheSameLookShareALayerAndKeepTheirCsproIds() {
        val layers = MilsatMapData.markerLayers(listOf(marker(7), marker(9, lat = 6.6), marker(11, text = "A")), iconFor = { null })
        assertEquals(2, layers.size)
        assertEquals(listOf(7, 9), layers[0].features.map { it.id })
        assertEquals(listOf(11), layers[1].features.map { it.id })
    }

    @Test
    fun markerPointIsGeoJsonLongitudeFirst() {
        val layers = MilsatMapData.markerLayers(listOf(marker(1, lat = 6.5, lng = 3.4)), iconFor = { null })
        val point = JSONObject(layers.single().features.single().geoJson!!)
        assertEquals("Point", point.getString("type"))
        assertEquals(3.4, point.getJSONArray("coordinates").getDouble(0), 0.0)
        assertEquals(6.5, point.getJSONArray("coordinates").getDouble(1), 0.0)
    }

    @Test
    fun iconBytesGoIntoTheLayerStyle() {
        val icon = byteArrayOf(1, 2, 3)
        val style = MilsatMapData.markerLayers(listOf(marker(1, text = "A")), iconFor = { icon }).single().style!!.point
        assertTrue(style.iconPng.contentEquals(icon))
        assertEquals(MarkerShape.PIN, style.shape)
        assertFalse(style.showLabel)
    }

    @Test
    fun layerIdsTellMarkersFromShapes() {
        val layers = MilsatMapData.markerLayers(listOf(marker(3)), iconFor = { null })
        assertEquals(3, MilsatMapData.markerIdOf(layers.single().id, 3))
        assertNull(MilsatMapData.markerIdOf("${MilsatMapData.GEOMETRY_LAYER_PREFIX}0-0", 1_000_000))
        assertNull(MilsatMapData.markerIdOf(null, 3))
    }

    @Test
    fun popupShowsDescriptionAndOnlyShowsTextWithAnImage() {
        assertNull(MilsatMapData.popupOf(marker(1, text = "A")))
        assertEquals(null to "Home", MilsatMapData.popupOf(marker(1, text = "A", description = "Home")))
        assertEquals("A" to null, MilsatMapData.popupOf(marker(1, text = "A", image = "a.png")))
        assertNull(MilsatMapData.popupOf(marker(1)))
    }

    // ---- geometry

    @Test
    fun shapesBecomeLayersByKindWithGeoJsonLongitudeFirst() {
        val polygon = Polygon(listOf(listOf(LatLng(6.0, 3.0), LatLng(6.0, 4.0), LatLng(7.0, 4.0))))
        val layers = MilsatMapData.geometryLayers(
            listOf(collection(feature(Point(LatLng(6.5, 3.5))), feature(LineString(listOf(LatLng(6.0, 3.0), LatLng(6.1, 3.1)))), feature(polygon))),
        )
        assertEquals(3, layers.size)
        val ring = JSONObject(layers[2].features.single().geoJson!!).getJSONArray("coordinates").getJSONArray(0)
        assertEquals(4, ring.length())
        assertEquals(3.0, ring.getJSONArray(0).getDouble(0), 0.0)
        assertEquals(6.0, ring.getJSONArray(0).getDouble(1), 0.0)
        assertEquals(ring.getJSONArray(0).toString(), ring.getJSONArray(3).toString())
    }

    @Test
    fun shapeIdsAreUniqueAndDoNotClashWithMarkerIds() {
        val c = collection(feature(MultiPoint(listOf(LatLng(1.0, 1.0), LatLng(2.0, 2.0)))), feature(Point(LatLng(3.0, 3.0))))
        val ids = MilsatMapData.geometryLayers(listOf(c, c)).flatMap { l -> l.features.map { it.id } }
        assertEquals(6, ids.size)
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it >= 1_000_000 })
    }

    @Test
    fun geometryCollectionIsFlattenedAndBadShapesAreDropped() {
        val flat = GeometryCollection(listOf(Point(LatLng(1.0, 1.0)), LineString(listOf(LatLng(1.0, 1.0))), Polygon(listOf(listOf(LatLng(1.0, 1.0), LatLng(2.0, 2.0))))))
        val layers = MilsatMapData.geometryLayers(listOf(collection(feature(flat))))
        assertEquals(1, layers.size)
        assertEquals(1, layers.single().features.size)
    }

    @Test
    fun polygonStyleComesFromThePropertiesAndSplitsLayers() {
        val ring = listOf(listOf(LatLng(6.0, 3.0), LatLng(6.0, 4.0), LatLng(7.0, 4.0)))
        val layers = MilsatMapData.geometryLayers(
            listOf(collection(
                feature(Polygon(ring), mapOf("stroke" to "#00FF00", "stroke-width" to 4, "fill" to "#0000FF", "fill-opacity" to "0.5")),
                feature(Polygon(ring)),
            )),
        )
        assertEquals(2, layers.size)
        val styled = layers[0].style!!
        assertEquals(0xFF00FF00.toInt(), styled.lineColor)
        assertEquals(4.0, styled.lineWidth, 0.0)
        assertEquals(0xFF0000FF.toInt(), styled.fillColor)
        assertEquals(0.5, styled.fillOpacity, 0.0)
        assertEquals(2.0, layers[1].style!!.lineWidth, 0.0)
    }

    @Test
    fun polygonCentreMarkerIsHidden() {
        val ring = listOf(listOf(LatLng(6.0, 3.0), LatLng(6.0, 4.0), LatLng(7.0, 4.0)))
        val style = MilsatMapData.geometryLayers(listOf(collection(feature(Polygon(ring))))).single().style!!
        assertNotNull(style.polygonCentre.iconPng)
        assertTrue(style.polygonCentre.iconPng!!.isNotEmpty())
    }

    @Test
    fun contentBoundsCoverMarkersAndShapes() {
        val c = collection(feature(LineString(listOf(LatLng(5.0, 2.0), LatLng(8.0, 4.0)))))
        val box = MilsatMapData.contentBounds(listOf(marker(1, lat = 6.5, lng = 3.4)), listOf(c))!!
        assertEquals(5.0, box.minLat, 0.0)
        assertEquals(8.0, box.maxLat, 0.0)
        assertEquals(2.0, box.minLng, 0.0)
        assertEquals(4.0, box.maxLng, 0.0)
        assertNull(MilsatMapData.contentBounds(emptyList(), emptyList()))
    }

    // ---- camera

    @Test
    fun savedCameraWinsOverZoomToAndFramesTheAskedZoom() {
        val plan = MilsatMapData.cameraPlan(
            saved = CameraSpec(6.5, 3.4, 14f, 0f), zoomTo = CameraSpec(1.0, 1.0, 15f, 0f),
            zoomToBounds = null, paddingPct = 0.0, content = null, view = view,
        ) as CameraPlan.Frame
        assertEquals(6.5, plan.box.centre.lat, 1e-9)
        assertEquals(14.0, MilsatMapData.zoomToFit(plan.box, view, 13.0, 15.0), 0.0)
    }

    @Test
    fun anEmptySavedCameraIsIgnored() {
        val plan = MilsatMapData.cameraPlan(
            saved = CameraSpec(0.0, 0.0, 0f, 0f), zoomTo = null, zoomToBounds = null, paddingPct = 0.0,
            content = GeoBox(6.0, 7.0, 3.0, 4.0), view = view,
        )
        assertTrue(plan is CameraPlan.Frame)
    }

    @Test
    fun zoomOutsideTheSupportedRangeIsClamped() {
        val tooFar = MilsatMapData.boxAround(6.5, 3.4, 5.0, view)
        val tooNear = MilsatMapData.boxAround(6.5, 3.4, 19.0, view)
        assertEquals(13.0, MilsatMapData.zoomToFit(tooFar, view, 13.0, 15.0), 0.0)
        assertEquals(15.0, MilsatMapData.zoomToFit(tooNear, view, 13.0, 15.0), 0.0)
    }

    @Test
    fun paddingWidensTheGeoBox() {
        val box = GeoBox(6.0, 7.0, 3.0, 4.0)
        val padded = MilsatMapData.pad(box, 0.25)
        assertEquals(2.0, padded.latSpan, 1e-9)
        assertEquals(2.0, padded.lngSpan, 1e-9)
        assertEquals(box.centre, padded.centre)
        assertEquals(box, MilsatMapData.pad(box, 0.0))
    }

    @Test
    fun smallContentIsFitByTheMapAndWideContentIsFramed() {
        val small = MilsatMapData.cameraPlan(null, null, null, 0.0, GeoBox(6.5, 6.5001, 3.4, 3.4001), view)
        val wide = MilsatMapData.cameraPlan(null, null, null, 0.0, GeoBox(4.0, 9.0, 2.0, 8.0), view)
        assertTrue(small is CameraPlan.FitContent)
        assertTrue(wide is CameraPlan.Frame)
        assertEquals(CameraPlan.None, MilsatMapData.cameraPlan(null, null, null, 0.0, null, view))
    }

    @Test
    fun boundsWithNoSizeStillMakeAWorkArea() {
        val area = MilsatMapData.frameArea(GeoBox(6.5, 6.5, 3.4, 3.4))
        assertEquals(MilsatMapData.FRAME_AREA_ID, area.id)
        assertEquals(5, area.polygons.single().single().size)
    }

    @Test
    fun reportedCameraFollowsThePlan() {
        val previous = CameraSpec(1.0, 2.0, 3f, 0f)
        assertEquals(previous, MilsatMapData.reportedCamera(CameraPlan.None, view, previous))
        val framed = MilsatMapData.reportedCamera(CameraPlan.Frame(MilsatMapData.boxAround(6.5, 3.4, 14.0, view)), view, previous)
        assertEquals(6.5, framed.latitude, 1e-9)
        assertEquals(14f, framed.zoom, 0f)
        assertTrue(framed.isKnown)
    }

    // ---- base map

    @Test
    fun baseMapsMapToTheNearestImagery() {
        assertEquals(BaseMapChoice(MapBaseMap.IMAGERY_3, approximate = false), MilsatMapData.baseMapFor(MapData.BASE_MAP_NORMAL))
        assertEquals(MapBaseMap.IMAGERY_2, MilsatMapData.baseMapFor(MapData.BASE_MAP_SATELLITE).baseMap)
        assertEquals(MapBaseMap.IMAGERY_1, MilsatMapData.baseMapFor(MapData.BASE_MAP_HYBRID).baseMap)
        assertTrue(MilsatMapData.baseMapFor(MapData.BASE_MAP_TERRAIN).approximate)
        assertTrue(MilsatMapData.baseMapFor(MapData.BASE_MAP_NONE).approximate)
        assertTrue(MilsatMapData.baseMapFor(MapData.BASE_MAP_CUSTOM).approximate)
    }
}
