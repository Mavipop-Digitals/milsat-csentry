package gov.census.cspro.maps

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.PixelCopy
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import africa.milsat.loci.android.LociMapView
import africa.milsat.loci.core.model.GeometryMetadata
import africa.milsat.loci.core.model.MapBaseMap
import africa.milsat.loci.core.model.MapOptions
import africa.milsat.loci.core.ui.LociMapControls
import com.bumptech.glide.Glide
import com.bumptech.glide.request.target.CustomTarget
import com.bumptech.glide.request.transition.Transition
import gov.census.cspro.csentry.R
import gov.census.cspro.engine.EngineInterface
import gov.census.cspro.engine.Messenger
import gov.census.cspro.maps.geojson.FeatureCollection

/** Shows CSPro's Map.show() on the Milsat map: the engine's markers, shapes and buttons, and sends its events back. */
class MilsatMapActivity : AppCompatActivity(), MapSnapshotter {
    private var mapView: LociMapView? = null
    private lateinit var titleView: TextView
    private lateinit var buttonColumn: LinearLayout
    private lateinit var popup: LinearLayout

    private var liveMarkers: Map<Int, MapMarker> = emptyMap()
    private var markerSpecs: List<MarkerSpec> = emptyList()
    private var collections: List<FeatureCollection> = emptyList()
    private var buttons: List<ButtonSpec> = emptyList()
    private var baseMap: MapBaseMap? = null
    private var cameraKey: Pair<CameraInputs, Boolean>? = null
    private var lastCamera = CameraSpec(0.0, 0.0, 0f, 0f)
    private var locating = false
    private var popupMarker: MarkerSpec? = null

    private val icons = HashMap<MarkerLook, ByteArray>()
    private val loadingImages = HashSet<String>()

    private data class CameraInputs(val saved: CameraSpec?, val zoomTo: CameraSpec?, val bounds: GeoBox?, val padding: Double)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If is killed in background while this activity is shown, Android will restore directly to it, but the
        // EntryActivity is not restored to the point where it called to display the map, so close it.
        if (EngineInterface.getInstance() == null || !EngineInterface.getInstance().isApplicationOpen) {
            finish()
            return
        }

        supportActionBar?.hide()
        enableEdgeToEdge()

        val initial = MapManager.getInstance().currentMap()?.mapData?.baseMapSelection?.type ?: MapData.BASE_MAP_NORMAL
        val view = LociMapView(this)
        mapView = view
        baseMap = MilsatMapData.baseMapFor(initial).baseMap
        view.options = MapOptions(
            mapId = "cspro-map",
            baseMap = baseMap ?: MapBaseMap.IMAGERY_1,
            enforceGeofencing = false,
            strictGeometry = false,
        )
        view.controls = LociMapControls(
            zoom = true, locate = true, drawing = false, workAreas = false, imagery = false,
            navigate = false, entriesToggle = false, layers = false, gradient = false,
        )
        view.onFeatureTap = ::onFeatureTapped
        setContentView(buildLayout(view))

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = closeMap()
        })

        ViewModelProvider(this)[MapViewModel::class.java].mapData.observe(this) { updateMap(it) }
    }

    private fun buildLayout(map: LociMapView): View {
        titleView = TextView(this).apply {
            textSize = 20f
            setPadding(dp(16), dp(16), dp(16), dp(16))
            visibility = View.GONE
        }
        buttonColumn = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        popup = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat() }
            elevation = dp(8).toFloat()
            visibility = View.GONE
            setOnClickListener { onPopupClicked() }
        }
        val overlay = FrameLayout(this).apply {
            addView(buttonColumn, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM or Gravity.END).apply { bottomMargin = dp(120) })
            addView(popup, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.BOTTOM).apply { setMargins(dp(16), 0, dp(16), dp(16)) })
        }
        val content = FrameLayout(this).apply {
            addView(map, FrameLayout.LayoutParams(MATCH, MATCH))
            addView(overlay, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(titleView, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(content, LinearLayout.LayoutParams(MATCH, 0, 1f))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            titleView.setPadding(dp(16) + bars.left, dp(16) + bars.top, dp(16) + bars.right, dp(16))
            overlay.setPadding(bars.left, 0, bars.right, bars.bottom)
            insets
        }
        return root
    }

    // ------------------------------------------------------------------- data

    private fun updateMap(data: MapData?) {
        val view = mapView ?: return
        if (data == null) return
        if (view.width == 0) {
            // The camera fit needs the size of the map, so wait for the first layout.
            view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(v: View, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int) {
                    if (v.width == 0) return
                    v.removeOnLayoutChangeListener(this)
                    // Changing views inside a layout pass loses their layout request, so run after it.
                    v.post { updateMap(MapManager.getInstance().currentMap()?.mapData) }
                }
            })
            return
        }

        titleView.visibility = if (data.title.isNullOrEmpty()) View.GONE else View.VISIBLE
        data.title?.takeIf { it.isNotEmpty() }?.let { titleView.text = MapFragment.textToMapSupportedHtml(it) }

        val choice = MilsatMapData.baseMapFor(data.baseMapSelection.type).baseMap
        if (choice != baseMap) {
            baseMap = choice
            view.controller.setBaseMap(choice)
        }

        view.controls = view.controls.copy(locate = data.isShowCurrentLocation)

        val newButtons = data.buttons.map { ButtonSpec(it.id, it.label, it.imageUrlOrFilePath, it.imageResourceId, it.onClickCallback) }
        if (newButtons != buttons) {
            buttons = newButtons
            showButtons(newButtons)
        }

        liveMarkers = data.markers.associateBy { it.id }
        val newSpecs = data.markers.map(::specOf)
        val newCollections = data.geometry

        val inputs = CameraInputs(
            saved = data.cameraPosition?.let(::cameraOf),
            zoomTo = data.zoomToPoint?.let(::cameraOf),
            bounds = data.zoomToBounds?.let { GeoBox(it.southwest.latitude, it.northeast.latitude, it.southwest.longitude, it.northeast.longitude) },
            padding = data.zoomToBoundsPaddingPct,
        )
        val content = MilsatMapData.contentBounds(newSpecs, newCollections)
        // The camera moves when the logic asks for a new view, or when the first thing to show arrives, not on every update.
        val key = inputs to (content != null)
        val plan = if (key == cameraKey) CameraPlan.None else
            MilsatMapData.cameraPlan(inputs.saved, inputs.zoomTo, inputs.bounds, inputs.padding, content, viewport(view))

        if (newSpecs != markerSpecs || newCollections != collections) {
            markerSpecs = newSpecs
            collections = newCollections
            if (popupMarker?.let { it !in newSpecs } == true) hidePopup()
            applyLayers(fitContent = plan is CameraPlan.FitContent)
        }

        if (key != cameraKey) {
            cameraKey = key
            lastCamera = MilsatMapData.reportedCamera(plan, viewport(view), lastCamera)
            if (plan is CameraPlan.Frame) frame(plan.box)
        }

        if (data.isShowCurrentLocation && !locating) {
            locating = true
            locateIfPermitted(moveCamera = content == null && inputs.saved == null && inputs.zoomTo == null && inputs.bounds == null)
        }
    }

    private fun specOf(m: MapMarker) = MarkerSpec(
        m.id, m.latitude, m.longitude, m.text, m.textColor, m.backgroundColor, m.imageUrlOrFilePath, m.description,
        m.onClickCallback, m.onClickInfoWindowCallback, m.onDragCallback,
    )

    private fun applyLayers(fitContent: Boolean) {
        val view = mapView ?: return
        val layers = MilsatMapData.markerLayers(markerSpecs, ::iconFor) + MilsatMapData.geometryLayers(collections)
        view.controller.setLayers(layers, visibleLayerIds = layers.map { it.id }.toSet(), fitCamera = fitContent)
    }

    /** The icon for [look], or null when the map should draw its own pin, as it does for a plain marker and while an image loads. */
    private fun iconFor(look: MarkerLook): ByteArray? = when (look) {
        is MarkerLook.Pin -> null
        is MarkerLook.Text -> icons.getOrPut(look) { MilsatMarkerIcons.text(this, look) }
        is MarkerLook.Image -> icons[look] ?: run { loadImage(look); null }
    }

    private fun loadImage(look: MarkerLook.Image) {
        if (!loadingImages.add(look.source)) return
        Glide.with(this).asBitmap().load(look.source).into(object : CustomTarget<Bitmap>(MAX_IMAGE_PX, MAX_IMAGE_PX) {
            override fun onResourceReady(resource: Bitmap, transition: Transition<in Bitmap>?) {
                icons[look] = MilsatMarkerIcons.image(this@MilsatMapActivity, resource)
                if (mapView != null) applyLayers(fitContent = false)
            }

            override fun onLoadCleared(placeholder: Drawable?) {}
        })
    }

    // ----------------------------------------------------------------- camera

    private fun cameraOf(p: MapCameraPosition) = CameraSpec(p.latitude, p.longitude, p.zoom, p.bearing)

    private fun viewport(view: View): ViewSize {
        val density = resources.displayMetrics.density
        return ViewSize(view.width / density.toDouble(), view.height / density.toDouble())
    }

    private fun frame(box: GeoBox) {
        val controller = mapView?.controller ?: return
        controller.whenReady {
            controller.setWorkAreas(listOf(MilsatMapData.frameArea(box)))
            controller.zoomToWorkArea(MilsatMapData.FRAME_AREA_ID)
        }
    }

    private fun locateIfPermitted(moveCamera: Boolean) {
        val granted = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            .any { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }
        if (granted) mapView?.controller?.locateMe(moveCamera)
    }

    private fun cameraPosition() = MapCameraPosition(lastCamera.latitude, lastCamera.longitude, lastCamera.zoom, lastCamera.bearing)

    // ---------------------------------------------------------------- buttons

    private fun showButtons(specs: List<ButtonSpec>) {
        buttonColumn.removeAllViews()
        specs.forEach { spec ->
            val button = buttonOf(spec)
            button.setOnClickListener { deliver(MapEvent(MapEvent.BUTTON_CLICKED, spec.onClickCallback, cameraPosition())) }
            button.setBackgroundResource(R.drawable.mapbutton_background)
            button.elevation = dp(6).toFloat()
            buttonColumn.addView(button, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(0, 12, 24, 12) })
        }
    }

    private fun buttonOf(spec: ButtonSpec): View = when {
        !spec.label.isNullOrEmpty() -> Button(this).apply {
            isAllCaps = false
            text = MapFragment.textToMapSupportedHtml(spec.label)
        }
        !spec.imageUrlOrFilePath.isNullOrEmpty() -> ImageButton(this).also { Glide.with(this).load(spec.imageUrlOrFilePath).fitCenter().into(it) }
        else -> ImageButton(this).apply { setImageResource(spec.imageResourceId) }
    }

    // ----------------------------------------------------------------- events

    private fun onFeatureTapped(tapped: GeometryMetadata) {
        val id = MilsatMapData.markerIdOf(tapped.formName, tapped.id) ?: return
        val marker = liveMarkers[id] ?: return
        val handled = deliver(MapEvent(MapEvent.MARKER_CLICKED, marker.onClickCallback, marker, cameraPosition()))
        if (!handled) showPopup(specOf(marker))
    }

    private fun showPopup(marker: MarkerSpec) {
        val (text, description) = MilsatMapData.popupOf(marker) ?: return hidePopup()
        popup.removeAllViews()
        LayoutInflater.from(this).inflate(R.layout.map_info_window, popup, true)
        popup.findViewById<TextView>(R.id.textview_text).apply {
            visibility = if (text == null) View.GONE else View.VISIBLE
            if (text != null) setText(MapFragment.textToMapSupportedHtml(text))
        }
        popup.findViewById<TextView>(R.id.textview_description).apply {
            visibility = if (description == null) View.GONE else View.VISIBLE
            if (description != null) setText(MapFragment.textToMapSupportedHtml(description))
        }
        popupMarker = marker
        popup.visibility = View.VISIBLE
    }

    private fun hidePopup() {
        popupMarker = null
        popup.visibility = View.GONE
    }

    private fun onPopupClicked() {
        val marker = popupMarker?.let { liveMarkers[it.id] }
        hidePopup()
        if (marker != null) deliver(MapEvent(MapEvent.MARKER_INFO_WINDOW_CLICKED, marker.onClickInfoWindowCallback, marker, cameraPosition()))
    }

    /** Passes the event to the engine, which is waiting in Map.show(). False when it has no callback to run, as on the Google map. */
    private fun deliver(e: MapEvent): Boolean {
        val requiresCallback = when (e.eventCode) {
            MapEvent.MARKER_CLICKED, MapEvent.BUTTON_CLICKED, MapEvent.MARKER_DRAGGED, MapEvent.MARKER_INFO_WINDOW_CLICKED -> true
            else -> false
        }
        if (requiresCallback && e.callback < 0) return false
        MapManager.getInstance().onMapEvent(e)
        return true
    }

    private fun closeMap() {
        val manager = MapManager.getInstance()
        // Let the engine know that the user is leaving the map.
        manager.hideMap(manager.currentMap(), this) {
            manager.onMapEvent(MapEvent(MapEvent.MAP_CLOSED, cameraPosition()))
        }
    }

    // --------------------------------------------------------------- snapshot

    override fun saveSnapshot(imagePath: String) {
        val view = mapView
        if (view == null || view.width == 0) return finishSnapshot("Map is not setup yet.")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return finishSnapshot("Saving a snapshot of the Milsat map needs Android 8 or later.")
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val at = IntArray(2).also { view.getLocationInWindow(it) }
        val area = Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
        PixelCopy.request(window, area, bitmap, { result ->
            if (result != PixelCopy.SUCCESS) {
                finishSnapshot("The map could not be captured.")
            } else {
                finishSnapshot(try {
                    MapFragment.saveSnapshotToDisk(bitmap, imagePath)
                    null
                } catch (e: Exception) {
                    e.message
                })
            }
        }, Handler(Looper.getMainLooper()))
    }

    private fun finishSnapshot(error: String?) {
        Messenger.getInstance().engineFunctionComplete(error)
    }

    // -------------------------------------------------------------- lifecycle

    override fun onStop() {
        MapManager.getInstance().onActivityStoppped()
        super.onStop()
    }

    override fun onDestroy() {
        mapView?.release()
        mapView = null
        super.onDestroy()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val MAX_IMAGE_PX = 192
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    }
}
