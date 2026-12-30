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
import android.location.LocationManager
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
    private var mapFallback: View? = null
    private var tts: TextToSpeech? = null
    private var greeted = false
    private var lastCarKey: String? = null

    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
            if (::clock.isInitialized) {
                clock.text = SimpleDateFormat(
                    if (Prefs.clock12(this)) "h:mm a" else "HH:mm",
                    Locale.getDefault()).format(now)
                dateLine.text = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
            }
            updateNowPlaying()
            handler.postDelayed(this, 3_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Pre-warm TTS before building UI so the greeting speaks during the
        // splash instead of seconds after it.
        if (Prefs.voice(this)) tts = TextToSpeech(this, this)
        if (!Prefs.setupDone(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        setContentView(buildHome())
        Weather.fetch(Prefs.city(this)) { text ->
            if (::weatherLine.isInitialized) weatherLine.text = text
        }
        if (savedInstanceState == null && !splashedThisProcess) {
            splashedThisProcess = true
            showSplash()
        } else {
            animateHeroIn()
            loadMapDelayed()
        }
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
        greetingView.text = Prefs.greetingText(this)
        val model = CarLibrary.byId(Prefs.carModelId(this))
        hero.accent = Prefs.accent(this)
        hero.paintColor = Prefs.paint(this)
        hero.model = model
        hero.photo = loadCarPhoto()
        heroBadge.brand = model.brand
        heroBadge.accent = Prefs.accent(this)
        modelLabel.text = model.label
        val key = model.id + ":" + Prefs.paint(this)
        if (lastCarKey != null && lastCarKey != key) animateHeroIn()
        lastCarKey = key
        mapWeb?.onResume()
        handler.post(tick)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tick)
        handler.removeCallbacks(playerTick)
        if (::playerVisualiser.isInitialized) playerVisualiser.playing = false
        mapWeb?.onPause()
    }

    override fun onDestroy() {
        mapWeb?.destroy(); mapWeb = null
        tts?.shutdown()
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
        val root = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF0B0F16.toInt(), 0xFF121A26.toInt(), 0xFF0E1116.toInt()))
        }
        val home = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
        }
        val content = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL
                          else LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        content.addView(buildLeftColumn(landscape))
        content.addView(buildRightColumn(landscape))
        home.addView(content)
        home.addView(buildDock())
        root.addView(home)
        drawer = buildDrawer()
        root.addView(drawer)
        playerOverlay = buildPlayer()
        root.addView(playerOverlay)
        return root
    }

    private fun buildLeftColumn(landscape: Boolean): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1.25f)
            else LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.2f)
            if (landscape) setPadding(0, 0, dp(16), 0)
        }
        greetingView = label("", 26f, Theme.TEXT_PRIMARY, bold = true)
        clock = label("", 54f, Theme.TEXT_PRIMARY, bold = true)
        dateLine = label("", 18f, Theme.TEXT_SECONDARY)
        weatherLine = label("", 18f, Theme.TEXT_SECONDARY)
        col.addView(greetingView)
        val clockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        clockRow.addView(clock)
        dateLine.setPadding(dp(16), 0, 0, dp(8))
        clockRow.addView(dateLine)
        col.addView(clockRow)
        col.addView(weatherLine)
        hero = CarHeroView(this)
        heroBadge = BrandBadgeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(dp(76), dp(76),
                Gravity.TOP or Gravity.START).apply {
                    setMargins(dp(4), dp(4), 0, 0)
                }
        }
        val heroFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(hero, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT))
            addView(heroBadge)
        }
        col.addView(heroFrame)
        modelLabel = label("", 18f, Theme.TEXT_PRIMARY, bold = true).apply {
            gravity = Gravity.CENTER
        }
        col.addView(modelLabel)
        return col
    }

    private fun buildRightColumn(landscape: Boolean): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = if (landscape) LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            else LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        col.addView(buildAppsTopButton())
        col.addView(buildMapsPanel())
        col.addView(buildMusicCard())
        return col
    }

    /** Prominent app-gallery button in the top-right corner (tester layout). */
    private fun buildAppsTopButton(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply {
                    bottomMargin = dp(12)
                }
        }
        val btn = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = pressedBackground(Theme.SURFACE_RAISED,
                Prefs.accent(this@MainActivity))
            setPadding(dp(20), 0, dp(20), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(64))
            isClickable = true
            contentDescription = "Open app gallery"
            setOnClickListener { showDrawer() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_apps)
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
            })
            addView(label("Apps", 20f, Theme.TEXT_PRIMARY, bold = true).apply {
                setPadding(dp(12), 0, 0, 0)
            })
        }
        row.addView(btn)
        return row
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
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f).apply {
                bottomMargin = dp(12)
            }
        }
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
                override fun onReceivedError(view: WebView?, request: WebResourceRequest?,
                                             error: WebResourceError?) {
                    if (request?.isForMainFrame == true) showMapFallback(true)
                }
            }
        }
        mapWeb = web
        panel.addView(web)
        // Offline / error fallback: tap opens the unit's maps app.
        val fallback = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF1B2A3D.toInt(), 0xFF141B26.toInt()))
            visibility = View.GONE
            isClickable = true
            setOnClickListener { openMaps() }
            addView(ImageView(this@MainActivity).apply {
                setImageResource(R.drawable.ic_map)
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            })
            addView(label("Maps — tap to open", 20f, Theme.TEXT_PRIMARY, bold = true)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(12), 0, 0) })
            addView(label("Map preview needs internet", 14f, Theme.TEXT_SECONDARY)
                .apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
        }
        mapFallback = fallback
        panel.addView(fallback, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Open-in-maps + locate buttons over the preview.
        val openBtn = Button(this).apply {
            text = "Open maps"; textSize = 16f
            setTextColor(Theme.TEXT_PRIMARY)
            background = pressedBackground(0xCC1E2A3A.toInt(), Prefs.accent(this@MainActivity))
            minHeight = dp(56); minWidth = dp(140)
            setOnClickListener { openMaps() }
        }
        panel.addView(openBtn, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, dp(56),
            Gravity.BOTTOM or Gravity.END).apply {
                setMargins(0, 0, dp(12), dp(12))
            })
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
                Gravity.BOTTOM or Gravity.START).apply {
                    setMargins(dp(12), 0, 0, dp(12))
                })
        return panel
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
        val web = mapWeb ?: return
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
        try { web.loadUrl(url) } catch (_: Exception) { showMapFallback(true) }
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
        musicTitle = label("Music", 24f, Theme.TEXT_PRIMARY, bold = true).apply {
            maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END
        }
        musicArtist = label("Tap for player", 17f, Theme.TEXT_SECONDARY)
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
        controls.addView(playButton)
        controls.addView(control(R.drawable.ic_next, "Next track") {
            mediaAction(MediaAction.NEXT)
        })
        cardView.addView(controls)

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
            musicTitle.text = "Music"
            musicArtist.text = if (access)
                "Press play to resume, or tap for player"
            else "Controls work now; enable info for song names"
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
        dockButton(R.drawable.ic_map, "Maps") { openMaps() }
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
        grid.adapter = AppAdapter(PhoneLink.launchableApps(this))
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
        if (Prefs.chime(this)) playChime()
        val model = CarLibrary.byId(Prefs.carModelId(this))
        val splash = FrameLayout(this).apply {
            background = GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(0xFF070A0F.toInt(), 0xFF101826.toInt()))
            isClickable = true
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(32), dp(24), dp(32), dp(24))
        }
        val splashBadge = BrandBadgeView(this).apply {
            brand = model.brand
            accent = Prefs.accent(this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(dp(110), dp(110)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16)
            }
        }
        val wordmark = label(Prefs.logoText(this), 44f, Theme.TEXT_PRIMARY,
            bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.28f
        }
        val line = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(2).toFloat()
                setColor(Prefs.accent(this@MainActivity))
            }
            layoutParams = LinearLayout.LayoutParams(dp(160), dp(4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(12); bottomMargin = dp(8)
            }
        }
        val splashCar = CarHeroView(this).apply {
            accent = Prefs.accent(this@MainActivity)
            paintColor = Prefs.paint(this@MainActivity)
            this.model = model
            photo = loadCarPhoto()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(200))
        }
        val splashModel = label(model.label, 22f, Theme.TEXT_PRIMARY,
            bold = true).apply { gravity = Gravity.CENTER }
        val splashGreeting = label(Prefs.greetingText(this), 18f,
            Theme.TEXT_SECONDARY).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(6), 0, 0)
        }
        col.addView(splashBadge)
        col.addView(wordmark); col.addView(line); col.addView(splashCar)
        col.addView(splashModel); col.addView(splashGreeting)
        splash.addView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER))
        val root = findViewById<ViewGroup>(android.R.id.content)
        root.addView(splash, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT))
        // Brand badge scales in, wordmark rises, car drives in with a sweep.
        splashBadge.alpha = 0f; splashBadge.scaleX = 0.6f; splashBadge.scaleY = 0.6f
        splashBadge.animate().alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(550).setInterpolator(DecelerateInterpolator()).start()
        wordmark.alpha = 0f; wordmark.translationY = dp(24).toFloat()
        wordmark.animate().alpha(1f).translationY(0f).setDuration(500)
            .setStartDelay(200).start()
        splashCar.translationX = -dp(220).toFloat(); splashCar.alpha = 0f
        splashCar.animate().translationX(0f).alpha(1f).setDuration(900)
            .setStartDelay(150).setInterpolator(DecelerateInterpolator()).start()
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1000; startDelay = 450
            addUpdateListener { splashCar.sweep = it.animatedValue as Float }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(a: android.animation.Animator) {
                    splashCar.sweep = -1f
                }
            })
            start()
        }
        splashModel.alpha = 0f
        splashModel.animate().alpha(1f).setDuration(500).setStartDelay(700).start()
        splashGreeting.alpha = 0f
        splashGreeting.animate().alpha(1f).setDuration(500).setStartDelay(850).start()
        handler.postDelayed({
            splash.animate().alpha(0f).setDuration(350).withEndAction {
                root.removeView(splash)
                animateHeroIn()
                loadMapDelayed()
            }.start()
        }, 2_100)
    }

    private fun loadCarPhoto(): android.graphics.Bitmap? {
        val uri = Prefs.carPhoto(this) ?: return null
        return try {
            contentResolver.openInputStream(Uri.parse(uri))?.use {
                BitmapFactory.decodeStream(it)
            }
        } catch (_: Exception) { null }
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
