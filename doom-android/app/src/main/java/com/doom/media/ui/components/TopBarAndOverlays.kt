package com.doom.media.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.data.storage.ThumbnailEngine
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.ThumbnailQuality
import com.doom.media.model.TopZoneFilter
import com.doom.media.playback.PlaybackUiState
import kotlin.math.roundToInt

/**
 * Fixed Home Upper Toolbar:
 * - Top-left: DOOM app name + directly beneath it: folders count [folder icon] / files count
 * - Right: proper GridView icon, List icon, File Manager folder icon, Refresh, Search, Settings
 */
@Composable
fun DoomHomeTopBar(
    folderCount: Int,
    fileCount: Int,
    showCounts: Boolean,
    layoutMode: HomeLayoutMode,
    isScanning: Boolean,
    onSelectLayout: (HomeLayoutMode) -> Unit,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "DOOM",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                    if (showCounts) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "$folderCount",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Icon(
                                imageVector = Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "/ $fileCount",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Proper 2x2 rounded-squares Grid icon
                IconButton(
                    onClick = { onSelectLayout(HomeLayoutMode.GRID) },
                    modifier = Modifier.size(36.dp)
                ) {
                    val active = layoutMode == HomeLayoutMode.GRID
                    Icon(
                        imageVector = Icons.Rounded.GridView,
                        contentDescription = "Grid Mode",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // List Mode (AutoMirrored 3 lines)
                IconButton(
                    onClick = { onSelectLayout(HomeLayoutMode.LIST) },
                    modifier = Modifier.size(36.dp)
                ) {
                    val active = layoutMode == HomeLayoutMode.LIST
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = "List Mode",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // File Manager Mode
                IconButton(
                    onClick = { onSelectLayout(HomeLayoutMode.FILE_MANAGER) },
                    modifier = Modifier.size(36.dp)
                ) {
                    val active = layoutMode == HomeLayoutMode.FILE_MANAGER
                    Icon(
                        imageVector = Icons.Rounded.Folder,
                        contentDescription = "File Manager",
                        tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onRefresh, modifier = Modifier.size(36.dp)) {
                    if (isScanning) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh Storage",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                IconButton(onClick = onSearch, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconButton(onClick = onSettings, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Settings,
                        contentDescription = "Settings",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
fun TopCategoryZone(
    selected: TopZoneFilter,
    onSelect: (TopZoneFilter) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TopZoneFilter.entries.forEach { cat ->
            val active = cat == selected
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (active) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceVariant
                    )
                    .border(
                        width = 1.dp,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .clickable { onSelect(cat) }
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    text = cat.label,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun SlimRightEdgeScrollbar(
    firstVisibleIndex: Int,
    totalCount: Int,
    onScrubToIndex: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (totalCount < 20) return
    var trackHeightPx by remember { mutableIntStateOf(1) }
    val thumbHeightDp = 40.dp
    val fraction = (firstVisibleIndex.toFloat() / (totalCount - 1).coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .width(16.dp)
            .fillMaxHeight()
            .padding(vertical = 8.dp, horizontal = 4.dp)
            .onSizeChanged { trackHeightPx = it.height.coerceAtLeast(1) }
            .pointerInput(totalCount) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    val f = (change.position.y / trackHeightPx.toFloat()).coerceIn(0f, 1f)
                    val target = (f * (totalCount - 1)).roundToInt().coerceIn(0, totalCount - 1)
                    onScrubToIndex(target)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .width(3.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
        )
        val maxOffset = (trackHeightPx - 85).coerceAtLeast(0)
        Box(
            modifier = Modifier
                .offset { IntOffset(0, (fraction * maxOffset).roundToInt()) }
                .align(Alignment.TopCenter)
                .width(5.dp)
                .height(thumbHeightDp)
                .clip(RoundedCornerShape(2.5.dp))
                .background(MaterialTheme.colorScheme.primary)
        )
    }
}

/**
 * Current Playing Card (MiniPlayer):
 * - NO play icon overlay on the thumbnail
 * - Previous, Play/Pause, Next, Close + exact live synced progress bar
 */
@Composable
fun MiniPlaybackBar(
    playback: PlaybackUiState,
    thumbnailEngine: ThumbnailEngine,
    onOpenNowPlaying: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val active = playback.activeItem ?: return
    Surface(
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline)
            .clickable { onOpenNowPlaying() }
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ThumbnailImage(
                    item = active,
                    thumbnailEngine = thumbnailEngine,
                    quality = ThumbnailQuality.FAST,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(6.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = active.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = active.artist?.takeIf { it.isNotBlank() && it != "<unknown>" } ?: active.folderName,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onPrevious, modifier = Modifier.size(34.dp)) {
                    Icon(imageVector = Icons.Rounded.SkipPrevious, contentDescription = "Previous")
                }
                IconButton(onClick = onTogglePlayPause, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (playback.isPlaying) "Pause" else "Play"
                    )
                }
                IconButton(onClick = onNext, modifier = Modifier.size(34.dp)) {
                    Icon(imageVector = Icons.Rounded.SkipNext, contentDescription = "Next")
                }
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(imageVector = Icons.Rounded.Close, contentDescription = "Stop", modifier = Modifier.size(18.dp))
                }
            }
            val progress = if (playback.durationMs > 0L) {
                (playback.positionMs.toFloat() / playback.durationMs.toFloat()).coerceIn(0f, 1f)
            } else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.5.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress)
                        .height(2.5.dp)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
        }
    }
}
