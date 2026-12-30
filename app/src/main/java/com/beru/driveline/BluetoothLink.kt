package com.beru.driveline

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build

/** Bluetooth phone/music state for the head unit. Everything guarded:
 *  many units expose BT through vendor firmware with partial APIs. */
object BluetoothLink {
    data class State(
        val adapterOn: Boolean,
        val a2dpConnected: Boolean,
        val headsetConnected: Boolean,
        val deviceName: String?
    )

    fun state(context: Context): State {
        var on = false; var a2dp = false; var hfp = false; var name: String? = null
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            @Suppress("DEPRECATION")
            a2dp = am?.isBluetoothA2dpOn == true
            @Suppress("DEPRECATION")
            hfp = am?.isBluetoothScoOn == true
        } catch (_: Throwable) { }
        try {
            if (Build.VERSION.SDK_INT >= 31 &&
                context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                PackageManager.PERMISSION_GRANTED) {
                return State(on, a2dp, hfp, null)
            }
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE)
                as? BluetoothManager
            val adapter: BluetoothAdapter? = bm?.adapter
            on = adapter?.isEnabled == true
            if (on && adapter != null) {
                try {
                    a2dp = a2dp || adapter.getProfileConnectionState(
                        BluetoothProfile.A2DP) == BluetoothProfile.STATE_CONNECTED
                } catch (_: Throwable) { }
                try {
                    hfp = hfp || adapter.getProfileConnectionState(
                        BluetoothProfile.HEADSET) == BluetoothProfile.STATE_CONNECTED
                } catch (_: Throwable) { }
                try {
                    name = adapter.bondedDevices?.firstOrNull()?.name
                } catch (_: Throwable) { }
            }
        } catch (_: Throwable) { }
        return State(on, a2dp, hfp, name)
    }
}

/** Deeper BT music support: profile-proxy connected devices, audio-device
 *  enumeration, AVRCP/media-session listing, vendor BT-music app launch,
 *  and a diagnostics string for Settings (tester-unit debugging). */
object BluetoothMusic {
    @Volatile private var proxyDevices: List<String> = emptyList()
    @Volatile private var proxyA2dp: Boolean = false
    @Volatile private var proxyStarted = false

    fun refresh(context: Context) {
        if (proxyStarted) return
        proxyStarted = true
        try {
            val bm = context.getSystemService(Context.BLUETOOTH_SERVICE)
                as? BluetoothManager ?: return
            val adapter = bm.adapter ?: return
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    try {
                        val devs = proxy.connectedDevices
                        if (devs.isNotEmpty()) {
                            proxyDevices = devs.mapNotNull { it.name }
                            if (profile == BluetoothProfile.A2DP) proxyA2dp = true
                        }
                    } catch (_: Throwable) { }
                }
                override fun onServiceDisconnected(profile: Int) { }
            }
            adapter.getProfileProxy(context.applicationContext, listener,
                BluetoothProfile.A2DP)
            adapter.getProfileProxy(context.applicationContext, listener,
                BluetoothProfile.HEADSET)
        } catch (_: Throwable) { }
    }

    /** True if any signal says a phone is connected for music. */
    fun connected(context: Context): Boolean {
        refresh(context)
        if (proxyA2dp || proxyDevices.isNotEmpty()) return true
        val st = BluetoothLink.state(context)
        if (st.a2dpConnected || st.headsetConnected) return true
        return try {
            val am = context.getSystemService(Context.AUDIO_SERVICE)
                as? AudioManager
            am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.any {
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO
            } == true
        } catch (_: Throwable) { false }
    }

    fun deviceName(context: Context): String? =
        proxyDevices.firstOrNull() ?: BluetoothLink.state(context).deviceName

    /** All active media sessions (incl. Bluetooth AVRCP vendor apps). */
    fun sessionPackages(context: Context): List<String> = try {
        val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE)
            as android.media.session.MediaSessionManager
        msm.getActiveSessions(
            android.content.ComponentName(context, MediaAccessService::class.java))
            .map { it.packageName }
    } catch (_: Throwable) { emptyList() }

    /** Vendor Bluetooth-music apps shipped on head units. */
    fun btMusicApps(context: Context): List<Pair<String, String>> {
        val keys = listOf("bluetooth music", "bt music", "a2dp", "bluetooth audio",
            "btmusic", "avrcp")
        val out = mutableListOf<Pair<String, String>>()
        try {
            val pm = context.packageManager
            val intent = android.content.Intent(android.content.Intent.ACTION_MAIN)
                .addCategory(android.content.Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(intent, 0)) {
                val label = ri.loadLabel(pm).toString()
                val pkg = ri.activityInfo.packageName
                if (keys.any { label.lowercase().contains(it) ||
                        pkg.lowercase().contains(it.replace(" ", "")) }) {
                    out.add(label to pkg)
                }
            }
        } catch (_: Throwable) { }
        return out.distinctBy { it.second }
    }

    fun launchBtMusicApp(context: Context): Boolean {
        for ((_, pkg) in btMusicApps(context)) {
            try {
                val i = context.packageManager.getLaunchIntentForPackage(pkg)
                if (i != null) { context.startActivity(i); return true }
            } catch (_: Throwable) { }
        }
        return false
    }

    fun diagnostics(context: Context): String {
        val st = BluetoothLink.state(context)
        val sb = StringBuilder()
        sb.append("Bluetooth adapter: ").append(if (st.adapterOn) "on" else "off")
        sb.append("\nConnected device: ").append(deviceName(context) ?: "none detected")
        sb.append("\nA2DP music: ").append(
            if (connected(context)) "connected" else "not detected")
        sb.append("\nHeadset/HFP: ").append(
            if (st.headsetConnected) "connected" else "not detected")
        val sessions = sessionPackages(context)
        sb.append("\nMedia sessions: ").append(
            if (sessions.isEmpty()) "none (grant notification access)"
            else sessions.joinToString(", "))
        val apps = btMusicApps(context)
        sb.append("\nBT music apps on unit: ").append(
            if (apps.isEmpty()) "none found"
            else apps.joinToString(", ") { it.first })
        return sb.toString()
    }
}
