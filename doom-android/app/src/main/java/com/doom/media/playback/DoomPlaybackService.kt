package com.doom.media.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.doom.media.MainActivity

/**
 * Single Authoritative Media3 MediaSessionService for DOOM.
 *
 * Drives ALL Video & Audio playback, MiniPlayer, Background Audio continuation,
 * Android 13 / ColorOS 13 Lock-Screen Media Card (with artwork & Prev/Play/Next),
 * and Bluetooth/Headset media key events.
 */
class DoomPlaybackService : MediaSessionService() {

    companion object {
        const val CHANNEL_ID = "doom_media_playback"
        const val NOTIFICATION_ID = 1001
    }

    private lateinit var player: ExoPlayer
    private var mediaSession: MediaSession? = null
    private val localBinder = LocalBinder()

    inner class LocalBinder : Binder() {
        fun getService(): DoomPlaybackService = this@DoomPlaybackService
    }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        createPlaybackNotificationChannel()

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("from_media_notification", true)
        }
        val sessionActivityPi = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaSession.Builder(this, player)
            .setId("doom_authoritative_session")
            .setSessionActivity(sessionActivityPi)
            .build()

        val notifProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .setNotificationId(NOTIFICATION_ID)
            .build()
        setMediaNotificationProvider(notifProvider)
    }

    fun getExoPlayer(): ExoPlayer = player

    fun getSession(): MediaSession? = mediaSession

    override fun onBind(intent: Intent?): IBinder? {
        val sessionBinder = super.onBind(intent)
        return if (intent?.action == SERVICE_INTERFACE) {
            sessionBinder
        } else {
            localBinder
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val current = mediaSession?.player
        if (current == null || !current.playWhenReady || current.mediaItemCount == 0 || current.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }

    private fun createPlaybackNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "DOOM Media Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Active audio, video background continuation, and lock-screen controls"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setShowBadge(false)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }
}
