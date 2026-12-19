package gov.census.cspro.maps

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import africa.milsat.loci.android.LociMapView

/** Placeholder for the Milsat map screen: shows the SDK map with its built-in controls. */
class MilsatMapActivity : AppCompatActivity() {
    private var mapView: LociMapView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val view = LociMapView(this)
        mapView = view
        setContentView(view)
    }

    override fun onDestroy() {
        mapView?.release()
        mapView = null
        super.onDestroy()
    }
}
