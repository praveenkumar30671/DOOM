package com.doom.media.playback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.audiofx.Equalizer
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.doom.media.data.db.DoomDao
import com.doom.media.data.storage.ThumbnailEngine
import com.doom.media.model.AppSettings
import com.doom.media.model.AspectRatioOption
import com.doom.media.model.LockScreenMode
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.RepeatModeOption
import com.doom.media.model.ThumbnailQuality
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

enum class AudioModeCycle(val label: String) {
    SEQUENCE("Normal"),
    REPEAT_ALL("Loop All"),
    REPEAT_ONE("Loop One"),
    SHUFFLE("Shuffle")
}

data class PlaybackUiState(
    val activeItem: MediaRecord? = null,
    val queue: List<MediaRecord> = emptyList(),
    val activeIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val speed: Float = 1.0f,
    val isMuted: Boolean = false,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val shuffleEnabled: Boolean = false,
    val aspectRatio: AspectRatioOption = AspectRatioOption.FIT,
    val hasPrevious: Boolean = false,
    val hasNext: Boolean = false,
    val equalizerAvailable: Boolean = false,
    val equalizerEnabled: Boolean = false,
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bandFreqsHz: List<Int> = listOf(60, 230, 910, 3600, 14000),
    val sleepTimerRemainingSec: Int = 0
) {
    val audioModeCycle: AudioModeCycle
        get() = when {
            shuffleEnabled -> AudioModeCycle.SHUFFLE
            repeatMode == RepeatModeOption.ONE -> AudioModeCycle.REPEAT_ONE
            repeatMode == RepeatModeOption.ALL -> AudioModeCycle.REPEAT_ALL
            else -> AudioModeCycle.SEQUENCE
        }
}

/**
 * Coordinates the SINGLE authoritative ExoPlayer inside DoomPlaybackService across:
 * - Fullscreen Video & Audio viewers (never re-preparing an already-active item -> zero sync lag!)
 * - MiniPlayer card & File Manager launches
 * - Android 13 Lock-Screen Media3 card (MediaController + real/fallback artwork bytes)
 * - Lock-screen mode filtering (Both / Audio Only / Video Only) across mixed folder queues
 */
class PlaybackCoordinator(
    private val context: Context,
    private val dao: DoomDao,
    private val thumbnailEngine: ThumbnailEngine
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private val _playerFlow = MutableStateFlow<ExoPlayer?>(null)
    val playerFlow: StateFlow<ExoPlayer?> = _playerFlow.asStateFlow()

    private var boundService: DoomPlaybackService? = null
    private var mediaControllerFuture: com.google.common.util.concurrent.ListenableFuture<MediaController>? = null
    private var serviceBound = false
    private var pendingCommand: (() -> Unit)? = null
    private var equalizer: Equalizer? = null
    private var tickerJob: Job? = null
    private var sleepJob: Job? = null
    private var currentSettings: AppSettings = AppSettings()
    private var lastPersistAtMs: Long = 0L

    private val fallbackAudioArtBytes: ByteArray by lazy { createFallbackCoverBytes(isVideo = false) }
    private val fallbackVideoArtBytes: ByteArray by lazy { createFallbackCoverBytes(isVideo = true) }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? DoomPlaybackService.LocalBinder ?: return
            val svc = binder.getService()
            boundService = svc
            val exo = svc.getExoPlayer()
            _playerFlow.value = exo
            attachPlayerListener(exo)
            initEqualizer(exo.audioSessionId)
            applySettingsToPlayer(exo, currentSettings)

            // Connect MediaController so MediaSessionService activates its foreground notification & lock-screen card cleanly
            val token = SessionToken(context, ComponentName(context, DoomPlaybackService::class.java))
            mediaControllerFuture = MediaController.Builder(context, token).buildAsync()

            pendingCommand?.invoke()
            pendingCommand = null
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundService = null
            _playerFlow.value = null
            serviceBound = false
        }
    }

    private fun ensureServiceBound(onReady: () -> Unit) {
        val currentPlayer = _playerFlow.value
        if (currentPlayer != null && boundService != null) {
            onReady()
            return
        }
        pendingCommand = onReady
        if (!serviceBound) {
            val intent = Intent(context, DoomPlaybackService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { context.startService(intent) }
            } else {
                context.startService(intent)
            }
            serviceBound = context.bindService(intent, connection, Context.BIND_AUTO_CREATE)
        }
    }

    fun updateSettings(settings: AppSettings) {
        currentSettings = settings
        _state.update {
            it.copy(
                repeatMode = settings.repeatMode,
                shuffleEnabled = settings.shuffleEnabled,
                aspectRatio = settings.aspectRatio,
                isMuted = settings.videoMuted,
                equalizerEnabled = settings.equalizerEnabled,
                bandLevelsMb = settings.equalizerBandsMb
            )
        }
        _playerFlow.value?.let { applySettingsToPlayer(it, settings) }
        applyEqualizerBands(settings.equalizerEnabled, settings.equalizerBandsMb)
    }

    private fun applySettingsToPlayer(exo: ExoPlayer, settings: AppSettings) {
        exo.repeatMode = when (settings.repeatMode) {
            RepeatModeOption.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeOption.ONE -> Player.REPEAT_MODE_ONE
            RepeatModeOption.ALL -> Player.REPEAT_MODE_ALL
        }
        exo.shuffleModeEnabled = settings.shuffleEnabled
        exo.volume = if (settings.videoMuted && _state.value.activeItem?.mediaType == MediaType.VIDEO) 0f else 1f
    }

    /**
     * Plays [item] within [queue] (filtered according to LockScreenMode across Audio/Video so
     * Next/Prev & Lock-screen skip Images/Docs cleanly).
     * If [item] is ALREADY active in ExoPlayer, keeps exact playback position running with ZERO reload/lag!
     */
    fun playItem(
        item: MediaRecord,
        queue: List<MediaRecord>,
        resumeSavedPosition: Boolean = true,
        overrideUri: String? = null
    ) {
        if (item.mediaType != MediaType.VIDEO && item.mediaType != MediaType.AUDIO) return

        // Zero-lag continuity: if this exact item is already loaded in the active ExoPlayer, do NOT re-prepare!
        val currentActive = _state.value.activeItem
        val currentExo = _playerFlow.value
        if (currentActive?.id == item.id && currentExo != null && currentExo.mediaItemCount > 0) {
            if (!currentExo.isPlaying && currentExo.playbackState != Player.STATE_ENDED) {
                currentExo.playWhenReady = true
            }
            return
        }

        val filteredQueue = queue.filter { rec ->
            when (currentSettings.lockScreenMode) {
                LockScreenMode.BOTH -> rec.mediaType == MediaType.VIDEO || rec.mediaType == MediaType.AUDIO
                LockScreenMode.AUDIO_ONLY -> rec.mediaType == MediaType.AUDIO || rec.id == item.id
                LockScreenMode.VIDEO_ONLY -> rec.mediaType == MediaType.VIDEO || rec.id == item.id
            }
        }
        val finalQueue = if (filteredQueue.any { it.id == item.id }) filteredQueue else listOf(item)
        val startIndex = finalQueue.indexOfFirst { it.id == item.id }.coerceAtLeast(0)

        ensureServiceBound {
            val exo = _playerFlow.value ?: return@ensureServiceBound
            scope.launch {
                val mediaItems = finalQueue.mapIndexed { idx, rec ->
                    val uri = if (idx == startIndex && overrideUri != null) overrideUri else rec.contentUri
                    buildMediaItem(rec, uri)
                }

                val targetSpeed = if (item.mediaType == MediaType.VIDEO) {
                    currentSettings.defaultVideoSpeed
                } else {
                    currentSettings.defaultAudioSpeed
                }

                val startPos = if (resumeSavedPosition && item.lastPositionMs > 2000L &&
                    (item.durationMs <= 0L || item.lastPositionMs < item.durationMs - 3000L)
                ) {
                    item.lastPositionMs
                } else {
                    0L
                }

                exo.setMediaItems(mediaItems, startIndex, startPos)
                exo.setPlaybackSpeed(targetSpeed)
                exo.volume = if (_state.value.isMuted && item.mediaType == MediaType.VIDEO) 0f else 1f
                applySettingsToPlayer(exo, currentSettings)
                exo.prepare()
                exo.playWhenReady = true

                _state.update {
                    it.copy(
                        activeItem = item,
                        queue = finalQueue,
                        activeIndex = startIndex,
                        speed = targetSpeed,
                        positionMs = startPos,
                        durationMs = item.durationMs,
                        hasPrevious = startIndex > 0 || finalQueue.size > 1,
                        hasNext = startIndex < finalQueue.lastIndex || finalQueue.size > 1
                    )
                }

                enrichArtworkForIndex(startIndex, item, overrideUri ?: item.contentUri)
            }
        }
    }

    private fun buildMediaItem(rec: MediaRecord, uriStr: String): MediaItem {
        val cachedBmp = thumbnailEngine.getFromMemory(rec, ThumbnailQuality.BALANCED)
        val artBytes = cachedBmp?.let { bitmapToJpegBytes(it) }
            ?: if (rec.mediaType == MediaType.VIDEO) fallbackVideoArtBytes else fallbackAudioArtBytes

        val meta = MediaMetadata.Builder()
            .setTitle(rec.name)
            .setDisplayTitle(rec.name)
            .setArtist(rec.artist?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: rec.folderName)
            .setAlbumTitle(rec.album?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: rec.folderName)
            .setArtworkData(artBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .build()

        return MediaItem.Builder()
            .setMediaId(rec.id)
            .setUri(Uri.parse(uriStr))
            .setMediaMetadata(meta)
            .build()
    }

    private fun enrichArtworkForIndex(index: Int, rec: MediaRecord, uriStr: String) {
        scope.launch {
            val bmp = thumbnailEngine.loadThumbnail(rec, ThumbnailQuality.HIGH) ?: return@launch
            val bytes = withContext(Dispatchers.Default) { bitmapToJpegBytes(bmp) } ?: return@launch
            val exo = _playerFlow.value ?: return@launch
            if (index !in 0 until exo.mediaItemCount) return@launch
            val currentItem = exo.getMediaItemAt(index)
            if (currentItem.mediaId != rec.id) return@launch

            val updatedMeta = currentItem.mediaMetadata.buildUpon()
                .setArtworkData(bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            val updated = currentItem.buildUpon()
                .setUri(Uri.parse(uriStr))
                .setMediaMetadata(updatedMeta)
                .build()
            exo.replaceMediaItem(index, updated)
        }
    }

    private fun createFallbackCoverBytes(isVideo: Boolean): ByteArray {
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(if (isVideo) Color.rgb(15, 23, 42) else Color.rgb(30, 58, 138))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 92f
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }
        canvas.drawText(if (isVideo) "▶" else "♫", 128f, 158f, paint)
        return bitmapToJpegBytes(bmp) ?: ByteArray(0)
    }

    private fun bitmapToJpegBytes(bmp: Bitmap): ByteArray? = runCatching {
        ByteArrayOutputStream().use { out ->
            bmp.compress(Bitmap.CompressFormat.JPEG, 86, out)
            out.toByteArray()
        }
    }.getOrNull()

    fun togglePlayPause() {
        val exo = _playerFlow.value ?: return
        if (exo.isPlaying) {
            exo.pause()
        } else {
            if (exo.playbackState == Player.STATE_ENDED) {
                exo.seekTo(0L)
            }
            exo.play()
        }
    }

    fun pause() {
        _playerFlow.value?.pause()
    }

    fun toggleMute(): Boolean {
        val next = !_state.value.isMuted
        _playerFlow.value?.volume = if (next) 0f else 1f
        _state.update { it.copy(isMuted = next) }
        return next
    }

    fun seekTo(posMs: Long) {
        val exo = _playerFlow.value ?: return
        val clamped = posMs.coerceAtLeast(0L)
        exo.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun seekBy(deltaMs: Long) {
        val exo = _playerFlow.value ?: return
        val dur = exo.duration.takeIf { it > 0L } ?: Long.MAX_VALUE
        val target = (exo.currentPosition + deltaMs).coerceIn(0L, dur)
        seekTo(target)
    }

    fun nextTrack() {
        val exo = _playerFlow.value ?: return
        if (exo.hasNextMediaItem()) {
            exo.seekToNextMediaItem()
            exo.playWhenReady = true
        }
    }

    fun previousTrack() {
        val exo = _playerFlow.value ?: return
        if (exo.currentPosition > 3500L) {
            exo.seekTo(0L)
        } else if (exo.hasPreviousMediaItem()) {
            exo.seekToPreviousMediaItem()
            exo.playWhenReady = true
        } else {
            exo.seekTo(0L)
        }
    }

    fun jumpToQueueIndex(index: Int) {
        val exo = _playerFlow.value ?: return
        if (index in 0 until exo.mediaItemCount) {
            exo.seekTo(index, 0L)
            exo.playWhenReady = true
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 3.0f)
        _playerFlow.value?.setPlaybackSpeed(clamped)
        _state.update { it.copy(speed = clamped) }
    }

    fun cycleRepeatMode(): RepeatModeOption {
        val next = when (_state.value.repeatMode) {
            RepeatModeOption.OFF -> RepeatModeOption.ALL
            RepeatModeOption.ALL -> RepeatModeOption.ONE
            RepeatModeOption.ONE -> RepeatModeOption.OFF
        }
        val updated = currentSettings.copy(repeatMode = next)
        currentSettings = updated
        _playerFlow.value?.let { applySettingsToPlayer(it, updated) }
        _state.update { it.copy(repeatMode = next) }
        return next
    }

    fun toggleShuffle(): Boolean {
        val next = !_state.value.shuffleEnabled
        val updated = currentSettings.copy(shuffleEnabled = next)
        currentSettings = updated
        _playerFlow.value?.let { applySettingsToPlayer(it, updated) }
        _state.update { it.copy(shuffleEnabled = next) }
        return next
    }

    /**
     * Single Mode button on Audio viewer cycling: Sequence -> Loop All -> Loop One -> Shuffle -> Sequence
     */
    fun cycleSingleAudioMode(): Pair<RepeatModeOption, Boolean> {
        val (nextRepeat, nextShuffle) = when (_state.value.audioModeCycle) {
            AudioModeCycle.SEQUENCE -> RepeatModeOption.ALL to false
            AudioModeCycle.REPEAT_ALL -> RepeatModeOption.ONE to false
            AudioModeCycle.REPEAT_ONE -> RepeatModeOption.OFF to true
            AudioModeCycle.SHUFFLE -> RepeatModeOption.OFF to false
        }
        val updated = currentSettings.copy(repeatMode = nextRepeat, shuffleEnabled = nextShuffle)
        currentSettings = updated
        _playerFlow.value?.let { applySettingsToPlayer(it, updated) }
        _state.update { it.copy(repeatMode = nextRepeat, shuffleEnabled = nextShuffle) }
        return nextRepeat to nextShuffle
    }

    fun setAspectRatio(option: AspectRatioOption) {
        _state.update { it.copy(aspectRatio = option) }
    }

    fun setEqualizer(enabled: Boolean, bandsMb: List<Int>) {
        applyEqualizerBands(enabled, bandsMb)
        _state.update { it.copy(equalizerEnabled = enabled, bandLevelsMb = bandsMb) }
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepJob?.cancel()
        if (minutes <= 0) {
            _state.update { it.copy(sleepTimerRemainingSec = 0) }
            return
        }
        var remaining = minutes * 60
        _state.update { it.copy(sleepTimerRemainingSec = remaining) }
        sleepJob = scope.launch {
            while (remaining > 0 && isActive) {
                delay(1000L)
                remaining--
                _state.update { it.copy(sleepTimerRemainingSec = remaining) }
            }
            if (remaining <= 0) {
                pause()
                _state.update { it.copy(sleepTimerRemainingSec = 0) }
            }
        }
    }

    fun onActivityStopped(inPip: Boolean) {
        if (inPip) return
        val active = _state.value.activeItem ?: return
        val exo = _playerFlow.value ?: return
        persistPositionNow(active.id, exo.currentPosition)

        val allowBackground = when {
            !currentSettings.backgroundPlaybackEnabled -> false
            active.mediaType == MediaType.VIDEO -> currentSettings.backgroundVideoAudioEnabled
            active.mediaType == MediaType.AUDIO -> true
            else -> false
        }

        val allowLockControls = currentSettings.lockScreenControlsEnabled && when (currentSettings.lockScreenMode) {
            LockScreenMode.BOTH -> true
            LockScreenMode.AUDIO_ONLY -> active.mediaType == MediaType.AUDIO
            LockScreenMode.VIDEO_ONLY -> active.mediaType == MediaType.VIDEO
        }

        if (!allowBackground && !allowLockControls) {
            exo.pause()
        }
    }

    fun stopPlayback() {
        val exo = _playerFlow.value ?: return
        _state.value.activeItem?.let { persistPositionNow(it.id, exo.currentPosition) }
        exo.stop()
        exo.clearMediaItems()
        tickerJob?.cancel()
        _state.value = PlaybackUiState(
            repeatMode = currentSettings.repeatMode,
            shuffleEnabled = currentSettings.shuffleEnabled,
            aspectRatio = currentSettings.aspectRatio,
            isMuted = currentSettings.videoMuted,
            equalizerEnabled = currentSettings.equalizerEnabled,
            bandLevelsMb = currentSettings.equalizerBandsMb
        )
    }

    private fun attachPlayerListener(exo: ExoPlayer) {
        exo.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (isPlaying) {
                    startPositionTicker()
                } else {
                    tickerJob?.cancel()
                    _state.value.activeItem?.let { persistPositionNow(it.id, exo.currentPosition) }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val idx = exo.currentMediaItemIndex
                val q = _state.value.queue
                val matched = q.getOrNull(idx) ?: q.firstOrNull { it.id == mediaItem?.mediaId }
                if (matched != null) {
                    exo.volume = if (_state.value.isMuted && matched.mediaType == MediaType.VIDEO) 0f else 1f
                    _state.update {
                        it.copy(
                            activeItem = matched,
                            activeIndex = idx,
                            positionMs = exo.currentPosition.coerceAtLeast(0L),
                            durationMs = exo.duration.takeIf { d -> d > 0L } ?: matched.durationMs,
                            hasPrevious = exo.hasPreviousMediaItem(),
                            hasNext = exo.hasNextMediaItem()
                        )
                    }
                    enrichArtworkForIndex(idx, matched, matched.contentUri)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val dur = exo.duration.takeIf { it > 0L } ?: _state.value.durationMs
                _state.update {
                    it.copy(
                        durationMs = dur,
                        positionMs = exo.currentPosition.coerceAtLeast(0L),
                        hasPrevious = exo.hasPreviousMediaItem(),
                        hasNext = exo.hasNextMediaItem()
                    )
                }
                if (playbackState == Player.STATE_ENDED && !currentSettings.autoPlayNext) {
                    exo.pause()
                }
            }
        })
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val exo = _playerFlow.value ?: break
                val pos = exo.currentPosition.coerceAtLeast(0L)
                val dur = exo.duration.takeIf { it > 0L } ?: _state.value.durationMs
                _state.update { it.copy(positionMs = pos, durationMs = dur) }

                val now = System.currentTimeMillis()
                if (now - lastPersistAtMs >= 2500L) {
                    lastPersistAtMs = now
                    _state.value.activeItem?.let { active ->
                        persistPositionNow(active.id, pos)
                    }
                }
                delay(180L)
            }
        }
    }

    private fun persistPositionNow(mediaId: String, posMs: Long) {
        scope.launch(Dispatchers.IO) {
            runCatching { dao.updatePlaybackPosition(mediaId, posMs, System.currentTimeMillis()) }
        }
    }

    private fun initEqualizer(audioSessionId: Int) {
        if (audioSessionId == 0) return
        runCatching {
            equalizer?.release()
            val eq = Equalizer(0, audioSessionId)
            val bands = eq.numberOfBands.toInt().coerceAtMost(5)
            val freqs = (0 until bands).map { band -> eq.getCenterFreq(band.toShort()) / 1000 }
            equalizer = eq
            _state.update {
                it.copy(
                    equalizerAvailable = true,
                    bandFreqsHz = freqs.ifEmpty { it.bandFreqsHz }
                )
            }
            applyEqualizerBands(currentSettings.equalizerEnabled, currentSettings.equalizerBandsMb)
        }
    }

    private fun applyEqualizerBands(enabled: Boolean, levelsMb: List<Int>) {
        val eq = equalizer ?: return
        runCatching {
            eq.enabled = enabled
            if (enabled) {
                val range = eq.bandLevelRange
                val minL = range[0].toInt()
                val maxL = range[1].toInt()
                val count = eq.numberOfBands.toInt()
                for (i in 0 until minOf(count, levelsMb.size)) {
                    val clamped = levelsMb[i].coerceIn(minL, maxL).toShort()
                    eq.setBandLevel(i.toShort(), clamped)
                }
            }
        }
    }

    fun release() {
        tickerJob?.cancel()
        sleepJob?.cancel()
        mediaControllerFuture?.let { runCatching { MediaController.releaseFuture(it) } }
        runCatching { equalizer?.release() }
        if (serviceBound) {
            runCatching { context.unbindService(connection) }
            serviceBound = false
        }
    }
}
