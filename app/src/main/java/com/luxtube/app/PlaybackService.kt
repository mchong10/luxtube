package com.luxtube.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Keeps the process in the foreground while media plays and mirrors the page's player into a
 * MediaSession. Audio focus is deliberately left to WebView, which already requests it.
 */
class PlaybackService : Service() {

    private lateinit var session: MediaSessionCompat
    private lateinit var wakeLock: PowerManager.WakeLock
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var artwork: Bitmap? = null
    private var artworkId = ""
    private var shown: List<Any?>? = null

    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            PlaybackHub.controls?.pause()
        }
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel_playback), NotificationManager.IMPORTANCE_LOW)
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "luxtube:playback")
            .apply { setReferenceCounted(false) }

        session = MediaSessionCompat(this, "LuxTube").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { PlaybackHub.controls?.play() }
                override fun onPause() { PlaybackHub.controls?.pause() }
                override fun onStop() { PlaybackHub.controls?.pause() }
                override fun onSeekTo(pos: Long) { PlaybackHub.controls?.seekTo(pos) }
                override fun onSkipToNext() { PlaybackHub.controls?.next() }
                override fun onSkipToPrevious() { PlaybackHub.controls?.previous() }
            })
            setSessionActivity(openApp())
            isActive = true
        }

        ContextCompat.registerReceiver(
            this,
            noisy,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        PlaybackHub.listener = ::render
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Must reach startForeground quickly, even for a media button that arrives late.
        render(PlaybackHub.track)
        if (PlaybackHub.controls == null) stopSelf()
        else MediaButtonReceiver.handleIntent(session, intent)
        return START_NOT_STICKY
    }

    private fun render(track: Track) {
        loadArtwork(track.videoId)

        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.channel)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, if (track.durationMs > 0) track.durationMs else -1)
                .putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, artwork)
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackStateCompat.ACTION_STOP
                )
                .setState(
                    if (track.playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    track.positionMs,
                    if (track.playing) track.speed else 0f,
                    SystemClock.elapsedRealtime(),
                )
                .build()
        )

        if (track.playing) wakeLock.acquire(WAKE_TIMEOUT_MS) else if (wakeLock.isHeld) wakeLock.release()

        // Position is tracked by the session; only rebuild the notification when it looks different.
        val look = listOf(track.title, track.channel, track.playing, artwork)
        if (look == shown) return

        // Android can refuse this from the background; leaving `shown` unset retries next update.
        runCatching {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification(track),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        }.onSuccess { shown = look }
    }

    private fun notification(track: Track): Notification {
        fun action(icon: Int, label: Int, key: Long) = NotificationCompat.Action(
            icon, getString(label), MediaButtonReceiverIntent.forAction(this, key)
        )

        val toggle = if (track.playing) {
            action(R.drawable.ic_pause, R.string.pause, PlaybackStateCompat.ACTION_PAUSE)
        } else {
            action(R.drawable.ic_play, R.string.play, PlaybackStateCompat.ACTION_PLAY)
        }

        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(getColor(R.color.lavender))
            .setContentTitle(track.title.ifEmpty { getString(R.string.app_name) })
            .setContentText(track.channel)
            .setLargeIcon(artwork)
            .setContentIntent(openApp())
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setOngoing(track.playing)
            .addAction(action(R.drawable.ic_prev, R.string.previous, PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS))
            .addAction(toggle)
            .addAction(action(R.drawable.ic_next, R.string.next, PlaybackStateCompat.ACTION_SKIP_TO_NEXT))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .build()
    }

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** The thumbnail address is built from the validated video id, never taken from the page. */
    private fun loadArtwork(videoId: String) {
        if (videoId == artworkId) return
        artworkId = videoId
        artwork = null
        if (videoId.isEmpty()) return
        io.execute {
            val bitmap = runCatching {
                val c = URL("https://i.ytimg.com/vi/$videoId/hqdefault.jpg").openConnection() as HttpURLConnection
                c.connectTimeout = 8000
                c.readTimeout = 8000
                try {
                    c.inputStream.use { BitmapFactory.decodeStream(it) }
                } finally {
                    c.disconnect()
                }
            }.getOrNull() ?: return@execute
            main.post {
                if (artworkId == videoId) {
                    artwork = bitmap
                    render(PlaybackHub.track)
                }
            }
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        PlaybackHub.controls?.pause()
        stopSelf()
    }

    override fun onDestroy() {
        PlaybackHub.listener = null
        unregisterReceiver(noisy)
        main.removeCallbacksAndMessages(null)
        io.shutdownNow()
        if (wakeLock.isHeld) wakeLock.release()
        session.release()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private companion object {
        const val CHANNEL = "playback"
        const val NOTIFICATION_ID = 1
        const val WAKE_TIMEOUT_MS = 10 * 60 * 1000L // renewed by every playback update
    }
}
