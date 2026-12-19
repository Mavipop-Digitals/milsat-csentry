package gov.census.cspro.maps

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import africa.milsat.loci.android.LociMapView
import africa.milsat.loci.core.model.DataFromMap
import africa.milsat.loci.core.model.DrawGeometry
import africa.milsat.loci.core.model.MapOptions
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.util.getDataHolderExtra

/** Captures a polygon on the Milsat map and returns it the way [CapturePolygonActivity] does. */
class MilsatCapturePolygonActivity : AppCompatActivity() {
    private var mapView: LociMapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If is killed in background while this activity is shown, Android will restore directly to it, but the
        // EntryActivity is not restored to the point where it asked for the map, so close and let it restart.
        if (EngineInterface.getInstance() == null || !EngineInterface.getInstance().isApplicationOpen) {
            finish()
            return
        }

        supportActionBar?.hide()

        val view = LociMapView(this)
        mapView = view
        // No work areas are passed yet, so there is nothing to fence against.
        view.options = MapOptions(
            mapId = "capture-polygon",
            geometry = DrawGeometry.POLYGON,
            enforceGeofencing = false,
        )
        // The map cannot edit a polygon, so the existing one is shown for reference and the new one replaces it.
        intent.getDataHolderExtra<gov.census.cspro.maps.geojson.Polygon>(CapturePolygonActivity.EXTRA_POLYGON)
            ?.let { MilsatGeo.toMapFeature(it, id = 1) }
            ?.let { view.features = listOf(it) }
        view.onSave = ::returnPolygon
        view.controller.whenReady { view.controller.startDrawing() }
        setContentView(view)
    }

    private fun returnPolygon(data: DataFromMap) {
        val ring = MilsatGeo.ringFromGeoJson(data.featureGeometry) ?: return
        val result = Intent().putExtra(CapturePolygonActivity.EXTRA_POLYGON, MilsatGeo.toLatLngList(ring))
        setResult(Activity.RESULT_OK, result)
        finish()
    }

    override fun onStop() {
        MapManager.getInstance().onActivityStoppped()
        super.onStop()
    }

    override fun onDestroy() {
        mapView?.release()
        mapView = null
        super.onDestroy()
    }
}
