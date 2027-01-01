package com.beru.driveline

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** 8-step first-run setup wizard with sidebar and car preview card. */
class SetupActivity : Activity() {
    private val steps = listOf("Welcome", "You and your car", "Car picture",
        "Sound and logo", "Permissions", "CarPlay", "Home widgets", "Finish")
    private var step = 0
    private lateinit var sidebar: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var nextBtn: Button
    private lateinit var previewHero: CarHeroView
    private lateinit var previewLabel: TextView
    private var nameInput: EditText? = null
    private var greetingInput: EditText? = null
    private var logoInput: EditText? = null
    private var cityInput: EditText? = null
    private var chimeSwitch: Switch? = null
    private var voiceSwitch: Switch? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun label(t: String, size: Float, colour: Int, bold: Boolean = false) =
        TextView(this).apply { text = t; textSize = size; setTextColor(colour)
            if (bold) typeface = android.graphics.Typeface.DEFAULT_BOLD }
    private fun input(hint: String, value: String) = EditText(this).apply {
        this.hint = hint; setText(value); textSize = 19f
        setTextColor(Theme.TEXT_PRIMARY); setHintTextColor(Theme.TEXT_SECONDARY)
        minHeight = dp(64)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(10); bottomMargin = dp(10) } }
    private fun bigButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 18f; minHeight = dp(64)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8); bottomMargin = dp(8) }
        setOnClickListener { try { action() } catch (_: Throwable) { } } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this) } catch (_: Throwable) { }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; setBackgroundColor(Color.BLACK)
            setPadding(dp(16), dp(14), dp(16), dp(14)) }
        sidebar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(220),
                ViewGroup.LayoutParams.MATCH_PARENT) }
        sidebar.addView(label("DRIVELINE", 24f, Theme.TEXT_PRIMARY, true).apply {
            letterSpacing = 0.2f; setPadding(dp(8), 0, 0, dp(18)) })
        root.addView(sidebar)
        val centre = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setPadding(dp(16), 0, dp(16), 0) }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f) }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(body); centre.addView(scroll)
        val nav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
        nav.addView(Button(this).apply { text = "Back"; minHeight = dp(64)
            minWidth = dp(150)
            setOnClickListener { if (step > 0) { saveStep(); step--; render() } } })
        nextBtn = Button(this).apply { minHeight = dp(64); minWidth = dp(220)
            setOnClickListener { saveStep()
                if (step < steps.lastIndex) { step++; render() } else finishSetup() } }
        nav.addView(nextBtn)
        centre.addView(nav)
        root.addView(centre)
        // Car preview card
        val preview = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(20).toFloat()
                setColor(Theme.SURFACE_RAISED); setStroke(dp(1), Theme.STROKE) }
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(dp(300),
                ViewGroup.LayoutParams.MATCH_PARENT) }
        val badge = BrandBadgeView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(200), dp(112)) }
        badge.tag = "previewBadge"
        preview.addView(badge)
        previewHero = CarHeroView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(190)) }
        preview.addView(previewHero)
        previewLabel = label("", 18f, Theme.TEXT_PRIMARY, true).apply {
            gravity = Gravity.CENTER }
        preview.addView(previewLabel)
        root.addView(preview)
        setContentView(root)
        render()
    }

    override fun onResume() { super.onResume(); refreshPreview() }

    private fun refreshPreview() {
        try {
            val model = CarLibrary.byId(Prefs.carModelId(this))
            previewHero.model = model
            previewHero.paintColor = Prefs.paint(this)
            previewHero.accent = Prefs.accent(this)
            previewLabel.text = model.label
            (window.decorView.findViewWithTag<BrandBadgeView>("previewBadge"))?.apply {
                brand = model.brand; accent = Prefs.accent(this@SetupActivity) }
        } catch (_: Throwable) { }
    }

    private fun render() {
        sidebar.removeViews(1, sidebar.childCount - 1)
        steps.forEachIndexed { i, name ->
            sidebar.addView(label((if (i == step) "● " else "○ ") + name,
                17f, if (i == step) Theme.TEXT_PRIMARY else Theme.TEXT_SECONDARY,
                i == step).apply { setPadding(dp(8), dp(10), 0, dp(10)) })
        }
        nextBtn.text = when (step) { 0 -> "Let's start"
            steps.lastIndex -> "Finish"; else -> "Next" }
        body.removeAllViews()
        body.addView(label(steps[step], 30f, Theme.TEXT_PRIMARY, true))
        when (step) {
            0 -> body.addView(label("Welcome to Driveline — your car's new " +
                "home screen. Animated startup with your car, maps, music, " +
                "CarPlay/Android Auto shortcuts and engine data. " +
                "Setup takes a minute.", 19f, Theme.TEXT_SECONDARY)
                .apply { setPadding(0, dp(14), 0, 0) })
            1 -> {
                nameInput = input("Your name", Prefs.name(this)); body.addView(nameInput)
                greetingInput = input("Greeting, e.g. Welcome, {name}",
                    Prefs.greeting(this)); body.addView(greetingInput)
                body.addView(bigButton("Choose your car") {
                    startActivity(Intent(this, CarPickerActivity::class.java)) })
                body.addView(label("Pick model and paint colour; the preview " +
                    "updates live.", 16f, Theme.TEXT_SECONDARY))
            }
            2 -> {
                body.addView(label("Use the studio render, or your own car photo.",
                    18f, Theme.TEXT_SECONDARY).apply { setPadding(0, dp(12), 0, 0) })
                body.addView(bigButton("Choose car photo") {
                    val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                        type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION) }
                    startActivityForResult(pick, 42) })
                body.addView(bigButton("Use studio render") {
                    Prefs.saveCarPhoto(this, null)
                    Toast.makeText(this, "Studio render selected",
                        Toast.LENGTH_SHORT).show() })
            }
            3 -> {
                logoInput = input("Startup logo text", Prefs.logoText(this))
                body.addView(logoInput)
                chimeSwitch = Switch(this).apply { text = "Startup chime"
                    textSize = 19f; setTextColor(Theme.TEXT_PRIMARY)
                    isChecked = Prefs.chime(this@SetupActivity); minHeight = dp(64) }
                voiceSwitch = Switch(this).apply { text = "Speak greeting"
                    textSize = 19f; setTextColor(Theme.TEXT_PRIMARY)
                    isChecked = Prefs.voice(this@SetupActivity); minHeight = dp(64) }
                body.addView(chimeSwitch); body.addView(voiceSwitch)
            }
            4 -> {
                body.addView(label("Optional, each can be skipped: location " +
                    "(maps + GPS speed), notification access (song names), " +
                    "Bluetooth (OBD adapter). Driveline works without them.",
                    18f, Theme.TEXT_SECONDARY).apply { setPadding(0, dp(12), 0, 0) })
                body.addView(bigButton("Allow location") {
                    requestPermissions(arrayOf(
                        android.Manifest.permission.ACCESS_FINE_LOCATION,
                        android.Manifest.permission.ACCESS_COARSE_LOCATION), 71) })
                body.addView(bigButton("Allow now-playing info") {
                    startActivity(Intent(
                        android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) })
            }
            5 -> {
                body.addView(label("Driveline launches your head unit's " +
                    "CarPlay / Android Auto receiver app. Pick it once; " +
                    "change anytime in Settings.", 18f, Theme.TEXT_SECONDARY)
                    .apply { setPadding(0, dp(12), 0, 0) })
                body.addView(bigButton("Choose CarPlay app") {
                    PhoneLink.choose(this, PhoneLink.Kind.CARPLAY) })
                body.addView(bigButton("Choose Android Auto app") {
                    PhoneLink.choose(this, PhoneLink.Kind.ANDROID_AUTO) })
            }
            6 -> {
                cityInput = input("City for weather", Prefs.city(this))
                body.addView(cityInput)
                body.addView(label("Bottom pills on home (tap to cycle): " +
                    "drive time, date, weather, GPS speed and OBD values. " +
                    "Configure in Settings → Home widgets.",
                    17f, Theme.TEXT_SECONDARY))
            }
            else -> body.addView(label("All set. Press Finish, then set " +
                "Driveline as your home screen when asked (or Settings → " +
                "Set as home screen). Enjoy the drive!",
                19f, Theme.TEXT_SECONDARY).apply { setPadding(0, dp(14), 0, 0) })
        }
        refreshPreview()
    }

    private fun saveStep() {
        try {
            Prefs.save(this,
                nameInput?.text?.toString()?.trim()?.ifBlank { Prefs.name(this) }
                    ?: Prefs.name(this),
                Prefs.accent(this),
                chimeSwitch?.isChecked ?: Prefs.chime(this),
                voiceSwitch?.isChecked ?: Prefs.voice(this),
                greetingInput?.text?.toString()?.trim()?.ifBlank { Prefs.greeting(this) }
                    ?: Prefs.greeting(this),
                logoInput?.text?.toString()?.trim()?.ifBlank { Prefs.logoText(this) }
                    ?: Prefs.logoText(this),
                Prefs.carStyle(this),
                cityInput?.text?.toString() ?: Prefs.city(this))
        } catch (_: Throwable) { }
    }

    private fun finishSetup() {
        Prefs.markSetupDone(this)
        Toast.makeText(this, "Setup complete — welcome to Driveline",
            Toast.LENGTH_LONG).show()
        finish()
    }

    @Deprecated("activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            try { contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: Throwable) { }
            Prefs.saveCarPhoto(this, uri.toString())
            Toast.makeText(this, "Car photo set", Toast.LENGTH_SHORT).show()
        }
    }
}
