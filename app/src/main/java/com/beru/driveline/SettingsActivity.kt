package com.beru.driveline

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.Toast

open class SettingsActivity : Activity() {
    private var selectedAccent = Prefs.ACCENTS[0]
    protected open val isSetup get() = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Theme.apply(this)
        setContentView(R.layout.activity_settings)
        selectedAccent = Prefs.accent(this)
        val nameInput = findViewById<EditText>(R.id.nameInput)
        nameInput.setText(Prefs.name(this))
        val greetingInput = findViewById<EditText>(R.id.greetingInput)
        greetingInput.setText(Prefs.greeting(this))
        val logoInput = findViewById<EditText>(R.id.logoInput)
        logoInput.setText(Prefs.logoText(this))
        val cityInput = findViewById<EditText>(R.id.cityInput)
        cityInput.setText(Prefs.city(this))
        val chime = findViewById<Switch>(R.id.chimeSwitch)
        chime.isChecked = Prefs.chime(this)
        val voice = findViewById<Switch>(R.id.voiceSwitch)
        voice.isChecked = Prefs.voice(this)
        val clock12 = findViewById<Switch>(R.id.clockSwitch)
        clock12.isChecked = Prefs.clock12(this)
        val carModelButton = findViewById<Button>(R.id.carModelButton)
        carModelButton.text = "Car: " + CarLibrary.byId(Prefs.carModelId(this)).label
        carModelButton.setOnClickListener {
            startActivity(Intent(this, CarPickerActivity::class.java))
        }

        val row = findViewById<LinearLayout>(R.id.accentRow)
        val density = resources.displayMetrics.density
        Prefs.ACCENTS.forEach { colour ->
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (56 * density).toInt(), (56 * density).toInt()
                ).apply { marginEnd = (16 * density).toInt() }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colour)
                    setStroke((if (colour == selectedAccent) 4 else 1)
                        .let { (it * density).toInt() },
                        if (colour == selectedAccent) Theme.TEXT_PRIMARY
                        else Theme.STROKE_STRONG)
                }
                setOnClickListener {
                    selectedAccent = colour
                    for (i in 0 until row.childCount) {
                        val bg = row.getChildAt(i).background as GradientDrawable
                        val sel = Prefs.ACCENTS[i] == colour
                        bg.setStroke(((if (sel) 4 else 1) * density).toInt(),
                            if (sel) Theme.TEXT_PRIMARY else Theme.STROKE_STRONG)
                    }
                }
            }
            row.addView(swatch)
        }

        // Car paint palette (incl. black); applies immediately.
        val paintRow = findViewById<LinearLayout>(R.id.paintRow)
        val paintName = findViewById<android.widget.TextView>(R.id.paintName)
        paintName.text = Prefs.paintName(Prefs.paint(this))
        Prefs.PAINTS.forEach { (name, colour) ->
            val swatch = View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    (52 * density).toInt(), (52 * density).toInt()
                ).apply { marginEnd = (12 * density).toInt() }
                contentDescription = name + " paint"
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(colour)
                    val sel = colour == Prefs.paint(this@SettingsActivity)
                    setStroke(((if (sel) 4 else 1) * density).toInt(),
                        if (sel) Prefs.accent(this@SettingsActivity)
                        else Theme.STROKE_STRONG)
                }
                setOnClickListener {
                    Prefs.savePaint(this@SettingsActivity, colour)
                    paintName.text = name
                    for (i in 0 until paintRow.childCount) {
                        val bg = paintRow.getChildAt(i).background as GradientDrawable
                        val sel = Prefs.PAINTS[i].second == colour
                        bg.setStroke(((if (sel) 4 else 1) * density).toInt(),
                            if (sel) Prefs.accent(this@SettingsActivity)
                            else Theme.STROKE_STRONG)
                    }
                }
            }
            paintRow.addView(swatch)
        }
        findViewById<Button>(R.id.carPlayButton).setOnClickListener {
            PhoneLink.choose(this, PhoneLink.Kind.CARPLAY)
        }
        findViewById<Button>(R.id.androidAutoButton).setOnClickListener {
            PhoneLink.choose(this, PhoneLink.Kind.ANDROID_AUTO)
        }
        findViewById<Button>(R.id.photoButton).setOnClickListener {
            val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                type = "image/*"; addCategory(Intent.CATEGORY_OPENABLE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            }
            try { startActivityForResult(pick, 42) } catch (_: Exception) {
                Toast.makeText(this, "No photo picker on this unit", Toast.LENGTH_LONG).show()
            }
        }
        findViewById<Button>(R.id.clearPhotoButton).setOnClickListener {
            Prefs.saveCarPhoto(this, null)
            Toast.makeText(this, "Car photo removed", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.homeButton).setOnClickListener { requestHome() }
        buildObdAndWidgetsSection()
        val save = findViewById<Button>(R.id.saveButton)
        if (isSetup) save.text = "Finish setup"
        save.setOnClickListener {
            Prefs.saveClock12(this, clock12.isChecked)
            Prefs.save(this, nameInput.text.toString().trim(), selectedAccent,
                chime.isChecked, voice.isChecked, greetingInput.text.toString().trim(),
                logoInput.text.toString().trim(), Prefs.carStyle(this),
                cityInput.text.toString())
            if (isSetup) Prefs.markSetupDone(this)
            finish()
        }
    }

    /** OBD adapter panel + Home widgets (bottom pills) picker. */
    private fun buildObdAndWidgetsSection() {
        try {
            val saveBtn = findViewById<Button>(R.id.saveButton)
            val root = saveBtn.parent as? LinearLayout ?: return
            val density = resources.displayMetrics.density
            fun dp(v: Int) = (v * density).toInt()
            fun heading(t: String) = android.widget.TextView(this).apply {
                text = t; textSize = 20f; setTextColor(Theme.TEXT_PRIMARY)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setPadding(0, dp(28), 0, dp(8)) }
            fun note(t: String) = android.widget.TextView(this).apply {
                text = t; textSize = 15f; setTextColor(Theme.TEXT_SECONDARY) }
            val section = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL }
            section.addView(heading("OBD adapter (ELM327)"))
            val status = note("Status: " + Obd.status)
            section.addView(status)
            val hostInput = EditText(this).apply {
                setText(Prefs.obdHost(this@SettingsActivity)); hint = "Wi-Fi host"
                textSize = 18f; setTextColor(Theme.TEXT_PRIMARY); minHeight = dp(60) }
            val portInput = EditText(this).apply {
                setText(Prefs.obdPort(this@SettingsActivity).toString())
                hint = "Port"; textSize = 18f; setTextColor(Theme.TEXT_PRIMARY)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER; minHeight = dp(60) }
            section.addView(hostInput); section.addView(portInput)
            fun obdButton(text: String, action: () -> Unit) = Button(this).apply {
                this.text = text; minHeight = dp(64)
                setOnClickListener { try { action() } catch (_: Throwable) { }
                    status.text = "Status: " + Obd.status } }
            section.addView(obdButton("Connect Wi-Fi OBD") {
                val host = hostInput.text.toString().trim()
                    .ifBlank { "192.168.0.10" }
                val port = portInput.text.toString().toIntOrNull() ?: 35000
                Prefs.saveObdWifi(this, host, port); Prefs.saveObdMode(this, "wifi")
                Obd.connectWifi(host, port)
                Toast.makeText(this, "Connecting to $host:$port…",
                    Toast.LENGTH_SHORT).show() })
            section.addView(obdButton("Connect Bluetooth OBD") {
                if (android.os.Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT) !=
                    android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(
                        android.Manifest.permission.BLUETOOTH_CONNECT), 81)
                }
                Prefs.saveObdMode(this, "bluetooth")
                Obd.connectBluetooth(this, null)
                Toast.makeText(this, "Connecting Bluetooth OBD…",
                    Toast.LENGTH_SHORT).show() })
            section.addView(obdButton("Disconnect OBD") {
                Prefs.saveObdMode(this, "off"); Obd.disconnect() })
            section.addView(heading("Home widgets (bottom pills)"))
            section.addView(note("Choose up to 4 pills shown under the car."))
            val labels = mapOf("drive" to "Drive time", "date" to "Date",
                "weather" to "Outside weather", "speed" to "Speed (GPS)",
                "rpm" to "RPM (OBD)", "coolant" to "Coolant (OBD)",
                "battery" to "Battery (OBD)", "fuel" to "Fuel (OBD)",
                "gear" to "Gear (estimate)", "doors" to "Doors (if unit reports)")
            val chosen = Prefs.pills(this).toMutableList()
            Prefs.PILL_OPTIONS.forEach { key ->
                section.addView(Switch(this).apply {
                    text = labels[key]; textSize = 18f
                    setTextColor(Theme.TEXT_PRIMARY); minHeight = dp(60)
                    isChecked = key in chosen
                    setOnCheckedChangeListener { _, on ->
                        if (on) { if (chosen.size >= 4) {
                                Toast.makeText(this@SettingsActivity,
                                    "Max 4 pills", Toast.LENGTH_SHORT).show()
                                isChecked = false
                            } else chosen.add(key) }
                        else chosen.remove(key)
                        Prefs.savePills(this@SettingsActivity, chosen) } })
            }

            // ---- Offline maps, saved places, BT diagnostics, date ----
            section.addView(heading("Offline maps"))
            val packStatus = note("")
            fun refreshPack() {
                val mb = OfflineMaps.storageBytes(this) / (1024 * 1024)
                val at = Prefs.mapPackAt(this)
                packStatus.text = if (at > 0)
                    "Pack saved · $mb MB · ${OfflineMaps.tileCount(this)} tiles. " +
                    "Map + GPS work offline; routing/search need internet."
                else "No offline pack yet ($mb MB cached). Connect Wi-Fi/hotspot " +
                    "once and download the area around your car."
            }
            refreshPack(); section.addView(packStatus)
            section.addView(obdButton("Download offline map pack (around car)") {
                val lat = Prefs.lastLat(this).toDouble()
                val lon = Prefs.lastLon(this).toDouble()
                if (lat == 0.0 && lon == 0.0) {
                    Toast.makeText(this, "No GPS position yet — open the map once outdoors",
                        Toast.LENGTH_LONG).show()
                } else {
                    packStatus.text = "Downloading… keep Wi-Fi on"
                    Thread {
                        val msg = OfflineMaps.downloadPack(this, lat, lon) { d, t, b ->
                            runOnUiThread { packStatus.text =
                                "Downloading map pack… $d/$t (${b/(1024*1024)} MB)" }
                        }
                        runOnUiThread { packStatus.text = msg; refreshPack() }
                    }.start()
                }
            })
            section.addView(obdButton("Delete offline map pack") {
                OfflineMaps.clearPack(this); refreshPack() })
            section.addView(heading("Saved places (offline search)"))
            section.addView(note("Save current GPS position as Home or Work. " +
                "Destinations you navigate to are saved automatically."))
            fun saveHere(name: String) {
                val lat = Prefs.lastLat(this).toDouble()
                val lon = Prefs.lastLon(this).toDouble()
                if (lat == 0.0 && lon == 0.0) Toast.makeText(this,
                    "No GPS position yet", Toast.LENGTH_LONG).show()
                else { SavedPlaces.save(this, SavedPlaces.Place(name, lat, lon))
                    Toast.makeText(this, "$name saved", Toast.LENGTH_SHORT).show() }
            }
            section.addView(obdButton("Save here as Home") { saveHere("Home") })
            section.addView(obdButton("Save here as Work") { saveHere("Work") })
            section.addView(heading("Bluetooth diagnostics"))
            val btDiag = note(BluetoothMusic.diagnostics(this))
            section.addView(btDiag)
            section.addView(obdButton("Refresh Bluetooth diagnostics") {
                BluetoothMusic.refresh(this); btDiag.text =
                    BluetoothMusic.diagnostics(this) })
            section.addView(obdButton("Open Bluetooth music app") {
                when (BluetoothMusic.launchBtMusicOrSettings(this)) {
                    "settings" -> Toast.makeText(this,
                        "Bluetooth music screen not found — opened " +
                        "Bluetooth settings instead", Toast.LENGTH_LONG).show()
                    "failed" -> Toast.makeText(this,
                        "Could not open Bluetooth on this unit — " +
                        "send diagnosis below", Toast.LENGTH_LONG).show()
                } })
            section.addView(Switch(this).apply {
                text = "Auto-open Bluetooth music when phone connects"
                textSize = 18f; setTextColor(Theme.TEXT_PRIMARY)
                minHeight = dp(60); isChecked = Prefs.btAutoOpen(this@SettingsActivity)
                setOnCheckedChangeListener { _, on ->
                    Prefs.saveBtAutoOpen(this@SettingsActivity, on) } })
            section.addView(note("Vendor Bluetooth music only starts once " +
                "its screen opens, so Driveline opens it for you when " +
                "your phone connects, then presses play."))
            section.addView(heading("Send diagnosis to developer"))
            section.addView(note("Something not working? Send us the " +
                "diagnosis — unit, Bluetooth and update facts plus recent " +
                "Driveline log. No location, no contacts."))
            // Two clear options side by side.
            val diagRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL }
            fun diagButton(label: String, action: () -> Unit): Button =
                Button(this).apply {
                    text = label; textSize = 17f; minHeight = dp(84)
                    setTextColor(Theme.TEXT_PRIMARY)
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { marginEnd = dp(8) }
                    setOnClickListener { action() } }
            diagRow.addView(diagButton(
                "1 · Send to developer on GitHub") {
                if (!Diagnosis.sendToGitHub(this)) Toast.makeText(this,
                    "No browser found — use option 2 (manual fallback)",
                    Toast.LENGTH_LONG).show()
                else Toast.makeText(this,
                    "Report filled in — just tap Submit in the browser",
                    Toast.LENGTH_LONG).show() })
            diagRow.addView(diagButton(
                "2 · Save report file (manual fallback)") {
                val path = Diagnosis.saveFile(this)
                Toast.makeText(this,
                    if (path != null)
                        "Saved: $path — send this file to the developer"
                    else "Could not save report on this unit",
                    Toast.LENGTH_LONG).show() })
            section.addView(diagRow)
            section.addView(note("Option 1 opens GitHub with the report " +
                "already filled in — one tap on Submit sends it. If that " +
                "fails (no internet/browser), option 2 saves the same " +
                "report as a text file you can send manually."))
            section.addView(obdButton("Copy diagnosis (secondary)") {
                Toast.makeText(this,
                    if (Diagnosis.copy(this)) "Diagnosis copied — paste it to us"
                    else "Copy failed on this unit", Toast.LENGTH_LONG).show() })
            section.addView(obdButton("Share diagnosis (secondary)") {
                if (!Diagnosis.share(this)) Toast.makeText(this,
                    "No app to share with on this unit",
                    Toast.LENGTH_LONG).show() })
            section.addView(heading("Date & time"))
            section.addView(note(
                if (TimeFix.usingGpsTime)
                    "Unit date was wrong — showing GPS-corrected date/time. " +
                    "Set the correct date in Android Settings when you can."
                else "System date looks correct. If it is ever wrong, " +
                    "Driveline corrects the display from GPS time."))
            section.addView(obdButton("Open Android date settings") {
                try { startActivity(Intent(Settings.ACTION_DATE_SETTINGS)) }
                catch (_: Throwable) { Toast.makeText(this,
                    "Date settings unavailable", Toast.LENGTH_SHORT).show() } })


            // ---- v0.5.0: themes, alerts, vehicle, country, GPS, update ----
            section.addView(heading("Theme (Classic dark is default)"))
            val themeNote = note("Current: " + Prefs.themeName(this))
            section.addView(themeNote)
            Theme.PALETTES.forEach { pal ->
                section.addView(obdButton("Theme: " + pal.name) {
                    Prefs.saveTheme(this, pal.name); Theme.apply(this)
                    themeNote.text = "Current: " + pal.name +
                        " (applies fully on home)" })
            }
            section.addView(heading("Speed alerts"))
            fun toggle(label: String, get: () -> Boolean,
                       set: (Boolean) -> Unit) {
                section.addView(Switch(this).apply {
                    text = label; textSize = 18f
                    setTextColor(Theme.TEXT_PRIMARY); minHeight = dp(60)
                    isChecked = get()
                    setOnCheckedChangeListener { _, on -> set(on) } })
            }
            toggle("Over-speed alert (chime + banner)",
                { Prefs.overspeedOn(this) }, { Prefs.saveOverspeedOn(this, it) })
            toggle("Speed-camera alert (OpenStreetMap data, when online)",
                { Prefs.cameraAlerts(this) }, { Prefs.saveCameraAlerts(this, it) })
            val limitInput = EditText(this).apply {
                setText(Prefs.speedLimit(this@SettingsActivity)
                    .let { if (it > 0) it.toString() else "" })
                hint = "Your speed limit km/h (blank = road limit / 80)"
                textSize = 18f; setTextColor(Theme.TEXT_PRIMARY)
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                minHeight = dp(60) }
            section.addView(limitInput)
            section.addView(obdButton("Save speed limit") {
                val v = limitInput.text.toString().toIntOrNull() ?: 0
                Prefs.saveSpeedLimit(this, v.coerceIn(0, 200))
                Toast.makeText(this, if (v > 0) "Limit $v km/h"
                    else "Using road limit where known, else 80",
                    Toast.LENGTH_SHORT).show() })
            toggle("Headlight reminder after dark (at 10 km/h)",
                { Prefs.headlightReminder(this) },
                { Prefs.saveHeadlightReminder(this, it) })
            toggle("Door-open beep (only if unit reports doors)",
                { Prefs.doorBeep(this) }, { Prefs.saveDoorBeep(this, it) })
            section.addView(heading("Vehicle status"))
            val vehNote = note(VehicleStatus.summary(0f) +
                "\nFuel needs OBD. Gear is an estimate from speed. " +
                "Doors show only if this unit's CAN box reports them.")
            section.addView(vehNote)
            section.addView(obdButton("Learn door signal (open/close a door now)") {
                vehNote.text = "Listening… open and close a door. " +
                    "Last signal seen: " +
                    (VehicleStatus.lastBroadcastAction ?: "none yet") +
                    "\n" + VehicleStatus.summary(0f)
                android.os.Handler(android.os.Looper.getMainLooper())
                    .postDelayed({
                        val sig = VehicleStatus.lastBroadcastAction
                        if (sig != null) Prefs.saveDoorSignal(this, sig)
                        vehNote.text = VehicleStatus.summary(0f) +
                            "\nLast signal: " + (sig ?: "none — this unit " +
                            "may not report doors; status stays unknown.") +
                            "\nLearned: " + (Prefs.doorSignal(this) ?: "—")
                    }, 8000)
            })
            section.addView(heading("Offline country map (one at a time)"))
            val countryNote = note("Installed: " +
                (Prefs.countryPack(this) ?: "none") +
                ". Zooms 7–12 for the whole country; street detail from " +
                "the around-car pack. Switching replaces the country.")
            section.addView(countryNote)
            OfflineMaps.COUNTRIES.forEach { country ->
                val est = OfflineMaps.countryEstimateMb(country)
                section.addView(obdButton(
                    "Download ${country.name} (~$est MB)") {
                    android.app.AlertDialog.Builder(this)
                        .setTitle("Download ${country.name} map?")
                        .setMessage("About $est MB on Wi-Fi/hotspot. " +
                            "One country at a time — this replaces " +
                            (Prefs.countryPack(this) ?: "any current pack") +
                            ". Offline search/routing use saved places only.")
                        .setPositiveButton("Download") { _, _ ->
                            countryNote.text = "Downloading ${country.name}…"
                            Thread {
                                val msg = OfflineMaps.downloadCountry(
                                    this, country) { d, t, b ->
                                    runOnUiThread { countryNote.text =
                                        "Downloading ${country.name}… $d/$t " +
                                        "(${b / (1024 * 1024)} MB)" } }
                                runOnUiThread { countryNote.text = msg }
                            }.start() }
                        .setNegativeButton("Cancel", null).show()
                })
            }
            section.addView(obdButton("Delete country map") {
                OfflineMaps.clearCountry(this)
                countryNote.text = "Installed: none" })
            section.addView(heading("About Driveline"))
            section.addView(note("Driveline " + UpdateCheck.current(this) +
                " — free and open-source software under the GNU General " +
                "Public License v3.0 (GPL-3.0). No payment, no " +
                "subscription, made for the community.\n" +
                "Source: github.com/Tanuj-Sood/Driveline\n" +
                "Apple CarPlay / Android Auto run through companion " +
                "receiver apps — see Phone page setup guide."))
            section.addView(obdButton("CarPlay / Android Auto setup guide") {
                PhoneLink.showGuide(this, PhoneLink.Kind.ANDROID_AUTO) })
            section.addView(heading("GPS & updates"))
            section.addView(obdButton("GPS diagnostics") {
                startActivity(Intent(this, GpsDiagActivity::class.java)) })
            section.addView(obdButton("Display & themes") {
                startActivity(Intent(this, DisplayActivity::class.java)) })
            toggle("Check for updates on Wi-Fi at startup",
                { Prefs.updateAuto(this) }, { Prefs.saveUpdateAuto(this, it) })
            section.addView(obdButton(
                "Check for updates (current " + UpdateCheck.current(this) + ")") {
                UpdateCheck.check(this, silentIfCurrent = false) })
            section.addView(note("Clock source: " + TimeFix.source +
                ". Wrong date with no GPS/internet? Set it once below " +
                "and Driveline remembers the correction."))
            section.addView(obdButton("My date is wrong — fix it now") {
                val cal = java.util.Calendar.getInstance()
                android.app.DatePickerDialog(this, { _, y, m, d ->
                    val target = java.util.Calendar.getInstance().apply {
                        set(y, m, d) }
                    Prefs.saveManualTimeOffset(this,
                        target.timeInMillis - System.currentTimeMillis())
                    TimeFix.init(this)
                    Toast.makeText(this,
                        "Date correction saved — reopen home",
                        Toast.LENGTH_LONG).show()
                }, cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    cal.get(java.util.Calendar.DAY_OF_MONTH)).show()
            })

            root.addView(section, root.indexOfChild(saveBtn))
        } catch (_: Throwable) { }
    }

    override fun onResume() {
        super.onResume()
        findViewById<Button>(R.id.carModelButton)?.text =
            "Car: " + CarLibrary.byId(Prefs.carModelId(this)).label
    }

    private fun requestHome() {
        // Android 10+ role request; older units: open Home settings / chooser.
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                val rm = getSystemService(android.app.role.RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME) &&
                    !rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) {
                    startActivityForResult(
                        rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 43)
                    return
                }
            }
            startActivity(Intent(Settings.ACTION_HOME_SETTINGS))
        } catch (_: Exception) {
            try {
                startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
            } catch (_: Exception) {
                Toast.makeText(this,
                    "Press the Home button and choose Driveline", Toast.LENGTH_LONG).show()
            }
        }
    }

    @Deprecated("activity result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 42 && resultCode == RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) { /* some units do not persist */ }
            Prefs.saveCarPhoto(this, uri.toString())
            Toast.makeText(this, "Car photo set", Toast.LENGTH_SHORT).show()
        }
    }
}
