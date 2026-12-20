package gov.census.cspro.maps

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.widget.NestedScrollView
import androidx.core.view.WindowInsetsCompat
import africa.milsat.loci.core.ui.LociMapControls
import africa.milsat.loci.android.LociMapView
import africa.milsat.loci.core.model.MapFeature
import africa.milsat.loci.core.model.MapOptions
import com.google.android.material.bottomsheet.BottomSheetBehavior
import gov.census.cspro.csentry.R
import gov.census.cspro.engine.EngineInterface

class MilsatRecordsActivity : AppCompatActivity() {
    private var mapView: LociMapView? = null
    private val rows = mutableListOf<TextView>()
    private var shown: List<MilsatRecords.Shown> = emptyList()
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val engine = EngineInterface.getInstance()
        if (engine == null || !engine.isApplicationOpen) {
            finish()
            return
        }
        supportActionBar?.hide()

        val linked = MilsatAddConfig.load(engine.applicationDirectory).caseIdIsRecordNumber
        shown = MilsatRecords.resolve(MilsatRecords.load(this, engine.applicationDirectory), cases, linked)
        val focusKey = intent.getStringExtra(EXTRA_FOCUS)
        val focusIndex = shown.indexOfFirst { focusKey != null && MilsatRecords.normalizeKey(it.key) == MilsatRecords.normalizeKey(focusKey) }

        val view = LociMapView(this)
        mapView = view
        view.options = MapOptions(mapId = "records", enforceGeofencing = false, strictGeometry = false)
        view.controls = LociMapControls(
            zoom = true, locate = true, drawing = false, workAreas = false, imagery = true,
            navigate = false, entriesToggle = false, layers = false, gradient = false,
        )
        view.fitCameraOnFeatures = focusIndex < 0
        view.features = shown.mapIndexed { index, item -> MapFeature(index + 1, item.geoJson) }
        view.onFeatureTap = { tapped -> select(tapped.id - 1, zoom = false) }
        view.controller.whenReady {
            if (focusIndex >= 0) handler.postDelayed({ select(focusIndex, zoom = true) }, ZOOM_DELAY_MS)
        }
        setContentView(buildLayout(view, if (shown.isEmpty()) getString(R.string.records_map_empty) else getString(R.string.records_map_count, shown.size)))

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finish()
        })
    }

    private fun buildLayout(map: LociMapView, title: String): View {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        shown.forEachIndexed { index, item ->
            val row = TextView(this).apply {
                text = "${index + 1}.  ${item.label.trim()}"
                textSize = 16f
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setOnClickListener { select(index, zoom = true) }
            }
            rows.add(row)
            list.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        }
        val header = TextView(this).apply {
            text = title
            textSize = 16f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
        }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.WHITE)
                cornerRadii = floatArrayOf(dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(), dp(16).toFloat(), 0f, 0f, 0f, 0f)
            }
            elevation = dp(8).toFloat()
            addView(header, LinearLayout.LayoutParams(MATCH, dp(HEADER_DP)))
            addView(NestedScrollView(context).apply { addView(list) }, LinearLayout.LayoutParams(MATCH, MATCH))
        }
        val root = CoordinatorLayout(this)
        root.addView(map, CoordinatorLayout.LayoutParams(MATCH, MATCH))
        val behavior = BottomSheetBehavior<View>().apply {
            peekHeight = dp(HEADER_DP)
            isHideable = false
            state = BottomSheetBehavior.STATE_COLLAPSED
        }
        root.addView(sheet, CoordinatorLayout.LayoutParams(MATCH, dp(SHEET_DP)).apply { this.behavior = behavior })
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            map.setPadding(0, bars.top, 0, 0)
            sheet.setPadding(0, 0, 0, bars.bottom)
            behavior.peekHeight = dp(HEADER_DP) + bars.bottom
            insets
        }
        return root
    }

    private fun select(index: Int, zoom: Boolean) {
        if (index !in shown.indices) return
        rows.forEachIndexed { i, row -> row.setBackgroundColor(if (i == index) SELECTED_ROW else Color.TRANSPARENT) }
        if (zoom) mapView?.controller?.zoomToFeature(index + 1)
    }

    override fun onStop() {
        MapManager.getInstance().onActivityStoppped()
        super.onStop()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        mapView?.release()
        mapView = null
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_FOCUS = "focus"

        /** Handed over in memory because a long case list does not fit in an Intent. */
        @JvmStatic
        var cases: List<MilsatRecords.CaseRef> = emptyList()
        private const val ZOOM_DELAY_MS = 600L
        private const val HEADER_DP = 56
        private const val SHEET_DP = 320
        private val SELECTED_ROW = Color.parseColor("#E3F2FD")
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
