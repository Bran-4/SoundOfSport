package com.example.soundofsport.service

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
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.soundofsport.MainActivity
import com.example.soundofsport.R
import com.example.soundofsport.ui.AudioControlMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Foreground Service keeping 4-stem audio playback, DSP, and 50 Hz motion sensors running
 * reliably when the phone is locked in a pocket or backpack during a trail ride.
 * - Registers an active Android MediaSession so Bluetooth headphones & lock-screen media
 *   buttons always control Sound of Sport instead of waking up another music player.
 * - Holds a PARTIAL_WAKE_LOCK only while actively playing (released immediately on pause/stop).
 * - Handles AudioFocus (pauses on incoming call/other media) and ACTION_AUDIO_BECOMING_NOISY
 *   (pauses safely if headphones disconnect).
 */
class TrailPlaybackService : Service() {

    private lateinit var session: TrailSessionManager
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private lateinit var mediaSession: MediaSession
    private var wakeLock: PowerManager.WakeLock? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var noisyReceiverRegistered = false

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK,
            -> {
                hasAudioFocus = false
                session.pausePlayback()
            }
        }
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                session.pausePlayback()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        session = TrailSessionManager.getInstance(applicationContext)
        notificationManager = getSystemService(NotificationManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)

        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "SoundOfSport::TrailRideWakeLock",
        ).apply {
            setReferenceCounted(false)
        }

        // Active MediaSession claims Bluetooth & lock-screen Play/Pause controls for Sound of Sport
        mediaSession = MediaSession(this, "SoundOfSportMediaSession").apply {
            setCallback(
                object : MediaSession.Callback() {
                    override fun onPlay() {
                        session.playPlayback()
                    }

                    override fun onPause() {
                        session.pausePlayback()
                    }

                    override fun onStop() {
                        session.pausePlayback()
                        stopForegroundAndSelf()
                    }

                    override fun onSkipToNext() {
                        session.skipToNext()
                    }

                    override fun onSkipToPrevious() {
                        session.skipToPrevious()
                    }
                },
            )
            isActive = true
        }

        ensureNotificationChannel()

        ContextCompat.registerReceiver(
            this,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyReceiverRegistered = true

        session.onServiceRunningChanged(true)

        // Keep MediaSession metadata, lockscreen notification, wake lock & audio focus in sync
        serviceScope.launch {
            combine(
                session.audioState,
                session.controlMode,
            ) { audio, mode ->
                NotificationSnapshot(
                    isPlaying = audio.isPlaying,
                    trackTitle = session.activeTrackTitle(),
                    positionMs = audio.positionMs,
                    durationMs = audio.durationMs,
                    controlMode = mode,
                )
            }.collect { snap ->
                if (snap.isPlaying) {
                    requestAudioFocusIfNeeded()
                    acquireWakeLock()
                } else {
                    releaseWakeLock()
                }
                updateMediaSession(snap)
                notificationManager.notify(NOTIFICATION_ID, buildNotification(snap))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                session.pausePlayback()
                stopForegroundAndSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_PLAY -> {
                session.togglePlayPause()
            }
        }

        val audio = session.audioState.value
        val snap = NotificationSnapshot(
            isPlaying = audio.isPlaying,
            trackTitle = session.activeTrackTitle(),
            positionMs = audio.positionMs,
            durationMs = audio.durationMs,
            controlMode = session.controlMode.value,
        )
        updateMediaSession(snap)

        val notification = buildNotification(snap)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        if (!session.audioState.value.isPlaying) {
            stopForegroundAndSelf()
        }
    }

    override fun onDestroy() {
        session.onServiceRunningChanged(false)
        serviceScope.cancel()
        releaseWakeLock()
        abandonAudioFocus()
        runCatching {
            mediaSession.isActive = false
            mediaSession.release()
        }
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun stopForegroundAndSelf() {
        releaseWakeLock()
        abandonAudioFocus()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateMediaSession(snap: NotificationSnapshot) {
        val stateCode = if (snap.isPlaying) {
            PlaybackState.STATE_PLAYING
        } else {
            PlaybackState.STATE_PAUSED
        }
        val playbackState = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or
                    PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or
                    PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                    PlaybackState.ACTION_STOP,
            )
            .setState(stateCode, snap.positionMs, if (snap.isPlaying) 1.0f else 0.0f)
            .build()
        mediaSession.setPlaybackState(playbackState)

        val modeLabel = if (snap.controlMode == AudioControlMode.SENSORS) {
            "Sound of Sport · Živé senzory"
        } else {
            "Sound of Sport · Simulátor"
        }
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, snap.trackTitle)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, modeLabel)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, snap.durationMs)
            .build()
        mediaSession.setMetadata(metadata)
    }

    private fun acquireWakeLock() {
        val lock = wakeLock ?: return
        if (!lock.isHeld) {
            lock.acquire(4L * 60L * 60L * 1000L)
        }
    }

    private fun releaseWakeLock() {
        val lock = wakeLock ?: return
        if (lock.isHeld) {
            runCatching { lock.release() }
        }
    }

    private fun requestAudioFocusIfNeeded() {
        if (hasAudioFocus) return
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(audioFocusListener)
            .build()
        audioFocusRequest = request
        val result = audioManager.requestAudioFocus(request)
        hasAudioFocus = (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
    }

    private fun abandonAudioFocus() {
        audioFocusRequest?.let { req ->
            runCatching { audioManager.abandonAudioFocusRequest(req) }
        }
        hasAudioFocus = false
    }

    private fun ensureNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Sound of Sport – Prehrávanie na pozadí",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Udržuje hudbu a pohybové senzory aktívne so zhasnutým displejom vo vrecku."
            setShowBadge(false)
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(snap: NotificationSnapshot): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TrailPlaybackService::class.java).apply { action = ACTION_TOGGLE_PLAY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TrailPlaybackService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val modeLabel = if (snap.controlMode == AudioControlMode.SENSORS) "Živé senzory" else "Trail simulátor"
        val statusLabel = if (snap.isPlaying) "Hrá na pozadí · $modeLabel" else "Pozastavené · $modeLabel"
        val playPauseText = if (snap.isPlaying) "Pauza" else "Prehrať"
        val playPauseIcon = Icon.createWithResource(
            this,
            if (snap.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        )
        val stopIcon = Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel)

        val playPauseAction = Notification.Action.Builder(playPauseIcon, playPauseText, toggleIntent).build()
        val stopAction = Notification.Action.Builder(stopIcon, "Ukončiť", stopIntent).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_sound)
            .setContentTitle(snap.trackTitle)
            .setContentText(statusLabel)
            .setContentIntent(openAppIntent)
            .setOngoing(snap.isPlaying)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(playPauseAction)
            .addAction(stopAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1),
            )
            .build()
    }

    private data class NotificationSnapshot(
        val isPlaying: Boolean,
        val trackTitle: String,
        val positionMs: Long,
        val durationMs: Long,
        val controlMode: AudioControlMode,
    )

    companion object {
        private const val CHANNEL_ID = "sound_of_sport_playback"
        private const val NOTIFICATION_ID = 1001
        private const val ACTION_START = "com.example.soundofsport.action.START"
        private const val ACTION_TOGGLE_PLAY = "com.example.soundofsport.action.TOGGLE_PLAY"
        private const val ACTION_STOP = "com.example.soundofsport.action.STOP"

        fun start(context: Context) {
            val intent = Intent(context, TrailPlaybackService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TrailPlaybackService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
