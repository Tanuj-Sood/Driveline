package com.beru.driveline

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

/** In-app Display settings (dark, themed) — replaces the jarring white
 *  system page from the home rail. Brightness is window brightness;
 *  system page remains available as a secondary option. */
class DisplayActivity : Activity() {
    private fun dp(v: Int) = Ui.dp(this, v)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.apply(this); applyBrightness()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(dp(28), dp(24), dp(28), dp(24)) }
        fun title(t: String, s: Float = 26f) = TextView(this).apply {
            text = t; textSize = s; setTextColor(Theme.TEXT_PRIMARY)
            typeface = Typeface.DEFAULT_BOLD; setPadding(0, dp(18), 0, dp(8)) }
        fun note(t: String) = TextView(this).apply {
            text = t; textSize = 15f; setTextColor(Theme.TEXT_SECONDARY) }
        fun btn(t: String, action: () -> Unit) = Button(this).apply {
            text = t; isAllCaps = false; textSize = 17f
            setTextColor(Theme.TEXT_PRIMARY); background = Ui.glass(this@DisplayActivity, 18)
            minHeight = dp(64); Ui.pressable(this)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply {
                topMargin = dp(10) }
            setOnClickListener { try { action() } catch (_: Throwable) { } } }

        col.addView(title("Display", 30f))
        col.addView(note("Brightness applies inside Driveline."))
        val brightLabel = note("")
        fun refreshBright() {
            val b = Prefs.brightness(this)
            brightLabel.text = if (b < 0) "Brightness: system" else "Brightness: $b%"
        }
        refreshBright(); col.addView(brightLabel)
        col.addView(SeekBar(this).apply {
            max = 100
            progress = Prefs.brightness(this@DisplayActivity).let {
                if (it < 0) 70 else it }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    if (u) { Prefs.saveBrightness(this@DisplayActivity, p)
                        applyBrightness(); refreshBright() } }
                override fun onStartTrackingTouch(s: SeekBar?) { }
                override fun onStopTrackingTouch(s: SeekBar?) { } })
        })
        col.addView(btn("Follow system brightness") {
            Prefs.saveBrightness(this, -1); applyBrightness(); refreshBright() })

        col.addView(title("Theme"))
        col.addView(note("Applies across home, cards, rail and player."))
        val themeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        Theme.PALETTES.forEach { pal ->
            themeRow.addView(Button(this).apply {
                text = pal.name; isAllCaps = false; textSize = 15f
                setTextColor(pal.text)
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat(); setColor(pal.raised)
                    setStroke(dp(if (pal.name == Prefs.themeName(this@DisplayActivity)) 3 else 1),
                        pal.accent) }
                minHeight = dp(60); Ui.pressable(this)
                layoutParams = LinearLayout.LayoutParams(0, dp(60), 1f).apply {
                    marginEnd = dp(8) }
                setOnClickListener {
                    Prefs.saveTheme(this@DisplayActivity, pal.name)
                    Theme.apply(this@DisplayActivity)
                    Toast.makeText(this@DisplayActivity,
                        "${pal.name} theme — reopening", Toast.LENGTH_SHORT).show()
                    recreate()
                } })
        }
        col.addView(themeRow)

        col.addView(title("Text size"))
        val fontLabel = note("Scale: ${(Prefs.fontScale(this) * 100).toInt()}%")
        col.addView(fontLabel)
        col.addView(SeekBar(this).apply {
            max = 40; progress = ((Prefs.fontScale(this@DisplayActivity) - 0.85f) * 100).toInt()
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {
                    if (u) { val v = 0.85f + p / 100f
                        Prefs.saveFontScale(this@DisplayActivity, v)
                        fontLabel.text = "Scale: ${(v * 100).toInt()}% (applies on home)" } }
                override fun onStartTrackingTouch(s: SeekBar?) { }
                override fun onStopTrackingTouch(s: SeekBar?) { } })
        })
        col.addView(btn("All Driveline settings") {
            startActivity(Intent(this, SettingsActivity::class.java)) })
        col.addView(btn("Android display settings (system)") {
            try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            catch (_: Throwable) { Toast.makeText(this,
                "System display settings unavailable", Toast.LENGTH_SHORT).show() } })
        col.addView(btn("Back") { finish() })
        setContentView(ScrollView(this).apply {
            setBackgroundColor(Theme.SURFACE); addView(col) })
        Ui.staggerIn(col)
    }

    private fun applyBrightness() {
        try {
            val b = Prefs.brightness(this)
            val lp = window.attributes
            lp.screenBrightness = if (b < 0) -1f else (b / 100f).coerceIn(0.05f, 1f)
            window.attributes = lp
        } catch (_: Throwable) { }
    }
}
