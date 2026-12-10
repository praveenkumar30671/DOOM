package com.doom.media.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.MediaRecord
import com.doom.media.model.NaturalSort
import com.doom.media.model.ThumbnailQuality
import com.doom.media.playback.AudioModeCycle
import com.doom.media.playback.PlaybackUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.components.ThumbnailImage
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Audio Player:
 * - Square-fit album artwork inside rounded box
 * - Center transport row: Speed — Transparent Play/Pause — Single Mode button (NO Forward/Backward icons!)
 * - Instagram-Reels style ultra-thin bottom scrubber right above gesture nav bar with vertical position tick + centered `pos | dur`
 * - Horizontal scrollable utility bar ordered: Fav -> Ringtone -> Bookmark -> Sleep -> Share -> Equalizer -> Queue
 * - Tapping background toggles disappearing Top Bar chrome
 */
@Composable
fun AudioPlayerContent(
    item: MediaRecord,
    isActivePage: Boolean,
    playback: PlaybackUiState,
    vm: DoomViewModel,
    onToggleChrome: () -> Unit
) {
    val isCurrentActive = playback.activeItem?.id == item.id
    val displayItem = if (isCurrentActive) (playback.activeItem ?: item) else item
    var showSleepMenu by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onToggleChrome() })
            }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                // Square-fit album cover
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.68f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    ThumbnailImage(
                        item = displayItem,
                        thumbnailEngine = vm.thumbnailEngine,
                        quality = ThumbnailQuality.HIGH,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Title / Artist / Album
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = displayItem.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = listOfNotNull(displayItem.artist, displayItem.album)
                            .filter { it.isNotBlank() && it != "<unknown>" }
                            .joinToString(" · ")
                            .ifBlank { displayItem.folderName },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Center Transport Row: Speed — Transparent Play/Pause — Single Cycling Mode Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box {
                        TextButton(onClick = { showSpeedMenu = true }) {
                            Text(
                                text = "${playback.speed}x",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                            listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("${s}x") },
                                    onClick = { showSpeedMenu = false; vm.playback.setPlaybackSpeed(s) }
                                )
                            }
                        }
                    }

                    // Uncolored transparent Play/Pause
                    IconButton(
                        onClick = { vm.playback.togglePlayPause() },
                        modifier = Modifier.size(64.dp)
                    ) {
                        Icon(
                            imageVector = if (isCurrentActive && playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = "Play / Pause",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(44.dp)
                        )
                    }

                    // Single Cycling Mode icon (Sequence -> Loop All -> Loop One -> Shuffle)
                    IconButton(onClick = {
                        vm.playback.cycleSingleAudioMode()
                    }) {
                        val mode = playback.audioModeCycle
                        val modeIcon = when (mode) {
                            AudioModeCycle.SHUFFLE -> Icons.Rounded.Shuffle
                            AudioModeCycle.REPEAT_ONE -> Icons.Rounded.RepeatOne
                            AudioModeCycle.REPEAT_ALL, AudioModeCycle.SEQUENCE -> Icons.Rounded.Repeat
                        }
                        Icon(
                            imageVector = modeIcon,
                            contentDescription = mode.label,
                            tint = if (mode == AudioModeCycle.SEQUENCE) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary
                        )
                    }
                }

                // Horizontally scrollable utility bar strictly ordered:
                // Fav -> Ringtone -> Bookmark -> Sleep -> Share -> Equalizer -> Queue
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.toggleFavorites(listOf(displayItem)) }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                imageVector = if (displayItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = "Favorite",
                                tint = if (displayItem.isFavorite) Color(0xFFEF4444) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { vm.setAsRingtone(displayItem) }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = "Set Ringtone")
                        }
                        IconButton(
                            onClick = {
                                scope.launch {
                                    vm.prefsRepo.addBookmark(displayItem.id, playback.positionMs, "Note @ ${NaturalSort.formatDuration(playback.positionMs)}")
                                    vm.emitMsg("Saved audio bookmark")
                                }
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Bookmark")
                        }
                        Box {
                            IconButton(onClick = { showSleepMenu = true }, modifier = Modifier.size(38.dp)) {
                                Icon(
                                    Icons.Rounded.Bedtime,
                                    contentDescription = "Sleep Timer",
                                    tint = if (playback.sleepTimerRemainingSec > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            DropdownMenu(expanded = showSleepMenu, onDismissRequest = { showSleepMenu = false }) {
                                listOf(0 to "Off", 15 to "15 min", 30 to "30 min", 60 to "60 min").forEach { (mins, lbl) ->
                                    DropdownMenuItem(
                                        text = { Text(lbl) },
                                        onClick = {
                                            showSleepMenu = false
                                            vm.playback.setSleepTimerMinutes(mins)
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { vm.shareItems(listOf(displayItem)) }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share")
                        }
                        IconButton(onClick = { vm.setEqualizerSheetVisible(true) }, modifier = Modifier.size(38.dp)) {
                            Icon(
                                Icons.Rounded.Equalizer,
                                contentDescription = "Equalizer",
                                tint = if (playback.equalizerEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { vm.setQueueSheetVisible(true) }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, contentDescription = "Queue")
                        }
                    }
                }
            }

            // Bottom Instagram-Reels ultra-thin scrubber with vertical position tick + centered `pos | dur`
            val dur = if (isCurrentActive && playback.durationMs > 0L) playback.durationMs else displayItem.durationMs.coerceAtLeast(1L)
            val pos = if (isCurrentActive) playback.positionMs.coerceIn(0L, dur) else 0L
            val fraction = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(bottom = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "${NaturalSort.formatDuration(pos)} | ${NaturalSort.formatDuration(dur)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(2.dp))
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(22.dp)
                        .pointerInput(dur) {
                            detectTapGestures { tapOffset ->
                                val f = (tapOffset.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                vm.playback.seekTo((f * dur).toLong())
                            }
                        }
                        .pointerInput(dur) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                val f = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                vm.playback.seekTo((f * dur).toLong())
                            }
                        },
                    contentAlignment = Alignment.BottomStart
                ) {
                    val widthPx = constraints.maxWidth.toFloat()
                    val tickX = (fraction * widthPx).roundToInt().coerceIn(0, maxOf(0, constraints.maxWidth - 6))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp)
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(2.5.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    // Vertical position tick marker
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(tickX, 0) }
                            .width(2.5.dp)
                            .height(12.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(1.dp))
                    )
                }
            }
        }
    }
}
