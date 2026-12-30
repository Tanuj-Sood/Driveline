package com.beru.driveline

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.Socket
import java.util.UUID
import kotlin.concurrent.thread

/**
 * ELM327 OBD-II client (Wi-Fi TCP or Bluetooth SPP). Polls standard PIDs on
 * a background thread; values are null until the adapter answers — the UI
 * shows "--" placeholders, never fabricated live data.
 */
object Obd {
    @Volatile var connected = false; private set
    @Volatile var status = "Off"; private set
    @Volatile var rpm: Float? = null; private set
    @Volatile var speedKmh: Float? = null; private set
    @Volatile var coolantC: Float? = null; private set
    @Volatile var voltage: Float? = null; private set
    @Volatile var throttlePct: Float? = null; private set
    @Volatile var loadPct: Float? = null; private set
    @Volatile var intakeC: Float? = null; private set
    @Volatile var airflowGs: Float? = null; private set
    @Volatile var fuelPct: Float? = null; private set
    @Volatile var timingDeg: Float? = null; private set
    @Volatile var shortTrimPct: Float? = null; private set
    @Volatile var longTrimPct: Float? = null; private set
    @Volatile var dtcs: List<String> = emptyList(); private set

    private var socket: Socket? = null
    private var btSocket: android.bluetooth.BluetoothSocket? = null
    private var out: OutputStream? = null
    private var reader: BufferedReader? = null
    @Volatile private var running = false

    fun connectWifi(host: String, port: Int) {
        disconnect(); status = "Connecting Wi-Fi…"
        thread {
            try {
                val s = Socket(host, port)
                s.soTimeout = 4000
                socket = s; out = s.getOutputStream()
                reader = BufferedReader(InputStreamReader(s.getInputStream()))
                startSession()
            } catch (e: Throwable) { status = "Wi-Fi failed: ${e.message}"; connected = false }
        }
    }

    fun connectBluetooth(context: Context, device: BluetoothDevice?) {
        disconnect(); status = "Connecting Bluetooth…"
        thread {
            try {
                val dev = device ?: run {
                    @Suppress("DEPRECATION")
                    val adapter = BluetoothAdapter.getDefaultAdapter()
                        ?: throw IllegalStateException("No Bluetooth")
                    adapter.bondedDevices?.firstOrNull {
                        val n = try { it.name ?: "" } catch (_: Throwable) { "" }
                        n.contains("OBD", true) || n.contains("ELM", true) ||
                            n.contains("Vgate", true) || n.contains("iCar", true)
                    } ?: adapter.bondedDevices?.firstOrNull()
                    ?: throw IllegalStateException("No paired adapter — pair it in Android Bluetooth settings first")
                }
                val s = dev.createRfcommSocketToServiceRecord(
                    UUID.fromString("00001101-0000-1000-8000-00805F9B34FB"))
                s.connect()
                btSocket = s; out = s.outputStream
                reader = BufferedReader(InputStreamReader(s.inputStream))
                startSession()
            } catch (e: Throwable) { status = "Bluetooth failed: ${e.message}"; connected = false }
        }
    }

    private fun startSession() {
        running = true
        listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0").forEach { cmd(it) }
        connected = true; status = "Connected"
        thread {
            while (running) {
                try {
                    rpm = parse("010C") { (it[0] * 256 + it[1]) / 4f }
                    speedKmh = parse("010D") { it[0].toFloat() }
                    coolantC = parse("0105") { it[0] - 40f }
                    throttlePct = parse("0111") { it[0] * 100f / 255f }
                    loadPct = parse("0104") { it[0] * 100f / 255f }
                    intakeC = parse("010F") { it[0] - 40f }
                    airflowGs = parse("0110") { (it[0] * 256 + it[1]) / 100f }
                    fuelPct = parse("012F") { it[0] * 100f / 255f }
                    timingDeg = parse("010E") { it[0] / 2f - 64f }
                    shortTrimPct = parse("0106") { (it[0] - 128) * 100f / 128f }
                    longTrimPct = parse("0107") { (it[0] - 128) * 100f / 128f }
                    voltage = cmd("ATRV")?.replace("V", "")?.trim()?.toFloatOrNull()
                } catch (_: Throwable) { }
                try { Thread.sleep(400) } catch (_: Throwable) { }
            }
        }
    }

    @Synchronized
    private fun cmd(c: String): String? {
        val o = out ?: return null; val r = reader ?: return null
        return try {
            o.write((c + "\r").toByteArray()); o.flush()
            val sb = StringBuilder()
            val start = System.currentTimeMillis()
            while (System.currentTimeMillis() - start < 3000) {
                if (r.ready()) {
                    val ch = r.read()
                    if (ch == -1) break
                    if (ch.toChar() == '>') break
                    sb.append(ch.toChar())
                } else Thread.sleep(20)
            }
            sb.toString().trim()
        } catch (_: Throwable) { null }
    }

    private fun parse(pid: String, f: (IntArray) -> Float): Float? {
        val resp = cmd(pid) ?: return null
        val hex = resp.replace(Regex("[^0-9A-Fa-f]"), "")
        val marker = "41" + pid.substring(2)
        val idx = hex.uppercase().indexOf(marker)
        if (idx < 0) return null
        val data = hex.substring(idx + 4)
        val bytes = IntArray(data.length / 2) {
            data.substring(it * 2, it * 2 + 2).toIntOrNull(16) ?: return null
        }
        if (bytes.isEmpty()) return null
        return try { f(bytes) } catch (_: Throwable) { null }
    }

    fun readDtcs(onDone: (List<String>) -> Unit) {
        thread {
            val resp = if (connected) cmd("03") else null
            val codes = mutableListOf<String>()
            if (resp != null) {
                val hex = resp.replace(Regex("[^0-9A-Fa-f]"), "").uppercase()
                val idx = hex.indexOf("43")
                if (idx >= 0) {
                    var i = idx + 2
                    // Skip count byte if present (common ELM format 43 NN ...)
                    if (hex.length >= i + 6) {
                        val maybeCount = hex.substring(i, i + 2).toIntOrNull(16) ?: 0
                        if (maybeCount in 1..20 && hex.length >= i + 2 + maybeCount * 4) i += 2
                    }
                    while (i + 4 <= hex.length) {
                        val a = hex.substring(i, i + 2).toIntOrNull(16) ?: break
                        val b = hex.substring(i + 2, i + 4).toIntOrNull(16) ?: break
                        if (a == 0 && b == 0) break
                        val prefix = arrayOf("P", "C", "B", "U")[(a shr 6) and 3]
                        codes.add(prefix + ((a shr 4) and 3) +
                            "%01X%02X".format(a and 0xF, b))
                        i += 4
                    }
                }
            }
            dtcs = codes
            onDone(codes)
        }
    }

    fun clearDtcs(onDone: (Boolean) -> Unit) {
        thread { onDone(connected && cmd("04") != null) }
    }

    fun disconnect() {
        running = false; connected = false
        if (status != "Off") status = "Off"
        try { socket?.close() } catch (_: Throwable) { }
        try { btSocket?.close() } catch (_: Throwable) { }
        socket = null; btSocket = null; out = null; reader = null
        rpm = null; speedKmh = null; coolantC = null; voltage = null
    }
}
