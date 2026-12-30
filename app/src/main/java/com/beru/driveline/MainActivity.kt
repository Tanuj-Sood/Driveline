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
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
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
    private lateinit var modelLabel: TextView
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
    private var mapWeb: WebView? = null
    private var mapContainer: FrameLayout? = null
    private lateinit var speedGauge: SpeedGaugeView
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

    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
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
                        (if (::speedGauge.isInitialized)
                            speedGauge.speedKmh.toInt().toString() else "--") + " km/h"
                    extraPills["rpm"]?.text = "RPM " + (Obd.rpm?.toInt() ?: "--")
                    extraPills["coolant"]?.text = "Coolant " +
                        (Obd.coolantC?.toInt()?.let { "$it°C" } ?: "--")
                    extraPills["battery"]?.text = "Battery " +
                        (Obd.voltage?.let { "%.1fV".format(it) } ?: "--")
                    extraPills["fuel"]?.text = "Fuel " +
                        (Obd.fuelPct?.toInt()?.let { "$it%" } ?: "--")
                }
            }
            try { updateNowPlaying() } catch (_: Throwable) { }
            handler.postDelayed(this, 3_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        musicTitle = label("Nothing playing", 20f, Theme.TEXT_PRIMARY, true)
        musicArtist = label("", 16f, Theme.TEXT_SECONDARY)
        musicArt = ImageView(this); playButton = ImageButton(this)
        accessButton = Button(this); drawer = FrameLayout(this)
        playerOverlay = FrameLayout(this); playerTitle = label("", 20f, Theme.TEXT_PRIMARY)
        playerArtist = label("", 16f, Theme.TEXT_SECONDARY)
        playerArt = ImageView(this); playerVisualiser = VisualiserView(this)
        playerPlay = ImageButton(this); playerSeek = SeekBar(this)
        playerTime = label("", 14f, Theme.TEXT_SECONDARY)
        speedGauge = SpeedGaugeView(this)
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
        heroBadge.accent = Prefs.accent(this)
        modelLabel.text = (model.brand + " " + model.model).uppercase()
        val key = model.id + ":" + Prefs.paint(this)
        if (lastCarKey != null && lastCarKey != key) animateHeroIn()
        lastCarKey = key
        try { mapWeb?.onResume() } catch (_: Throwable) { }
        startSpeedUpdates()
    }

    private val speedListener = object : LocationListener {
        override fun onLocationChanged(loc: Location) {
            if (::speedGauge.isInitialized && loc.hasSpeed())
                speedGauge.speedKmh = loc.speed * 3.6f
        }
        @Deprecated("old") override fun onStatusChanged(p: String?, s: Int, e: LocBundle?) { }
        override fun onProviderEnabled(p: String) { }
        override fun onProviderDisabled(p: String) {
            if (::speedGauge.isInitialized) speedGauge.speedKmh = 0f
        }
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
        try { mapWeb?.onPause() } catch (_: Throwable) { }
        try { (getSystemService(Context.LOCATION_SERVICE) as LocationManager)
            .removeUpdates(speedListener) } catch (_: Throwable) { }
    }

    override fun onDestroy() {
        try { mapWeb?.destroy() } catch (_: Throwable) { }; mapWeb = null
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

    private fun card(): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = dp(20).toFloat()
        setColor(Theme.SURFACE_RAISED)
        setStroke(dp(1), Theme.STROKE)
    }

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
        this.text = text; textSize = size; setTextColor(colour)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun buildHome(): View {
        val landscape = resources.configuration.orientation ==
            Configuration.ORIENTATION_LANDSCAPE
        val root = FrameLayout(this).apply { setBackgroundColor(0xFF000000.toInt()) }
        val home = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        home.addView(buildRail(landscape))
        home.addView(buildCentre(landscape))
        home.addView(buildRightColumn(landscape))
        root.addView(home)
        drawer = buildDrawer(); root.addView(drawer)
        playerOverlay = buildPlayer(); root.addView(playerOverlay)
        return root
    }

    private fun railButton(icon: Int, text: String, action: () -> Unit): View {
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = pressedBackground(0x00000000, Theme.STROKE)
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(76))
            isClickable = true; contentDescription = text
            setOnClickListener { try { action() } catch (_: Throwable) { } }
        }
        btn.addView(ImageView(this).apply {
            setImageResource(icon)
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)) })
        btn.addView(label(text, 12f, Theme.TEXT_PRIMARY).apply {
            gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0); maxLines = 1 })
        return btn
    }

    private fun buildRail(landscape: Boolean): View {
        val rail = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                dp(92), ViewGroup.LayoutParams.MATCH_PARENT)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(84))
        }
        clock = label("", 20f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(88), dp(40)) }
        rail.addView(clock)
        rail.addView(railButton(R.drawable.ic_map, "Navigation") { openMaps() })
        rail.addView(railButton(R.drawable.ic_music, "Music") { showPlayer() })
        rail.addView(railButton(R.drawable.ic_phone, "Phone") {
            PhoneLink.open(this, PhoneLink.Kind.CARPLAY) })
        rail.addView(railButton(R.drawable.ic_apps, "Apps") { showDrawer() })
        if (landscape) rail.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(1), 0, 1f) })
        rail.addView(railButton(R.drawable.ic_settings, "Display") {
            try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            catch (_: Throwable) {
                startActivity(Intent(this, SettingsActivity::class.java)) } })
        rail.addView(railButton(R.drawable.ic_locate, "Voice") {
            try { startActivity(Intent("android.intent.action.VOICE_COMMAND")) }
            catch (_: Throwable) {
                Toast.makeText(this, "Voice assistant not available on this unit",
                    Toast.LENGTH_SHORT).show() } })
        return rail
    }

    private fun pill(text: String): TextView = label(text, 15f,
        Theme.TEXT_PRIMARY, bold = true).apply {
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(999).toFloat()
            setColor(Theme.SURFACE_RAISED); setStroke(dp(1), Theme.STROKE) }
        setPadding(dp(18), dp(10), dp(18), dp(10)); maxLines = 1
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { marginStart = dp(6); marginEnd = dp(6) }
    }

    private fun buildCentre(landscape: Boolean): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1.45f)
            else LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f)
            setPadding(dp(8), 0, dp(12), 0)
        }
        greetingView = label("", 18f, Theme.TEXT_SECONDARY)
        dateLine = label("", 14f, Theme.TEXT_SECONDARY)
        weatherLine = label("", 14f, Theme.TEXT_SECONDARY)
        col.addView(greetingView)
        modelLabel = label("", 40f, Theme.TEXT_PRIMARY, bold = true).apply {
            letterSpacing = 0.08f; maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END }
        col.addView(modelLabel)
        col.addView(dateLine)
        hero = CarHeroView(this)
        heroBadge = BrandBadgeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(64), dp(64),
                Gravity.TOP or Gravity.END).apply { setMargins(0, dp(4), dp(4), 0) } }
        speedGauge = SpeedGaugeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(130), dp(96),
                Gravity.BOTTOM or Gravity.START)
            contentDescription = "Speed gauge. Tap to allow location for GPS speed"
            setOnClickListener {
                try { requestPermissions(arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION), 52) }
                catch (_: Throwable) { } } }
        val heroFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(hero, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(heroBadge); addView(speedGauge) }
        col.addView(heroFrame)
        val pills = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        pillDrive = pill("Drive  0h 0m"); pillDate = pill(""); pillTemp = pill("—")
        val pillViews = mapOf("drive" to pillDrive, "date" to pillDate,
            "weather" to pillTemp, "speed" to pill("GPS -- km/h"),
            "rpm" to pill("RPM --"), "coolant" to pill("Coolant --"),
            "battery" to pill("Battery --"), "fuel" to pill("Fuel --"))
        extraPills = pillViews
        Prefs.pills(this).forEach { key -> pillViews[key]?.let { pills.addView(it) } }
        col.addView(pills)
        val links = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0) }
        links.addView(railButton(R.drawable.ic_phone, "CarPlay") {
            PhoneLink.open(this, PhoneLink.Kind.CARPLAY) })
        links.addView(railButton(R.drawable.ic_car, "Android Auto") {
            PhoneLink.open(this, PhoneLink.Kind.ANDROID_AUTO) })
        links.addView(railButton(R.drawable.ic_car, "Engine") {
            startActivity(Intent(this, EngineActivity::class.java)) })
        links.addView(railButton(R.drawable.ic_locate, "Sport") {
            startActivity(Intent(this, SportActivity::class.java)) })
        links.addView(railButton(R.drawable.ic_settings, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java)) })
        col.addView(links)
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
                intArrayOf(0xF2070A0F.toInt(), 0xF2101826.toInt()))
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
            text = "Open music app"; textSize = 16f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(Theme.SURFACE_CONTROL, Theme.STROKE)
            minHeight = dp(56)
            setOnClickListener { openMusicApp() }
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
            setPadding(0, dp(8), 0, 0)
        }
        fun pControl(icon: Int, desc: String, action: () -> Unit): ImageButton =
            ImageButton(this).apply {
                setImageResource(icon)
                contentDescription = desc
                background = pressedBackground(Theme.SURFACE_CONTROL,
                    Prefs.accent(this@MainActivity))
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

    // ---------- maps panel ----------
    private fun buildMapsPanel(): View {
        val panel = FrameLayout(this).apply {
            background = card()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f).apply {
                bottomMargin = dp(12)
            }
        }
        // WebView is created lazily in ensureMapWeb(): some head units have
        // no WebView provider and WebView() throws, which must never kill
        // startup. Fallback panel shows until/if the map loads.
        val container = FrameLayout(this)
        mapContainer = container
        panel.addView(container, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val fallback = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1B2A3D.toInt(), 0xFF141B26.toInt()))
            isClickable = true
            setOnClickListener { openMaps() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_map)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            })
            addView(label("Maps — tap to open", 20f, Theme.TEXT_PRIMARY, bold = true)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
            addView(label("Map preview loading / needs internet", 14f, Theme.TEXT_SECONDARY)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
        }
        mapFallback = fallback
        panel.addView(fallback, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        val openBtn = Button(this).apply {
            text = "Open maps"; textSize = 16f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(0xCC1E2A3A.toInt(), Prefs.accent(this@MainActivity))
            minHeight = dp(56); minWidth = dp(140)
            setOnClickListener { openMaps() }
        }
        panel.addView(openBtn, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(56),
            Gravity.BOTTOM or Gravity.END).apply { setMargins(0, 0, dp(12), dp(12)) })
        val locateBtn = ImageButton(this).apply {
            setImageResource(R.drawable.ic_locate)
            background = pressedBackground(0xCC1E2A3A.toInt(), Prefs.accent(this@MainActivity))
            contentDescription = "Centre map on my location"
            setOnClickListener { centreMapOnMe(requestIfNeeded = true) }
        }
        panel.addView(locateBtn, FrameLayout.LayoutParams(dp(56), dp(56),
            Gravity.TOP or Gravity.END).apply { setMargins(0, dp(12), dp(12), 0) })
        panel.addView(label("© OpenStreetMap contributors", 11f, Theme.TEXT_SECONDARY),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.START).apply { setMargins(dp(12), 0, 0, dp(12)) })
        return panel
    }

    /** Create the WebView only after home is visible; any failure (missing
     *  WebView provider on Go/head units) leaves the tap-to-open fallback. */
    private fun ensureMapWeb(): WebView? {
        mapWeb?.let { return it }
        val container = mapContainer ?: return null
        return try {
            val web = WebView(this).apply {
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                setBackgroundColor(Theme.SURFACE_RAISED)
                webViewClient = object : WebViewClient() {
                    override fun onReceivedError(view: WebView?,
                        request: WebResourceRequest?, error: WebResourceError?) {
                        if (request?.isForMainFrame == true) showMapFallback(true)
                    }
                }
            }
            container.addView(web)
            mapWeb = web
            web
        } catch (_: Throwable) {
            showMapFallback(true); null
        }
    }

    private fun showMapFallback(show: Boolean) {
        mapFallback?.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun isOnline(): Boolean = try {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        @Suppress("DEPRECATION") cm.activeNetworkInfo?.isConnected == true
    } catch (_: Exception) { false }

    private fun loadMapDelayed() {
        handler.postDelayed({ loadMap(null, null) }, 700)
    }

    /** Keyless OpenStreetMap embed. Null lat/lon = wide default view. */
    private fun loadMap(lat: Double?, lon: Double?) {
        val web = ensureMapWeb() ?: return
        if (!isOnline()) { showMapFallback(true); return }
        showMapFallback(false)
        val url = if (lat != null && lon != null) {
            val d = 0.045
            "https://www.openstreetmap.org/export/embed.html" +
                "?bbox=${lon - d}%2C${lat - d / 2}%2C${lon + d}%2C${lat + d / 2}" +
                "&layer=mapnik&marker=$lat%2C$lon"
        } else {
            "https://www.openstreetmap.org/export/embed.html" +
                "?bbox=68.0%2C6.5%2C97.5%2C35.5&layer=mapnik"
        }
        try { web.loadUrl(url) } catch (_: Throwable) { showMapFallback(true) }
    }

    private fun centreMapOnMe(requestIfNeeded: Boolean) {
        val granted = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            if (requestIfNeeded && Build.VERSION.SDK_INT >= 23) {
                requestPermissions(
                    arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), 51)
            }
            return
        }
        try {
            val lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val loc = listOf(LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)
                .firstNotNullOfOrNull { p ->
                    try { lm.getLastKnownLocation(p) } catch (_: Exception) { null }
                }
            if (loc != null) loadMap(loc.latitude, loc.longitude)
            else Toast.makeText(this, "Location not available yet",
                Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(this, "Location not available", Toast.LENGTH_SHORT).show()
        }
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

    private fun openMaps() {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
        try { startActivity(geo) } catch (_: Exception) {
            Toast.makeText(this, "No maps app found on this unit",
                Toast.LENGTH_LONG).show()
        }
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
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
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
        musicArtist = label("Tap to allow music access", 17f, Theme.TEXT_SECONDARY)
            .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        texts.addView(musicTitle)
        texts.addView(musicArtist)
        top.addView(texts)
        cardView.addView(top)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        fun control(icon: Int, desc: String, action: () -> Unit): ImageButton =
            ImageButton(this).apply {
                setImageResource(icon)
                contentDescription = desc
                background = pressedBackground(Theme.SURFACE_CONTROL,
                    Prefs.accent(this@MainActivity))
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
        cardProgress = SeekBar(this).apply {
            max = 1000; isEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(36)) }
        cardView.addView(cardProgress)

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
            text = "Enable now-playing info"
            textSize = 14f
            setTextColor(Prefs.accent(this@MainActivity))
            background = pressedBackground(Theme.SURFACE_RAISED, Theme.STROKE)
            minHeight = dp(48)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)).apply {
                    topMargin = dp(8)
                }
            setOnClickListener {
                try {
                    startActivity(Intent(
                        Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    Toast.makeText(this@MainActivity,
                        "Turn on Driveline to show song info",
                        Toast.LENGTH_LONG).show()
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity,
                        "Notification access settings not available on this unit",
                        Toast.LENGTH_LONG).show()
                }
            }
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
        val controller = activeController()
        if (controller != null) {
            try {
                val tc = controller.transportControls
                when (action) {
                    MediaAction.PREVIOUS -> tc.skipToPrevious()
                    MediaAction.NEXT -> tc.skipToNext()
                    MediaAction.PLAY_PAUSE ->
                        if (controller.playbackState?.state ==
                            PlaybackState.STATE_PLAYING) tc.pause() else tc.play()
                }
                handler.postDelayed({ updateNowPlaying() }, 600)
                return
            } catch (_: Exception) { /* fall through to media keys */ }
        }
        val code = when (action) {
            MediaAction.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            MediaAction.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            MediaAction.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
        }
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = android.os.SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
        } catch (_: Exception) { /* controls are best-effort on old units */ }
        handler.postDelayed({ updateNowPlaying() }, 800)
    }

    private fun updateNowPlaying() {
        if (!::musicTitle.isInitialized) return
        val access = hasNotificationAccess()
        accessButton.visibility = if (access) View.GONE else View.VISIBLE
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
        } else {
            musicTitle.text = "Nothing playing"
            musicArtist.text = if (access)
                "Press play to resume, or tap for player"
            else "Tap to allow music access"
            if (::playerTitle.isInitialized) {
                playerTitle.text = "Music"
                playerArtist.text = musicArtist.text
                playerArt.visibility = View.GONE
                playerVisualiser.visibility = View.VISIBLE
            }
            musicArt.setPadding(dp(18), dp(18), dp(18), dp(18))
            musicArt.setImageResource(R.drawable.ic_music)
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
        fun dockButton(icon: Int, text: String, action: () -> Unit) {
            val btn = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = pressedBackground(0x00000000, Theme.STROKE)
                layoutParams = LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                isClickable = true
                setOnClickListener { action() }
            }
            btn.addView(ImageView(this).apply {
                setImageResource(icon)
                layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
            })
            btn.addView(label(text, 13f, Theme.TEXT_PRIMARY).apply {
                gravity = Gravity.CENTER
                setPadding(0, dp(4), 0, 0)
                maxLines = 1
            })
            dock.addView(btn)
        }
        dockButton(R.drawable.ic_apps, "Apps") { showDrawer() }
        dockButton(R.drawable.ic_map, "Navigation") { openMaps() }
        dockButton(R.drawable.ic_music, "Music") { showPlayer() }
        dockButton(R.drawable.ic_phone, "CarPlay") {
            PhoneLink.open(this, PhoneLink.Kind.CARPLAY)
        }
        dockButton(R.drawable.ic_car, "Android Auto") {
            PhoneLink.open(this, PhoneLink.Kind.ANDROID_AUTO)
        }
        dockButton(R.drawable.ic_settings, "Settings") {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        return dock
    }

    private fun buildDrawer(): FrameLayout {
        val frame = FrameLayout(this).apply {
            visibility = View.GONE
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xF20B0F16.toInt(), 0xF2121A26.toInt()))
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
            setBackgroundColor(0xFF000000.toInt()); isClickable = true }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(32), dp(16), dp(32), dp(16)) }
        val emblem = BrandBadgeView(this).apply {
            brand = model.brand; chrome = true
            accent = Prefs.accent(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(150), dp(150)).apply {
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
        val hour = java.util.Calendar.getInstance()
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
        emblem.alpha = 0f; emblem.scaleX = 0.8f; emblem.scaleY = 0.8f
        emblem.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(800).start()
        line.alpha = 0f; line.scaleX = 0.1f
        line.animate().alpha(1f).scaleX(1f).setDuration(700).setStartDelay(700).start()
        emblem.animate().alpha(0.25f).setDuration(600).setStartDelay(1200).start()
        // Silhouette + headlights, then full reveal.
        splashCar.animate().alpha(0.18f).setDuration(500).setStartDelay(1300).start()
        headlights.animate().alpha(1f).setDuration(400).setStartDelay(1500).start()
        splashCar.animate().alpha(1f).setDuration(800).setStartDelay(1900)
            .setInterpolator(DecelerateInterpolator()).start()
        headlights.animate().alpha(0f).setDuration(500).setStartDelay(2000).start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 900; startDelay = 2100
            addUpdateListener { splashCar.sweep = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    splashCar.sweep = -1f } })
            start() }
        welcome.animate().alpha(1f).setDuration(600).setStartDelay(2400).start()
        sub.animate().alpha(1f).setDuration(600).setStartDelay(2600).start()
        modelText.animate().alpha(1f).setDuration(600).setStartDelay(2700).start()
        handler.postDelayed({ finish() }, 3_600)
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
