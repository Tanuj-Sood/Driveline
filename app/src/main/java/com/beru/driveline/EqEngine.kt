package com.beru.driveline

import android.content.Context
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer

/** Equalizer for the inbuilt player: bands + presets + bass/virtualizer.
 *  Effects attach to the player's audio session; everything is guarded —
 *  many head units expose no audiofx, then this silently does nothing. */
object EqEngine {
    val PRESETS = listOf("Flat", "Bass", "Treble", "Rock", "Pop", "Jazz", "Vocal")
    // Relative band shapes (low→high), scaled to the device range.
    private val SHAPES = mapOf(
        "Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f),
        "Bass" to floatArrayOf(1f, 0.7f, 0.2f, 0f, 0.1f),
        "Treble" to floatArrayOf(0f, 0.1f, 0.3f, 0.7f, 1f),
        "Rock" to floatArrayOf(0.8f, 0.4f, -0.2f, 0.4f, 0.8f),
        "Pop" to floatArrayOf(0.3f, 0.6f, 0.8f, 0.5f, 0.2f),
        "Jazz" to floatArrayOf(0.6f, 0.3f, 0.1f, 0.4f, 0.6f),
        "Vocal" to floatArrayOf(-0.3f, 0.2f, 0.9f, 0.7f, 0.1f)
    )
    private var eq: Equalizer? = null
    private var bass: BassBoost? = null
    private var virt: Virtualizer? = null
    private var session: Int = -1

    fun available(sessionId: Int): Boolean = try {
        ensure(sessionId); eq != null
    } catch (_: Throwable) { false }

    @Synchronized
    private fun ensure(sessionId: Int) {
        if (session == sessionId && eq != null) return
        release()
        session = sessionId
        eq = try { Equalizer(0, sessionId).apply { enabled = true } }
            catch (_: Throwable) { null }
        bass = try { BassBoost(0, sessionId).apply { enabled = true } }
            catch (_: Throwable) { null }
        virt = try { Virtualizer(0, sessionId).apply { enabled = true } }
            catch (_: Throwable) { null }
    }

    @Synchronized
    fun release() {
        try { eq?.release() } catch (_: Throwable) { }
        try { bass?.release() } catch (_: Throwable) { }
        try { virt?.release() } catch (_: Throwable) { }
        eq = null; bass = null; virt = null; session = -1
    }

    fun bandCount(sessionId: Int): Int = try {
        ensure(sessionId); eq?.numberOfBands?.toInt() ?: 0
    } catch (_: Throwable) { 0 }

    fun bandFreqHz(sessionId: Int, band: Int): Int = try {
        ensure(sessionId); (eq?.getCenterFreq(band.toShort()) ?: 0) / 1000
    } catch (_: Throwable) { 0 }

    fun levelRange(sessionId: Int): IntArray = try {
        ensure(sessionId)
        eq?.bandLevelRange?.let { intArrayOf(it[0].toInt(), it[1].toInt()) }
            ?: intArrayOf(-1500, 1500)
    } catch (_: Throwable) { intArrayOf(-1500, 1500) }

    fun getBand(sessionId: Int, band: Int): Int = try {
        ensure(sessionId); eq?.getBandLevel(band.toShort())?.toInt() ?: 0
    } catch (_: Throwable) { 0 }

    fun setBand(sessionId: Int, band: Int, levelMb: Int) {
        try {
            ensure(sessionId)
            eq?.setBandLevel(band.toShort(), levelMb.toShort())
        } catch (_: Throwable) { }
    }

    fun applyPreset(context: Context, sessionId: Int, preset: String) {
        try {
            ensure(sessionId)
            val e = eq ?: return
            val shape = SHAPES[preset] ?: SHAPES["Flat"]!!
            val range = levelRange(sessionId)
            val max = range[1].coerceAtLeast(1)
            val bands = e.numberOfBands.toInt()
            val levels = IntArray(bands)
            for (b in 0 until bands) {
                val idx = if (bands == 1) 2 else
                    (b * (shape.size - 1).toFloat() / (bands - 1)).toInt()
                        .coerceIn(0, shape.size - 1)
                levels[b] = (shape[idx] * max * 0.8f).toInt()
                e.setBandLevel(b.toShort(), levels[b].toShort())
            }
            Prefs.saveEq(context, preset, levels.joinToString(","),
                Prefs.eqBass(context), Prefs.eqVirt(context))
        } catch (_: Throwable) { }
    }

    fun setBass(context: Context, sessionId: Int, strength: Int) {
        try {
            ensure(sessionId)
            bass?.setStrength(strength.coerceIn(0, 1000).toShort())
            Prefs.saveEq(context, Prefs.eqPreset(context), Prefs.eqBands(context),
                strength, Prefs.eqVirt(context))
        } catch (_: Throwable) { }
    }

    fun setVirtualizer(context: Context, sessionId: Int, strength: Int) {
        try {
            ensure(sessionId)
            virt?.setStrength(strength.coerceIn(0, 1000).toShort())
            Prefs.saveEq(context, Prefs.eqPreset(context), Prefs.eqBands(context),
                Prefs.eqBass(context), strength)
        } catch (_: Throwable) { }
    }

    /** Re-apply saved settings when a new track/session starts. */
    fun applySaved(context: Context, sessionId: Int) {
        try {
            ensure(sessionId)
            val e = eq ?: return
            val saved = Prefs.eqBands(context).split(",")
                .mapNotNull { it.toIntOrNull() }
            if (saved.isNotEmpty()) {
                for (b in 0 until minOf(saved.size, e.numberOfBands.toInt()))
                    e.setBandLevel(b.toShort(), saved[b].toShort())
            } else if (Prefs.eqPreset(context) != "Flat") {
                applyPreset(context, sessionId, Prefs.eqPreset(context))
            }
            bass?.setStrength(Prefs.eqBass(context).coerceIn(0, 1000).toShort())
            virt?.setStrength(Prefs.eqVirt(context).coerceIn(0, 1000).toShort())
        } catch (_: Throwable) { }
    }
}
