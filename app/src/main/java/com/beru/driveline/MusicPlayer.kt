package com.beru.driveline

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import java.util.Random

/** One audio file found in the device media library. */
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val uri: Uri
)

/**
 * Process-wide music playback engine for Driveline's inbuilt player.
 *
 * A single [MediaPlayer] lives here so playback survives leaving
 * [MusicActivity]; [MusicService] keeps it in the foreground with a
 * notification while it plays. UI layers observe [listeners] (invoked on
 * whatever thread caused the change — normally the main thread) and read
 * state back through [currentSong], [isPlaying], [positionMs] and friends.
 *
 * Repeat modes: 0 = off, 1 = repeat all, 2 = repeat one.
 */
object MusicPlayer {

    var songs: List<Song> = emptyList()
    var currentIndex: Int = -1

    /** Playback order as indices into [songs]; rebuilt on play/shuffle/scan. */
    var queue: List<Int> = emptyList()
        private set
    var queuePosition: Int = -1
        private set

    var shuffle: Boolean = false
    var repeatMode: Int = 0

    /** Change listeners; notified after every state change. */
    val listeners = mutableSetOf<() -> Unit>()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val random = Random()

    private var player: MediaPlayer? = null
    private var prepared = false
    private var wantPlay = false
    private var appContext: Context? = null

    // AudioFocusRequest is API 26+, so it is held as Any and only touched
    // inside SDK guards; the class itself is never loaded on older units.
    private var focusRequest: Any? = null
    private var resumeOnFocusGain = false

    private val focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                if (isPlaying()) pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = isPlaying()
                if (resumeOnFocusGain) pauseInternal()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try { player?.setVolume(0.3f, 0.3f) } catch (_: Exception) { }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try { player?.setVolume(1f, 1f) } catch (_: Exception) { }
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    startInternal()
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Permission + library scan
    // ------------------------------------------------------------------

    /** Runtime permission needed to read the audio library on this API level. */
    fun requiredPermission(): String =
        if (Build.VERSION.SDK_INT >= 33) "android.permission.READ_MEDIA_AUDIO"
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun hasPermission(context: Context): Boolean =
        context.checkSelfPermission(requiredPermission()) == PackageManager.PERMISSION_GRANTED

    /**
     * Scans MediaStore for music on a background thread, replaces [songs]
     * (sorted by title) and delivers the result to [callback] on the main
     * thread. Without permission the callback receives an empty list.
     */
    fun scan(context: Context, callback: (List<Song>) -> Unit) {
        val app = context.applicationContext
        appContext = app
        Thread {
            val found = if (hasPermission(app)) queryLibrary(app) else emptyList()
            mainHandler.post {
                val previousId = currentSong()?.id
                songs = found
                val preserved = if (previousId != null)
                    found.indexOfFirst { it.id == previousId } else -1
                currentIndex = when {
                    preserved >= 0 -> preserved
                    isPlaying() -> currentIndex
                    else -> -1
                }
                rebuildQueue()
                notifyListeners()
                callback(found)
            }
        }.start()
    }

    private fun queryLibrary(context: Context): List<Song> {
        val result = ArrayList<Song>()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION
        )
        val selection = MediaStore.Audio.Media.IS_MUSIC + " != 0"
        val sortOrder = MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC"
        try {
            context.contentResolver.query(collection, projection, selection, null, sortOrder)
                ?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                    val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                            ?: "Unknown title"
                        val artist = cleanMeta(
                            if (artistCol >= 0) cursor.getString(artistCol) else null,
                            "Unknown artist"
                        )
                        val album = cleanMeta(
                            if (albumCol >= 0) cursor.getString(albumCol) else null,
                            "Unknown album"
                        )
                        val duration = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                        result.add(
                            Song(
                                id = id,
                                title = title,
                                artist = artist,
                                album = album,
                                durationMs = duration,
                                uri = ContentUris.withAppendedId(collection, id)
                            )
                        )
                    }
                }
        } catch (_: Exception) {
            // Permission revoked mid-scan or provider unavailable: empty library.
            return emptyList()
        }
        return result
    }

    private fun cleanMeta(value: String?, fallback: String): String {
        val trimmed = value?.trim().orEmpty()
        return if (trimmed.isEmpty() || trimmed.equals("<unknown>", ignoreCase = true)) fallback
        else trimmed
    }

    // ------------------------------------------------------------------
    // Transport
    // ------------------------------------------------------------------

    fun currentSong(): Song? = songs.getOrNull(currentIndex)

    /** Audio session for the equalizer; 0 = global mix fallback. */
    fun audioSessionId(): Int = try { player?.audioSessionId ?: 0 } catch (_: Exception) { 0 }

    fun isPlaying(): Boolean = try {
        player?.isPlaying == true
    } catch (_: Exception) {
        false
    }

    fun positionMs(): Int = try {
        player?.currentPosition ?: 0
    } catch (_: Exception) {
        0
    }

    fun durationMs(): Int {
        val fromPlayer = try {
            if (prepared) player?.duration ?: 0 else 0
        } catch (_: Exception) {
            0
        }
        if (fromPlayer > 0) return fromPlayer
        return (currentSong()?.durationMs ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
    }

    /** Loads and plays [songs][index] from the start. */
    fun play(context: Context, index: Int) {
        val song = songs.getOrNull(index) ?: return
        val app = context.applicationContext
        appContext = app
        currentIndex = index
        wantPlay = true
        resumeOnFocusGain = false
        rebuildQueue()
        requestAudioFocus(app)

        releasePlayer()
        prepared = false
        val mp = MediaPlayer()
        player = mp
        try {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setOnPreparedListener {
                prepared = true
                try { EqEngine.applySaved(app, mp.audioSessionId) } catch (_: Throwable) { }
                if (wantPlay) startInternal() else notifyListeners()
            }
            mp.setOnCompletionListener { onTrackCompleted() }
            mp.setOnErrorListener { _, _, _ ->
                // Corrupt/unreadable file: stop rather than skip-loop the library.
                prepared = false
                wantPlay = false
                notifyListeners()
                updateService()
                true
            }
            mp.setDataSource(app, song.uri)
            mp.prepareAsync()
        } catch (_: Exception) {
            prepared = false
            wantPlay = false
        }
        notifyListeners()
        updateService()
    }

    /** Play/pause toggle; starts the first song if nothing is loaded yet. */
    fun toggle(context: Context) {
        val app = context.applicationContext
        appContext = app
        when {
            isPlaying() -> pauseInternal()
            currentIndex in songs.indices && player != null && prepared -> {
                wantPlay = true
                requestAudioFocus(app)
                startInternal()
            }
            currentIndex in songs.indices -> play(app, currentIndex)
            songs.isNotEmpty() -> play(app, 0)
        }
    }

    /**
     * Advances to the next track. With [auto] (track finished on its own)
     * repeat-one replays and repeat-off stops at the end of the library;
     * a manual next always wraps around.
     */
    fun next(context: Context, auto: Boolean = false) {
        if (songs.isEmpty()) return
        if (auto && repeatMode == 2 && currentIndex in songs.indices) {
            replayCurrent(context)
            return
        }
        val target = when {
            shuffle && songs.size > 1 -> {
                var pick = currentIndex
                while (pick == currentIndex) pick = random.nextInt(songs.size)
                pick
            }
            currentIndex < songs.lastIndex -> currentIndex + 1
            repeatMode == 1 || !auto -> 0
            else -> {
                stopAtEndOfLibrary()
                return
            }
        }
        play(context, target)
    }

    /** Restarts the track if well into it, otherwise goes to the previous one. */
    fun prev(context: Context) {
        if (songs.isEmpty()) return
        if (currentIndex in songs.indices && positionMs() > 3000) {
            seekTo(0)
            if (!isPlaying() && prepared) {
                wantPlay = true
                requestAudioFocus(context.applicationContext)
                startInternal()
            } else {
                notifyListeners()
            }
            return
        }
        val target = when {
            shuffle && songs.size > 1 -> {
                var pick = currentIndex
                while (pick == currentIndex) pick = random.nextInt(songs.size)
                pick
            }
            currentIndex > 0 -> currentIndex - 1
            else -> songs.lastIndex
        }
        play(context, target)
    }

    fun seekTo(ms: Int) {
        if (!prepared) return
        try {
            player?.seekTo(ms.coerceAtLeast(0))
        } catch (_: Exception) {
        }
        notifyListeners()
    }

    fun seekTo(ms: Long) =
        seekTo(ms.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt())

    /** Pauses, rewinds and (by default) stops the foreground service. */
    fun stop(context: Context, stopService: Boolean = true) {
        appContext = context.applicationContext
        wantPlay = false
        resumeOnFocusGain = false
        try {
            if (isPlaying()) player?.pause()
            if (prepared) player?.seekTo(0)
        } catch (_: Exception) {
        }
        abandonAudioFocus()
        notifyListeners()
        if (stopService) {
            sendServiceAction(MusicService.ACTION_STOP)
        } else {
            updateService()
        }
    }

    fun applyShuffle(enabled: Boolean) {
        if (shuffle == enabled) return
        shuffle = enabled
        rebuildQueue()
        notifyListeners()
    }

    fun toggleShuffle(): Boolean {
        applyShuffle(!shuffle)
        return shuffle
    }

    /** Cycles repeat off -> all -> one; returns the new mode. */
    fun cycleRepeatMode(): Int {
        repeatMode = (repeatMode + 1) % 3
        notifyListeners()
        return repeatMode
    }

    // ------------------------------------------------------------------
    // Internals
    // ------------------------------------------------------------------

    private fun onTrackCompleted() {
        val app = appContext ?: return
        // next(auto = true) handles repeat-one, shuffle, repeat-all and stop.
        next(app, auto = true)
    }

    private fun replayCurrent(context: Context) {
        wantPlay = true
        try {
            player?.seekTo(0)
            player?.start()
            notifyListeners()
            updateService()
        } catch (_: Exception) {
            play(context, currentIndex)
        }
    }

    private fun stopAtEndOfLibrary() {
        wantPlay = false
        try {
            if (prepared) player?.seekTo(0)
        } catch (_: Exception) {
        }
        abandonAudioFocus()
        notifyListeners()
        updateService()
    }

    private fun startInternal() {
        try {
            player?.start()
        } catch (_: Exception) {
            return
        }
        wantPlay = true
        notifyListeners()
        updateService()
    }

    private fun pauseInternal() {
        wantPlay = false
        try {
            if (isPlaying()) player?.pause()
        } catch (_: Exception) {
        }
        notifyListeners()
        updateService()
    }

    private fun releasePlayer() {
        try {
            player?.reset()
            player?.release()
        } catch (_: Exception) {
        }
        player = null
        prepared = false
    }

    private fun rebuildQueue() {
        queue = if (shuffle) {
            val rest = songs.indices.filter { it != currentIndex }.shuffled()
            if (currentIndex in songs.indices) listOf(currentIndex) + rest else rest
        } else {
            songs.indices.toList()
        }
        queuePosition = queue.indexOf(currentIndex)
    }

    fun addListener(listener: () -> Unit) {
        synchronized(listeners) { listeners.add(listener) }
    }

    fun removeListener(listener: () -> Unit) {
        synchronized(listeners) { listeners.remove(listener) }
    }

    fun notifyListeners() {
        val snapshot = synchronized(listeners) { listeners.toList() }
        for (listener in snapshot) {
            try {
                listener()
            } catch (_: Exception) {
                // A broken observer must not break playback.
            }
        }
    }

    // ------------------------------------------------------------------
    // Audio focus
    // ------------------------------------------------------------------

    private fun requestAudioFocus(context: Context) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setOnAudioFocusChangeListener(focusChangeListener, mainHandler)
                    .build()
                focusRequest = request
                am.requestAudioFocus(request)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        } catch (_: Exception) {
            // Explicit user tap still plays even if focus plumbing fails.
        }
    }

    private fun abandonAudioFocus() {
        val app = appContext ?: return
        val am = app.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        try {
            if (Build.VERSION.SDK_INT >= 26) {
                (focusRequest as? AudioFocusRequest)?.let { am.abandonAudioFocusRequest(it) }
                focusRequest = null
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(focusChangeListener)
            }
        } catch (_: Exception) {
        }
    }

    // ------------------------------------------------------------------
    // Foreground service
    // ------------------------------------------------------------------

    /**
     * Brings [MusicService] to the foreground while playing, or refreshes
     * its notification when it is already running (pause/track change).
     */
    private fun updateService() {
        val app = appContext ?: return
        if (isPlaying() || wantPlay) {
            val intent = Intent(app, MusicService::class.java)
                .setAction(MusicService.ACTION_UPDATE)
            try {
                if (Build.VERSION.SDK_INT >= 26) app.startForegroundService(intent)
                else app.startService(intent)
            } catch (_: Exception) {
                // Background-start restriction: playback continues without
                // the notification rather than crashing the player.
            }
        } else if (MusicService.isRunning) {
            sendServiceAction(MusicService.ACTION_UPDATE)
        }
    }

    private fun sendServiceAction(action: String) {
        val app = appContext ?: return
        if (!MusicService.isRunning) return
        try {
            app.startService(Intent(app, MusicService::class.java).setAction(action))
        } catch (_: Exception) {
        }
    }
}
