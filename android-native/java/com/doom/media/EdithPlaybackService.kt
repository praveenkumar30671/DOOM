package com.doom.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

class EdithPlaybackService : MediaSessionService() {

    companion object {
        const val CHANNEL_ID = "doom_media_playback"

        @Volatile
        var instance: EdithPlaybackService? = null

        @Volatile
        var onPlayerStateEvent: ((activeId: String, index: Int, isPlaying: Boolean, positionMs: Long) -> Unit)? = null
    }

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        instance = this
        ensureNotificationChannel()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .setChannelId(CHANNEL_ID)
            .build()
        setMediaNotificationProvider(notificationProvider)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        val exoPlayer = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                notifyStateEvent(exoPlayer)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                notifyStateEvent(exoPlayer)
            }
        })

        val launchIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivity = if (launchIntent != null) {
            PendingIntent.getActivity(
                this,
                0,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else null

        player = exoPlayer
        val builder = MediaSession.Builder(this, exoPlayer)
        if (sessionActivity != null) {
            builder.setSessionActivity(sessionActivity)
        }
        mediaSession = builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Doom Background & Lock Screen Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Media controls for video audio and music playback while screen is locked"
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                    setShowBadge(false)
                    setSound(null, null)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun notifyStateEvent(p: ExoPlayer) {
        onPlayerStateEvent?.invoke(
            p.currentMediaItem?.mediaId ?: "",
            p.currentMediaItemIndex,
            p.isPlaying,
            p.currentPosition
        )
    }

    fun getExoPlayer(): ExoPlayer? = player

    fun applyQueueDirect(
        items: List<MediaItem>,
        startIndex: Int,
        startPosMs: Long,
        pauseImmediately: Boolean
    ) {
        val p = player ?: return
        if (items.isEmpty()) {
            p.clearMediaItems()
            return
        }
        val safeIdx = startIndex.coerceIn(0, items.size - 1)
        p.setMediaItems(items, safeIdx, startPosMs.coerceAtLeast(0L))
        p.prepare()
        if (pauseImmediately) {
            p.pause()
        }
    }

    fun handoffAndPlayDirect(
        targetMediaId: String,
        targetPosMs: Long,
        speed: Float
    ): Boolean {
        val p = player ?: return false
        if (p.mediaItemCount == 0) return false

        val safePos = targetPosMs.coerceAtLeast(0L)
        if (targetMediaId.isNotBlank()) {
            var matched = false
            for (i in 0 until p.mediaItemCount) {
                if (p.getMediaItemAt(i).mediaId == targetMediaId) {
                    p.seekTo(i, safePos)
                    matched = true
                    break
                }
            }
            if (!matched) p.seekTo(safePos)
        } else {
            p.seekTo(safePos)
        }

        p.setPlaybackSpeed(speed.coerceIn(0.25f, 3.0f))
        p.playWhenReady = true
        p.prepare()
        p.play()
        return true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val currentPlayer = mediaSession?.player
        if (currentPlayer == null || !currentPlayer.playWhenReady || currentPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mainHandler.removeCallbacksAndMessages(null)
        instance = null
        mediaSession?.run {
            player.release()
            release()
            mediaSession = null
        }
        player = null
        super.onDestroy()
    }
}
