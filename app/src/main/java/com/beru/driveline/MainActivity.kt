package com.beru.driveline

import android.Manifest
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle as LocBundle
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.ToneGenerator
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Home screen: greeting/clock/weather + animated car hero on the left,
 * maps panel and music player on the right, dock along the bottom
 * (Apps, Maps, Music, CarPlay, Android Auto, Settings).
 * Portrait falls back to a stacked layout. UI is built in code so the
 * layout adapts to head-unit resolutions without extra resources.
 */
class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var clock: TextView
    private lateinit var dateLine: TextView
    private lateinit var greetingView: TextView
    private lateinit var weatherLine: TextView
    private lateinit var hero: CarHeroView
    private lateinit var heroBadge: BrandBadgeView
    private var grilleBadge: BrandBadgeView? = null
    private lateinit var modelLabel: TextView
    private lateinit var trimLabel: TextView
    private lateinit var musicTitle: TextView
    private lateinit var musicArtist: TextView
    private lateinit var musicArt: ImageView
    private lateinit var playButton: ImageButton
    private lateinit var accessButton: Button
    private lateinit var drawer: FrameLayout
    private lateinit var playerOverlay: FrameLayout
    private lateinit var playerTitle: TextView
    private lateinit var playerArtist: TextView
    private lateinit var playerArt: ImageView
    private lateinit var playerVisualiser: VisualiserView
    private lateinit var playerPlay: ImageButton
    private lateinit var playerSeek: SeekBar
    private lateinit var playerTime: TextView
    private var seekScrubbing = false
    private var mapView: OsmMapView? = null
    private var mapInfo: TextView? = null
    private var gpsSpeedKmh: Float = 0f
    private var mapStatus: TextView? = null
    private var drawerGrid: GridView? = null
    private var drawerLoaded = false
    private lateinit var pillDrive: TextView
    private lateinit var pillDate: TextView
    private lateinit var pillTemp: TextView
    private val sessionStart = System.currentTimeMillis()
    private var extraPills: Map<String, TextView> = emptyMap()
    private var cardProgress: SeekBar? = null
    private var mapFallback: View? = null
    private var tts: TextToSpeech? = null
    private var greeted = false
    private var lastCarKey: String? = null
    private var banner: TextView? = null
    private var bannerUntil = 0L

    private val tick = object : Runnable {
        override fun run() {
            val now = TimeFix.now()
            if (::clock.isInitialized) {
                clock.text = SimpleDateFormat(
                    if (Prefs.clock12(this@MainActivity)) "h:mm a" else "HH:mm",
                    Locale.getDefault()).format(now)
                dateLine.text = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
                if (::pillDate.isInitialized) {
                    val mins = ((System.currentTimeMillis() - sessionStart) / 60000).toInt()
                    pillDrive.text = "Drive  " + (mins / 60) + "h " + (mins % 60) + "m"
                    pillDate.text = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(now)
                    if (::weatherLine.isInitialized) pillTemp.text = weatherLine.text
                    extraPills["speed"]?.text = "GPS " +
                        gpsSpeedKmh.toInt().toString() + " km/h"
                    extraPills["rpm"]?.text = "RPM " + (Obd.rpm?.toInt() ?: "--")
                    extraPills["coolant"]?.text = "Coolant " +
                        (Obd.coolantC?.toInt()?.let { "$it°C" } ?: "--")
                    extraPills["battery"]?.text = "Battery " +
                        (Obd.voltage?.let { "%.1fV".format(it) } ?: "--")
                    extraPills["fuel"]?.text = VehicleStatus.fuelText()
                    extraPills["gear"]?.text = VehicleStatus.gearText(gpsSpeedKmh)
                    extraPills["doors"]?.text = VehicleStatus.doorsText()
                }
            }
            try { updateNowPlaying(); updateMapInfo() } catch (_: Throwable) { }
            handler.postDelayed(this, 3_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this); TimeFix.init(this) } catch (_: Throwable) { }
        try {
            val b = Prefs.brightness(this)
            if (b >= 0) { val lp = window.attributes
                lp.screenBrightness = (b / 100f).coerceIn(0.05f, 1f)
                window.attributes = lp }
        } catch (_: Throwable) { }
        // Pre-warm TTS before building UI so the greeting speaks during the
        // splash instead of seconds after it.
        try {
            if (Prefs.voice(this)) tts = TextToSpeech(this, this)
        } catch (_: Throwable) { tts = null }
        setContentView(try { buildHome() } catch (_: Throwable) { buildFallbackHome() })
        try {
            if (!Prefs.setupDone(this)) {
                startActivity(Intent(this, SetupActivity::class.java))
            }
        } catch (_: Throwable) { }
        try {
            Weather.fetch(Prefs.city(this)) { text ->
                if (::weatherLine.isInitialized) weatherLine.text = text
            }
        } catch (_: Throwable) { }
        if (savedInstanceState == null && !splashedThisProcess) {
            splashedThisProcess = true
            showSplash()
        } else {
            animateHeroIn()
            loadMapDelayed()
        }
        try { BluetoothMusic.refresh(this) } catch (_: Throwable) { }
        // Auto-retry map tiles when connectivity returns.
        try {
            val filter = android.content.IntentFilter(
                @Suppress("DEPRECATION")
                android.net.ConnectivityManager.CONNECTIVITY_ACTION)
            registerReceiver(connectivityReceiver, filter)
        } catch (_: Throwable) { }
        // Door/CAN signals if this unit broadcasts them (never faked).
        try {
            val doorFilter = android.content.IntentFilter()
            VehicleStatus.DOOR_ACTIONS.forEach { doorFilter.addAction(it) }
            Prefs.doorSignal(this)?.let { doorFilter.addAction(it) }
            registerReceiver(doorReceiver, doorFilter)
        } catch (_: Throwable) { }
        // In-app update check on Wi-Fi only, after startup settles.
        try {
            if (Prefs.updateAuto(this) && UpdateCheck.isWifi(this)) {
                handler.postDelayed({
                    try { UpdateCheck.check(this, silentIfCurrent = true) }
                    catch (_: Throwable) { } }, 6_000)
            }
        } catch (_: Throwable) { }
    }

    private val doorReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?,
                               i: android.content.Intent?) {
            try {
                val was = VehicleStatus.doorState
                VehicleStatus.onBroadcast(i?.action, i?.extras)
                if (VehicleStatus.doorState == "open" && was != "open") {
                    Alerts.doorBeep(this@MainActivity)
                    showBanner("Door open", 6_000)
                }
            } catch (_: Throwable) { }
        }
    }

    /** Top alert banner (over-speed / camera / headlight / door). */
    fun showBanner(text: String, ms: Long = 5_000) {
        try {
            val b = banner ?: return
            b.text = text; b.visibility = View.VISIBLE
            b.alpha = 0f; b.translationY = -dp(16).toFloat()
            b.animate().alpha(1f).translationY(0f).setDuration(280).start()
            bannerUntil = System.currentTimeMillis() + ms
            handler.postDelayed({
                if (System.currentTimeMillis() >= bannerUntil) {
                    b.animate().alpha(0f).setDuration(300)
                        .withEndAction { b.visibility = View.GONE }.start()
                } }, ms)
        } catch (_: Throwable) { }
    }

    private val connectivityReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: android.content.Context?,
                               i: android.content.Intent?) {
            try {
                if (hasInternet()) { mapView?.retryTiles(); updateMapInfo() }
            } catch (_: Throwable) { }
        }
    }

    /** Last-resort home if anything in buildHome fails on an old unit:
     *  splash/clock/apps/settings must always appear. */
    private fun buildFallbackHome(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setBackgroundColor(Theme.SURFACE); setPadding(dp(32), dp(32), dp(32), dp(32))
        }
        greetingView = label(Prefs.greetingText(this), 28f, Theme.TEXT_PRIMARY, true)
        clock = label("", 54f, Theme.TEXT_PRIMARY, true)
        dateLine = label("", 18f, Theme.TEXT_SECONDARY)
        weatherLine = label("", 16f, Theme.TEXT_SECONDARY)
        hero = CarHeroView(this); heroBadge = BrandBadgeView(this)
        modelLabel = label("", 18f, Theme.TEXT_PRIMARY, true)
        trimLabel = label("", 13f, Theme.TEXT_SECONDARY)
        musicTitle = label("Nothing playing", 20f, Theme.TEXT_PRIMARY, true)
        musicArtist = label("", 16f, Theme.TEXT_SECONDARY)
        musicArt = ImageView(this); playButton = ImageButton(this)
        accessButton = Button(this); drawer = FrameLayout(this)
        playerOverlay = FrameLayout(this); playerTitle = label("", 20f, Theme.TEXT_PRIMARY)
        playerArtist = label("", 16f, Theme.TEXT_SECONDARY)
        playerArt = ImageView(this); playerVisualiser = VisualiserView(this)
        playerPlay = ImageButton(this); playerSeek = SeekBar(this)
        playerTime = label("", 14f, Theme.TEXT_SECONDARY)
        col.addView(greetingView); col.addView(clock); col.addView(dateLine)
        col.addView(Button(this).apply { text = "Apps"; minHeight = dp(72)
            setOnClickListener { try { startActivity(Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_APP_MARKET)) } catch (_: Throwable) { } } })
        col.addView(Button(this).apply { text = "Settings"; minHeight = dp(72)
            setOnClickListener { try { startActivity(
                Intent(this@MainActivity, SettingsActivity::class.java)) }
                catch (_: Throwable) { } } })
        return col
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS && !greeted) {
            greeted = true
            tts?.language = Locale.getDefault()
            // No artificial delay: speak as soon as the engine is ready.
            tts?.speak(Prefs.greetingText(this), TextToSpeech.QUEUE_FLUSH, null, "greeting")
        }
    }

    override fun onResume() {
        super.onResume()
        try { onResumeInner() } catch (_: Throwable) { }
        handler.post(tick)
    }

    private fun onResumeInner() {
        greetingView.text = Prefs.greetingText(this)
        val model = CarLibrary.byId(Prefs.carModelId(this))
        hero.accent = Prefs.accent(this)
        hero.paintColor = Prefs.paint(this)
        hero.model = model
        hero.photo = loadCarPhoto()
        heroBadge.brand = model.brand
            grilleBadge?.brand = model.brand
        heroBadge.accent = Prefs.accent(this)
        modelLabel.text = model.model.uppercase()
        if (::trimLabel.isInitialized) trimLabel.text =
            (model.brand + if (model.year.isNotBlank()) "  ·  " + model.year else "").uppercase()
        val key = model.id + ":" + Prefs.paint(this)
        if (lastCarKey != null && lastCarKey != key) animateHeroIn()
        lastCarKey = key
        try { mapView?.invalidate() } catch (_: Throwable) { }
        updateMapInfo()
        // Warm the inbuilt library so home play works immediately.
        try {
            if (MusicPlayer.songs.isEmpty() && MusicPlayer.hasPermission(this))
                MusicPlayer.scan(this) { updateNowPlaying() }
        } catch (_: Throwable) { }
        startSpeedUpdates()
    }

    private val speedListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            if (loc.hasSpeed()) gpsSpeedKmh = loc.speed * 3.6f
            try {
                TimeFix.onGpsTime(loc.time)
                Prefs.saveLastLocation(this@MainActivity,
                    loc.latitude, loc.longitude)
                Alerts.maybeQueryRoadData(this@MainActivity, loc)
                Alerts.onSpeed(this@MainActivity, gpsSpeedKmh)
                    ?.let { showBanner(it, 5_000) }
                if (Alerts.headlightDue(this@MainActivity, gpsSpeedKmh))
                    showBanner("Headlights? It is dark — switch them on " +
                        "(tap to dismiss)", 10_000)
            } catch (_: Throwable) { }
        }
        @Deprecated("old") override fun onStatusChanged(p: String?, s: Int, e: LocBundle?) { }
        override fun onProviderEnabled(p: String) { }
        override fun onProviderDisabled(p: String) { gpsSpeedKmh = 0f }
    }

    /** GPS speed for the gauge; 0 when no permission/fix. Never crashes. */
    private fun startSpeedUpdates() {
        try {
            if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED &&
                checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED) return
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, speedListener)
        } catch (_: Throwable) { }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(playerTick)
        if (::playerVisualiser.isInitialized) playerVisualiser.playing = false
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .removeUpdates(speedListener) } catch (_: Throwable) { }
    }

    override fun onDestroy() {
        try { unregisterReceiver(connectivityReceiver) } catch (_: Throwable) { }
        try { unregisterReceiver(doorReceiver) } catch (_: Throwable) { }
        mapView = null
        try { tts?.shutdown() } catch (_: Throwable) { }
        super.onDestroy()
    }

    @Deprecated("back")
    override fun onBackPressed() {
        if (::playerOverlay.isInitialized &&
            playerOverlay.visibility == View.VISIBLE) {
            hidePlayer()
        } else if (::drawer.isInitialized && drawer.visibility == View.VISIBLE) {
            hideDrawer()
        } // Home screen: back does nothing else.
    }

    // ---------- layout helpers ----------
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun card(): GradientDrawable = Ui.glass(this, 24)

    private fun pressedBackground(normal: Int, pressed: Int): StateListDrawable {
        fun shape(colour: Int) = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(16).toFloat()
            setColor(colour)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), shape(pressed))
            addState(intArrayOf(), shape(normal))
        }
    }

    private fun label(text: String, size: Float, colour: Int,
                      bold: Boolean = false): TextView = TextView(this).apply {
        this.text = text
        textSize = size * try { Prefs.fontScale(this@MainActivity) }
            catch (_: Throwable) { 1f }
        setTextColor(colour)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun buildHome(): View {
        val landscape = resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        val root = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Theme.SURFACE,
                    Theme.alpha(Theme.SURFACE_RAISED, 255), Theme.SURFACE)) }
        val home = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        home.addView(buildRail(landscape))
        home.addView(buildCentre(landscape))
        home.addView(buildRightColumn(landscape))
        root.addView(home)
        banner = label("", 17f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER; visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(999).toFloat()
                setColor(0xE6B3261E.toInt()); setStroke(dp(1), Theme.WARN) }
            setPadding(dp(24), dp(12), dp(24), dp(12)); maxLines = 2
            isClickable = true
            setOnClickListener { visibility = View.GONE }
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                topMargin = dp(14) } }
        root.addView(banner)
        try { Ui.staggerIn(home, 150) } catch (_: Throwable) { }
        drawer = buildDrawer(); root.addView(drawer)
        playerOverlay = buildPlayer(); root.addView(playerOverlay)
        return root
    }

    private fun railButton(icon: IconView.Kind, text: String,
                           action: () -> Unit): View {
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = Ui.ripple(this@MainActivity, GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(0x00000000) })
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(76))
            isClickable = true; contentDescription = text
            setOnClickListener { try { action() } catch (_: Throwable) { } }
        }
        Ui.pressable(btn)
        btn.addView(IconView(this, icon).apply {
            tint = Theme.ACCENT
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) })
        btn.addView(label(text, 12f, Theme.TEXT_PRIMARY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(8), 0, 0); maxLines = 1 })
        return btn
    }

    private fun buildRail(landscape: Boolean): View {
        val rail = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = Ui.glass(this@MainActivity, 26)
            elevation = dp(10).toFloat()
            setPadding(dp(4), dp(10), dp(4), dp(10))
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                dp(92), ViewGroup.LayoutParams.MATCH_PARENT)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84))
        }
        clock = label("", 20f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(40)) }
        rail.addView(clock)
        rail.addView(label("Wi-Fi", 11f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER; setPadding(0, 0, 0, dp(6)) })
        rail.addView(railButton(IconView.Kind.NAV, "Navigation") { openNav() }.apply {
            // Filled-circle Navigation icon, as in the target layout.
            ((this as LinearLayout).getChildAt(0) as? IconView)?.apply {
                tint = Theme.SURFACE
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Theme.ACCENT) }
                setPadding(dp(5), dp(5), dp(5), dp(5)) }
        })
        rail.addView(railButton(IconView.Kind.MUSIC, "Music") { openMusic() })
        rail.addView(railButton(IconView.Kind.PHONE, "Phone") {
            try { startActivity(Intent(this, PhoneActivity::class.java)) }
            catch (_: Throwable) { PhoneLink.open(this, PhoneLink.Kind.CARPLAY) } })
        rail.addView(railButton(IconView.Kind.APPS, "Apps") { showDrawer() })
        if (landscape) rail.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), 0, 1f) })
        // Display + Settings + Voice stacked full-width: tester could
        // not find Settings ("have to come into display to get all the
        // settings") and the old half-width buttons clipped labels.
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER }
        fun smallRail(icon: IconView.Kind, text: String, action: () -> Unit) {
            bottomRow.addView(railButton(icon, text, action).apply {
                layoutParams = LinearLayout.LayoutParams(dp(84), dp(64))
                ((this as LinearLayout).getChildAt(0) as? IconView)
                    ?.layoutParams = LinearLayout.LayoutParams(dp(28), dp(28))
            })
        }
        smallRail(IconView.Kind.DISPLAY, "Display") {
            try { startActivity(Intent(this, DisplayActivity::class.java)) }
            catch (_: Throwable) {
                startActivity(Intent(this, SettingsActivity::class.java)) } }
        smallRail(IconView.Kind.SETTINGS, "Settings") {
            try { startActivity(Intent(this, SettingsActivity::class.java)) }
            catch (_: Throwable) { } }
        smallRail(IconView.Kind.VOICE, "Voice") {
            try { startActivity(Intent("android.intent.action.VOICE_COMMAND")) }
            catch (_: Throwable) {
                Toast.makeText(this, "Voice assistant not available on this unit",
                    Toast.LENGTH_SHORT).show() } }
        rail.addView(bottomRow)
        return rail
    }

    private fun pill(text: String): TextView = label(text, 15f,
        Theme.TEXT_PRIMARY, bold = true).apply {
        background = Ui.pill(this@MainActivity); elevation = dp(6).toFloat()
        setPadding(dp(18), dp(10), dp(18), dp(10)); maxLines = 1
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(6); marginEnd = dp(6) }
    }

    private fun buildCentre(landscape: Boolean): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1.9f)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f)
            setPadding(dp(8), 0, dp(12), 0)
        }
        greetingView = label("", 16f, Theme.TEXT_SECONDARY)
        dateLine = label("", 14f, Theme.TEXT_SECONDARY)
        weatherLine = label("", 14f, Theme.TEXT_SECONDARY)
        col.addView(greetingView)
        heroBadge = BrandBadgeView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(196), dp(110)).apply {
                gravity = Gravity.CENTER_HORIZONTAL } }
        col.addView(heroBadge)
        trimLabel = label("", 13f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.35f; maxLines = 1 }
        col.addView(trimLabel)
        modelLabel = label("", 34f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.08f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(modelLabel)
        col.addView(dateLine.apply { gravity = Gravity.CENTER })
        hero = CarHeroView(this)
        val heroFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(hero, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            // Small emblem over the car's grille area (front of car, left).
            grilleBadge = BrandBadgeView(this@MainActivity).apply {
                layoutParams = FrameLayout.LayoutParams(dp(84), dp(48),
                    Gravity.START or Gravity.CENTER_VERTICAL).apply {
                    leftMargin = dp(26) } }
            addView(grilleBadge) }
        col.addView(heroFrame)
        val pills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pillDrive = pill("Drive  0h 0m"); pillDate = pill(""); pillTemp = pill("—")
        val pillViews = mapOf("drive" to pillDrive, "date" to pillDate,
            "weather" to pillTemp, "speed" to pill("GPS -- km/h"),
            "rpm" to pill("RPM --"), "coolant" to pill("Coolant --"),
            "battery" to pill("Battery --"), "fuel" to pill("Fuel --"),
            "gear" to pill("Gear --"), "doors" to pill("Doors --"))
        extraPills = pillViews
        Prefs.pills(this).forEach { key -> pillViews[key]?.let { pills.addView(it) } }
        col.addView(pills)
        return col
    }

    private fun buildRightColumn(landscape: Boolean): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        col.addView(buildMapsPanel())
        col.addView(buildMusicCard())
        return col
    }

    // ---------- full-screen now-playing ----------
    private fun buildPlayer(): FrameLayout {
        val frame = FrameLayout(this).apply {
            visibility = View.GONE
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xF2000000.toInt(), 0xF216181D.toInt()))
            setPadding(dp(32), dp(20), dp(32), dp(20))
            isClickable = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        topRow.addView(label("Now playing", 24f, Theme.TEXT_PRIMARY, bold = true)
            .apply { layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f) })
        topRow.addView(Button(this).apply {
            text = "Equalizer"; textSize = 16f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
            minHeight = dp(56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)).apply {
                marginEnd = dp(10)
            }
            setOnClickListener {
                try { startActivity(Intent(this@MainActivity,
                    EqualizerActivity::class.java)) } catch (_: Throwable) { }
            }
        })
        topRow.addView(Button(this).apply {
            text = "MUSIC APP"; textSize = 15f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
            minHeight = dp(56)
            setOnClickListener { openMusic() }
        })
        topRow.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            contentDescription = "Close player"
            background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                marginStart = dp(12)
            }
            setOnClickListener { hidePlayer() }
        })
        col.addView(topRow)
        val artFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                    topMargin = dp(12)
                }
        }
        playerVisualiser = VisualiserView(this).apply {
            accent = Prefs.accent(this@MainActivity)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT)
        }
        playerArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(24).toFloat()
                setColor(Theme.SURFACE_CONTROL)
            }
            clipToOutline = true
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(dp(320), dp(320),
                Gravity.CENTER)
        }
        artFrame.addView(playerVisualiser)
        artFrame.addView(playerArt)
        col.addView(artFrame)
        playerTitle = label("Music", 32f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        playerArtist = label("", 20f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        }
        col.addView(playerTitle); col.addView(playerArtist)
        playerSeek = SeekBar(this).apply {
            max = 1000
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
                    topMargin = dp(8)
                }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, v: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) { seekScrubbing = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seekScrubbing = false
                    if (MusicPlayer.currentSong() != null) {
                        val dur = MusicPlayer.durationMs().toLong()
                        if (dur > 0) MusicPlayer.seekTo(
                            dur * (sb?.progress ?: 0) / 1000)
                        return
                    }
                    val c = activeController() ?: return
                    val dur = c.metadata?.getLong(
                        MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    if (dur > 0) try {
                        c.transportControls.seekTo(dur * (sb?.progress ?: 0) / 1000)
                    } catch (_: Exception) { }
                }
            })
        }
        col.addView(playerSeek)
        playerTime = label("", 14f, Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER
        }
        col.addView(playerTime)
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(4), 0, 0)
        }
        fun pControl(icon: Int, desc: String, action: () -> Unit): ImageButton =
            ImageButton(this).apply {
                setImageResource(icon)
                contentDescription = desc
                background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE_STRONG)
                layoutParams = LinearLayout.LayoutParams(dp(110), dp(80)).apply {
                    marginStart = dp(10); marginEnd = dp(10)
                }
                setOnClickListener { action() }
            }
        controls.addView(pControl(R.drawable.ic_prev, "Previous track") {
            mediaAction(MediaAction.PREVIOUS)
        })
        playerPlay = pControl(R.drawable.ic_play, "Play or pause") {
            mediaAction(MediaAction.PLAY_PAUSE)
        }
        controls.addView(playerPlay)
        controls.addView(pControl(R.drawable.ic_next, "Next track") {
            mediaAction(MediaAction.NEXT)
        })
        col.addView(controls)
        frame.addView(col)
        return frame
    }

    private fun showPlayer() {
        playerVisualiser.accent = Prefs.accent(this)
        updateNowPlaying()
        playerOverlay.visibility = View.VISIBLE
        playerOverlay.alpha = 0f
        playerOverlay.translationY = dp(48).toFloat()
        playerOverlay.animate().alpha(1f).translationY(0f).setDuration(300)
            .setInterpolator(DecelerateInterpolator()).start()
        handler.post(playerTick)
    }

    private fun hidePlayer() {
        handler.removeCallbacks(playerTick)
        playerVisualiser.playing = false
        playerOverlay.animate().alpha(0f).translationY(dp(48).toFloat())
            .setDuration(220)
            .withEndAction { playerOverlay.visibility = View.GONE }.start()
    }

    private val playerTick = object : Runnable {
        override fun run() {
            if (::playerOverlay.isInitialized &&
                playerOverlay.visibility == View.VISIBLE) {
                updateNowPlaying()
                handler.postDelayed(this, 500)
            }
        }
    }

    private fun fmtTime(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }

    // ---------- embedded navigation widget (split-screen) ----------
    private fun buildMapsPanel(): View {
        val panel = FrameLayout(this).apply {
            background = card()
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f).apply {
                bottomMargin = dp(12)
            }
        }
        // Live in-app map: tiles + GPS dot + route polyline render inside
        // the widget itself. Tap expands to the full navigation screen;
        // no external maps app is launched.
        val map = OsmMapView(this).apply {
            interactive = false
            onTap = { openNav() }
        }
        mapView = map
        panel.addView(map, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val info = label("Tap to navigate", 15f, Theme.TEXT_PRIMARY, bold = true)
            .apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(12).toFloat()
                    setColor(0xCC16181D.toInt()); setStroke(dp(1), Theme.STROKE) }
                setPadding(dp(14), dp(8), dp(14), dp(8)); maxLines = 2
                isClickable = true; setOnClickListener { openNav() } }
        mapInfo = info
        panel.addView(info, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.START).apply { setMargins(dp(10), dp(10), dp(10), 0) })
        val locateBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_locate)
            background = pressedBackground(0xCC16181D.toInt(), Theme.STROKE_STRONG)
            contentDescription = "Centre map on my location"
            setOnClickListener { centreMapOnMe(requestIfNeeded = true) }
        }
        panel.addView(locateBtn, FrameLayout.LayoutParams(dp(56), dp(56),
            Gravity.TOP or Gravity.END).apply { setMargins(0, dp(10), dp(10), 0) })
        val status = label("Map loading…", 13f, Theme.TEXT_SECONDARY).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(10).toFloat()
                setColor(0xCC16181D.toInt()); setStroke(dp(1), Theme.STROKE) }
            setPadding(dp(10), dp(6), dp(10), dp(6)); maxLines = 1
            isClickable = true
            setOnClickListener {
                try { mapView?.retryTiles() } catch (_: Throwable) { }
                Toast.makeText(this@MainActivity, "Retrying map…",
                    Toast.LENGTH_SHORT).show()
            }
        }
        val footer = label("⌂  Maps · Navigation", 15f, Theme.TEXT_PRIMARY, true).apply {
            background = GradientDrawable().apply {
                setColor(0xCC16181D.toInt()) }
            setPadding(dp(14), dp(8), dp(14), dp(8)); maxLines = 1
            isClickable = true; setOnClickListener { openNav() } }
        panel.addView(footer, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM).apply { setMargins(0, 0, 0, dp(34)) })
        mapStatus = status
        panel.addView(status, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(10), 0, dp(10), dp(10)) })
        return panel
    }

    private fun updateMapInfo() {
        try { updateMapStatus() } catch (_: Throwable) { }
        val info = mapInfo ?: return
        info.text = when {
            NavState.destName != null && NavState.instruction.isNotBlank() ->
                NavState.instruction + "\n" +
                    NavState.destName + " · " +
                    (if (NavState.distanceM >= 1000)
                        "%.1f km".format(NavState.distanceM / 1000)
                     else NavState.distanceM.toInt().toString() + " m") +
                    " · " + (NavState.durationS / 60).toInt() + " min"
            NavState.destName != null -> "To " + NavState.destName
            else -> "Tap to navigate"
        }
    }

    private fun hasInternet(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
        @Suppress("DEPRECATION")
        cm.activeNetworkInfo?.isConnected == true
    } catch (_: Throwable) { false }

    private fun updateMapStatus() {
        val chip = mapStatus ?: return
        val map = mapView
        chip.text = when {
            map == null -> "Map loading…"
            !map.locationAllowed -> "Location off — tap map, allow location"
            !hasInternet() && map.tilesDrawn ->
                "Offline map · GPS" + if (map.hasFix) " ready" else " searching…"
            !hasInternet() ->
                "Offline — download map pack in Settings (needs Wi-Fi once)"
            map.fetchFailed && !map.tilesDrawn ->
                "Map couldn't load — tap to retry"
            !map.hasFix -> "GPS searching…"
            !map.tilesDrawn -> "Map loading…"
            else -> "GPS ready"
        }
    }

    private fun loadMapDelayed() {
        handler.postDelayed({
            try { mapView?.invalidate(); updateMapInfo() } catch (_: Throwable) { }
        }, 400)
    }

    private fun centreMapOnMe(requestIfNeeded: Boolean) {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            if (requestIfNeeded) {
                try { requestPermissions(arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 51) }
                catch (_: Throwable) { }
            }
            return
        }
        try { mapView?.recenter() } catch (_: Throwable) { }
    }

    override fun onRequestPermissionsResult(requestCode: Int,
                                            permissions: Array<out String>,
                                            grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 52) startSpeedUpdates()
        if (requestCode == 51 &&
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            centreMapOnMe(requestIfNeeded = false)
        }
    }

    private fun openNav() {
        try { startActivity(Intent(this, NavActivity::class.java)) }
        catch (_: Throwable) {
            Toast.makeText(this, "Navigation unavailable", Toast.LENGTH_SHORT).show() }
    }

    private fun openMusic() {
        try { startActivity(Intent(this, MusicActivity::class.java)) }
        catch (_: Throwable) { showPlayer() }
    }

    // ---------- music card ----------
    private fun buildMusicCard(): View {
        val cardView = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = card()
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT)
            isClickable = true
            setOnClickListener { showPlayer() }
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        musicArt = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(72), dp(72))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Theme.SURFACE_CONTROL)
            }
            clipToOutline = true
            setImageResource(R.drawable.ic_music)
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }
        top.addView(musicArt)
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setPadding(dp(16), 0, 0, 0)
        }
        musicTitle = label("Nothing playing", 24f, Theme.TEXT_PRIMARY, bold = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicArtist = label("Tap to open music library", 17f, Theme.TEXT_SECONDARY)
            .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        texts.addView(musicTitle)
        texts.addView(musicArtist)
        top.addView(texts)
        cardView.addView(top)
        cardProgress = SeekBar(this).apply {
            max = 1000; isEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36)) }
        cardView.addView(cardProgress)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        fun control(icon: Int, desc: String, action: () -> Unit): ImageButton =
            ImageButton(this).apply {
                setImageResource(icon)
                contentDescription = desc
                background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE_STRONG)
                layoutParams = LinearLayout.LayoutParams(dp(96), dp(72)).apply {
                    marginStart = dp(8); marginEnd = dp(8)
                }
                setOnClickListener { action() }
            }
        controls.addView(control(R.drawable.ic_prev, "Previous track") {
            mediaAction(MediaAction.PREVIOUS)
        })
        playButton = control(R.drawable.ic_play, "Play or pause") {
            mediaAction(MediaAction.PLAY_PAUSE)
        }
        playButton.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL; setColor(0xFFFF3B30.toInt()) }
        playButton.layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply {
            marginStart = dp(12); marginEnd = dp(12) }
        controls.addView(playButton)
        controls.addView(control(R.drawable.ic_next, "Next track") {
            mediaAction(MediaAction.NEXT)
        })
        cardView.addView(controls)
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val vol = SeekBar(this).apply {
                max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                progress = am.getStreamVolume(AudioManager.STREAM_MUSIC)
                contentDescription = "Volume"
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(44))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, v: Int, u: Boolean) {
                        if (u) try { am.setStreamVolume(
                            AudioManager.STREAM_MUSIC, v, 0) } catch (_: Throwable) { } }
                    override fun onStartTrackingTouch(sb: SeekBar?) { }
                    override fun onStopTrackingTouch(sb: SeekBar?) { } }) }
            cardView.addView(vol)
        } catch (_: Throwable) { }
        accessButton = Button(this).apply {
            text = "Open music library"
            textSize = 14f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(Theme.SURFACE_RAISED, Theme.STROKE)
            minHeight = dp(48)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
                    topMargin = dp(8)
                }
            setOnClickListener { onAccessButton() }
        }
                cardView.addView(accessButton)
        return cardView
    }

    private enum class MediaAction { PREVIOUS, PLAY_PAUSE, NEXT }

    private fun hasNotificationAccess(): Boolean = try {
        val enabled = Settings.Secure.getString(contentResolver,
            "enabled_notification_listeners") ?: ""
        enabled.split(":").any {
            ComponentName.unflattenFromString(it)?.packageName == packageName
        }
    } catch (_: Exception) { false }

    private fun activeController(): MediaController? {
        if (!hasNotificationAccess()) return null
        return try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE)
                as MediaSessionManager
            val sessions = msm.getActiveSessions(
                ComponentName(this, MediaAccessService::class.java))
            sessions.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: sessions.firstOrNull()
        } catch (_: Exception) { null }
    }

    private fun mediaAction(action: MediaAction) {
        // Bluetooth/phone music wins when it's playing (or connected and
        // the inbuilt player is idle); inbuilt library otherwise.
        val ext = activeController()
        val extPlaying = ext?.playbackState?.state == PlaybackState.STATE_PLAYING
        val btConnected = BluetoothMusic.connected(this)
        if (!MusicPlayer.isPlaying() && (extPlaying || btConnected ||
                BluetoothMusic.btMusicApps(this).isNotEmpty())) {
            // Every route at once: session transport, media-key dispatch,
            // and broadcasts addressed to the vendor BT app — vendor AVRCP
            // apps expose no session, so untargeted keys alone went nowhere
            // (tester: phone connected, play did nothing).
            BluetoothMusic.sendTransport(this, when (action) {
                MediaAction.PREVIOUS -> BluetoothMusic.Transport.PREVIOUS
                MediaAction.NEXT -> BluetoothMusic.Transport.NEXT
                MediaAction.PLAY_PAUSE -> BluetoothMusic.Transport.PLAY_PAUSE
            })
            handler.postDelayed({ updateNowPlaying() }, 800)
            return
        }
        if (MusicPlayer.currentSong() != null || MusicPlayer.songs.isNotEmpty()) {
            try {
                when (action) {
                    MediaAction.PREVIOUS -> MusicPlayer.prev(this)
                    MediaAction.NEXT -> MusicPlayer.next(this)
                    MediaAction.PLAY_PAUSE ->
                        if (MusicPlayer.currentSong() == null)
                            MusicPlayer.play(this, 0)
                        else MusicPlayer.toggle(this)
                }
                handler.postDelayed({ updateNowPlaying() }, 300)
                return
            } catch (_: Throwable) { }
        }
        BluetoothMusic.sendTransport(this, when (action) {
            MediaAction.PREVIOUS -> BluetoothMusic.Transport.PREVIOUS
            MediaAction.NEXT -> BluetoothMusic.Transport.NEXT
            MediaAction.PLAY_PAUSE -> BluetoothMusic.Transport.PLAY_PAUSE
        })
        handler.postDelayed({ updateNowPlaying() }, 800)
    }

    private fun updateNowPlaying() {
        if (!::musicTitle.isInitialized) return
        accessButton.visibility = View.VISIBLE
        val inbuilt = MusicPlayer.currentSong()
        if (inbuilt != null) {
            val playing = MusicPlayer.isPlaying()
            playButton.setImageResource(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            musicTitle.text = inbuilt.title
            musicArtist.text = inbuilt.artist.ifBlank { "Driveline player" }
            musicArt.setPadding(dp(18), dp(18), dp(18), dp(18))
            musicArt.setImageResource(R.drawable.ic_music)
            if (::playerTitle.isInitialized) {
                playerPlay.setImageResource(
                    if (playing) R.drawable.ic_pause else R.drawable.ic_play)
                playerVisualiser.playing = playing &&
                    playerOverlay.visibility == View.VISIBLE
                playerTitle.text = inbuilt.title
                playerArtist.text = musicArtist.text
                playerArt.visibility = View.GONE
                playerVisualiser.visibility = View.VISIBLE
                val dur = MusicPlayer.durationMs().toLong()
                val pos = MusicPlayer.positionMs().toLong()
                if (!seekScrubbing) playerSeek.progress =
                    if (dur > 0) (pos * 1000 / dur).toInt().coerceIn(0, 1000) else 0
                playerSeek.isEnabled = dur > 0
                cardProgress?.progress = playerSeek.progress
                playerTime.text = if (dur > 0)
                    fmtTime(pos) + " / " + fmtTime(dur) else ""
            }
            return
        }
        val access = hasNotificationAccess()
        val controller = if (access) activeController() else null
        val meta = controller?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
        val playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING
        playButton.setImageResource(
            if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        if (::playerTitle.isInitialized) {
            playerPlay.setImageResource(
                if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            playerVisualiser.playing = playing &&
                playerOverlay.visibility == View.VISIBLE
            val dur = meta?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val pos = controller?.playbackState?.position ?: 0L
            if (!seekScrubbing) {
                playerSeek.progress =
                    if (dur > 0) (pos * 1000 / dur).toInt().coerceIn(0, 1000) else 0
            }
            playerSeek.isEnabled = dur > 0
            cardProgress?.progress = playerSeek.progress
            playerTime.text = if (dur > 0)
                fmtTime(pos) + " / " + fmtTime(dur) else ""
        }
        if (!title.isNullOrBlank()) {
            musicTitle.text = title
            musicArtist.text = if (artist.isNullOrBlank()) "Now playing" else artist
            if (::playerTitle.isInitialized) {
                playerTitle.text = title
                playerArtist.text = musicArtist.text
            }
            val art = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
                ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            if (art != null) {
                musicArt.setPadding(0, 0, 0, 0)
                musicArt.setImageBitmap(art)
                if (::playerArt.isInitialized) {
                    playerArt.setImageBitmap(art)
                    playerArt.visibility = View.VISIBLE
                    playerVisualiser.visibility = View.GONE
                }
            } else {
                if (::playerArt.isInitialized) {
                    playerArt.visibility = View.GONE
                    playerVisualiser.visibility = View.VISIBLE
                }
                musicArt.setPadding(dp(18), dp(18), dp(18), dp(18))
                musicArt.setImageResource(R.drawable.ic_music)
            }
        } else if (BluetoothMusic.connected(this) ||
            BluetoothMusic.btMusicApps(this).isNotEmpty()) {
            val btName = BluetoothMusic.deviceName(this)
            musicTitle.text = "Bluetooth music"
            musicArtist.text = when {
                btName != null -> "$btName · tap play"
                BluetoothMusic.connected(this) ->
                    "Phone connected · tap play"
                else -> "Tap play, or open the unit Bluetooth app below"
            }
            if (::playerTitle.isInitialized) {
                playerTitle.text = "Bluetooth music"
                playerArtist.text = musicArtist.text
                playerArt.visibility = View.GONE
                playerVisualiser.visibility = View.VISIBLE
            }
            musicArt.setPadding(dp(18), dp(18), dp(18), dp(18))
            musicArt.setImageResource(R.drawable.ic_music)
        } else {
            val st = BluetoothLink.state(this)
            musicTitle.text = "Nothing playing"
            musicArtist.text = if (!st.adapterOn &&
                BluetoothLink.adapter(this) != null)
                "Bluetooth is off — turn it on to play from your phone"
            else "Tap to open music library"
            if (::playerTitle.isInitialized) {
                playerTitle.text = "Music"
                playerArtist.text = musicArtist.text
                playerArt.visibility = View.GONE
                playerVisualiser.visibility = View.VISIBLE
            }
            musicArt.setPadding(dp(18), dp(18), dp(18), dp(18))
            musicArt.setImageResource(R.drawable.ic_music)
        }
        // One clear next step under the card, depending on state.
        accessButton.text = when {
            !BluetoothMusic.hasNotificationAccess(this) &&
                (BluetoothMusic.connected(this) ||
                    BluetoothMusic.btMusicApps(this).isNotEmpty()) ->
                "Enable song names — allow notification access"
            BluetoothMusic.connected(this) && title.isNullOrBlank() ->
                "Open Bluetooth music app"
            else -> "Open music library"
        }
    }

    private fun onAccessButton() {
        when {
            !BluetoothMusic.hasNotificationAccess(this) &&
                (BluetoothMusic.connected(this) ||
                    BluetoothMusic.btMusicApps(this).isNotEmpty()) -> {
                Toast.makeText(this,
                    "Turn on Driveline now-playing, then come back",
                    Toast.LENGTH_LONG).show()
                if (!BluetoothMusic.openNotificationAccess(this))
                    Toast.makeText(this,
                        "Notification access page not found on this unit",
                        Toast.LENGTH_LONG).show()
            }
            BluetoothMusic.connected(this) &&
                activeController()?.metadata == null -> {
                if (BluetoothMusic.launchBtMusicOrSettings(this) == "failed")
                    openMusic()
            }
            else -> openMusic()
        }
    }

    private fun openMusicApp() {
        activeController()?.packageName?.let { pkg ->
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                try { startActivity(it); return } catch (_: Exception) { }
            }
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_APP_MUSIC)
        try { startActivity(intent) } catch (_: Exception) {
            Toast.makeText(this, "No music app found on this unit",
                Toast.LENGTH_LONG).show()
        }
    }

    // ---------- dock + drawer ----------
    private fun buildDock(): View {
        val dock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = card()
            setPadding(dp(8), dp(6), dp(8), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(84)).apply {
                    topMargin = dp(12)
                }
        }
        fun dockButton(icon: IconView.Kind, text: String, action: () -> Unit) {
            val btn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressedBackground(0x00000000, Theme.STROKE)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                isClickable = true
                setOnClickListener { action() }
            }
            Ui.pressable(btn)
            btn.addView(IconView(this, icon).apply {
                tint = Theme.ACCENT
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)) })
            btn.addView(label(text, 13f, Theme.TEXT_PRIMARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
                maxLines = 1
            })
            dock.addView(btn)
        }
        dockButton(IconView.Kind.APPS, "Apps") { showDrawer() }
        dockButton(IconView.Kind.NAV, "Navigation") { openNav() }
        dockButton(IconView.Kind.MUSIC, "Music") { openMusic() }
        dockButton(IconView.Kind.PHONE, "CarPlay") {
            PhoneLink.open(this, PhoneLink.Kind.CARPLAY)
        }
        dockButton(IconView.Kind.CAR, "Android Auto") {
            PhoneLink.open(this, PhoneLink.Kind.ANDROID_AUTO)
        }
        dockButton(IconView.Kind.SETTINGS, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        return dock
    }

    private fun buildDrawer(): FrameLayout {
        val frame = FrameLayout(this).apply {
            visibility = View.GONE
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xF2000000.toInt(), 0xF216181D.toInt()))
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("Apps", 28f, Theme.TEXT_PRIMARY, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(ImageButton(this).apply {
            setImageResource(R.drawable.ic_close)
            contentDescription = "Close app drawer"
            background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64))
            setOnClickListener { hideDrawer() }
        })
        col.addView(header)
        val shortcuts = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        fun shortcut(text: String, cls: Class<*>) {
            shortcuts.addView(Button(this).apply {
                this.text = text; textSize = 16f
                setTextColor(Theme.TEXT_PRIMARY)
                background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
                minHeight = dp(60)
                layoutParams = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    marginEnd = dp(8)
                }
                setOnClickListener {
                    hideDrawer()
                    try { startActivity(Intent(this@MainActivity, cls)) }
                    catch (_: Throwable) { }
                }
            })
        }
        shortcut("Engine", EngineActivity::class.java)
        shortcut("Sport", SportActivity::class.java)
        shortcut("Equalizer", EqualizerActivity::class.java)
        shortcut("Settings", SettingsActivity::class.java)
        col.addView(shortcuts)
        val grid = GridView(this).apply {
            numColumns = if (resources.configuration.orientation ==
                Configuration.ORIENTATION_LANDSCAPE) 5 else 3
            horizontalSpacing = dp(16); verticalSpacing = dp(16)
            setPadding(0, dp(16), 0, 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        drawerGrid = grid
        grid.adapter = AppAdapter(emptyList())
        grid.setOnItemClickListener { _, _, pos, _ ->
            val app = grid.adapter.getItem(pos) as ResolveInfo
            packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)
                ?.let { hideDrawer(); startActivity(it) }
        }
        col.addView(grid)
        frame.addView(col)
        return frame
    }

    private fun showDrawer() {
        if (!drawerLoaded) {
            drawerLoaded = true
            // Package scan off the UI thread: slow/fragile on old units.
            Thread {
                val apps = try { PhoneLink.launchableApps(this) }
                    catch (_: Throwable) { emptyList() }
                handler.post { drawerGrid?.adapter = AppAdapter(apps) }
            }.start()
        }
        drawer.visibility = View.VISIBLE
        drawer.alpha = 0f
        drawer.translationY = dp(40).toFloat()
        drawer.animate().alpha(1f).translationY(0f).setDuration(260)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private fun hideDrawer() {
        drawer.animate().alpha(0f).translationY(dp(40).toFloat())
            .setDuration(200).withEndAction { drawer.visibility = View.GONE }
            .start()
    }

    private inner class AppAdapter(private val apps: List<ResolveInfo>) :
        BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(pos: Int) = apps[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup): View {
            val view = convert ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_app, parent, false)
            val app = apps[pos]
            val icon = view.findViewById<ImageView>(R.id.appIcon)
            // Themed icon treatment: consistent rounded tile behind every icon.
            icon.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Theme.SURFACE_CONTROL)
                setStroke(dp(1), Theme.STROKE_STRONG)
            }
            icon.clipToOutline = true
            icon.setPadding(dp(10), dp(10), dp(10), dp(10))
            icon.setImageDrawable(app.loadIcon(packageManager))
            view.findViewById<TextView>(R.id.appLabel).text =
                app.loadLabel(packageManager)
            return view
        }
    }

    // ---------- startup splash + animation ----------
    private fun animateHeroIn() {
        if (!::hero.isInitialized) return
        hero.translationX = -dp(120).toFloat()
        hero.alpha = 0f
        hero.scaleX = 0.96f; hero.scaleY = 0.96f
        hero.animate().translationX(0f).alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(750).setInterpolator(DecelerateInterpolator()).start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 250
            addUpdateListener { hero.sweep = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    hero.sweep = -1f
                }
            })
            start()
        }
    }

    private fun showSplash() {
        try { showSplashInner() } catch (_: Throwable) {
            try { animateHeroIn(); loadMapDelayed() } catch (_: Throwable) { } }
    }

    /** Startup sequence (~3.4s, tap to skip): chrome emblem glows in,
     *  light line sweeps, car silhouette with headlights, full reveal with
     *  reflection, welcome text. Never blocks home if animation fails. */
    private fun showSplashInner() {
        if (Prefs.chime(this)) playChime()
        val model = CarLibrary.byId(Prefs.carModelId(this))
        val splash = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR,
                intArrayOf(Theme.SURFACE, Theme.SURFACE_RAISED, Theme.SURFACE))
            isClickable = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(32), dp(16), dp(32), dp(16)) }
        val emblem = BrandBadgeView(this).apply {
            brand = model.brand; chrome = true
            accent = Prefs.accent(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(380), dp(228)).apply {
                gravity = Gravity.CENTER_HORIZONTAL } }
        val line = View(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(0x00000000, 0xFFFFFFFF.toInt(), 0x00000000))
            layoutParams = LinearLayout.LayoutParams(dp(420), dp(2)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(18); bottomMargin = dp(6) } }
        val carFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(240)) }
        val splashCar = CarHeroView(this).apply {
            accent = Prefs.accent(this@MainActivity)
            paintColor = Prefs.paint(this@MainActivity)
            this.model = model; photo = loadCarPhoto(); alpha = 0f }
        val headlights = label("●                    ●", 28f, 0xFFFFE9A8.toInt(), true)
            .apply { gravity = Gravity.CENTER; alpha = 0f
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(60), Gravity.CENTER) }
        carFrame.addView(splashCar, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        carFrame.addView(headlights)
        val hour = java.util.Calendar.getInstance().apply {
            timeInMillis = TimeFix.nowMs() }
            .get(java.util.Calendar.HOUR_OF_DAY)
        val daypart = when (hour) { in 5..11 -> "GOOD MORNING"
            in 12..16 -> "GOOD AFTERNOON"; in 17..21 -> "GOOD EVENING"
            else -> "GOOD NIGHT" }
        val welcome = label(Prefs.greetingText(this), 34f, Theme.TEXT_PRIMARY, true)
            .apply { gravity = Gravity.CENTER; alpha = 0f }
        val sub = label(daypart + "  ·  ALL SYSTEMS READY", 15f,
            Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.3f; alpha = 0f
            setPadding(0, dp(8), 0, 0) }
        val modelText = label(model.label.uppercase(), 16f, Theme.TEXT_SECONDARY)
            .apply { gravity = Gravity.CENTER; letterSpacing = 0.2f; alpha = 0f
                setPadding(0, dp(6), 0, 0) }
        col.addView(emblem); col.addView(line); col.addView(carFrame)
        col.addView(welcome); col.addView(sub); col.addView(modelText)
        splash.addView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val root = findViewById<ViewGroup>(android.R.id.content)
        root.addView(splash, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        var finished = false
        fun finish() {
            if (finished) return; finished = true
            try { splash.animate().alpha(0f).setDuration(300).withEndAction {
                try { root.removeView(splash) } catch (_: Throwable) { }
                animateHeroIn(); loadMapDelayed() }.start()
            } catch (_: Throwable) {
                try { root.removeView(splash) } catch (_: Throwable) { } }
        }
        splash.setOnClickListener { finish() }
        // Some units ship animator duration scale 0 / animations off,
        // which makes every fade instant/invisible. Force scale 1 for
        // our process so the welcome sequence actually runs.
        try {
            val m = ValueAnimator::class.java
                .getMethod("setDurationScale", Float::class.javaPrimitiveType)
            m.invoke(null, 1f)
        } catch (_: Throwable) { }
        DiagLog.log("ui", "splash start, animator scale=" +
            try { android.provider.Settings.Global.getFloat(contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
                .toString() } catch (_: Throwable) { "?" })
        // Sequential fades via postDelayed: calling view.animate() again
        // on the same view REPLACES the running animation, so the old
        // code's second emblem/car/headlight calls cancelled the first
        // fades — welcome looked broken on the tester unit.
        fun fade(v: View, to: Float, dur: Long, delay: Long) {
            handler.postDelayed({
                try { v.animate().alpha(to).setDuration(dur).start() }
                catch (_: Throwable) { v.alpha = to }
            }, delay)
        }
        emblem.alpha = 0f; emblem.scaleX = 0.8f; emblem.scaleY = 0.8f
        handler.postDelayed({
            try { emblem.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(800).start() }
            catch (_: Throwable) { emblem.alpha = 1f }
        }, 50)
        // Chrome shine sweep + blinking glow on the emblem.
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 350
            addUpdateListener { emblem.shine = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    emblem.shine = -1f } })
            start() }
        ValueAnimator.ofFloat(0f, 1f, 0f, 1f, 0f).apply {
            duration = 1400; startDelay = 300
            addUpdateListener { emblem.glow = it.animatedValue as Float }
            start() }
        line.alpha = 0f; line.scaleX = 0.1f
        handler.postDelayed({
            try { line.animate().alpha(1f).scaleX(1f).setDuration(700).start() }
            catch (_: Throwable) { line.alpha = 1f; line.scaleX = 1f }
        }, 700)
        fade(emblem, 0.9f, 600, 2300)
        // Silhouette + headlights blink twice, then full reveal.
        fade(splashCar, 0.22f, 500, 1300)
        fade(headlights, 1f, 160, 1500)
        fade(headlights, 0.15f, 160, 1750)
        fade(headlights, 1f, 160, 1950)
        fade(headlights, 0.15f, 160, 2150)
        fade(headlights, 1f, 160, 2350)
        fade(headlights, 0f, 500, 2700)
        handler.postDelayed({
            try { splashCar.animate().alpha(1f).setDuration(800)
                .setInterpolator(DecelerateInterpolator()).start() }
            catch (_: Throwable) { splashCar.alpha = 1f }
        }, 2000)
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 2100
            addUpdateListener { splashCar.sweep = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    splashCar.sweep = -1f } })
            start() }
        welcome.translationY = dp(24).toFloat()
        handler.postDelayed({
            try { welcome.animate().alpha(1f).translationY(0f)
                .setDuration(700)
                .setInterpolator(DecelerateInterpolator(1.6f)).start() }
            catch (_: Throwable) { welcome.alpha = 1f }
        }, 2400)
        fade(sub, 1f, 600, 2650)
        fade(modelText, 1f, 600, 2750)
        // Safety: whatever the unit's animator does, welcome is visible.
        handler.postDelayed({
            if (!finished) {
                emblem.alpha = maxOf(emblem.alpha, 0.9f)
                splashCar.alpha = 1f; welcome.alpha = 1f
                welcome.translationY = 0f; sub.alpha = 1f
                modelText.alpha = 1f
            }
        }, 3400)
        handler.postDelayed({ finish() }, 4_300)
    }

    private fun loadCarPhoto(): android.graphics.Bitmap? {
        val uri = Prefs.carPhoto(this) ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(Uri.parse(uri))?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            }
            var sample = 1
            while (bounds.outWidth / sample > 960 || bounds.outHeight / sample > 720)
                sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            contentResolver.openInputStream(Uri.parse(uri))?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Throwable) { null }
    }

    private fun playChime() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 220)
            handler.postDelayed({ tone.release() }, 400)
        } catch (_: Exception) { /* chime is optional */ }
    }

    companion object {
        private var splashedThisProcess = false
    }
}
