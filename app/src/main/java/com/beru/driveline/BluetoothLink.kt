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
