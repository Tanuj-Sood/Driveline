package com.beru.driveline

import android.app.Activity
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView
import java.util.Locale

/**
 * Inbuilt music library: searchable song list on top, player bar pinned to
 * the bottom. Playback itself lives in [MusicPlayer] + [MusicService], so
 * leaving this screen does not stop the music.
 *
 * Dark theme: black background, #16181D cards, white text, grey secondary
 * text, red play button. Classic Views, built in code like the rest of
 * the app so it adapts to head-unit resolutions.
 */
class MusicActivity : Activity() {

    companion object {
        private const val REQUEST_PERMISSION = 4202
        private const val BG = Color.BLACK
        private const val CARD = 0xFF16181D.toInt()
        private const val STROKE = 0xFF262A33.toInt()
        private const val TEXT = Color.WHITE
        private const val SECONDARY = 0xFF9AA0A6.toInt()
        private const val RED = 0xFFE53935.toInt()
    }

    private val handler = Handler(Looper.getMainLooper())

    private lateinit var shuffleButton: Button
    private lateinit var repeatButton: Button
    private lateinit var searchField: EditText
    private lateinit var listView: ListView
    private lateinit var emptyBox: LinearLayout
    private lateinit var emptyText: TextView
    private lateinit var grantButton: Button
    private lateinit var btStatus: TextView
    private lateinit var btAccessButton: Button
    private lateinit var barTitle: TextView
    private lateinit var barArtist: TextView
    private lateinit var playButton: ImageButton
    private lateinit var seekBar: SeekBar
    private lateinit var elapsedText: TextView
    private lateinit var totalText: TextView

    private var displayedIndices: List<Int> = emptyList()
    private var scanning = false
    private var permissionDenied = false
    private var scrubbing = false

    private val playerListener: () -> Unit = {
        runOnUiThread { refreshPlayerBar() }
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (!scrubbing) updateSeekUi()
            handler.postDelayed(this, 500)
        }
    }

    private val adapter = object : BaseAdapter() {
        override fun getCount(): Int = displayedIndices.size
        override fun getItem(position: Int): Any? =
            MusicPlayer.songs.getOrNull(displayedIndices[position])
        override fun getItemId(position: Int): Long =
            MusicPlayer.songs.getOrNull(displayedIndices[position])?.id ?: position.toLong()
        override fun hasStableIds(): Boolean = true

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: RowHolder
            val row: LinearLayout
            if (convertView is LinearLayout && convertView.tag is RowHolder) {
                row = convertView
                holder = convertView.tag as RowHolder
            } else {
                holder = RowHolder(
                    indicator = TextView(this@MusicActivity),
                    title = TextView(this@MusicActivity),
                    subtitle = TextView(this@MusicActivity),
                    duration = TextView(this@MusicActivity)
                )
                row = buildRow(holder)
                row.tag = holder
            }
            val songIndex = displayedIndices[position]
            val song = MusicPlayer.songs.getOrNull(songIndex)
            val isCurrent = songIndex == MusicPlayer.currentIndex && song != null
            holder.title.text = song?.title ?: ""
            holder.title.setTextColor(if (isCurrent) RED else TEXT)
            holder.subtitle.text = if (song == null) "" else
                song.artist + "  •  " + song.album
            holder.duration.text = if (song == null) "" else formatTime(song.durationMs)
            holder.indicator.text = if (isCurrent) "▶" else ""
            row.background = roundedCard(if (isCurrent) RED else STROKE)
            return row
        }
    }

    private class RowHolder(
        val indicator: TextView,
        val title: TextView,
        val subtitle: TextView,
        val duration: TextView
    )

    // ------------------------------------------------------------------
    // Lifecycle
    // ------------------------------------------------------------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        Theme.apply(this)
        window.setSoftInputMode(
            android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        setContentView(buildLayout())
        // No auto-keyboard: search only focuses when tapped.
        try { window.decorView.requestFocus() } catch (_: Throwable) { }
        MusicPlayer.addListener(playerListener)

        applyFilter()
        refreshPlayerBar()
        if (MusicPlayer.hasPermission(this)) {
            scanLibrary()
        } else {
            permissionDenied = true
            updateEmptyState()
            // Ask straight away; the empty state behind the dialog explains
            // why, and offers a retry button if the user declines.
            requestPermissions(
                arrayOf(MusicPlayer.requiredPermission()), REQUEST_PERMISSION
            )
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPlayerBar()
        refreshBluetoothSection()
        handler.removeCallbacks(ticker)
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    override fun onDestroy() {
        MusicPlayer.removeListener(playerListener)
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_PERMISSION) return
        if (grantResults.isNotEmpty() &&
            grantResults[0] == PackageManager.PERMISSION_GRANTED
        ) {
            permissionDenied = false
            scanLibrary()
        } else {
            permissionDenied = true
            updateEmptyState()
        }
    }

    // ------------------------------------------------------------------
    // Library
    // ------------------------------------------------------------------

    private fun scanLibrary() {
        scanning = true
        updateEmptyState()
        MusicPlayer.scan(this) {
            scanning = false
            applyFilter()
            refreshPlayerBar()
        }
    }

    private fun applyFilter() {
        val query = if (::searchField.isInitialized)
            searchField.text.toString().trim().lowercase(Locale.getDefault()) else ""
        displayedIndices = MusicPlayer.songs.indices.filter { index ->
            if (query.isEmpty()) return@filter true
            val song = MusicPlayer.songs[index]
            song.title.lowercase(Locale.getDefault()).contains(query) ||
                song.artist.lowercase(Locale.getDefault()).contains(query) ||
                song.album.lowercase(Locale.getDefault()).contains(query)
        }
        adapter.notifyDataSetChanged()
        updateEmptyState()
    }

    private fun updateEmptyState() {
        if (!::emptyBox.isInitialized) return
        val showEmpty = displayedIndices.isEmpty()
        emptyBox.visibility = if (showEmpty) View.VISIBLE else View.GONE
        listView.visibility = if (showEmpty) View.INVISIBLE else View.VISIBLE
        grantButton.visibility = if (permissionDenied) View.VISIBLE else View.GONE
        emptyText.text = when {
            permissionDenied ->
                "Driveline needs permission to read the audio files on this " +
                    "unit so it can build your music library.\n\n" +
                    "No songs on this unit yet.\nCopy MP3s to internal storage or USB, " +
                        "or play from your phone over Bluetooth — " +
                        "use the Phone page / Bluetooth music."
            scanning -> "Scanning for songs…"
            MusicPlayer.songs.isEmpty() ->
                "No songs on this unit yet.\nCopy MP3s to internal storage or USB, " +
                        "or play from your phone over Bluetooth — " +
                        "use the Phone page / Bluetooth music."
            else -> "No songs match your search"
        }
    }

    // ------------------------------------------------------------------
    // Player bar refresh
    // ------------------------------------------------------------------

    private fun refreshPlayerBar() {
        if (!::barTitle.isInitialized) return
        val song = MusicPlayer.currentSong()
        barTitle.text = song?.title ?: "Nothing playing"
        barArtist.text = song?.artist ?: "Pick a song from your library"
        playButton.setImageResource(
            if (MusicPlayer.isPlaying()) android.R.drawable.ic_media_pause
            else android.R.drawable.ic_media_play
        )
        shuffleButton.setTextColor(if (MusicPlayer.shuffle) RED else SECONDARY)
        repeatButton.text = when (MusicPlayer.repeatMode) {
            1 -> "Repeat: All"
            2 -> "Repeat: One"
            else -> "Repeat: Off"
        }
        repeatButton.setTextColor(
            if (MusicPlayer.repeatMode != 0) RED else SECONDARY
        )
        updateSeekUi()
        adapter.notifyDataSetChanged()
    }

    private fun updateSeekUi() {
        if (!::seekBar.isInitialized || scrubbing) return
        val duration = MusicPlayer.durationMs()
        val position = MusicPlayer.positionMs()
        seekBar.max = if (duration > 0) duration else 1
        seekBar.progress = position.coerceIn(0, seekBar.max)
        elapsedText.text = formatTime(position.toLong())
        totalText.text = formatTime(duration.toLong())
    }

    private fun formatTime(ms: Long): String {
        if (ms <= 0) return "0:00"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        else String.format(Locale.US, "%d:%02d", minutes, seconds)
    }

    // ------------------------------------------------------------------
    // Layout (built in code)
    // ------------------------------------------------------------------

    private fun buildBluetoothSection(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedCard(STROKE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        box.addView(TextView(this).apply {
            text = "Bluetooth music"
            textSize = 19f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(TEXT)
        })
        btStatus = TextView(this).apply {
            textSize = 15f
            setTextColor(SECONDARY)
            setPadding(0, dp(4), 0, dp(10))
        }
        box.addView(btStatus)
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        fun ctl(label: String, action: BluetoothMusic.Transport) =
            Button(this).apply {
                text = label
                isAllCaps = false
                textSize = 17f
                setTextColor(TEXT)
                background = roundedCard(STROKE)
                minHeight = dp(56)
                setOnClickListener {
                    BluetoothMusic.sendTransport(this@MusicActivity, action)
                    handler.postDelayed({ refreshBluetoothSection() }, 700)
                }
            }
        controls.addView(ctl("⏮ Prev", BluetoothMusic.Transport.PREVIOUS),
            LinearLayout.LayoutParams(0, dp(56), 1f).apply { marginEnd = dp(8) })
        controls.addView(ctl("▶ Play / Pause", BluetoothMusic.Transport.PLAY_PAUSE),
            LinearLayout.LayoutParams(0, dp(56), 1.4f).apply { marginEnd = dp(8) })
        controls.addView(ctl("Next ⏭", BluetoothMusic.Transport.NEXT),
            LinearLayout.LayoutParams(0, dp(56), 1f))
        box.addView(controls)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, 0)
        }
        btAccessButton = Button(this).apply {
            text = "Enable song names"
            isAllCaps = false
            setTextColor(TEXT)
            background = roundedCard(STROKE)
            minHeight = dp(52)
            setOnClickListener {
                android.widget.Toast.makeText(this@MusicActivity,
                    "Turn on Driveline now-playing, then come back",
                    android.widget.Toast.LENGTH_LONG).show()
                if (!BluetoothMusic.openNotificationAccess(this@MusicActivity))
                    android.widget.Toast.makeText(this@MusicActivity,
                        "Notification access page not found on this unit",
                        android.widget.Toast.LENGTH_LONG).show()
            }
        }
        row.addView(btAccessButton,
            LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })
        row.addView(Button(this).apply {
            text = "Open Bluetooth app"
            isAllCaps = false
            setTextColor(TEXT)
            background = roundedCard(STROKE)
            minHeight = dp(52)
            setOnClickListener {
                when (BluetoothMusic.launchBtMusicOrSettings(this@MusicActivity)) {
                    "settings" -> android.widget.Toast.makeText(this@MusicActivity,
                        "Bluetooth music screen not found — opened Bluetooth settings",
                        android.widget.Toast.LENGTH_LONG).show()
                    "failed" -> android.widget.Toast.makeText(this@MusicActivity,
                        "Could not open Bluetooth — send diagnosis from Settings",
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }, LinearLayout.LayoutParams(0, dp(52), 1f))
        box.addView(row)
        return box
    }

    private fun refreshBluetoothSection() {
        if (!::btStatus.isInitialized) return
        try {
            val meta = BluetoothMusic.controllers(this).firstOrNull()?.metadata
            val title = meta?.getString(
                android.media.MediaMetadata.METADATA_KEY_TITLE)
            val artist = meta?.getString(
                android.media.MediaMetadata.METADATA_KEY_ARTIST)
            btStatus.text = when {
                !title.isNullOrBlank() ->
                    title + if (!artist.isNullOrBlank()) " — $artist" else ""
                BluetoothMusic.connected(this) ->
                    "Connected" + (BluetoothMusic.deviceName(this)
                        ?.let { " · $it" } ?: "") +
                        " — tap Play. Song names need notification access below."
                BluetoothMusic.btMusicApps(this).isNotEmpty() ->
                    "Phone not detected yet. Pair/connect your phone, " +
                        "or open the unit Bluetooth app below."
                else -> "Bluetooth music screen not detected yet. Connect " +
                    "your phone, or tap Open Bluetooth app below."
            }
            btAccessButton.visibility =
                if (BluetoothMusic.hasNotificationAccess(this)) View.GONE
                else View.VISIBLE
        } catch (_: Throwable) { }
    }

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        // Header: back, title, shuffle / repeat toggles.
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val back = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(TEXT)
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(12), dp(4))
            isClickable = true
            setOnClickListener { finish() }
        }
        val title = TextView(this).apply {
            text = "Music"
            textSize = 26f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(TEXT)
        }
        shuffleButton = headerToggle("Shuffle") {
            MusicPlayer.toggleShuffle()
            refreshPlayerBar()
        }
        repeatButton = headerToggle("Repeat: Off") {
            MusicPlayer.cycleRepeatMode()
            refreshPlayerBar()
        }
        header.addView(back, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        header.addView(title, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(shuffleButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        header.addView(repeatButton, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })
        header.addView(headerToggle("Equalizer") {
            try { startActivity(android.content.Intent(this,
                EqualizerActivity::class.java)) } catch (_: Throwable) { }
        }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // Bluetooth music section: the phone is the library most drivers
        // use. State + controls + one-tap fixes, above the inbuilt list —
        // tester tapped Music, landed in an empty library, and Bluetooth
        // never connected from here.
        root.addView(buildBluetoothSection(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })

        // Search.
        searchField = EditText(this).apply {
            hint = "Search songs, artists, albums"
            setHintTextColor(SECONDARY)
            setTextColor(TEXT)
            textSize = 16f
            isSingleLine = true
            background = roundedCard(STROKE)
            setPadding(dp(16), dp(12), dp(16), dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { applyFilter() }
            })
        }
        root.addView(searchField, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12)
        })

        // Song list + empty state stacked in the remaining space.
        val listArea = FrameLayout(this)
        listView = ListView(this).apply {
            adapter = this@MusicActivity.adapter
            divider = null
            dividerHeight = dp(8)
            setSelector(android.R.color.transparent)
            cacheColorHint = Color.TRANSPARENT
            setPadding(0, dp(12), 0, dp(12))
            clipToPadding = false
            setOnItemClickListener { _, _, position, _ ->
                val songIndex = displayedIndices.getOrNull(position)
                    ?: return@setOnItemClickListener
                if (songIndex == MusicPlayer.currentIndex) {
                    MusicPlayer.toggle(this@MusicActivity)
                } else {
                    MusicPlayer.play(this@MusicActivity, songIndex)
                }
                refreshPlayerBar()
            }
        }
        emptyText = TextView(this).apply {
            setTextColor(SECONDARY)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        grantButton = Button(this).apply {
            text = "Grant permission"
            isAllCaps = false
            setTextColor(TEXT)
            background = roundedCard(STROKE)
            setPadding(dp(20), dp(10), dp(20), dp(10))
            setOnClickListener {
                requestPermissions(
                    arrayOf(MusicPlayer.requiredPermission()), REQUEST_PERMISSION
                )
            }
        }
        emptyBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
            addView(emptyText, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(grantButton, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            })
        }
        listArea.addView(listView, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        listArea.addView(emptyBox, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(listArea, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(buildPlayerBar(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return root
    }

    private fun buildPlayerBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedCard(STROKE)
            setPadding(dp(16), dp(12), dp(16), dp(10))
        }

        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        barTitle = TextView(this).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(TEXT)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        barArtist = TextView(this).apply {
            textSize = 14f
            setTextColor(SECONDARY)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        texts.addView(barTitle)
        texts.addView(barArtist)
        topRow.addView(texts, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val prevButton = transportButton(android.R.drawable.ic_media_previous, dp(52), CARD) {
            MusicPlayer.prev(this)
            refreshPlayerBar()
        }
        playButton = transportButton(android.R.drawable.ic_media_play, dp(68), RED) {
            MusicPlayer.toggle(this)
            refreshPlayerBar()
        }
        val nextButton = transportButton(android.R.drawable.ic_media_next, dp(52), CARD) {
            MusicPlayer.next(this)
            refreshPlayerBar()
        }
        topRow.addView(prevButton, LinearLayout.LayoutParams(dp(52), dp(52)).apply {
            marginEnd = dp(10)
        })
        topRow.addView(playButton, LinearLayout.LayoutParams(dp(68), dp(68)).apply {
            marginEnd = dp(10)
        })
        topRow.addView(nextButton, LinearLayout.LayoutParams(dp(52), dp(52)))
        bar.addView(topRow)

        seekBar = SeekBar(this).apply {
            progressTintList = ColorStateList.valueOf(RED)
            thumbTintList = ColorStateList.valueOf(RED)
            max = 1
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) elapsedText.text = formatTime(progress.toLong())
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { scrubbing = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    scrubbing = false
                    MusicPlayer.seekTo(sb?.progress ?: 0)
                    updateSeekUi()
                }
            })
        }
        bar.addView(seekBar, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(6)
        })

        val times = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        elapsedText = TextView(this).apply {
            text = "0:00"
            textSize = 13f
            setTextColor(SECONDARY)
        }
        totalText = TextView(this).apply {
            text = "0:00"
            textSize = 13f
            setTextColor(SECONDARY)
            gravity = Gravity.END
        }
        times.addView(elapsedText, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        times.addView(totalText, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bar.addView(times)
        return bar
    }

    private fun buildRow(holder: RowHolder): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedCard(STROKE)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        holder.indicator.apply {
            setTextColor(RED)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        holder.title.apply {
            setTextColor(TEXT)
            textSize = 17f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        holder.subtitle.apply {
            setTextColor(SECONDARY)
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        holder.duration.apply {
            setTextColor(SECONDARY)
            textSize = 14f
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(holder.title)
        texts.addView(holder.subtitle)
        row.addView(holder.indicator, LinearLayout.LayoutParams(dp(28),
            ViewGroup.LayoutParams.WRAP_CONTENT))
        row.addView(texts, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(holder.duration, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginStart = dp(12)
        })
        return row
    }

    private fun headerToggle(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            setTextColor(SECONDARY)
            background = roundedCard(STROKE)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            minWidth = 0
            minimumWidth = 0
            setOnClickListener { onClick() }
        }

    private fun transportButton(
        iconRes: Int,
        sizePx: Int,
        fillColor: Int,
        onClick: () -> Unit
    ): ImageButton = ImageButton(this).apply {
        setImageResource(iconRes)
        setColorFilter(TEXT)
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        val pad = sizePx / 4
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fillColor)
            if (fillColor == CARD) setStroke(dp(1), STROKE)
        }
        setOnClickListener { onClick() }
    }

    private fun roundedCard(strokeColor: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(14).toFloat()
            setColor(CARD)
            setStroke(dp(1), strokeColor)
        }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()
}
