package com.beru.driveline

import android.app.Activity
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** Equalizer screen for the inbuilt player: preset chips, band sliders,
 *  bass boost + virtualizer. Black/charcoal theme, red only where the
 *  player uses it. Guarded when the unit exposes no audio effects. */
class EqualizerActivity : Activity() {
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private val session get() = MusicPlayer.audioSessionId()
    private val bandBars = mutableListOf<SeekBar>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this) } catch (_: Throwable) { }
        try { setContentView(build()) } catch (_: Throwable) { finish() }
    }

    private fun label(text: String, size: Float, colour: Int,
                      bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(colour)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun chip(text: String, selected: Boolean, action: () -> Unit) =
        Button(this).apply {
            this.text = text; textSize = 16f
            setTextColor(Theme.TEXT_PRIMARY)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(999).toFloat()
                setColor(if (selected) Theme.STROKE_STRONG else Theme.SURFACE_CONTROL)
                setStroke(dp(1), if (selected) Theme.TEXT_SECONDARY else Theme.STROKE)
            }
            minHeight = dp(56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(56)).apply {
                marginEnd = dp(8); bottomMargin = dp(8)
            }
            setOnClickListener { try { action() } catch (_: Throwable) { } }
        }

    private fun build(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(dp(28), dp(18), dp(28), dp(18))
        }
        col.addView(label("Equalizer", 30f, Theme.TEXT_PRIMARY, true))
        val bands = EqEngine.bandCount(session)
        if (bands == 0) {
            col.addView(label(
                "This head unit doesn't expose audio effects, so the " +
                    "equalizer can't change the sound here. Play a song in " +
                    "the inbuilt player and try again.",
                17f, Theme.TEXT_SECONDARY).apply {
                setPadding(0, dp(16), 0, 0)
            })
            return col
        }
        col.addView(label("Preset", 18f, Theme.TEXT_SECONDARY).apply {
            setPadding(0, dp(14), 0, dp(8))
        })
        val presetRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        EqEngine.PRESETS.forEach { preset ->
            presetRow.addView(chip(preset, Prefs.eqPreset(this) == preset) {
                EqEngine.applyPreset(this, session, preset)
                refreshBands()
                try { setContentView(build()) } catch (_: Throwable) { }
            })
        }
        col.addView(presetRow)
        val range = EqEngine.levelRange(session)
        val scrollCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        bandBars.clear()
        for (b in 0 until bands) {
            val hz = EqEngine.bandFreqHz(session, b)
            val name = when {
                hz >= 1000 -> (hz / 1000).toString() + " kHz"
                hz > 0 -> "$hz Hz"
                else -> "Band " + (b + 1)
            }
            scrollCol.addView(label(name, 16f, Theme.TEXT_SECONDARY).apply {
                setPadding(0, dp(10), 0, 0)
            })
            val bar = SeekBar(this).apply {
                max = range[1] - range[0]
                progress = EqEngine.getBand(session, b) - range[0]
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, v: Int, user: Boolean) {
                        if (user) {
                            EqEngine.setBand(session, b, v + range[0])
                            Prefs.saveEq(this@EqualizerActivity, "Custom",
                                bandBars.mapIndexed { i, s ->
                                    s.progress + range[0]
                                }.joinToString(","),
                                Prefs.eqBass(this@EqualizerActivity),
                                Prefs.eqVirt(this@EqualizerActivity))
                        }
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) { }
                    override fun onStopTrackingTouch(sb: SeekBar?) { }
                })
            }
            bandBars.add(bar)
            scrollCol.addView(bar)
        }
        fun strengthRow(title: String, initial: Int,
                        apply: (Int) -> Unit): LinearLayout {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            box.addView(label(title, 16f, Theme.TEXT_SECONDARY).apply {
                setPadding(0, dp(14), 0, 0)
            })
            box.addView(SeekBar(this).apply {
                max = 1000; progress = initial
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, v: Int, user: Boolean) {
                        if (user) apply(v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) { }
                    override fun onStopTrackingTouch(sb: SeekBar?) { }
                })
            })
            return box
        }
        scrollCol.addView(strengthRow("Bass boost", Prefs.eqBass(this)) {
            EqEngine.setBass(this, session, it)
        })
        scrollCol.addView(strengthRow("Virtualizer (surround)", Prefs.eqVirt(this)) {
            EqEngine.setVirtualizer(this, session, it)
        })
        col.addView(ScrollView(this).apply {
            addView(scrollCol)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        col.addView(Button(this).apply {
            text = "Done"; textSize = 18f; setTextColor(Theme.TEXT_PRIMARY)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat()
                setColor(Theme.SURFACE_CONTROL); setStroke(dp(1), Theme.STROKE)
            }
            minHeight = dp(64)
            setOnClickListener { finish() }
        })
        return col
    }

    private fun refreshBands() {
        val range = EqEngine.levelRange(session)
        bandBars.forEachIndexed { b, bar ->
            bar.progress = EqEngine.getBand(session, b) - range[0]
        }
    }
}
