package gov.census.cspro.maps

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import africa.milsat.loci.android.LociMapView
import africa.milsat.loci.android.frames.Loci
import africa.milsat.loci.core.model.DataFromMap
import africa.milsat.loci.core.model.MapOptions
import africa.milsat.loci.core.workarea.MapWorkArea
import gov.census.cspro.csentry.BuildConfig
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.engine.functions.AddFlowFunction
import org.json.JSONObject

/**
 * Runs before a new case: asks for the frame id once, shows that frame as the work area, makes the user
 * drop a point inside it, and returns the values the form needs.
 */
class MilsatAddFlowActivity : AppCompatActivity() {
    private lateinit var root: FrameLayout
    private var mapView: LociMapView? = null
    private var frameId: String = ""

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

        val saved = prefs().getString(KEY_FRAME_ID, null)
        if (saved != null && MilsatAddValues.isValidFrameId(saved)) loadFrame(saved) else askForFrameId(null, cancelable = true)
    }

    private fun askForFrameId(error: String?, cancelable: Boolean) {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setSingleLine()
            filters = arrayOf(InputFilter { source, start, end, _, _, _ ->
                val kept = MilsatAddValues.onlyLettersAndDigits(source.subSequence(start, end))
                if (kept.length == end - start) null else kept
            })
            setText(frameId)
        }
        AlertDialog.Builder(this)
            .setTitle("Enter your frame ID")
            .setMessage(error ?: "The map will show this frame. Points can only be placed inside it.")
            .setView(input)
            .setCancelable(false)
            .setPositiveButton("Continue") { _, _ ->
                val id = input.text.toString().trim()
                if (MilsatAddValues.isValidFrameId(id)) loadFrame(id) else askForFrameId("A frame ID has letters and digits only.", cancelable)
            }
            .setNegativeButton("Cancel") { _, _ -> cancel() }
            .show()
    }

    private fun loadFrame(id: String) {
        frameId = id
        showMessage("Loading frame $id…")

        if (BuildConfig.LOCI_API_KEY.isBlank()) {
            askForFrameId("This build has no frames service key, so the frame cannot be loaded.", true)
            return
        }
        if (!Loci.isInitialized) Loci.initialize(applicationContext, BuildConfig.LOCI_API_KEY)
        Loci.frames.loadFrames(listOf(id)) { outcome ->
            if (isFinishing || isDestroyed) return@loadFrames
            val result = outcome.getOrNull()
            val area = result?.workAreas?.firstOrNull()
            when {
                area != null -> onFrameLoaded(area)
                result != null -> askForFrameId("No frame with the ID $id was found.", true)
                else -> askForFrameId(outcome.errorOrNull()?.message ?: "The frame could not be loaded.", true)
            }
        }
    }

    private fun onFrameLoaded(area: MapWorkArea) {
        prefs().edit().putString(KEY_FRAME_ID, frameId).apply()
        showMap(area)
    }

    private fun showMap(area: MapWorkArea) {
        root.removeAllViews()
        mapView?.release()

        val view = LociMapView(this)
        mapView = view
        val config = MilsatAddConfig.load(EngineInterface.getInstance().applicationDirectory)
        view.options = MapOptions(mapId = "add-case", geometry = config.geometry, enforceGeofencing = config.enforceGeofencing)
        // A frame from the service is not visible by default, and the map refuses points until a work area is shown.
        val visibleArea = MapWorkArea(area.id, area.type, area.polygons, area.properties, initiallyVisible = true)
        view.workAreas = listOf(visibleArea)
        view.onSave = ::returnValues
        view.controller.whenReady {
            view.controller.startDrawing()
            view.controller.zoomToWorkArea(area.id)
        }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xCC000000.toInt())
            setPadding(24, 12, 24, 12)
        }
        bar.addView(TextView(this).apply {
            text = "Frame $frameId"
            setTextColor(0xFFFFFFFF.toInt())
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(Button(this).apply {
            text = "Change"
            setOnClickListener { askForFrameId(null, true) }
        })
        column.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // The map sits below the bar so its own top-right buttons are not covered.
        column.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun showMessage(text: String) {
        root.removeAllViews()
        root.addView(TextView(this).apply {
            this.text = text
            gravity = Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun returnValues(data: DataFromMap) {
        val values = JSONObject(MilsatAddValues.from(frameId, data))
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
        mapView?.release()
        mapView = null
        super.onDestroy()
    }

    private fun prefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private companion object {
        const val PREFS = "milsat_add_flow"
        const val KEY_FRAME_ID = "frameId"
    }
}
