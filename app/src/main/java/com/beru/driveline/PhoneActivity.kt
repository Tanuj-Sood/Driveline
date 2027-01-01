package com.beru.driveline

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Phone page: Bluetooth status/device, dialer pad, recent contacts
 *  (permission-guarded), CarPlay / Android Auto launch. Calling goes
 *  through the head unit's Bluetooth HFP stack when firmware supports
 *  it; otherwise we say so plainly instead of failing silently. */
class PhoneActivity : Activity() {
    private var number = ""
    private lateinit var numberView: TextView
    private lateinit var statusView: TextView

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try { Theme.apply(this) } catch (_: Throwable) { }
        try { setContentView(build()) } catch (_: Throwable) { finish() }
        refreshStatus()
    }

    override fun onResume() { super.onResume(); refreshStatus() }

    private fun label(text: String, size: Float, colour: Int,
                      bold: Boolean = false) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(colour)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        includeFontPadding = false
    }

    private fun bigButton(text: String, action: () -> Unit) = Button(this).apply {
        this.text = text; textSize = 20f; setTextColor(Theme.TEXT_PRIMARY)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat()
            setColor(Theme.SURFACE_CONTROL); setStroke(dp(1), Theme.STROKE)
        }
        minHeight = dp(72)
        setOnClickListener { try { action() } catch (_: Throwable) { } }
    }

    private fun build(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Theme.SURFACE)
            setPadding(dp(24), dp(16), dp(24), dp(16))
        }
        // Left: status + projection + contacts
        val left = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1.1f)
        }
        left.addView(label("Phone", 30f, Theme.TEXT_PRIMARY, true))
        statusView = label("", 17f, Theme.TEXT_SECONDARY).apply {
            setPadding(0, dp(8), 0, dp(16))
        }
        left.addView(statusView)
        val proj = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        proj.addView(bigButton("CarPlay") {
            PhoneLink.open(this, PhoneLink.Kind.CARPLAY)
        }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(72), 1f)
            .apply { marginEnd = dp(8) } })
        proj.addView(bigButton("Android Auto") {
            PhoneLink.open(this, PhoneLink.Kind.ANDROID_AUTO)
        }.apply { layoutParams = LinearLayout.LayoutParams(0, dp(72), 1f) })
        left.addView(proj)
        left.addView(bigButton("CarPlay / Android Auto setup guide (free)") {
            PhoneLink.showGuide(this, PhoneLink.Kind.ANDROID_AUTO)
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(56)).apply {
            topMargin = dp(10) } })
        left.addView(bigButton("Bluetooth settings") {
            try { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
            catch (_: Throwable) {
                Toast.makeText(this, "Bluetooth settings not available",
                    Toast.LENGTH_SHORT).show()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(10) } })
        left.addView(bigButton("Bluetooth music — play / pause") {
            BluetoothMusic.sendTransport(this,
                BluetoothMusic.Transport.PLAY_PAUSE)
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(10) } })
        left.addView(bigButton("Open Bluetooth music app") {
            when (BluetoothMusic.launchBtMusicOrSettings(this)) {
                "settings" -> Toast.makeText(this,
                    "Bluetooth music screen not found — opened Bluetooth settings",
                    Toast.LENGTH_LONG).show()
                "failed" -> Toast.makeText(this,
                    "Could not open Bluetooth — send diagnosis from Settings",
                    Toast.LENGTH_LONG).show()
            }
        }.apply { layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply { topMargin = dp(10) } })
        if (!BluetoothMusic.hasNotificationAccess(this)) {
            left.addView(bigButton("Enable song names (notification access)") {
                Toast.makeText(this,
                    "Turn on Driveline now-playing, then come back",
                    Toast.LENGTH_LONG).show()
                if (!BluetoothMusic.openNotificationAccess(this))
                    Toast.makeText(this,
                        "Notification access page not found on this unit",
                        Toast.LENGTH_LONG).show()
            }.apply { layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(64)).apply {
                topMargin = dp(10) } })
        }
        left.addView(label("Contacts", 20f, Theme.TEXT_PRIMARY, true).apply {
            setPadding(0, dp(18), 0, dp(8))
        })
        val contactsBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        loadContacts(contactsBox)
        left.addView(ScrollView(this).apply {
            addView(contactsBox)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        root.addView(left)
        // Right: dialer
        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f)
            setPadding(dp(28), 0, 0, 0)
        }
        numberView = label("", 34f, Theme.TEXT_PRIMARY, true).apply {
            gravity = Gravity.CENTER; minHeight = dp(56)
        }
        right.addView(numberView)
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9",
            "+", "0", "⌫")
        keys.chunked(3).forEach { row ->
            val r = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            }
            row.forEach { k ->
                r.addView(bigButton(k) {
                    when (k) {
                        "⌫" -> number = number.dropLast(1)
                        "+" -> if (number.isEmpty()) number = "+"
                        else -> if (number.length < 20) number += k
                    }
                    numberView.text = number
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    }
                })
            }
            right.addView(r)
        }
        right.addView(Button(this).apply {
            text = "Call"; textSize = 22f; setTextColor(Theme.TEXT_PRIMARY)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE; cornerRadius = dp(16).toFloat()
                setColor(0xFF1E7A34.toInt())
            }
            minHeight = dp(76)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(76)).apply {
                topMargin = dp(8)
            }
            setOnClickListener { placeCall() }
        })
        root.addView(right)
        return root
    }

    private fun refreshStatus() {
        if (!::statusView.isInitialized) return
        val s = BluetoothLink.state(this)
        val btMusic = BluetoothMusic.connected(this)
        statusView.text = when {
            !s.adapterOn && !btMusic -> "Bluetooth is off — turn it on in Bluetooth settings " +
                "and pair your phone."
            btMusic || s.a2dpConnected || s.headsetConnected ->
                "Connected" + (BluetoothMusic.deviceName(this)?.let { " · $it" } ?: "") +
                    (if (btMusic || s.a2dpConnected) "\nBluetooth music ready — tap play on home" else "") +
                    (if (s.headsetConnected) "\nHands-free calling ready" else "")
            else -> "Bluetooth on, no phone connected" +
                (s.deviceName?.let { " (paired: $it)" } ?: "") +
                ".\nPair your phone in Bluetooth settings."
        }
    }

    private fun loadContacts(box: LinearLayout) {
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) !=
            PackageManager.PERMISSION_GRANTED) {
            box.addView(bigButton("Allow contacts") {
                try { requestPermissions(
                    arrayOf(Manifest.permission.READ_CONTACTS), 61) }
                catch (_: Throwable) { }
            })
            return
        }
        Thread {
            val rows = mutableListOf<Pair<String, String>>()
            try {
                contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Phone.NUMBER),
                    null, null,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " ASC"
                )?.use { c ->
                    while (c.moveToNext() && rows.size < 60) {
                        val n = c.getString(0) ?: continue
                        val num = c.getString(1) ?: continue
                        if (rows.none { it.second == num }) rows.add(n to num)
                    }
                }
            } catch (_: Throwable) { }
            runOnUiThread {
                if (rows.isEmpty()) {
                    box.addView(label("No contacts found on this unit.",
                        16f, Theme.TEXT_SECONDARY))
                } else rows.forEach { (name, num) ->
                    box.addView(bigButton("$name  ·  $num") {
                        number = num; numberView.text = num
                    }.apply {
                        textSize = 16f
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(60)).apply {
                            bottomMargin = dp(6)
                        }
                    })
                }
            }
        }.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int,
                                            permissions: Array<out String>,
                                            grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 61 || requestCode == 62) {
            try { setContentView(build()); refreshStatus() } catch (_: Throwable) { }
            if (requestCode == 62 &&
                grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED)
                placeCall()
        }
    }

    private fun placeCall() {
        if (number.isBlank()) {
            Toast.makeText(this, "Enter a number first", Toast.LENGTH_SHORT).show()
            return
        }
        if (checkSelfPermission(Manifest.permission.CALL_PHONE) !=
            PackageManager.PERMISSION_GRANTED) {
            try { requestPermissions(arrayOf(Manifest.permission.CALL_PHONE), 62) }
            catch (_: Throwable) { }
            return
        }
        val uri = Uri.parse("tel:" + Uri.encode(number))
        // ACTION_CALL goes through the unit's telephony/HFP stack when the
        // firmware exposes one; fall back to the dialer UI, then explain.
        try {
            startActivity(Intent(Intent.ACTION_CALL, uri))
            return
        } catch (_: Throwable) { }
        try {
            startActivity(Intent(Intent.ACTION_DIAL, uri))
            return
        } catch (_: Throwable) { }
        Toast.makeText(this,
            "Calling isn't supported by this head unit's firmware — " +
                "use CarPlay/Android Auto or the unit's own phone app.",
            Toast.LENGTH_LONG).show()
    }
}
