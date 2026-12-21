package gov.census.cspro.maps

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import africa.milsat.loci.android.LociMapView
import africa.milsat.loci.android.frames.Loci
import africa.milsat.loci.core.arcgis.HttpArcGisTransport
import africa.milsat.loci.core.model.DataFromMap
import africa.milsat.loci.core.model.LocationError
import africa.milsat.loci.core.model.MapFeature
import africa.milsat.loci.core.model.MapOptions
import africa.milsat.loci.core.workarea.MapWorkArea
import gov.census.cspro.csentry.BuildConfig
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.engine.functions.AddFlowFunction
import org.json.JSONObject

/**
 * Runs before a new case: loads the frames saved for this form, finds the device location, makes the user
 * drop a point inside a frame, and returns the values the form needs.
 */
class MilsatAddFlowActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private var mapView: LociMapView? = null
    private var frameIds: List<String> = emptyList()
    private var locationDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // See MilsatCapturePolygonActivity: after a process kill the form is not waiting for us.
        if (EngineInterface.getInstance() == null || !EngineInterface.getInstance().isApplicationOpen) {
            finish()
            return
        }

        supportActionBar?.hide()
        root = FrameLayout(this).apply { fitsSystemWindows = true }
        setContentView(root)

        val saved = MilsatFrames.load(this, applicationDirectory())
        if (saved.isEmpty()) askForFrames(null) else loadFrames(saved)
    }

    private fun applicationDirectory(): String? = EngineInterface.getInstance().applicationDirectory

    private fun askForFrames(message: String?) {
        MilsatFramesDialog.show(this, applicationDirectory(), message, allowEmpty = false, onCancel = ::cancel, onSaved = ::loadFrames)
    }

    private fun loadFrames(ids: List<String>) {
        frameIds = ids
        showLoading("Loading frames…")

        if (BuildConfig.LOCI_API_KEY.isNotBlank() && !Loci.isInitialized) Loci.initialize(applicationContext, BuildConfig.LOCI_API_KEY)
        val arcgisFrames = MilsatArcGisFrames.load(applicationDirectory(), BuildConfig.ARCGIS_TOKEN, BuildConfig.ARCGIS_HOSTS)
        if (arcgisFrames != null) {
            loadFramesFromArcGis(arcgisFrames, ids)
            return
        }
        if (BuildConfig.LOCI_API_KEY.isBlank()) {
            askForFrames("This build has no frames service key, so the frames cannot be loaded.")
            return
        }
        Loci.frames.loadFrames(ids) { outcome ->
            if (isFinishing || isDestroyed) return@loadFrames
            val result = outcome.getOrNull()
            when {
                result != null && result.workAreas.isNotEmpty() -> showMap(result.workAreas, result.missingIds)
                result != null -> askForFrames("No frame was found for: ${ids.joinToString(", ")}")
                else -> askForFrames(outcome.errorOrNull()?.message ?: "The frames could not be loaded.")
            }
        }
    }

    /** Counts loads, so an answer that arrives after the screen closed or a newer load began is dropped. */
    @Volatile private var loadGeneration = 0

    private fun loadFramesFromArcGis(frames: MilsatArcGisFrames, ids: List<String>) {
        val generation = ++loadGeneration
        Thread({
            val outcome = try { Result.success(MilsatArcGisFramesLoader.load(frames, ids, HttpArcGisTransport()) { generation != loadGeneration }) } catch (e: Exception) { Result.failure(e) }
            runOnUiThread {
                if (isFinishing || isDestroyed || generation != loadGeneration) return@runOnUiThread
                val result = outcome.getOrNull()
                when {
                    result != null && result.workAreas.isNotEmpty() -> showMap(result.workAreas, result.missing)
                    result != null -> askForFrames("No frame was found for: ${ids.joinToString(", ")}")
                    else -> askForFrames(outcome.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: "The frames could not be loaded.")
                }
            }
        }, "milsat-arcgis-frames").apply { isDaemon = true }.start()
    }

    private fun showMap(areas: List<MapWorkArea>, missing: List<String>) {
        root.removeAllViews()
        mapView?.release()

        val view = LociMapView(this)
        mapView = view
        val config = MilsatAddConfig.load(applicationDirectory())
        view.options = MapOptions(mapId = "add-case", geometry = config.geometry, enforceGeofencing = config.enforceGeofencing)
        // A frame from the service is not visible by default, and the map refuses points until a work area is shown.
        view.workAreas = areas.map { MapWorkArea(it.id, it.type, it.polygons, it.properties, initiallyVisible = true) }
        // The shapes already captured stay on the map, so a new one is numbered after them.
        view.fitCameraOnFeatures = false
        if (config.caseIdIsRecordNumber) view.features = MilsatRecords.load(this, applicationDirectory()).map { MapFeature(it.id, it.geometry) }
        view.onSave = ::returnValues
        view.onLocationFound = { _, _ -> locationDialog?.dismiss() }
        view.onError = { error, _ -> if (error is LocationError) showLocationFailed(error.message) }
        view.controller.whenReady {
            view.controller.startDrawing()
            areas.firstOrNull()?.let { view.controller.zoomToWorkArea(it.id) }
            findLocation()
        }
        root.addView(view, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        if (missing.isNotEmpty()) Toast.makeText(this, "No frame found for: ${missing.joinToString(", ")}", Toast.LENGTH_LONG).show()
    }

    /** The map refuses a point until it has the device position, so the user waits here rather than meeting "User location not set". */
    private fun findLocation() {
        locationDialog?.dismiss()
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(64, 48, 64, 48)
            addView(ProgressBar(context))
            addView(TextView(context).apply {
                text = "Getting your location…"
                setPadding(48, 0, 0, 0)
            })
        }
        locationDialog = AlertDialog.Builder(this).setView(row).setCancelable(false).show()
        mapView?.controller?.locateMe(moveCamera = false)
    }

    private fun showLocationFailed(reason: String?) {
        locationDialog?.dismiss()
        if (isFinishing || isDestroyed) return
        locationDialog = AlertDialog.Builder(this)
            .setTitle("Location not found")
            .setMessage((reason ?: "Your location could not be found.") + "\nA point can only be placed once your location is known.")
            .setCancelable(false)
            .setPositiveButton("Try again") { _, _ -> findLocation() }
            .setNegativeButton("Cancel") { _, _ -> cancel() }
            .show()
    }

    private fun showLoading(text: String) {
        root.removeAllViews()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(ProgressBar(context))
            addView(TextView(context).apply {
                this.text = text
                gravity = Gravity.CENTER
                setPadding(0, 32, 0, 0)
            })
        }
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun returnValues(data: DataFromMap) {
        val frameId = MilsatAddValues.frameIdOf(data, frameIds.singleOrNull().orEmpty())
        val record = if (MilsatAddConfig.load(applicationDirectory()).caseIdIsRecordNumber) MilsatRecords.add(this, applicationDirectory(), frameId, data.featureGeometry, data.area) else null
        val values = JSONObject(MilsatAddValues.from(frameId, data, record?.id))
        setResult(Activity.RESULT_OK, Intent().putExtra(AddFlowFunction.EXTRA_VALUES, values.toString()))
        finish()
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = cancel()

    override fun onStop() {
        MapManager.getInstance().onActivityStoppped()
        super.onStop()
    }

    override fun onDestroy() {
        loadGeneration++
        locationDialog?.dismiss()
        mapView?.release()
        mapView = null
        super.onDestroy()
    }
}
