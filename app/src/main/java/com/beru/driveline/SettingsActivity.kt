package com.beru.driveline

import android.app.Activity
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

class SetupActivity : SettingsActivity() {
    override val isSetup get() = true
}
