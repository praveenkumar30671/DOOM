package com.doom.media.ui.screens

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.doom.media.model.AspectRatioOption
import com.doom.media.model.MediaRecord
import com.doom.media.model.NaturalSort
import com.doom.media.model.NavDirection
import com.doom.media.playback.PlaybackUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.theme.DoomColors
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Video Player:
 * - Single tap anywhere toggles Play/Pause: Pause icon flashes ~250ms on pause; zero icon flash on resume.
 * - Ultra-thin Instagram-Reels style bottom scrubber (NO dot indicator) right above gesture nav bar + centered `pos | dur`.
 * - Adaptive Brightness & Volume gestures (bare 0..100 integer only — no %, no icon, no dark box):
 *   * Vertical Pager mode -> Top-half horizontal drag = Brightness, Bottom-half horizontal drag = Volume
 *   * Horizontal Pager mode -> Left-edge vertical drag = Brightness, Right-edge vertical drag = Volume
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerContent(
    item: MediaRecord,
    isActivePage: Boolean,
    isInPip: Boolean,
    navDirection: NavDirection,
    toolbarVisible: Boolean,
    playback: PlaybackUiState,
    vm: DoomViewModel,
    onSingleTapVideo: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val exoPlayer by vm.playback.playerFlow.collectAsState()

    var pauseFlashCounter by remember { mutableIntStateOf(0) }
    var showPauseFlash by remember { mutableStateOf(false) }
    var gestureNumericValue by remember { mutableStateOf<Int?>(null) }
    var brightnessLevel by remember {
        mutableFloatStateOf(
            activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
        )
    }

    LaunchedEffect(pauseFlashCounter) {
        if (pauseFlashCounter > 0) {
            showPauseFlash = true
            delay(250L)
            showPauseFlash = false
        }
    }

    val isCurrentActive = playback.activeItem?.id == item.id

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (isActivePage && exoPlayer != null) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    view.resizeMode = when (playback.aspectRatio) {
                        AspectRatioOption.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                        AspectRatioOption.FILL -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        AspectRatioOption.STRETCH -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                        AspectRatioOption.RATIO_16_9 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH
                        AspectRatioOption.RATIO_4_3 -> AspectRatioFrameLayout.RESIZE_MODE_FIXED_HEIGHT
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // Single-tap Play/Pause anywhere & Double-tap ±10s seek
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(item.id, isCurrentActive, playback.isPlaying) {
                    detectTapGestures(
                        onTap = {
                            val wasPlaying = isCurrentActive && playback.isPlaying
                            vm.playback.togglePlayPause()
                            if (wasPlaying) {
                                pauseFlashCounter++
                            }
                            onSingleTapVideo()
                        },
                        onDoubleTap = { offset ->
                            if (offset.x < size.width / 2f) vm.playback.seekBy(-10_000L)
                            else vm.playback.seekBy(10_000L)
                        }
                    )
                }
        )

        // Adaptive Hidden Brightness / Volume Gesture Zones
        if (!isInPip) {
            if (navDirection == NavDirection.VERTICAL) {
                // Vertical pager -> avoid vertical conflict by dragging horizontally in Top Half (Brightness) / Bottom Half (Volume)
                Column(modifier = Modifier.fillMaxSize().padding(bottom = 44.dp)) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectHorizontalDragGestures(
                                    onDragEnd = { gestureNumericValue = null },
                                    onDragCancel = { gestureNumericValue = null }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val delta = (dragAmount / size.width.toFloat().coerceAtLeast(1f)) * 1.25f
                                    brightnessLevel = (brightnessLevel + delta).coerceIn(0.01f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightnessLevel
                                        win.attributes = lp
                                    }
                                    gestureNumericValue = (brightnessLevel * 100f).roundToInt().coerceIn(0, 100)
                                }
                            }
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                var volFloat = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                                detectHorizontalDragGestures(
                                    onDragEnd = { gestureNumericValue = null },
                                    onDragCancel = { gestureNumericValue = null }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val delta = (dragAmount / size.width.toFloat().coerceAtLeast(1f)) * maxVol * 1.4f
                                    volFloat = (volFloat + delta).coerceIn(0f, maxVol.toFloat())
                                    val targetVol = volFloat.roundToInt().coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    gestureNumericValue = ((targetVol.toFloat() / maxVol) * 100f).roundToInt().coerceIn(0, 100)
                                }
                            }
                    )
                }
            } else {
                // Horizontal pager -> Left-edge vertical drag = Brightness, Right-edge vertical drag = Volume
                Row(modifier = Modifier.fillMaxSize().padding(bottom = 44.dp)) {
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragEnd = { gestureNumericValue = null },
                                    onDragCancel = { gestureNumericValue = null }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val delta = (-dragAmount / size.height.toFloat().coerceAtLeast(1f)) * 1.3f
                                    brightnessLevel = (brightnessLevel + delta).coerceIn(0.01f, 1.0f)
                                    activity?.window?.let { win ->
                                        val lp = win.attributes
                                        lp.screenBrightness = brightnessLevel
                                        win.attributes = lp
                                    }
                                    gestureNumericValue = (brightnessLevel * 100f).roundToInt().coerceIn(0, 100)
                                }
                            }
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .fillMaxHeight()
                            .pointerInput(Unit) {
                                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                var volFloat = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                                detectVerticalDragGestures(
                                    onDragEnd = { gestureNumericValue = null },
                                    onDragCancel = { gestureNumericValue = null }
                                ) { change, dragAmount ->
                                    change.consume()
                                    val delta = (-dragAmount / size.height.toFloat().coerceAtLeast(1f)) * maxVol * 1.4f
                                    volFloat = (volFloat + delta).coerceIn(0f, maxVol.toFloat())
                                    val targetVol = volFloat.roundToInt().coerceIn(0, maxVol)
                                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetVol, 0)
                                    gestureNumericValue = ((targetVol.toFloat() / maxVol) * 100f).roundToInt().coerceIn(0, 100)
                                }
                            }
                    )
                }
            }
        }

        // Brief ~250ms Pause flash ONLY on pause (zero icon on unpause)
        AnimatedVisibility(
            visible = showPauseFlash && !isInPip,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center)
        ) {
            Icon(
                imageVector = Icons.Rounded.Pause,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.88f),
                modifier = Modifier.size(64.dp)
            )
        }

        // Bare transparent 0..100 integer Brightness/Volume HUD (no box, no icon, no %)
        gestureNumericValue?.let { value ->
            Text(
                text = value.toString(),
                color = Color.White,
                style = TextStyle(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    shadow = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 6f)
                ),
                modifier = Modifier.align(Alignment.Center)
            )
        }

        // Bottom Instagram-Reels ultra-thin scrubber (NO dot indicator) + centered `pos | dur` directly above it
        if (!isInPip) {
            val duration = if (isCurrentActive && playback.durationMs > 0L) playback.durationMs else item.durationMs.coerceAtLeast(1L)
            val pos = if (isCurrentActive) playback.positionMs.coerceIn(0L, duration) else 0L
            val fraction = (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AnimatedVisibility(visible = toolbarVisible, enter = fadeIn(), exit = fadeOut()) {
                    Text(
                        text = "${NaturalSort.formatDuration(pos)} | ${NaturalSort.formatDuration(duration)}",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall.copy(
                            shadow = Shadow(Color.Black.copy(alpha = 0.75f), Offset(0f, 1f), 4f)
                        ),
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(bottom = 2.dp)
                    )
                }

                // 24dp touch target wrapping ultra-thin 2.5dp bar with zero thumb dot
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .pointerInput(duration) {
                            detectTapGestures { tapOffset ->
                                val targetFrac = (tapOffset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                vm.playback.seekTo((targetFrac * duration).toLong())
                            }
                        }
                        .pointerInput(duration) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val targetFrac = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                vm.playback.seekTo((targetFrac * duration).toLong())
                            }
                        },
                    contentAlignment = Alignment.BottomStart
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(Color.White.copy(alpha = 0.28f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(2.5.dp)
                                .background(DoomColors.VideoScrubberBlue)
                        )
                    }
                }
            }
        }
    }
}
