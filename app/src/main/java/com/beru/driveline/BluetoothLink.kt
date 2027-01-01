package com.beru.driveline

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent

/** Bluetooth phone/music state for the head unit. Everything guarded:
 *  many units expose BT through vendor firmware with partial APIs, and some
 *  run Bluetooth on a separate module the Android stack cannot see at all —
 *  then the vendor Bluetooth app is the only bridge, so detection and
 *  control must work through it too. */
object BluetoothLink {
    data class State(
        val adapterOn: Boolean,
        val a2dpConnected: Boolean,
        val headsetConnected: Boolean,
        val deviceName: String?
    )

    fun adapter(context: Context): BluetoothAdapter? = try {
        (context.getSystemService(Context.BLUETOOTH_SERVICE)
            as? BluetoothManager)?.adapter
    } catch (_: Throwable) { null }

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
            val adapter = adapter(context)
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
                    // Prefer a device a profile says is connected over the
                    // first bonded entry, which may be a different phone.
                    name = BluetoothMusic.connectedDeviceNames(context).firstOrNull()
                        ?: adapter.bondedDevices?.firstOrNull()?.name
                } catch (_: Throwable) { }
            }
        } catch (_: Throwable) { }
        return State(on, a2dp, hfp, name)
    }
}

/**
 * Bluetooth music that works across head-unit firmwares.
 *
 * Tester evidence (v0.4.3/v0.5.0): the phone WAS connected — the unit's own
 * "Bluetooth_Music" app showed A2DP + AVRCP connected with track metadata —
 * but Driveline showed nothing and play did nothing. Causes fixed here:
 *  1. Vendor-app detection missed labels with underscores ("Bluetooth_Music"
 *     never matched "bluetooth music") and only scanned launcher apps.
 *  2. Profile proxies were queried once at service-connect; a phone that
 *     connected later was never seen. Proxies are now kept and re-queried,
 *     plus an ACL/profile broadcast receiver tracks connect/disconnect.
 *  3. Media keys were dispatched untargeted; vendor AVRCP apps usually
 *     expose no media session, so keys went nowhere. Keys now go through
 *     every route: media-session transport, AudioManager dispatch, and
 *     explicit ACTION_MEDIA_BUTTON broadcasts to each vendor BT package.
 *  4. Notification access (needed for session metadata) was never offered
 *     from the music UI; [openNotificationAccess] is the one-tap guide.
 */
object BluetoothMusic {
    // Hidden BluetoothProfile ids (AVRCP controller / target) — reflection
    // only, every use guarded; absent on many firmwares.
    private const val PROFILE_AVRCP_CONTROLLER = 12
    private const val PROFILE_AVRCP_TARGET = 11

    @Volatile private var proxies = mutableMapOf<Int, BluetoothProfile>()
    @Volatile private var receiverRegistered = false
    @Volatile private var sessionListenerRegistered = false
    @Volatile private var aclConnected = false
    @Volatile private var aclDeviceName: String? = null
    @Volatile var lastKeyLog: String = "no media key sent yet"
        private set
    @Volatile var lastLaunchLog: String = "no launch attempted yet"
        private set
    @Volatile private var appContext: Context? = null
    @Volatile private var autoOpenedFor: String? = null
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** Known vendor Bluetooth packages on head units (8227L/Jancar,
     *  AutoChips, FYT/SYU, TS, MTK…). These often have no launcher entry
     *  and a non-English label, so label matching alone misses them —
     *  tester unit (alps 8227L_demo) reported "none found" while its
     *  Bluetooth_Music screen worked. Checked explicitly, first. */
    val knownVendorPackages = listOf(
        "com.jancar.bluetooth", "com.autochips.bluetooth",
        "com.syu.bluetooth", "com.ts.bluetooth", "com.nwd.bluetooth",
        "com.junsun.bluetooth", "com.hiword.bluetooth",
        "com.wits.bluetooth", "com.dofun.bluetooth",
        "com.mediatek.bluetooth", "com.yc.bluetooth",
        "com.xdja.bluetooth", "com.roadrover.bluetooth",
        "com.caska.bluetooth", "com.eonon.bluetooth"
    )
    /** Music activity class names vendor stacks use, tried in order. */
    private val knownMusicActivities = listOf(
        "BTMusicActivity", "BluetoothMusicActivity", "MusicActivity",
        "A2dpActivity", "BluetoothActivity", "MainActivity"
    )

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            try {
                val dev: BluetoothDevice? =
                    intent?.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                when (intent?.action) {
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        aclConnected = true
                        aclDeviceName = try { dev?.name } catch (_: Throwable) { null }
                        DiagLog.log("bt", "ACL connected: $aclDeviceName")
                    }
                    BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                        aclConnected = false; aclDeviceName = null
                        autoOpenedFor = null
                        DiagLog.log("bt", "ACL disconnected")
                    }
                    // A2DP / headset profile state broadcasts (string actions
                    // so no hidden constants are needed).
                    "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED",
                    "android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED" -> {
                        val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        if (st == BluetoothProfile.STATE_CONNECTED) {
                            aclConnected = true
                            aclDeviceName = try { dev?.name } catch (_: Throwable) { aclDeviceName }
                            DiagLog.log("bt", "profile connected: ${intent.action} $aclDeviceName")
                            if (intent.action?.contains("a2dp") == true)
                                maybeAutoOpen()
                        } else if (st == BluetoothProfile.STATE_DISCONNECTED) {
                            aclConnected = false; autoOpenedFor = null
                        }
                    }
                }
            } catch (_: Throwable) { }
        }
    }

    /** Start proxies + receiver. Safe to call repeatedly; re-arms after the
     *  adapter was off (old code latched "started" forever). */
    /** Vendor AVRCP apps only start the music service once their screen
     *  opens, so on A2DP connect open it (once per connection, setting
     *  in Settings, default on) and press play shortly after. */
    private fun maybeAutoOpen() {
        val ctx = appContext ?: return
        try {
            if (!Prefs.btAutoOpen(ctx)) return
            val who = aclDeviceName ?: "phone"
            if (autoOpenedFor == who) return
            autoOpenedFor = who
            mainHandler.postDelayed({
                val ok = launchBtMusicApp(ctx)
                DiagLog.log("bt", "auto-open on A2DP connect: $ok ($lastLaunchLog)")
                if (ok) mainHandler.postDelayed({
                    sendTransport(ctx, Transport.PLAY)
                }, 1500)
            }, 800)
        } catch (e: Throwable) { DiagLog.log("bt", "auto-open failed: $e") }
    }

    fun refresh(context: Context) {
        val app = context.applicationContext
        appContext = app
        DiagLog.init(app)
        try {
            if (!receiverRegistered) {
                val f = IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                    addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
                    addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
                    addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
                }
                app.registerReceiver(receiver, f)
                receiverRegistered = true
            }
        } catch (_: Throwable) { }
        try {
            val adapter = BluetoothLink.adapter(app) ?: return
            if (!adapter.isEnabled) { proxies.clear(); return }
            val listener = object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                    proxies[profile] = proxy
                }
                override fun onServiceDisconnected(profile: Int) {
                    proxies.remove(profile)
                }
            }
            // Log media sessions as they appear (vendor A2DP service
            // registers one only once its screen/service starts).
            try {
                if (!sessionListenerRegistered && hasNotificationAccess(app)) {
                    sessionListenerRegistered = true
                    val msm = app.getSystemService(Context.MEDIA_SESSION_SERVICE)
                        as MediaSessionManager
                    msm.addOnActiveSessionsChangedListener({ controllers ->
                        DiagLog.log("bt", "media sessions now: " +
                            (controllers?.joinToString(", ") { it.packageName }
                                ?: "none"))
                    }, ComponentName(app, MediaAccessService::class.java),
                        android.os.Handler(android.os.Looper.getMainLooper()))
                }
            } catch (_: Throwable) { }
            for (p in listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET,
                PROFILE_AVRCP_CONTROLLER, PROFILE_AVRCP_TARGET)) {
                if (!proxies.containsKey(p)) {
                    try { adapter.getProfileProxy(app, listener, p) }
                    catch (_: Throwable) { }
                }
            }
        } catch (_: Throwable) { }
    }

    /** Live re-query of every proxy we hold — this is what sees a phone that
     *  connected after Driveline started. */
    fun connectedDeviceNames(context: Context): List<String> {
        refresh(context)
        val out = linkedSetOf<String>()
        for ((_, proxy) in proxies.toMap()) {
            try {
                proxy.connectedDevices.forEach { d ->
                    try { d.name?.let { out.add(it) } } catch (_: Throwable) { }
                }
            } catch (_: Throwable) { }
        }
        aclDeviceName?.let { out.add(it) }
        return out.toList()
    }

    private fun proxyHasConnected(profile: Int): Boolean = try {
        proxies[profile]?.connectedDevices?.isNotEmpty() == true
    } catch (_: Throwable) { false }

    /** True if any signal says a phone is connected for music. */
    fun connected(context: Context): Boolean {
        refresh(context)
        if (aclConnected) return true
        if (proxyHasConnected(BluetoothProfile.A2DP) ||
            proxyHasConnected(PROFILE_AVRCP_CONTROLLER) ||
            proxyHasConnected(BluetoothProfile.HEADSET)) return true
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
        connectedDeviceNames(context).firstOrNull()
            ?: BluetoothLink.state(context).deviceName

    // ---- notification access / media sessions ----

    fun hasNotificationAccess(context: Context): Boolean = try {
        val enabled = Settings.Secure.getString(context.contentResolver,
            "enabled_notification_listeners") ?: ""
        enabled.split(":").any {
            ComponentName.unflattenFromString(it)?.packageName == context.packageName
        }
    } catch (_: Throwable) { false }

    /** One-tap guide: opens the system list where the tester turns on
     *  "Driveline now-playing". Returns false if the unit has no such page. */
    fun openNotificationAccess(context: Context): Boolean {
        val intents = listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
        )
        for (i in intents) {
            try {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(i); return true
            } catch (_: Throwable) { }
        }
        return false
    }

    /** Active media sessions, best first (playing, then any with metadata).
     *  Empty without notification access — callers must say so, not guess. */
    fun controllers(context: Context): List<MediaController> {
        if (!hasNotificationAccess(context)) return emptyList()
        return try {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE)
                as MediaSessionManager
            val all = msm.getActiveSessions(
                ComponentName(context, MediaAccessService::class.java))
                .filter { it.packageName != context.packageName }
            all.sortedWith(compareByDescending<MediaController> {
                it.playbackState?.state == PlaybackState.STATE_PLAYING
            }.thenByDescending { it.metadata != null })
        } catch (_: Throwable) { emptyList() }
    }

    fun sessionPackages(context: Context): List<String> =
        controllers(context).map { it.packageName }

    // ---- vendor Bluetooth-music apps, across firmwares ----

    private fun norm(s: String): String =
        s.lowercase().replace(Regex("[^a-z0-9]"), "")

    /** Label/package patterns seen on head units (normalised: no spaces,
     *  underscores or dashes, so "Bluetooth_Music" matches). */
    private val btKeys = listOf(
        "bluetoothmusic", "btmusic", "bluetoothaudio", "btaudio", "a2dp",
        "avrcp", "bluetoothphone", "btphone", "bluetoothcall", "btcall",
        "carkit", "handsfree", "hfp"
    )
    /** Packages that are Bluetooth plumbing, never the music UI. */
    private val btExclude = listOf(
        "com.android.bluetooth", "com.google.android.bluetooth",
        "android.bluetooth", "com.android.settings"
    )

    /** Every installed app that looks like a vendor Bluetooth music/phone
     *  app — launcher apps first, then the rest of the package list. */
    fun installedKnownVendors(context: Context): List<String> =
        knownVendorPackages.filter { pkg ->
            try { context.packageManager.getPackageInfo(pkg, 0); true }
            catch (_: Throwable) { false }
        }

    fun btMusicApps(context: Context): List<Pair<String, String>> {
        val out = linkedMapOf<String, String>() // pkg -> label
        try {
            val pm = context.packageManager
            // Known vendor stacks first — explicit, no label guessing.
            for (pkg in installedKnownVendors(context)) {
                val label = try {
                    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
                } catch (_: Throwable) { "Bluetooth music" }
                out[pkg] = label.ifBlank { "Bluetooth music" }
            }
            fun consider(label: String, pkg: String) {
                if (pkg == context.packageName) return
                if (btExclude.any { pkg == it || pkg.startsWith("$it.") }) return
                val nl = norm(label); val np = norm(pkg)
                if (btKeys.any { nl.contains(it) || np.contains(it) } ||
                    (nl.contains("bluetooth") && !nl.contains("settings"))) {
                    out.putIfAbsent(pkg, label)
                }
            }
            val launcher = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
            for (ri in pm.queryIntentActivities(launcher, 0)) {
                consider(ri.loadLabel(pm).toString(), ri.activityInfo.packageName)
            }
            // Non-launcher vendor activities (some firmwares hide the BT app
            // from the launcher and open it from their own home screen).
            for (app in pm.getInstalledApplications(0)) {
                val label = try { pm.getApplicationLabel(app).toString() }
                    catch (_: Throwable) { app.packageName }
                consider(label, app.packageName)
            }
        } catch (_: Throwable) { }
        // Launchable first — those are the ones we can actually open.
        return out.entries
            .sortedByDescending {
                context.packageManager.getLaunchIntentForPackage(it.key) != null
            }
            .map { it.value to it.key }
    }

    fun launchBtMusicApp(context: Context): Boolean {
        val pm = context.packageManager
        val attempts = mutableListOf<String>()
        fun tryStart(i: Intent, what: String): Boolean = try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(i)
            attempts.add("$what OK"); true
        } catch (e: Throwable) {
            attempts.add("$what: ${e.javaClass.simpleName}"); false
        }
        // 1) Known vendor packages: explicit music activity components.
        for (pkg in installedKnownVendors(context)) {
            val activities = try {
                pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                    .activities?.map { it.name } ?: emptyList()
            } catch (_: Throwable) { emptyList() }
            val ordered = activities.sortedByDescending { name ->
                val n = name.lowercase()
                when { "btmusic" in n -> 4; "music" in n -> 3
                    "a2dp" in n -> 2; "bluetooth" in n -> 1; else -> 0 }
            }
            for (act in ordered) {
                if (tryStart(Intent(Intent.ACTION_MAIN)
                        .setComponent(ComponentName(pkg, act)), "$pkg/$act")) {
                    lastLaunchLog = attempts.joinToString("; ")
                    DiagLog.log("bt", "launch: $lastLaunchLog"); return true
                }
            }
            // Activity list hidden: guess the standard class names.
            if (ordered.isEmpty()) for (cls in knownMusicActivities) {
                for (prefix in listOf(pkg, "$pkg.activity", "$pkg.music",
                    "$pkg.ui")) {
                    if (tryStart(Intent(Intent.ACTION_MAIN).setComponent(
                            ComponentName(pkg, "$prefix.$cls")),
                            "$pkg/$prefix.$cls")) {
                        lastLaunchLog = attempts.joinToString("; ")
                        DiagLog.log("bt", "launch: $lastLaunchLog"); return true
                    }
                }
            }
            pm.getLaunchIntentForPackage(pkg)?.let {
                if (tryStart(it, "$pkg launcher")) {
                    lastLaunchLog = attempts.joinToString("; ")
                    DiagLog.log("bt", "launch: $lastLaunchLog"); return true
                }
            }
        }
        // 2) Anything else that looked like a BT music app.
        for ((_, pkg) in btMusicApps(context)) {
            if (pkg in knownVendorPackages) continue
            pm.getLaunchIntentForPackage(pkg)?.let {
                if (tryStart(it, "$pkg launcher")) {
                    lastLaunchLog = attempts.joinToString("; ")
                    DiagLog.log("bt", "launch: $lastLaunchLog"); return true
                }
            }
            try {
                val info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES)
                val act = info.activities
                    ?.sortedByDescending { it.name.lowercase().contains("music") }
                    ?.firstOrNull { it.exported } ?: continue
                if (tryStart(Intent(Intent.ACTION_MAIN)
                        .setComponent(ComponentName(pkg, act.name)),
                        "$pkg/${act.name}")) {
                    lastLaunchLog = attempts.joinToString("; ")
                    DiagLog.log("bt", "launch: $lastLaunchLog"); return true
                }
            } catch (_: Throwable) { }
        }
        lastLaunchLog = if (attempts.isEmpty())
            "no vendor BT package installed/found"
            else attempts.joinToString("; ")
        DiagLog.log("bt", "launch failed: $lastLaunchLog")
        return false
    }

    fun openBluetoothSettings(context: Context): Boolean {
        for (action in listOf(Settings.ACTION_BLUETOOTH_SETTINGS,
            "android.settings.BLUETOOTH_SETTINGS",
            Settings.ACTION_SETTINGS)) {
            try {
                context.startActivity(Intent(action)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return true
            } catch (_: Throwable) { }
        }
        return false
    }

    /** No dead-end toast: open the vendor music screen, else Bluetooth
     *  settings where the tester can reach it, and say which happened. */
    fun launchBtMusicOrSettings(context: Context): String =
        if (launchBtMusicApp(context)) "opened"
        else if (openBluetoothSettings(context)) "settings"
        else "failed"

    // ---- transport control through every route ----

    enum class Transport { PLAY, PAUSE, PLAY_PAUSE, NEXT, PREVIOUS }

    /**
     * Send a transport command every way a head unit might listen:
     * media-session transport (if a session exists), AudioManager media-key
     * dispatch, and explicit ACTION_MEDIA_BUTTON broadcasts addressed to
     * each vendor BT package (their AVRCP service often only answers its
     * own package). Returns a human log line for diagnostics.
     */
    fun sendTransport(context: Context, action: Transport): String {
        val routes = mutableListOf<String>()
        val code = when (action) {
            Transport.PLAY -> KeyEvent.KEYCODE_MEDIA_PLAY
            Transport.PAUSE -> KeyEvent.KEYCODE_MEDIA_PAUSE
            Transport.PLAY_PAUSE -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            Transport.NEXT -> KeyEvent.KEYCODE_MEDIA_NEXT
            Transport.PREVIOUS -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
        }
        // 1) Media session transport.
        try {
            val c = controllers(context).firstOrNull()
            if (c != null) {
                val tc = c.transportControls
                when (action) {
                    Transport.PLAY -> tc.play()
                    Transport.PAUSE -> tc.pause()
                    Transport.PLAY_PAUSE ->
                        if (c.playbackState?.state == PlaybackState.STATE_PLAYING)
                            tc.pause() else tc.play()
                    Transport.NEXT -> tc.skipToNext()
                    Transport.PREVIOUS -> tc.skipToPrevious()
                }
                routes.add("session:${c.packageName}")
            }
        } catch (_: Throwable) { }
        // 2) AudioManager dispatch (system media-button routing).
        try {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val now = android.os.SystemClock.uptimeMillis()
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0))
            am.dispatchMediaKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0))
            routes.add("audiomanager")
        } catch (_: Throwable) { }
        // 3) Explicit media-button broadcasts to vendor BT packages + the
        //    system Bluetooth package (AVRCP target lives there on stock).
        val targets = (installedKnownVendors(context) +
            btMusicApps(context).map { it.second } +
            listOf("com.android.bluetooth")).distinct()
        for (pkg in targets) {
            try {
                val now = android.os.SystemClock.uptimeMillis()
                for (act in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                    val i = Intent(Intent.ACTION_MEDIA_BUTTON).apply {
                        setPackage(pkg)
                        putExtra(Intent.EXTRA_KEY_EVENT,
                            KeyEvent(now, now, act, code, 0))
                    }
                    context.sendBroadcast(i)
                }
                routes.add("broadcast:$pkg")
            } catch (_: Throwable) { }
        }
        lastKeyLog = "$action via " +
            if (routes.isEmpty()) "no route available" else routes.joinToString(", ")
        DiagLog.log("bt", "media key: $lastKeyLog")
        return lastKeyLog
    }

    // ---- diagnostics + car report ----

    fun diagnostics(context: Context): String {
        refresh(context)
        val st = BluetoothLink.state(context)
        val sb = StringBuilder()
        sb.append("Bluetooth adapter: ").append(
            when {
                st.adapterOn -> "on"
                BluetoothLink.adapter(context) == null ->
                    "not visible to Android (vendor module?)"
                else -> "off"
            })
        sb.append("\nConnected device: ").append(
            connectedDeviceNames(context).joinToString(", ")
                .ifBlank { deviceName(context) ?: "none detected" })
        sb.append("\nA2DP music: ").append(
            if (connected(context)) "connected" else "not detected")
        sb.append("\nHeadset/HFP: ").append(
            if (st.headsetConnected ||
                proxyHasConnected(BluetoothProfile.HEADSET)) "connected"
            else "not detected")
        sb.append("\nAVRCP controller: ").append(
            if (proxyHasConnected(PROFILE_AVRCP_CONTROLLER)) "connected"
            else if (proxies.containsKey(PROFILE_AVRCP_CONTROLLER))
                "available, no device" else "not exposed by firmware")
        sb.append("\nNotification access: ").append(
            if (hasNotificationAccess(context)) "granted"
            else "NOT granted — song names/controls need it")
        val sessions = sessionPackages(context)
        sb.append("\nMedia sessions: ").append(
            if (sessions.isEmpty()) "none" else sessions.joinToString(", "))
        val apps = btMusicApps(context)
        sb.append("\nBT music apps on unit: ").append(
            if (apps.isEmpty()) "none found"
            else apps.joinToString(", ") { "${it.first} (${it.second})" })
        sb.append("\nLast media key: ").append(lastKeyLog)
        sb.append("\nKnown vendor BT packages: ").append(
            installedKnownVendors(context).joinToString(", ")
                .ifBlank { "none of the known list installed" })
        sb.append("\nLast BT app launch: ").append(lastLaunchLog)
        sb.append("\nAuto-open BT music on connect: ").append(
            if (Prefs.btAutoOpen(context)) "on" else "off")
        return sb.toString()
    }

    /** Full car report the tester can send us: BT diagnostics + unit facts. */
    fun carReport(context: Context): String {
        val sb = StringBuilder()
        sb.append("Driveline car report\n")
        try {
            val pi = context.packageManager.getPackageInfo(context.packageName, 0)
            sb.append("App: ").append(pi.versionName)
                .append(" (").append(pi.versionCode).append(")\n")
        } catch (_: Throwable) { }
        sb.append("Unit: ").append(Build.MANUFACTURER).append(' ')
            .append(Build.MODEL).append("\nAndroid: ")
            .append(Build.VERSION.RELEASE).append(" (API ")
            .append(Build.VERSION.SDK_INT).append(")\n")
        sb.append(diagnostics(context))
        sb.append("\nUpdate check: ").append(UpdateCheck.lastStatus)
        sb.append("\n\nRecent Driveline log (no location/contacts):\n")
            .append(DiagLog.dump())
        return sb.toString()
    }

    /** Save the report as a text file in app storage; returns its path. */
    fun saveCarReport(context: Context): String? = try {
        val dir = java.io.File(context.getExternalFilesDir(null), "reports")
        dir.mkdirs()
        val f = java.io.File(dir, "driveline-car-report.txt")
        f.writeText(carReport(context))
        f.absolutePath
    } catch (_: Throwable) { null }
}
