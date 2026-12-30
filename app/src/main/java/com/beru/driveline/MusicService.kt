package com.beru.driveline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/**
 * Foreground service that keeps [MusicPlayer] alive with a notification
 * (title/artist plus previous, play/pause, next and stop actions) while
 * music plays. Started by [MusicPlayer] when playback begins; refreshes
 * itself on every player state change and stops itself after a long pause.
 *
 * Manifest (parent integration): declare this service with
 * foregroundServiceType="mediaPlayback" for API 29+/34.
 */
class MusicService : Service() {

    companion object {
        const val ACTION_UPDATE = "com.beru.driveline.music.UPDATE"
        const val ACTION_TOGGLE = "com.beru.driveline.music.TOGGLE"
        const val ACTION_NEXT = "com.beru.driveline.music.NEXT"
        const val ACTION_PREV = "com.beru.driveline.music.PREV"
        const val ACTION_STOP = "com.beru.driveline.music.STOP"

        private const val CHANNEL_ID = "driveline_music"
        private const val NOTIFICATION_ID = 4201
        private const val PAUSED_TIMEOUT_MS = 10 * 60 * 1000L

        // ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK (API 29+),
        // written as a literal so no API-29 class is referenced on old units.
        private const val TYPE_MEDIA_PLAYBACK = 2

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private val handler = Handler(Looper.getMainLooper())
    private val pausedTimeout = Runnable { stopPlaybackAndSelf() }
    private val playerListener: () -> Unit = { refreshNotification() }

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        createChannel()
        MusicPlayer.addListener(playerListener)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> MusicPlayer.toggle(this)
            ACTION_NEXT -> MusicPlayer.next(this)
            ACTION_PREV -> MusicPlayer.prev(this)
            ACTION_STOP -> {
                stopPlaybackAndSelf()
                return START_NOT_STICKY
            }
            else -> refreshNotification()
        }
        // Toggle/next/prev already notified listeners (including ours),
        // but refresh once more so a cold start always posts foreground.
        refreshNotification()
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(pausedTimeout)
        MusicPlayer.removeListener(playerListener)
        isRunning = false
        super.onDestroy()
    }

    private fun stopPlaybackAndSelf() {
        handler.removeCallbacks(pausedTimeout)
        // stopService = false: we are the service, we stop ourselves below.
        MusicPlayer.stop(this, stopService = false)
        removeForeground()
        stopSelf()
    }

    private fun removeForeground() {
        try {
            if (Build.VERSION.SDK_INT >= 24) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: Exception) {
        }
    }

    private fun refreshNotification() {
        val notification = buildNotification()
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTIFICATION_ID, notification, TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Exception) {
            // Missing foreground permission/type in the manifest must not
            // crash playback; fall back to a plain notification.
            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE)
                    as? NotificationManager
                manager?.notify(NOTIFICATION_ID, notification)
            } catch (_: Exception) {
            }
        }
        // Keep the notification while paused so playback can resume from
        // it, but do not hold the foreground slot forever.
        handler.removeCallbacks(pausedTimeout)
        if (!MusicPlayer.isPlaying()) {
            handler.postDelayed(pausedTimeout, PAUSED_TIMEOUT_MS)
        }
    }

    private fun buildNotification(): Notification {
        val song = MusicPlayer.currentSong()
        val playing = MusicPlayer.isPlaying()

        val builder = if (Build.VERSION.SDK_INT >= 26) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        val openIntent = Intent(this, MusicActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        builder
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(song?.title ?: "Driveline Music")
            .setContentText(song?.artist ?: "Nothing playing")
            .setContentIntent(contentIntent)
            .setOngoing(playing)
            .setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(
                android.R.drawable.ic_media_previous, "Previous",
                serviceIntent(ACTION_PREV, 1)
            )
            .addAction(
                if (playing) android.R.drawable.ic_media_pause
                else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play",
                serviceIntent(ACTION_TOGGLE, 2)
            )
            .addAction(
                android.R.drawable.ic_media_next, "Next",
                serviceIntent(ACTION_NEXT, 3)
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel, "Stop",
                serviceIntent(ACTION_STOP, 4)
            )
        return builder.build()
    }

    private fun serviceIntent(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, MusicService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Music playback",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows the song playing in Driveline"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }
}
