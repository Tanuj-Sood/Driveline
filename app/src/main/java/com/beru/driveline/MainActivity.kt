package com.beru.driveline

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ResolveInfo
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.media.ToneGenerator
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var clock: TextView
    private lateinit var dateLine: TextView
    private var tts: TextToSpeech? = null
    private var greeted = false
    private val tick = object : Runnable {
        override fun run() {
            val now = Date()
            clock.text = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            dateLine.text = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
            updateNowPlaying()
            handler.postDelayed(this, 10_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Prefs.setupDone(this)) {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        setContentView(R.layout.activity_main)
        clock = findViewById(R.id.clock)
        dateLine = findViewById(R.id.dateLine)
        findViewById<Button>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.mapsButton).setOnClickListener { openMaps() }
        findViewById<Button>(R.id.musicPrev).setOnClickListener {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
        findViewById<Button>(R.id.musicPlay).setOnClickListener {
            mediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
        findViewById<Button>(R.id.musicNext).setOnClickListener {
            mediaKey(KeyEvent.KEYCODE_MEDIA_NEXT) }
        val grid = findViewById<GridView>(R.id.appGrid)
        grid.adapter = AppAdapter(loadApps())
        grid.setOnItemClickListener { _, _, pos, _ ->
            val app = grid.adapter.getItem(pos) as ResolveInfo
            packageManager.getLaunchIntentForPackage(app.activityInfo.packageName)
                ?.let { startActivity(it) }
        }
        showStartupLogo()
        if (Prefs.chime(this)) playChime()
        if (Prefs.voice(this)) tts = TextToSpeech(this, this)
        Weather.fetch(Prefs.city(this)) { text ->
            findViewById<TextView>(R.id.weatherLine).text = text
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS && !greeted) {
            greeted = true
            tts?.language = Locale.getDefault()
            handler.postDelayed({
                tts?.speak(Prefs.greetingText(this), TextToSpeech.QUEUE_FLUSH, null, "greeting")
            }, 600)
        }
    }

    override fun onResume() {
        super.onResume()
        findViewById<TextView>(R.id.greeting).text = Prefs.greetingText(this)
        val hero = findViewById<CarHeroView>(R.id.carHero)
        hero.accent = Prefs.accent(this)
        hero.model = CarLibrary.byId(Prefs.carModelId(this))
        hero.photo = loadCarPhoto()
        handler.post(tick)
    }

    override fun onPause() { super.onPause(); handler.removeCallbacks(tick) }
    override fun onDestroy() { tts?.shutdown(); super.onDestroy() }

    private fun loadCarPhoto(): android.graphics.Bitmap? {
        val uri = Prefs.carPhoto(this) ?: return null
        return try {
            contentResolver.openInputStream(Uri.parse(uri))?.use {
                BitmapFactory.decodeStream(it)
            }
        } catch (_: Exception) { null }
    }

    private fun showStartupLogo() {
        val logo = TextView(this).apply {
            text = Prefs.logoText(this@MainActivity)
            textSize = 40f; setTextColor(Prefs.accent(this@MainActivity))
            gravity = Gravity.CENTER; setBackgroundColor(0xFF0E1116.toInt())
        }
        val root = findViewById<ViewGroup>(android.R.id.content)
        root.addView(logo, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        handler.postDelayed({ root.removeView(logo) }, 1600)
    }

    private fun openMaps() {
        val geo = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="))
        try { startActivity(geo) } catch (_: Exception) {
            Toast.makeText(this, "No maps app found on this unit", Toast.LENGTH_LONG).show()
        }
    }

    private fun mediaKey(code: Int) {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        handler.postDelayed({ updateNowPlaying() }, 800)
    }

    private fun updateNowPlaying() {
        val label = findViewById<TextView>(R.id.nowPlaying)
        try {
            val msm = getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
            val sessions = msm.getActiveSessions(null)
            val active = sessions.firstOrNull {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            } ?: sessions.firstOrNull()
            val meta = active?.metadata
            val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            label.text = when {
                title.isNullOrBlank() -> "Music: use Play to resume your last app"
                artist.isNullOrBlank() -> "♪ $title"
                else -> "♪ $title — $artist"
            }
        } catch (_: SecurityException) {
            label.text = "Music: controls ready (now-playing needs notification access)"
        } catch (_: Exception) {
            label.text = "Music: use Play to resume your last app"
        }
    }

    private fun loadApps(): List<ResolveInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(packageManager).toString().lowercase() }
    }

    private fun playChime() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 60)
            tone.startTone(ToneGenerator.TONE_PROP_ACK, 220)
            handler.postDelayed({ tone.release() }, 400)
        } catch (_: Exception) { /* chime is optional */ }
    }

    private inner class AppAdapter(private val apps: List<ResolveInfo>) : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(pos: Int) = apps[pos]
        override fun getItemId(pos: Int) = pos.toLong()
        override fun getView(pos: Int, convert: View?, parent: ViewGroup): View {
            val view = convert ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_app, parent, false)
            val app = apps[pos]
            view.findViewById<ImageView>(R.id.appIcon)
                .setImageDrawable(app.loadIcon(packageManager))
            view.findViewById<TextView>(R.id.appLabel).text =
                app.loadLabel(packageManager)
            return view
        }
    }
}
