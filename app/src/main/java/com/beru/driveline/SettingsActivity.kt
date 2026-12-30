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
                    if (colour == selectedAccent)
                        setStroke((4 * density).toInt(), 0xFFF2F5F9.toInt())
                }
                setOnClickListener {
                    selectedAccent = colour
                    for (i in 0 until row.childCount) {
                        val bg = row.getChildAt(i).background as GradientDrawable
                        bg.setStroke(
                            if (Prefs.ACCENTS[i] == colour) (4 * density).toInt() else 0,
                            0xFFF2F5F9.toInt())
                    }
                }
            }
            row.addView(swatch)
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
