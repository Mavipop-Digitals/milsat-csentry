package gov.census.cspro.maps

import com.google.android.gms.maps.model.LatLng
import gov.census.cspro.maps.geojson.Polygon
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MilsatGeoTest {
    private val a = GeoPoint(lat = 6.5, lng = 3.4)
    private val b = GeoPoint(lat = 6.6, lng = 3.5)
    private val c = GeoPoint(lat = 6.7, lng = 3.3)

    private fun polygonJson(vararg lngLat: Pair<Double, Double>) =
        """{"type":"Polygon","coordinates":[[${lngLat.joinToString(",") { "[${it.first},${it.second}]" }}]]}"""

    @Test
    fun openRingIsClosedWithItsFirstPoint() {
        val ring = MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.5 to 6.6, 3.3 to 6.7))
        assertEquals(listOf(a, b, c, a), ring)
    }

    @Test
    fun closedRingIsNotClosedTwice() {
        val ring = MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.5 to 6.6, 3.3 to 6.7, 3.4 to 6.5))
        assertEquals(listOf(a, b, c, a), ring)
    }

    @Test
    fun geoJsonLongitudeFirstBecomesLatitudeLongitude() {
        val first = MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.5 to 6.6, 3.3 to 6.7))?.first()
        assertEquals(6.5, first?.lat)
        assertEquals(3.4, first?.lng)
    }

    @Test
    fun fewerThanThreeDistinctPointsIsRejected() {
        assertNull(MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.5 to 6.6)))
        assertNull(MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.5 to 6.6, 3.4 to 6.5)))
        assertNull(MilsatGeo.ringFromGeoJson(polygonJson(3.4 to 6.5, 3.4 to 6.5, 3.4 to 6.5, 3.4 to 6.5)))
        assertNull(MilsatGeo.closeRing(listOf(a, b)))
    }

    @Test
    fun otherShapesAndBadInputAreRejected() {
        assertNull(MilsatGeo.ringFromGeoJson("""{"type":"Point","coordinates":[3.4,6.5]}"""))
        assertNull(MilsatGeo.ringFromGeoJson("not json"))
        assertNull(MilsatGeo.ringFromGeoJson("""{"type":"Polygon","coordinates":[]}"""))
    }

    @Test
    fun ringSurvivesGeoJsonRoundTrip() {
        val closed = listOf(a, b, c, a)
        val geoJson = MilsatGeo.ringToGeoJson(closed)
        assertNotNull(geoJson)
        assertEquals(closed, MilsatGeo.ringFromGeoJson(geoJson.orEmpty()))
    }

    @Test
    fun ringToGeoJsonWritesLongitudeFirst() {
        val geoJson = MilsatGeo.ringToGeoJson(listOf(a, b, c)).orEmpty()
        val first = JSONObject(geoJson).getJSONArray("coordinates").getJSONArray(0).getJSONArray(0)
        assertEquals(3.4, first.getDouble(0), 0.0)
        assertEquals(6.5, first.getDouble(1), 0.0)
    }

    @Test
    fun existingPolygonBecomesMapFeatureAndComesBack() {
        val polygon = Polygon(listOf(listOf(LatLng(6.5, 3.4), LatLng(6.6, 3.5), LatLng(6.7, 3.3), LatLng(6.5, 3.4))))
        val feature = MilsatGeo.toMapFeature(polygon, id = 1)
        assertNotNull(feature)
        assertEquals(1, feature?.id)
        assertEquals(listOf(a, b, c, a), MilsatGeo.ringFromGeoJson(feature?.geoJson.orEmpty()))
    }

    @Test
    fun latLngListIsTheClosedRingInOrder() {
        val list = MilsatGeo.toLatLngList(listOf(a, b, c, a))
        assertEquals(4, list.size)
        assertEquals(6.5, list[0].latitude, 0.0)
        assertEquals(3.4, list[0].longitude, 0.0)
        assertEquals(list.first(), list.last())
    }
}
