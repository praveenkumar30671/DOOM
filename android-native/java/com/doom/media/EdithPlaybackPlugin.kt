package com.doom.media

import android.app.PictureInPictureParams
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Rational
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.google.common.util.concurrent.ListenableFuture
import java.io.File

@CapacitorPlugin(name = "EdithPlayback")
class EdithPlaybackPlugin : Plugin() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var serviceBound: Boolean = false

    private var activeId: String = ""
    private var activeMediaType: String = ""
    private var isWebPlaying: Boolean = false
    private var lastPositionMs: Long = 0L
    private var lastUpdatedElapsedMs: Long = 0L
    private var playbackSpeed: Float = 1.0f
    private var continueVideoAudioLocked: Boolean = true
    private var lockScreenMode: String = "both"
    private var handoffActive: Boolean = false

    private var pendingMediaItems: List<MediaItem>? = null
    private var pendingStartIdx: Int = 0
    private var pendingStartPosMs: Long = 0L

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val svc = EdithPlaybackService.instance
            val queued = pendingMediaItems
            if (svc != null && queued != null && queued.isNotEmpty()) {
                pendingMediaItems = null
                svc.applyQueueDirect(queued, pendingStartIdx, pendingStartPosMs, !handoffActive)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {}
    }

    override fun load() {
        try {
            val svcIntent = Intent(context, EdithPlaybackService::class.java)
            serviceBound = context.bindService(svcIntent, serviceConnection, Context.BIND_AUTO_CREATE)
        } catch (_: Exception) {}

        EdithPlaybackService.onPlayerStateEvent = { id, idx, playing, pos ->
            if (handoffActive) {
                emitSyncPayload(id, idx, playing, pos, false)
            }
        }

        try {
            val sessionToken = SessionToken(context, ComponentName(context, EdithPlaybackService::class.java))
            controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
            controllerFuture?.addListener({
                try {
                    val c = controllerFuture?.get()
                    controller = c
                    if (c != null) {
                        val queued = pendingMediaItems
                        if (queued != null && queued.isNotEmpty() && EdithPlaybackService.instance?.getExoPlayer()?.mediaItemCount == 0) {
                            pendingMediaItems = null
                            c.setMediaItems(queued, pendingStartIdx.coerceIn(0, queued.size - 1), pendingStartPosMs)
                            c.prepare()
                            if (!handoffActive) c.pause()
                        }
                    }
                } catch (_: Exception) {
                    controller = null
                }
            }, ContextCompat.getMainExecutor(context))
        } catch (_: Exception) {}
    }

    override fun handleOnDestroy() {
        EdithPlaybackService.onPlayerStateEvent = null
        try {
            if (serviceBound) {
                context.unbindService(serviceConnection)
                serviceBound = false
            }
        } catch (_: Exception) {}
        try {
            controllerFuture?.let { MediaController.releaseFuture(it) }
        } catch (_: Exception) {}
        controllerFuture = null
        controller = null
        super.handleOnDestroy()
    }

    private fun activePlayer(): Player? {
        return EdithPlaybackService.instance?.getExoPlayer() ?: controller
    }

    private fun emitSyncPayload(
        id: String,
        idx: Int,
        isPlaying: Boolean,
        pos: Long,
        returnedFromBackground: Boolean
    ) {
        val payload = JSObject().apply {
            put("activeId", id)
            put("queueIndex", idx)
            put("isPlaying", isPlaying)
            put("positionMs", pos)
            put("returnedFromBackground", returnedFromBackground)
        }
        notifyListeners("playbackSync", payload)
    }

    private fun normalizeExoUri(rawUri: String): Uri? {
        if (rawUri.isBlank()) return null
        val extracted = if (rawUri.contains("/_doom_content_?")) {
            Uri.parse(rawUri).getQueryParameter("uri") ?: rawUri
        } else {
            rawUri
        }
        return if (extracted.startsWith("/")) {
            Uri.fromFile(File(extracted))
        } else {
            Uri.parse(extracted)
        }
    }

    /**
     * Triggered synchronously ON THE MAIN THREAD inside Android Activity.onPause() the instant
     * the user locks the screen or backgrounds the app. Must execute synchronously before onPause returns
     * so Android 12+/ColorOS grants foreground-service mediaPlayback promotion.
     */
    override fun handleOnPause() {
        super.handleOnPause()
        val allowed = when (activeMediaType) {
            "video" -> continueVideoAudioLocked && lockScreenMode != "audio"
            "audio" -> lockScreenMode != "video"
            else -> false
        }
        if (!isWebPlaying || !allowed) return

        val elapsed = if (lastUpdatedElapsedMs > 0L) {
            (SystemClock.elapsedRealtime() - lastUpdatedElapsedMs).coerceAtLeast(0L)
        } else 0L
        val targetPos = (lastPositionMs + (elapsed * playbackSpeed).toLong()).coerceAtLeast(0L)

        try {
            try {
                ContextCompat.startForegroundService(context, Intent(context, EdithPlaybackService::class.java))
            } catch (_: Exception) {}

            val svc = EdithPlaybackService.instance
            val queued = pendingMediaItems
            if (svc != null && queued != null && queued.isNotEmpty()) {
                pendingMediaItems = null
                svc.applyQueueDirect(queued, pendingStartIdx, targetPos, pauseImmediately = false)
            }

            if (svc != null && svc.handoffAndPlayDirect(activeId, targetPos, playbackSpeed)) {
                handoffActive = true
                return
            }

            val c = controller ?: return
            if (queued != null && queued.isNotEmpty() && c.mediaItemCount == 0) {
                pendingMediaItems = null
                c.setMediaItems(queued, pendingStartIdx.coerceIn(0, queued.size - 1), targetPos)
            }
            if (c.mediaItemCount == 0) return

            if (activeId.isNotBlank()) {
                var matched = false
                for (i in 0 until c.mediaItemCount) {
                    if (c.getMediaItemAt(i).mediaId == activeId) {
                        c.seekTo(i, targetPos)
                        matched = true
                        break
                    }
                }
                if (!matched) c.seekTo(targetPos)
            } else {
                c.seekTo(targetPos)
            }
            c.setPlaybackSpeed(playbackSpeed.coerceIn(0.25f, 3.0f))
            c.playWhenReady = true
            c.prepare()
            c.play()
            handoffActive = true
        } catch (_: Exception) {}
    }

    /**
     * Triggered when user unlocks screen and returns to Doom. Captures Media3's current position
     * and playing state, pauses Media3 to avoid double-audio echo, and syncs WebView back smoothly.
     */
    override fun handleOnResume() {
        super.handleOnResume()
        if (!handoffActive) return
        val p = activePlayer() ?: return
        handoffActive = false

        try {
            val pos = p.currentPosition
            val playing = p.isPlaying
            val curId = p.currentMediaItem?.mediaId ?: activeId
            val idx = p.currentMediaItemIndex
            lastPositionMs = pos
            lastUpdatedElapsedMs = SystemClock.elapsedRealtime()
            isWebPlaying = playing
            p.pause()

            emitSyncPayload(curId, idx, playing, pos, true)
        } catch (_: Exception) {}
    }

    @PluginMethod
    fun setQueue(call: PluginCall) {
        val arr: JSArray = call.getArray("items") ?: return call.resolve()
        val startIdx = call.getInt("startIndex", 0) ?: 0
        val startPos = call.getDouble("startPositionMs")?.toLong()
            ?: call.getInt("startPositionMs", 0)?.toLong() ?: 0L
        continueVideoAudioLocked = call.getBoolean("continueVideoAudioLocked", true) ?: true
        lockScreenMode = call.getString("lockScreenMode") ?: "both"

        val startObj = if (startIdx in 0 until arr.length()) arr.optJSONObject(startIdx) else null
        if (startObj != null) {
            activeId = startObj.optString("id")
            activeMediaType = startObj.optString("mediaType")
        }
        lastPositionMs = startPos
        lastUpdatedElapsedMs = SystemClock.elapsedRealtime()

        val mediaItems = mutableListOf<MediaItem>()
        var mappedStartIdx = 0
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val id = obj.optString("id")
            val rawUri = obj.optString("uri")
            val title = obj.optString("title")
            val artist = obj.optString("artist")
            val mediaType = obj.optString("mediaType")
            val thumbPath = obj.optString("thumbFileUri")

            val allowed = when (lockScreenMode) {
                "audio" -> mediaType == "audio"
                "video" -> mediaType == "video"
                else -> mediaType == "audio" || mediaType == "video"
            }
            val parsedUri = normalizeExoUri(rawUri)
            if (!allowed || parsedUri == null) continue
            if (i <= startIdx) mappedStartIdx = mediaItems.size

            val metaBuilder = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)

            if (kotlin.math.abs(i - startIdx) <= 2 && thumbPath.isNotBlank()) {
                val rawThumbPath = when {
                    thumbPath.startsWith("file://") -> Uri.parse(thumbPath).path
                    thumbPath.contains("_capacitor_file_") -> Uri.decode(thumbPath.substringAfter("_capacitor_file_"))
                    thumbPath.startsWith("/") -> thumbPath
                    else -> null
                }
                if (!rawThumbPath.isNullOrBlank()) {
                    val f = File(rawThumbPath)
                    if (f.exists() && f.length() in 1..1_048_576L) {
                        try {
                            metaBuilder.setArtworkData(f.readBytes(), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                        } catch (_: Exception) {}
                    }
                }
            }

            mediaItems.add(
                MediaItem.Builder()
                    .setMediaId(id)
                    .setUri(parsedUri)
                    .setMediaMetadata(metaBuilder.build())
                    .build()
            )
        }

        val svc = EdithPlaybackService.instance
        val p = activePlayer()
        if (svc == null && p == null) {
            pendingMediaItems = mediaItems
            pendingStartIdx = mappedStartIdx
            pendingStartPosMs = startPos
            call.resolve()
            return
        }

        activity.runOnUiThread {
            if (svc != null) {
                svc.applyQueueDirect(mediaItems, mappedStartIdx, startPos, !handoffActive)
            } else if (p != null) {
                if (mediaItems.isEmpty()) {
                    p.clearMediaItems()
                } else {
                    p.setMediaItems(mediaItems, mappedStartIdx.coerceIn(0, mediaItems.size - 1), startPos)
                    p.prepare()
                    if (!handoffActive) p.pause()
                }
            }
            pendingMediaItems = null
            call.resolve()
        }
    }

    @PluginMethod
    fun updatePlaybackState(call: PluginCall) {
        call.getString("activeId")?.let { if (it.isNotBlank()) activeId = it }
        call.getString("mediaType")?.let { if (it.isNotBlank()) activeMediaType = it }
        call.getBoolean("isPlaying")?.let { isWebPlaying = it }
        val posDouble = call.getDouble("positionMs")
        if (posDouble != null) {
            lastPositionMs = posDouble.toLong().coerceAtLeast(0L)
        } else {
            call.getInt("positionMs")?.let { lastPositionMs = it.toLong().coerceAtLeast(0L) }
        }
        call.getDouble("speed")?.let { playbackSpeed = it.toFloat().coerceIn(0.25f, 3.0f) }
        call.getBoolean("continueVideoAudioLocked")?.let { continueVideoAudioLocked = it }
        call.getString("lockScreenMode")?.let { lockScreenMode = it }
        lastUpdatedElapsedMs = SystemClock.elapsedRealtime()
        call.resolve()
    }

    @PluginMethod
    fun play(call: PluginCall) {
        isWebPlaying = true
        lastUpdatedElapsedMs = SystemClock.elapsedRealtime()
        activity.runOnUiThread {
            if (handoffActive) activePlayer()?.play()
            call.resolve()
        }
    }

    @PluginMethod
    fun pause(call: PluginCall) {
        isWebPlaying = false
        handoffActive = false
        activity.runOnUiThread {
            activePlayer()?.pause()
            call.resolve()
        }
    }

    @PluginMethod
    fun stopPlayback(call: PluginCall) {
        isWebPlaying = false
        handoffActive = false
        activeId = ""
        activeMediaType = ""
        pendingMediaItems = null
        activity.runOnUiThread {
            val p = activePlayer()
            p?.pause()
            p?.clearMediaItems()
            call.resolve()
        }
    }

    @PluginMethod
    fun seekTo(call: PluginCall) {
        val pos = call.getDouble("positionMs")?.toLong()
            ?: call.getInt("positionMs", 0)?.toLong() ?: 0L
        lastPositionMs = pos
        lastUpdatedElapsedMs = SystemClock.elapsedRealtime()
        activity.runOnUiThread {
            activePlayer()?.seekTo(pos)
            call.resolve()
        }
    }

    @PluginMethod
    fun next(call: PluginCall) {
        activity.runOnUiThread {
            activePlayer()?.seekToNextMediaItem()
            call.resolve()
        }
    }

    @PluginMethod
    fun prev(call: PluginCall) {
        activity.runOnUiThread {
            activePlayer()?.seekToPreviousMediaItem()
            call.resolve()
        }
    }

    @PluginMethod
    fun setSpeed(call: PluginCall) {
        val spd = call.getDouble("speed", 1.0)?.toFloat() ?: 1.0f
        playbackSpeed = spd.coerceIn(0.25f, 3.0f)
        activity.runOnUiThread {
            activePlayer()?.setPlaybackSpeed(playbackSpeed)
            call.resolve()
        }
    }

    @PluginMethod
    fun setRepeatMode(call: PluginCall) {
        val mode = call.getString("mode") ?: "off"
        activity.runOnUiThread {
            activePlayer()?.repeatMode = when (mode) {
                "one" -> Player.REPEAT_MODE_ONE
                "all" -> Player.REPEAT_MODE_ALL
                else -> Player.REPEAT_MODE_OFF
            }
            call.resolve()
        }
    }

    @PluginMethod
    fun setShuffle(call: PluginCall) {
        val enabled = call.getBoolean("enabled", false) ?: false
        activity.runOnUiThread {
            activePlayer()?.shuffleModeEnabled = enabled
            call.resolve()
        }
    }

    @PluginMethod
    fun getCurrentState(call: PluginCall) {
        val p = activePlayer()
        call.resolve(JSObject().apply {
            put("activeId", p?.currentMediaItem?.mediaId ?: "")
            put("queueIndex", p?.currentMediaItemIndex ?: 0)
            put("isPlaying", p?.isPlaying ?: false)
            put("positionMs", p?.currentPosition ?: 0L)
        })
    }

    @PluginMethod
    fun setWindowBrightness(call: PluginCall) {
        val value = call.getDouble("value", 1.0)?.toFloat()?.coerceIn(0.05f, 1.0f) ?: 1.0f
        activity.runOnUiThread {
            val lp: WindowManager.LayoutParams = activity.window.attributes
            lp.screenBrightness = value
            activity.window.attributes = lp
            call.resolve()
        }
    }

    @PluginMethod
    fun setSystemVolume(call: PluginCall) {
        val value = call.getDouble("value", 0.8)?.toFloat()?.coerceIn(0f, 1f) ?: 0.8f
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, (value * max).toInt(), 0)
        call.resolve()
    }

    @PluginMethod
    fun enterPip(call: PluginCall) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.runOnUiThread {
                val params = PictureInPictureParams.Builder()
                    .setAspectRatio(Rational(16, 9))
                    .build()
                val ok = activity.enterPictureInPictureMode(params)
                call.resolve(JSObject().apply { put("ok", ok) })
            }
        } else {
            call.resolve(JSObject().apply { put("ok", false) })
        }
    }
}
