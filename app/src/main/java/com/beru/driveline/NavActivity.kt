package com.beru.driveline

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.location.Location
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Full-screen embedded navigation: destination search, OpenStreetMap map,
 * turn instruction with remaining distance/ETA, and live guidance with
 * automatic re-routing when the driver leaves the route.
 *
 * Everything runs in-app; the only external launch is the explicit
 * "Open in Maps app" button.
 */
class NavActivity : Activity() {

    private lateinit var mapView: OsmMapView
    private lateinit var searchInput: EditText
    private lateinit var resultsList: ListView
    private lateinit var instructionText: TextView
    private lateinit var metaText: TextView
    private lateinit var startButton: Button

    private var places: List<Place> = emptyList()
    private var guiding = false
    private var routingInFlight = false
    private var pendingRoute = false
    private var lastRerouteAtMs = 0L
    private var remainingM: Double? = null
    private var etaS: Double? = null
    private var lastRouteRef: List<GeoPoint>? = null

    private val navListener: () -> Unit = {
        if (NavState.routePoints !== lastRouteRef) {
            lastRouteRef = NavState.routePoints
            remainingM = null
            etaS = null
        }
        updateBottomCard()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.BLACK
        Theme.apply(this)
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        setContentView(buildLayout())
        // No auto-keyboard: search only focuses when tapped.
        try { window.decorView.requestFocus() } catch (_: Throwable) { }

        NavState.listeners.add(navListener)
        lastRouteRef = NavState.routePoints
        if (NavState.routePoints.isNotEmpty()) guiding = true
        NavState.destName?.let { searchInput.setText(it) }
        updateBottomCard()

        mapView.onLocation = { location -> onLocation(location) }
        ensureLocationPermission()
        mapView.recenter()
        if (guiding) mapView.setZoom(16)
    }

    override fun onDestroy() {
        NavState.listeners.remove(navListener)
        mapView.onLocation = null
        super.onDestroy()
    }

    // ---------------------------------------------------------------- layout

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun cardBackground(color: Int, radiusDp: Int = 10): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun makeButton(label: String, accent: Boolean = false): Button =
        Button(this).apply {
            text = label
            textSize = 15f
            setTextColor(Color.WHITE)
            isAllCaps = false
            background = cardBackground(if (accent) ACCENT else CONTROL)
            setPadding(dp(10), dp(8), dp(10), dp(8))
        }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // Top bar: back, search field, search button.
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(CARD)
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        val backButton = makeButton("‹ Back")
        backButton.setOnClickListener { finish() }
        topBar.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        searchInput = EditText(this).apply {
            hint = "Search destination"
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF8A94A6.toInt())
            textSize = 17f
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = cardBackground(CONTROL)
            setPadding(dp(14), dp(10), dp(14), dp(10))
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEARCH ||
                    actionId == EditorInfo.IME_ACTION_DONE
                ) {
                    doSearch()
                    true
                } else {
                    false
                }
            }
        }
        topBar.addView(
            searchInput,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                leftMargin = dp(8)
                rightMargin = dp(8)
            }
        )
        val searchButton = makeButton("Search", accent = true)
        searchButton.setOnClickListener { doSearch() }
        topBar.addView(
            searchButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // Map with the search-results list overlaid on top of it.
        val mapContainer = FrameLayout(this)
        mapView = OsmMapView(this).apply { interactive = true }
        mapContainer.addView(
            mapView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        resultsList = ListView(this).apply {
            visibility = View.GONE
            setBackgroundColor(CARD)
            dividerHeight = 1
            setOnItemClickListener { _, _, position, _ ->
                places.getOrNull(position)?.let { selectPlace(it) }
            }
        }
        mapContainer.addView(
            resultsList,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )
        root.addView(
            mapContainer,
            LinearLayout.LayoutParams(0, 0, 1f).apply {
                width = ViewGroup.LayoutParams.MATCH_PARENT
            }
        )

        // Bottom card: instruction, remaining distance/ETA, actions.
        val bottomCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(CARD)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        instructionText = TextView(this).apply {
            textSize = 21f
            setTextColor(Color.WHITE)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        bottomCard.addView(instructionText)
        metaText = TextView(this).apply {
            textSize = 15f
            setTextColor(0xFF9AA7B8.toInt())
            setPadding(0, dp(4), 0, dp(10))
        }
        bottomCard.addView(metaText)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        startButton = makeButton("Start", accent = true)
        startButton.setOnClickListener { onStartClicked() }
        val clearButton = makeButton("Clear route")
        clearButton.setOnClickListener { onClearClicked() }
        val recenterButton = makeButton("Recenter")
        recenterButton.setOnClickListener { mapView.recenter() }
        for ((index, button) in listOf(startButton, clearButton, recenterButton).withIndex()) {
            actionRow.addView(
                button,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) leftMargin = dp(8)
                }
            )
        }
        bottomCard.addView(actionRow)

        val openInMapsButton = makeButton("Open in Maps app")
        openInMapsButton.setOnClickListener { openInMapsApp() }
        bottomCard.addView(
            openInMapsButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        )
        root.addView(
            bottomCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        return root
    }

    // ---------------------------------------------------------------- search

    private fun doSearch() {
        val query = searchInput.text.toString().trim()
        if (query.isEmpty()) {
            toast("Type a destination first")
            return
        }
        hideKeyboard()
        // Offline: saved places (Home/Work/favourites) still work.
        if (!OfflineMaps.hasInternet(this)) {
            val saved = SavedPlaces.search(this, query)
                .map { Place(it.name, GeoPoint(it.lat, it.lon)) }
            if (saved.isEmpty()) {
                toast("Offline — no saved place matches. " +
                    "Save Home/Work in Settings, or connect Wi-Fi to search.")
            } else {
                places = saved
                showResults(saved)
            }
            return
        }
        toast("Searching…")
        NavEngine.search(query) { results ->
            if (isFinishing) return@search
            places = results
            if (results.isEmpty()) {
                val saved = SavedPlaces.search(this, query)
                    .map { Place(it.name, GeoPoint(it.lat, it.lon)) }
                if (saved.isNotEmpty()) { places = saved; showResults(saved) }
                else {
                    resultsList.visibility = View.GONE
                    toast("No results. Check spelling or internet.")
                }
            } else {
                resultsList.adapter = object : ArrayAdapter<Place>(
                    this, android.R.layout.simple_list_item_1, results
                ) {
                    override fun getView(
                        position: Int,
                        convertView: View?,
                        parent: ViewGroup
                    ): View {
                        val view = super.getView(position, convertView, parent) as TextView
                        view.text = getItem(position)?.name ?: ""
                        view.setTextColor(Color.WHITE)
                        view.textSize = 16f
                        view.setPadding(dp(16), dp(14), dp(16), dp(14))
                        view.maxLines = 2
                        return view
                    }
                }
                resultsList.visibility = View.VISIBLE
            }
        }
    }

    private fun showResults(results: List<Place>) {
        resultsList.adapter = object : ArrayAdapter<Place>(
            this, android.R.layout.simple_list_item_1, results) {
            override fun getView(position: Int, convertView: View?,
                                 parent: ViewGroup): View {
                val view = super.getView(position, convertView, parent) as TextView
                view.text = "★ " + (getItem(position)?.name ?: "")
                view.setTextColor(Color.WHITE); view.textSize = 16f
                view.setPadding(dp(16), dp(14), dp(16), dp(14)); view.maxLines = 2
                return view
            }
        }
        resultsList.visibility = View.VISIBLE
    }

    private fun selectPlace(place: Place) {
        resultsList.visibility = View.GONE
        hideKeyboard()
        NavState.destName = place.name
        NavState.dest = place.point
        NavState.routePoints = emptyList()
        NavState.steps = emptyList()
        NavState.distanceM = 0.0
        NavState.durationS = 0.0
        NavState.instruction = ""
        remainingM = null
        etaS = null
        NavState.notify()
        // Remember as a favourite for offline search.
        try { SavedPlaces.save(this, SavedPlaces.Place(
            place.name, place.point.lat, place.point.lon)) } catch (_: Throwable) { }
        routeToDestination()
    }

    // --------------------------------------------------------------- routing

    private fun onStartClicked() {
        when {
            NavState.dest == null -> toast("Search for a destination first")
            NavState.routePoints.isEmpty() -> routeToDestination()
            else -> {
                guiding = true
                mapView.recenter()
                mapView.setZoom(16)
                toast("Guidance started")
            }
        }
    }

    private fun onClearClicked() {
        guiding = false
        pendingRoute = false
        remainingM = null
        etaS = null
        searchInput.setText("")
        resultsList.visibility = View.GONE
        NavState.clear()
        mapView.recenter()
    }

    private fun routeToDestination() {
        val dest = NavState.dest ?: return
        val here = mapView.currentLocation()
        if (here == null) {
            pendingRoute = true
            ensureLocationPermission()
            toast("Waiting for GPS…")
            return
        }
        requestRoute(GeoPoint(here.latitude, here.longitude), dest, reroute = false)
    }

    private fun requestRoute(from: GeoPoint, to: GeoPoint, reroute: Boolean) {
        if (!OfflineMaps.hasInternet(this)) {
            toast("Offline — map and GPS work, routing needs internet. " +
                "Destination is pinned on the map.")
            return
        }
        if (routingInFlight) return
        routingInFlight = true
        if (reroute) toast("Re-routing…")
        NavEngine.route(from, to) { ok, message ->
            routingInFlight = false
            if (isFinishing) return@route
            if (ok) {
                guiding = true
                pendingRoute = false
                remainingM = NavState.distanceM
                etaS = NavState.durationS
                mapView.recenter()
                if (!reroute) mapView.setZoom(16)
                updateBottomCard()
            } else {
                toast(message.ifEmpty { "Could not get a route. Check internet." })
            }
        }
    }

    private fun openInMapsApp() {
        val dest = NavState.dest
        if (dest == null) {
            toast("Search for a destination first")
            return
        }
        val label = Uri.encode(NavState.destName ?: "Destination")
        val uri = Uri.parse(
            String.format(
                Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)",
                dest.lat, dest.lon, dest.lat, dest.lon, label
            )
        )
        try {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e: Exception) {
            toast("No maps app installed")
        }
    }

    // -------------------------------------------------------------- guidance

    private fun onLocation(location: Location) {
        val here = GeoPoint(location.latitude, location.longitude)
        val dest = NavState.dest

        if (pendingRoute && dest != null && !routingInFlight) {
            pendingRoute = false
            requestRoute(here, dest, reroute = false)
            return
        }

        val route = NavState.routePoints
        if (route.isEmpty() || dest == null) return

        remainingM = remainingAlongRouteM(here, route)
        etaS = if (NavState.distanceM > 0) {
            NavState.durationS * ((remainingM ?: 0.0) / NavState.distanceM)
                .coerceIn(0.0, 1.0)
        } else {
            null
        }

        val newInstruction = when {
            (remainingM ?: Double.MAX_VALUE) < 50.0 -> "Arrive at destination"
            else -> upcomingInstruction(here)
        }
        if (newInstruction.isNotEmpty() && newInstruction != NavState.instruction) {
            NavState.instruction = newInstruction
            NavState.notify()
        } else {
            updateBottomCard()
        }

        // Off-route: re-route, throttled so GPS jitter cannot spam requests.
        if (guiding && !routingInFlight &&
            NavEngine.distanceToRouteM(here, route) > OFF_ROUTE_M
        ) {
            val now = System.currentTimeMillis()
            if (now - lastRerouteAtMs >= REROUTE_THROTTLE_MS) {
                lastRerouteAtMs = now
                requestRoute(here, dest, reroute = true)
            }
        }
    }

    /**
     * Instruction for the nearest upcoming maneuver: the closest step,
     * advanced by one once we are effectively at it.
     */
    private fun upcomingInstruction(here: GeoPoint): String {
        val steps = NavState.steps
        if (steps.isEmpty()) return NavState.instruction
        var nearestIndex = 0
        var nearestDist = Double.MAX_VALUE
        for ((index, step) in steps.withIndex()) {
            val d = NavEngine.distanceBetweenM(here, step.location)
            if (d < nearestDist) {
                nearestDist = d
                nearestIndex = index
            }
        }
        val index = if (nearestDist < 40.0 && nearestIndex < steps.size - 1) {
            nearestIndex + 1
        } else {
            nearestIndex
        }
        val step = steps[index]
        val distToStep = NavEngine.distanceBetweenM(here, step.location)
        return if (distToStep >= 100.0 && index > 0) {
            "In ${formatDistance(distToStep)}: ${step.instruction}"
        } else {
            step.instruction
        }
    }

    /**
     * Approximate distance still to drive: from the nearest point on the
     * route polyline to its end, plus the gap to that point. Uses a local
     * equirectangular projection; plenty accurate at road scale.
     */
    private fun remainingAlongRouteM(here: GeoPoint, route: List<GeoPoint>): Double {
        if (route.size < 2) return NavEngine.distanceBetweenM(here, route.last())
        val metresPerDegLat = 111320.0
        val metresPerDegLon = 111320.0 * cos(Math.toRadians(here.lat))
        fun x(p: GeoPoint) = (p.lon - here.lon) * metresPerDegLon
        fun y(p: GeoPoint) = (p.lat - here.lat) * metresPerDegLat

        var nearestIndex = 0
        var nearestDist = Double.MAX_VALUE
        for ((index, point) in route.withIndex()) {
            val px = x(point)
            val py = y(point)
            val d = sqrt(px * px + py * py)
            if (d < nearestDist) {
                nearestDist = d
                nearestIndex = index
            }
        }
        var remaining = nearestDist
        for (i in nearestIndex until route.size - 1) {
            val dx = x(route[i + 1]) - x(route[i])
            val dy = y(route[i + 1]) - y(route[i])
            remaining += sqrt(dx * dx + dy * dy)
        }
        return remaining
    }

    // -------------------------------------------------------------------- UI

    private fun updateBottomCard() {
        if (!::instructionText.isInitialized) return
        instructionText.text = when {
            NavState.instruction.isNotEmpty() -> NavState.instruction
            NavState.destName != null -> "Route to ${shortName(NavState.destName)}"
            else -> "Search for a destination"
        }
        val parts = mutableListOf<String>()
        NavState.destName?.let { parts.add(shortName(it)) }
        val dist = remainingM ?: if (NavState.distanceM > 0) NavState.distanceM else null
        val eta = etaS ?: if (NavState.durationS > 0) NavState.durationS else null
        if (dist != null) parts.add(formatDistance(dist))
        if (eta != null) {
            parts.add(formatDuration(eta))
            val arrival = Date(System.currentTimeMillis() + (eta * 1000).toLong())
            parts.add("arrive " + SimpleDateFormat("HH:mm", Locale.US).format(arrival))
        }
        metaText.text = if (parts.isEmpty()) {
            "Embedded map and routing; no other app needed."
        } else {
            parts.joinToString("  ·  ")
        }
        startButton.text = if (NavState.routePoints.isNotEmpty() && guiding) {
            "Guiding"
        } else {
            "Start"
        }
    }

    private fun shortName(name: String?): String =
        (name ?: "").substringBefore(",").trim().ifEmpty { name ?: "" }

    private fun formatDistance(metres: Double): String =
        if (metres < 1000.0) {
            "${(metres / 10.0).roundToInt() * 10} m"
        } else {
            String.format(Locale.US, "%.1f km", metres / 1000.0)
        }

    private fun formatDuration(seconds: Double): String {
        val minutes = (seconds / 60.0).roundToInt()
        return when {
            minutes < 1 -> "<1 min"
            minutes < 60 -> "$minutes min"
            else -> "${minutes / 60} h ${minutes % 60} min"
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun hideKeyboard() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(searchInput.windowToken, 0)
        } catch (e: Exception) {
            // Keyboard state is cosmetic; never crash over it.
        }
    }

    // ------------------------------------------------------------- permission

    private fun ensureLocationPermission() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (fine != PackageManager.PERMISSION_GRANTED &&
            coarse != PackageManager.PERMISSION_GRANTED
        ) {
            try {
                requestPermissions(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    ),
                    REQUEST_LOCATION
                )
            } catch (e: Exception) {
                // Map still works without GPS; routing will say so.
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_LOCATION &&
            grantResults.any { it == PackageManager.PERMISSION_GRANTED }
        ) {
            mapView.recenter()
            if (pendingRoute) routeToDestination()
        }
    }

    companion object {
        private const val CARD = 0xFF16181D.toInt()
        private const val CONTROL = 0xFF23262E.toInt()
        private const val ACCENT = 0xFF2E7CF6.toInt()
        private const val REQUEST_LOCATION = 4201
        private const val OFF_ROUTE_M = 80.0
        private const val REROUTE_THROTTLE_MS = 20000L
    }
}
