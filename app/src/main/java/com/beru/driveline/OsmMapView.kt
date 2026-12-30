package com.beru.driveline

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Path
import android.graphics.RectF
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.util.AttributeSet
import android.util.LruCache
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sinh

/**
 * A small slippy-map view rendering OpenStreetMap raster tiles directly:
 * no mapping library, no API key. Tiles are fetched asynchronously, kept in
 * a shared in-memory LRU cache and on disk under cacheDir/osm-tiles, so the
 * map still draws previously seen areas offline.
 *
 * Two modes:
 *  - interactive (default): drag to pan, pinch / double-tap to zoom,
 *    follow-GPS until the user pans, [recenter] to follow again.
 *  - widget ([interactive] = false): no gestures, a tap fires [onTap];
 *    follows GPS, or fits the current route when one exists.
 *
 * Draws the [NavState] route polyline and destination pin, the GPS position
 * with its accuracy circle, and the required attribution. Location updates
 * run between attach and detach and are silently skipped without permission.
 */
class OsmMapView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    /** False = home-screen widget: gestures off, tap fires [onTap]. */
    var interactive: Boolean = true
        set(value) {
            field = value
            if (!value && NavState.routePoints.isNotEmpty()) pendingFit = true
            invalidate()
        }

    /** Tap callback, used in widget mode. */
    var onTap: (() -> Unit)? = null

    /** Called on the main thread for every GPS fix while attached. */
    var onLocation: ((Location) -> Unit)? = null

    /** True while the map auto-centres on GPS. Panning turns it off. */
    var followMode: Boolean = true
        private set

    private val density = resources.displayMetrics.density
    private val scaledDensity = resources.displayMetrics.scaledDensity

    private var centerLat = DEFAULT_LAT
    private var centerLon = DEFAULT_LON
    private var zoom = DEFAULT_ZOOM.toDouble()

    private var lastLocation: Location? = null
    private var pendingFit = false
    private var lastRouteRef: List<GeoPoint>? = null
    private var fetchFailedOnce = false

    private val locationManager =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private var locationActive = false

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            lastLocation = location
            try { TimeFix.onGpsTime(location.time) } catch (_: Throwable) { }
            try { Prefs.saveLastLocation(context, location.latitude, location.longitude) } catch (_: Throwable) { }
            // Follow GPS, except in widget mode with a route: there the
            // whole route stays framed instead of chasing the dot.
            if (followMode && (interactive || NavState.routePoints.isEmpty())) {
                centerLat = location.latitude
                centerLon = location.longitude
            }
            invalidate()
            try {
                onLocation?.invoke(location)
            } catch (e: Exception) {
                // Listener errors must not kill location updates.
            }
        }

        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    private val navListener: () -> Unit = {
        val route = NavState.routePoints
        if (route !== lastRouteRef) {
            lastRouteRef = route
            if (route.isNotEmpty()) {
                if (interactive) {
                    followMode = true
                    val loc = lastLocation
                    if (loc != null) {
                        centerLat = loc.latitude
                        centerLon = loc.longitude
                    }
                    if (zoom < 15.0) zoom = 15.0
                } else {
                    pendingFit = true
                }
            }
        }
        invalidate()
    }

    // ---------------------------------------------------------------- paints

    private val bgPaint = Paint().apply { color = 0xFF0D0F12.toInt() }
    private val tilePaint = Paint().apply {
        isFilterBitmap = true
        // Dark map style to match the black theme: invert luminance,
        // desaturate, slight blue-grey lift. Never a pale blank panel.
        val m = ColorMatrix(floatArrayOf(
            -0.72f, -0.10f, -0.10f, 0f, 235f,
            -0.10f, -0.72f, -0.10f, 0f, 240f,
            -0.10f, -0.10f, -0.66f, 0f, 250f,
            0f, 0f, 0f, 1f, 0f))
        colorFilter = ColorMatrixColorFilter(m)
    }
    private val routeCasingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 11f * density
    }
    private val routePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2E7CF6.toInt()
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 7f * density
    }
    private val accuracyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x332E7CF6
        style = Paint.Style.FILL
    }
    private val accuracyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0x662E7CF6
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val gpsDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF2E7CF6.toInt()
        style = Paint.Style.FILL
    }
    private val whiteFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.FILL
    }
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE5484D.toInt()
        style = Paint.Style.FILL
    }
    private val pinStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val attributionBgPaint = Paint().apply { color = 0x99000000.toInt() }
    private val attributionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFFFFFFF.toInt()
        textSize = 11f * scaledDensity
    }
    private val messagePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFF9AA7B8.toInt()
        textSize = 16f * scaledDensity
        textAlign = Paint.Align.CENTER
    }

    // -------------------------------------------------------------- gestures

    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var lastPanX = 0f
    private var lastPanY = 0f
    private var panning = false

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (!interactive) return false
                val factor = detector.scaleFactor
                if (factor <= 0f) return false
                zoomAt(
                    zoom + ln(factor.toDouble()) / ln(2.0),
                    detector.focusX, detector.focusY
                )
                return true
            }
        }
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (!interactive) return false
                zoomAt(zoom + 1.0, e.x, e.y)
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!interactive) onTap?.invoke()
                return true
            }
        }
    )

    init {
        isClickable = true
        // Start from the last known position when we may read it; otherwise
        // a neutral default. A route, if one already exists, is fitted on
        // first layout (widget) or followed (interactive).
        val savedLat = Prefs.lastLat(context); val savedLon = Prefs.lastLon(context)
        if (savedLat != 0f || savedLon != 0f) {
            centerLat = savedLat.toDouble(); centerLon = savedLon.toDouble()
        }
        val last = lastKnownLocation()
        if (last != null) {
            lastLocation = last
            centerLat = last.latitude
            centerLon = last.longitude
        }
        if (NavState.routePoints.isNotEmpty()) {
            lastRouteRef = NavState.routePoints
            if (!interactive) pendingFit = true
        }
    }

    // ------------------------------------------------------------ public API

    /** Re-enable follow mode, centre on GPS (if known) and restart updates. */
    fun recenter() {
        followMode = true
        startLocationUpdates()
        val loc = lastLocation ?: lastKnownLocation()
        if (loc != null) {
            lastLocation = loc
            centerLat = loc.latitude
            centerLon = loc.longitude
        }
        invalidate()
    }

    fun setZoom(z: Int) {
        zoom = z.toDouble().coerceIn(MIN_ZOOM, MAX_ZOOM)
        invalidate()
    }

    /** Frame the whole current route. No-op without a route. */
    fun fitRoute() {
        pendingFit = true
        tryFitRoute()
    }

    /** True once any tile has drawn / a GPS fix exists / a fetch failed. */
    var tilesDrawn: Boolean = false
        private set
    val hasFix: Boolean get() = lastLocation != null
    val fetchFailed: Boolean get() = fetchFailedOnce
    val centreLat: Double get() = centerLat
    val centreLon: Double get() = centerLon
    val locationAllowed: Boolean get() = hasLocationPermission()

    /** Clear tile-failure backoff and redraw (widget retry button). */
    fun retryTiles() {
        synchronized(pendingTiles) { failedTiles.clear() }
        fetchFailedOnce = false
        startLocationUpdates()
        invalidate()
    }

    /** Latest GPS fix seen by this view, or the system's last known. */
    fun currentLocation(): Location? = lastLocation ?: lastKnownLocation()

    // -------------------------------------------------------------- lifecycle

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        NavState.listeners.add(navListener)
        lastRouteRef = NavState.routePoints
        if (!interactive && NavState.routePoints.isNotEmpty()) pendingFit = true
        startLocationUpdates()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        NavState.listeners.remove(navListener)
        stopLocationUpdates()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (pendingFit) tryFitRoute()
    }

    private fun hasLocationPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private fun lastKnownLocation(): Location? {
        if (!hasLocationPermission()) return null
        val lm = locationManager ?: return null
        var best: Location? = null
        try {
            for (provider in listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER
            )) {
                try {
                    val loc = lm.getLastKnownLocation(provider) ?: continue
                    if (best == null || loc.time > best.time) best = loc
                } catch (e: Exception) {
                    // Provider unavailable; try the next one.
                }
            }
        } catch (e: SecurityException) {
            return null
        }
        return best
    }

    private fun startLocationUpdates() {
        if (locationActive || !hasLocationPermission()) return
        val lm = locationManager ?: return
        var started = false
        for (provider in listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER
        )) {
            try {
                if (lm.isProviderEnabled(provider)) {
                    lm.requestLocationUpdates(provider, 1000L, 2f, locationListener)
                    started = true
                }
            } catch (e: Exception) {
                // SecurityException / IllegalArgumentException: stay silent.
            }
        }
        locationActive = started
    }

    private fun stopLocationUpdates() {
        if (!locationActive) return
        try {
            locationManager?.removeUpdates(locationListener)
        } catch (e: Exception) {
            // Nothing useful to do.
        }
        locationActive = false
    }

    // --------------------------------------------------------------- drawing

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
        if (width == 0 || height == 0) return
        if (pendingFit) tryFitRoute()

        val drawn = drawTiles(canvas)
        if (drawn > 0) tilesDrawn = true
        drawRoute(canvas)
        drawDestinationPin(canvas)
        drawGps(canvas)

        if (drawn == 0) {
            val text = if (fetchFailedOnce) "Map needs internet" else "Loading map…"
            canvas.drawText(text, width / 2f, height / 2f, messagePaint)
        }
        drawAttribution(canvas)
    }

    private fun drawTiles(canvas: Canvas): Int {
        val tz = zoom.roundToInt().coerceIn(MIN_ZOOM.toInt(), MAX_ZOOM.toInt())
        val tilesPerAxis = 1 shl tz
        val tilePx = TILE_PX * density * 2.0.pow(zoom - tz)
        val centerTileX = lonToTileX(centerLon, tz)
        val centerTileY = latToTileY(centerLat, tz)

        val minTx = floor(centerTileX - (width / 2.0) / tilePx).toInt()
        val maxTx = floor(centerTileX + (width / 2.0) / tilePx).toInt()
        val minTy = floor(centerTileY - (height / 2.0) / tilePx).toInt()
        val maxTy = floor(centerTileY + (height / 2.0) / tilePx).toInt()

        var drawn = 0
        val dst = RectF()
        for (ty in minTy..maxTy) {
            if (ty < 0 || ty >= tilesPerAxis) continue
            for (tx in minTx..maxTx) {
                val wrappedX = ((tx % tilesPerAxis) + tilesPerAxis) % tilesPerAxis
                val left = (width / 2.0 + (tx - centerTileX) * tilePx).toFloat()
                val top = (height / 2.0 + (ty - centerTileY) * tilePx).toFloat()
                // +1px overlap avoids hairline seams between tiles.
                dst.set(left, top, left + tilePx.toFloat() + 1f, top + tilePx.toFloat() + 1f)
                val bitmap = tileBitmap(tz, wrappedX, ty)
                if (bitmap != null) {
                    canvas.drawBitmap(bitmap, null, dst, tilePaint)
                    drawn++
                }
            }
        }
        return drawn
    }

    private fun drawRoute(canvas: Canvas) {
        val points = NavState.routePoints
        if (points.size < 2) return
        val path = Path()
        var started = false
        var prevX = 0f
        var prevY = 0f
        for (p in points) {
            val sx = screenX(p.lon)
            val sy = screenY(p.lat)
            if (!started) {
                path.moveTo(sx, sy)
                started = true
                prevX = sx
                prevY = sy
            } else {
                // Skip points that project onto (nearly) the same pixel as
                // the last point actually drawn.
                val dx = sx - prevX
                val dy = sy - prevY
                if (dx * dx + dy * dy >= 4f) {
                    path.lineTo(sx, sy)
                    prevX = sx
                    prevY = sy
                }
            }
        }
        canvas.drawPath(path, routeCasingPaint)
        canvas.drawPath(path, routePaint)
    }

    private fun drawDestinationPin(canvas: Canvas) {
        val dest = NavState.dest ?: NavState.routePoints.lastOrNull() ?: return
        val x = screenX(dest.lon)
        val y = screenY(dest.lat)
        if (x < -60f || x > width + 60f || y < -80f || y > height + 60f) return
        val r = 13f * density
        val tipY = y
        val headY = y - r * 1.7f
        val pin = Path().apply {
            moveTo(x, tipY)
            quadTo(x - r, headY + r * 0.9f, x - r, headY)
            arcTo(RectF(x - r, headY - r, x + r, headY + r), 180f, 180f, false)
            quadTo(x + r, headY + r * 0.9f, x, tipY)
            close()
        }
        canvas.drawPath(pin, pinPaint)
        canvas.drawPath(pin, pinStrokePaint)
        canvas.drawCircle(x, headY, r * 0.42f, whiteFillPaint)
    }

    private fun drawGps(canvas: Canvas) {
        val loc = lastLocation ?: return
        val x = screenX(loc.longitude)
        val y = screenY(loc.latitude)
        if (x < -200f || x > width + 200f || y < -200f || y > height + 200f) return
        if (loc.hasAccuracy() && loc.accuracy > 0f) {
            val metresPerPx =
                156543.03392 * cos(Math.toRadians(loc.latitude)) / 2.0.pow(zoom) / density
            val radius = (loc.accuracy / metresPerPx).toFloat()
                .coerceIn(10f * density, max(width, height).toFloat())
            canvas.drawCircle(x, y, radius, accuracyPaint)
            canvas.drawCircle(x, y, radius, accuracyStrokePaint)
        }
        if (loc.hasBearing()) {
            val rad = Math.toRadians(loc.bearing.toDouble())
            val len = 20f * density
            val spread = 0.42
            val cone = Path().apply {
                moveTo(x, y)
                lineTo(
                    x + (sin(rad - spread) * len).toFloat(),
                    y - (cos(rad - spread) * len).toFloat()
                )
                lineTo(
                    x + (sin(rad + spread) * len).toFloat(),
                    y - (cos(rad + spread) * len).toFloat()
                )
                close()
            }
            canvas.drawPath(cone, accuracyPaint)
        }
        canvas.drawCircle(x, y, 9f * density, whiteFillPaint)
        canvas.drawCircle(x, y, 6.5f * density, gpsDotPaint)
    }

    private fun drawAttribution(canvas: Canvas) {
        val text = "© OpenStreetMap contributors"
        val pad = 6f * density
        val textWidth = attributionPaint.measureText(text)
        val fm = attributionPaint.fontMetrics
        val boxHeight = (fm.descent - fm.ascent) + pad
        val box = RectF(0f, height - boxHeight, textWidth + pad * 2, height.toFloat())
        canvas.drawRect(box, attributionBgPaint)
        canvas.drawText(text, pad, height - pad / 2 - fm.descent, attributionPaint)
    }

    // ----------------------------------------------------------------- touch

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!interactive) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    downTime = event.eventTime
                }
                MotionEvent.ACTION_UP -> {
                    val dx = event.x - downX
                    val dy = event.y - downY
                    val slop = 24f * density
                    if (dx * dx + dy * dy <= slop * slop &&
                        event.eventTime - downTime < 600
                    ) {
                        performClick()
                        onTap?.invoke()
                    }
                }
            }
            return true
        }

        scaleDetector.onTouchEvent(event)
        gestureDetector.onTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastPanX = event.x
                lastPanY = event.y
                panning = true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                // Second finger: pinch takes over, stop panning jumps.
                panning = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (panning && !scaleDetector.isInProgress && event.pointerCount == 1) {
                    val dx = event.x - lastPanX
                    val dy = event.y - lastPanY
                    if (dx != 0f || dy != 0f) {
                        panBy(dx, dy)
                        if (dx * dx + dy * dy > 4f) followMode = false
                    }
                    lastPanX = event.x
                    lastPanY = event.y
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                panning = false
                if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    // ------------------------------------------------------------- projection

    /** Screen x for [lon] at the current centre/zoom. */
    private fun screenX(lon: Double): Float {
        val scale = TILE_PX * density * 2.0.pow(zoom)
        var dLon = lon - centerLon
        // Take the short way across the antimeridian.
        if (dLon > 180.0) dLon -= 360.0
        if (dLon < -180.0) dLon += 360.0
        return (width / 2.0 + dLon / 360.0 * scale).toFloat()
    }

    /** Screen y for [lat] at the current centre/zoom (Web Mercator). */
    private fun screenY(lat: Double): Float {
        val scale = TILE_PX * density * 2.0.pow(zoom)
        return (height / 2.0 + (mercatorY(lat) - mercatorY(centerLat)) * scale).toFloat()
    }

    private fun mercatorY(lat: Double): Double {
        val clamped = lat.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clamped)
        return (1.0 - ln(tanCompat(rad)) / PI) / 2.0
    }

    private fun tanCompat(rad: Double): Double =
        kotlin.math.tan(PI / 4.0 + rad / 2.0)

    private fun latFromMercatorY(y: Double): Double {
        val n = PI * (1.0 - 2.0 * y)
        return Math.toDegrees(atan(sinh(n)))
    }

    private fun lonToTileX(lon: Double, tz: Int): Double =
        (lon + 180.0) / 360.0 * (1 shl tz)

    private fun latToTileY(lat: Double, tz: Int): Double =
        mercatorY(lat) * (1 shl tz)

    private fun panBy(dxPx: Float, dyPx: Float) {
        val scale = TILE_PX * density * 2.0.pow(zoom)
        centerLon -= dxPx / scale * 360.0
        centerLon = ((centerLon + 540.0) % 360.0) - 180.0
        val newMercY = mercatorY(centerLat) - dyPx / scale
        centerLat = latFromMercatorY(newMercY.coerceIn(0.0, 1.0))
            .coerceIn(-85.05112878, 85.05112878)
        invalidate()
    }

    /** Zoom to [newZoom] keeping the geo point under ([focusX], [focusY]) put. */
    private fun zoomAt(newZoom: Double, focusX: Float, focusY: Float) {
        val clamped = newZoom.coerceIn(MIN_ZOOM, MAX_ZOOM)
        if (clamped == zoom) return
        val scaleOld = TILE_PX * density * 2.0.pow(zoom)
        val focusLon = centerLon + (focusX - width / 2.0) / scaleOld * 360.0
        val focusMercY = mercatorY(centerLat) + (focusY - height / 2.0) / scaleOld
        zoom = clamped
        val scaleNew = TILE_PX * density * 2.0.pow(zoom)
        centerLon = focusLon - (focusX - width / 2.0) / scaleNew * 360.0
        centerLon = ((centerLon + 540.0) % 360.0) - 180.0
        val centerMercY = focusMercY - (focusY - height / 2.0) / scaleNew
        centerLat = latFromMercatorY(centerMercY.coerceIn(0.0, 1.0))
            .coerceIn(-85.05112878, 85.05112878)
        invalidate()
    }

    private fun tryFitRoute() {
        val points = NavState.routePoints
        if (points.isEmpty() || width == 0 || height == 0) return
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        for (p in points) {
            minLat = min(minLat, p.lat); maxLat = max(maxLat, p.lat)
            minLon = min(minLon, p.lon); maxLon = max(maxLon, p.lon)
        }
        val dest = NavState.dest
        if (dest != null) {
            minLat = min(minLat, dest.lat); maxLat = max(maxLat, dest.lat)
            minLon = min(minLon, dest.lon); maxLon = max(maxLon, dest.lon)
        }
        val loc = lastLocation
        if (loc != null && !interactive) {
            minLat = min(minLat, loc.latitude); maxLat = max(maxLat, loc.latitude)
            minLon = min(minLon, loc.longitude); maxLon = max(maxLon, loc.longitude)
        }
        centerLat = (minLat + maxLat) / 2.0
        centerLon = (minLon + maxLon) / 2.0
        val lonSpan = max(maxLon - minLon, 0.0005)
        val mercSpan = max(mercatorY(minLat) - mercatorY(maxLat), 0.0005)
        val padFactor = 0.85
        val zoomForLon = ln(width * padFactor / (TILE_PX * density) * 360.0 / lonSpan) / ln(2.0)
        val zoomForLat = ln(height * padFactor / (TILE_PX * density) / mercSpan) / ln(2.0)
        zoom = min(zoomForLon, zoomForLat).coerceIn(MIN_ZOOM, 17.0)
        pendingFit = false
        invalidate()
    }

    // ------------------------------------------------------------------ tiles

    private fun tileBitmap(z: Int, x: Int, y: Int): Bitmap? {
        val key = "$z/$x/$y"
        val cached = memoryCache.get(key)
        if (cached != null) return cached
        requestTile(key, z, x, y)
        return null
    }

    private fun requestTile(key: String, z: Int, x: Int, y: Int) {
        val now = System.currentTimeMillis()
        synchronized(pendingTiles) {
            if (pendingTiles.contains(key)) return
            val failedAt = failedTiles[key]
            if (failedAt != null && now - failedAt < FAILURE_RETRY_MS) return
            pendingTiles.add(key)
        }
        val appContext = context.applicationContext
        tileExecutor.execute {
            var bitmap: Bitmap? = null
            try {
                bitmap = loadTile(appContext, z, x, y)
            } catch (e: Exception) {
                bitmap = null
            }
            synchronized(pendingTiles) {
                pendingTiles.remove(key)
                if (bitmap == null) {
                    failedTiles[key] = System.currentTimeMillis()
                    // Keep the failure map bounded.
                    if (failedTiles.size > 512) failedTiles.clear()
                } else {
                    failedTiles.remove(key)
                }
            }
            if (bitmap != null) {
                memoryCache.put(key, bitmap)
            } else {
                fetchFailedOnce = true
            }
            postInvalidate()
        }
    }

    /** Disk cache first, then network. Blocking; runs on the tile executor. */
    private fun loadTile(appContext: Context, z: Int, x: Int, y: Int): Bitmap? {
        // Offline pack (filesDir, persistent) first, then legacy cacheDir.
        for (root in listOf(appContext.filesDir, appContext.cacheDir)) {
            val f = File(File(File(File(root, "osm-tiles"), z.toString()),
                x.toString()), "$y.png")
            if (f.isFile && f.length() > 0) {
                try {
                    val fromDisk = BitmapFactory.decodeFile(f.absolutePath)
                    if (fromDisk != null) return fromDisk
                } catch (e: Exception) { /* corrupt: try next / refetch */ }
            }
        }
        val dir = File(File(File(appContext.filesDir, "osm-tiles"), z.toString()), x.toString())
        val file = File(dir, "$y.png")

        var conn: HttpURLConnection? = null
        try {
            conn = URL("https://tile.openstreetmap.org/$z/$x/$y.png")
                .openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 10000
            conn.setRequestProperty("User-Agent", USER_AGENT)
            if (conn.responseCode != HttpURLConnection.HTTP_OK) return null
            val bytes = conn.inputStream.readBytes()
            if (bytes.isEmpty()) return null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            try {
                if (!dir.exists()) dir.mkdirs()
                val tmp = File(dir, "$y.png.tmp")
                FileOutputStream(tmp).use { it.write(bytes) }
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                }
            } catch (e: Exception) {
                // Disk cache is best-effort; the bitmap is still usable.
            }
            return bitmap
        } catch (e: Exception) {
            return null
        } finally {
            try {
                conn?.disconnect()
            } catch (e: Exception) {
                // Nothing useful to do.
            }
        }
    }

    companion object {
        private const val USER_AGENT = "Driveline/0.4 (Android head-unit launcher)"
        private const val TILE_PX = 256.0
        private const val MIN_ZOOM = 3.0
        private const val MAX_ZOOM = 19.0
        private const val DEFAULT_LAT = 31.5
        private const val DEFAULT_LON = 74.3
        private const val DEFAULT_ZOOM = 14
        private const val FAILURE_RETRY_MS = 60000L

        private val tileExecutor = Executors.newFixedThreadPool(4) { runnable ->
            Thread(runnable, "osm-tiles").apply { isDaemon = true }
        }

        private val pendingTiles = mutableSetOf<String>()
        private val failedTiles = mutableMapOf<String, Long>()

        // Shared across the widget and the full-screen map: ~1/8 of heap, KB.
        private val memoryCache: LruCache<String, Bitmap> =
            object : LruCache<String, Bitmap>(
                ((Runtime.getRuntime().maxMemory() / 1024) / 8).toInt()
                    .coerceIn(8 * 1024, 64 * 1024)
            ) {
                override fun sizeOf(key: String, value: Bitmap): Int =
                    max(1, value.byteCount / 1024)
            }
    }
}
