package com.doom.media.ui.screens

import android.app.Activity
import android.content.pm.ActivityInfo
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.AspectRatioOption
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.model.NavDirection
import com.doom.media.model.OrientationOption
import com.doom.media.model.RepeatModeOption
import com.doom.media.playback.PlaybackUiState
import com.doom.media.ui.DoomUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.PendingOperationMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private val TEXT_EDITABLE_EXTS = setOf(
    "txt", "md", "json", "xml", "yaml", "yml", "csv", "tsv", "log",
    "kt", "java", "py", "js", "ts", "tsx", "jsx", "c", "cpp", "h",
    "html", "css", "sh", "sql", "ini", "conf", "toml"
)

/**
 * Shared Viewer Navigation Engine:
 * - Disappearing Top Zone on ALL 4 viewer types (Back + Title + Info + Settings)
 * - Bottom 40% scrollable Info Sheet shrinking media cleanly above it (tap Name inside Info to Rename!)
 * - Per-type Settings Bottom Sheet
 * - Ultra-transparent horizontally scrollable floating bars (Video ~2s auto-hide, Image/Doc ~4s)
 */
@Composable
fun ViewerHostScreen(
    queue: List<MediaRecord>,
    initialIndex: Int,
    sourceTitle: String,
    isVaultPreview: Boolean,
    state: DoomUiState,
    playback: PlaybackUiState,
    vm: DoomViewModel,
    onEnterPip: () -> Unit
) {
    val liveQueue = remember(queue, state.allMedia, state.trashedMedia, state.vaultItems) {
        val lookup = (state.allMedia + state.trashedMedia).associateBy { it.id }
        queue.map { lookup[it.id] ?: it }
    }
    val safeQueue = liveQueue.ifEmpty { return }
    val clampedStart = initialIndex.coerceIn(0, safeQueue.lastIndex)
    val pagerState = rememberPagerState(initialPage = clampedStart, pageCount = { safeQueue.size })
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context as? Activity

    val activeItem = safeQueue[pagerState.currentPage.coerceIn(0, safeQueue.lastIndex)]
    val isDocOrCode = activeItem.mediaType == MediaType.DOCUMENT || activeItem.mediaType == MediaType.CODE

    var imageRotationDeg by remember(activeItem.id) { mutableFloatStateOf(0f) }
    var isEditingImage by remember(activeItem.id) { mutableStateOf(false) }
    var isEditingText by remember(activeItem.id) { mutableStateOf(false) }
    var showDocSearchBar by remember(activeItem.id) { mutableStateOf(false) }
    var shotToken by remember { mutableIntStateOf(0) }
    var longShotToken by remember { mutableIntStateOf(0) }
    var showVideoSpeedMenu by remember { mutableStateOf(false) }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.currentPage }
            .distinctUntilChanged()
            .collect { page ->
                isEditingImage = false
                isEditingText = false
                showDocSearchBar = false
                vm.setViewerPageIndex(safeQueue, page)
            }
    }

    // Auto-hide toolbar (faster in Video ~2s vs configured ~4s on Image/Doc/Audio)
    val hasSheetOpen = state.viewerInfoSheetItem != null ||
        state.viewerSettingsSheetItem != null ||
        state.showEqualizerSheet ||
        state.showQueueSheet ||
        isEditingImage ||
        isEditingText ||
        showDocSearchBar

    LaunchedEffect(state.isViewerToolbarVisible, pagerState.currentPage, hasSheetOpen, activeItem.mediaType) {
        if (state.isViewerToolbarVisible && !state.isInPip && !hasSheetOpen) {
            val timeout = if (activeItem.mediaType == MediaType.VIDEO) 2000L else state.settings.floatingBarTimeoutMs
            delay(timeout)
            vm.setViewerToolbarVisible(false)
        }
    }

    val pagerScrollEnabled = !isDocOrCode && !isEditingImage && !isEditingText

    val handleMediaTap: () -> Unit = {
        if (state.viewerInfoSheetItem != null) {
            vm.showViewerInfoSheet(null)
        } else {
            vm.setViewerToolbarVisible(!state.isViewerToolbarVisible)
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // Primary media area: shrinks cleanly to 60% above bottom Info sheet when Info is open
        Box(
            modifier = Modifier
                .weight(if (state.viewerInfoSheetItem != null) 0.6f else 1f)
                .fillMaxWidth()
        ) {
            val pageContent: @Composable (Int) -> Unit = { pageIdx ->
                val item = safeQueue[pageIdx]
                val isCurrent = pageIdx == pagerState.currentPage
                when (item.mediaType) {
                    MediaType.IMAGE -> ImageViewerContent(
                        item = item,
                        rotationDeg = if (isCurrent) imageRotationDeg else 0f,
                        isEditing = isCurrent && isEditingImage,
                        onToggleChrome = handleMediaTap,
                        onFinishEdit = { isEditingImage = false },
                        onSaveEditedBitmap = { bmp, replace ->
                            isEditingImage = false
                            vm.saveEditedImage(item, bmp, replace)
                        }
                    )

                    MediaType.VIDEO -> VideoPlayerContent(
                        item = item,
                        isActivePage = isCurrent,
                        isInPip = state.isInPip,
                        navDirection = state.settings.viewerNavDirection,
                        toolbarVisible = state.isViewerToolbarVisible,
                        playback = playback,
                        vm = vm,
                        onSingleTapVideo = {
                            if (state.viewerInfoSheetItem != null) {
                                vm.showViewerInfoSheet(null)
                            } else {
                                vm.setViewerToolbarVisible(true)
                            }
                        }
                    )

                    MediaType.AUDIO -> AudioPlayerContent(
                        item = item,
                        isActivePage = isCurrent,
                        playback = playback,
                        vm = vm,
                        onToggleChrome = handleMediaTap
                    )

                    MediaType.DOCUMENT, MediaType.CODE -> DocumentCodeViewerContent(
                        item = item,
                        hasPreviousFile = pageIdx > 0,
                        hasNextFile = pageIdx < safeQueue.lastIndex,
                        showSearchBar = isCurrent && showDocSearchBar,
                        isEditingText = isCurrent && isEditingText,
                        screenshotRequestToken = if (isCurrent) shotToken else 0,
                        longScreenshotRequestToken = if (isCurrent) longShotToken else 0,
                        onCloseSearchBar = { showDocSearchBar = false },
                        onFinishEdit = { isEditingText = false },
                        onSaveEditedText = { txt, replace ->
                            isEditingText = false
                            vm.saveEditedText(item, txt, replace)
                        },
                        onCaptureScreenshot = { bmp ->
                            vm.saveDocScreenshotAndShare(bmp, item.name)
                        },
                        onPreviousFile = {
                            if (pageIdx > 0) scope.launch { pagerState.animateScrollToPage(pageIdx - 1) }
                        },
                        onNextFile = {
                            if (pageIdx < safeQueue.lastIndex) scope.launch { pagerState.animateScrollToPage(pageIdx + 1) }
                        },
                        onToggleChrome = handleMediaTap
                    )

                    MediaType.APK, MediaType.ARCHIVE -> ArchiveApkInfoContent(
                        item = item,
                        onShare = { vm.shareItems(listOf(item)) }
                    )
                }
            }

            if (state.settings.viewerNavDirection == NavDirection.VERTICAL) {
                VerticalPager(
                    state = pagerState,
                    userScrollEnabled = pagerScrollEnabled,
                    modifier = Modifier.fillMaxSize()
                ) { pageIdx ->
                    pageContent(pageIdx)
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    userScrollEnabled = pagerScrollEnabled,
                    modifier = Modifier.fillMaxSize()
                ) { pageIdx ->
                    pageContent(pageIdx)
                }
            }

            // Disappearing Top Zone on ALL 4 viewer types: Back + File Name + Info (i) + Settings (gear)
            androidx.compose.animation.AnimatedVisibility(
                visible = state.isViewerToolbarVisible && !state.isInPip && !isEditingImage && !isEditingText,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.50f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = { vm.handleBackPress() }, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        Column(modifier = Modifier.weight(1f).padding(horizontal = 4.dp)) {
                            Text(
                                text = activeItem.name,
                                color = Color.White,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "$sourceTitle · ${pagerState.currentPage + 1} / ${safeQueue.size}",
                                color = Color.White.copy(alpha = 0.78f),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = {
                                val next = if (state.viewerInfoSheetItem?.id == activeItem.id) null else activeItem
                                vm.showViewerInfoSheet(next)
                            },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Info,
                                contentDescription = "File Info",
                                tint = if (state.viewerInfoSheetItem != null) MaterialTheme.colorScheme.primary else Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.showViewerSettingsSheet(activeItem) },
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                Icons.Rounded.Settings,
                                contentDescription = "Viewer Settings",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // Ultra-transparent thin horizontally scrollable bottom floating bar (hidden in Audio which has its own bar)
            val showFloatingBar = state.isViewerToolbarVisible &&
                !state.isInPip &&
                activeItem.mediaType != MediaType.AUDIO &&
                !isEditingImage &&
                !isEditingText &&
                state.viewerInfoSheetItem == null

            androidx.compose.animation.AnimatedVisibility(
                visible = showFloatingBar,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = if (activeItem.mediaType == MediaType.VIDEO) 42.dp else 14.dp
                    )
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0x780F172A),
                    shadowElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        when {
                            activeItem.isTrashed -> {
                                BarActionIcon(Icons.Rounded.RestoreFromTrash, "Restore", Color(0xFF4ADE80)) {
                                    vm.restoreFromTrash(listOf(activeItem))
                                    vm.handleBackPress()
                                }
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem), originFromTrash = true)
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem), originFromTrash = true)
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.requestPermanentDelete(listOf(activeItem))
                                    vm.handleBackPress()
                                }
                            }

                            isVaultPreview -> {
                                val vaultEntries = state.vaultItems.filter { it.id == activeItem.id }
                                BarActionIcon(Icons.Rounded.RestoreFromTrash, "Restore", Color(0xFF4ADE80)) {
                                    vm.restoreFromSafe(vaultEntries)
                                    vm.handleBackPress()
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem), originFromVault = true)
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem), originFromVault = true)
                                }
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.deletePermanentlyFromSafe(vaultEntries)
                                    vm.handleBackPress()
                                }
                            }

                            activeItem.mediaType == MediaType.IMAGE -> {
                                BarActionIcon(
                                    if (activeItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    "Favorite",
                                    if (activeItem.isFavorite) Color(0xFFEF4444) else Color.White
                                ) { vm.toggleFavorites(listOf(activeItem)) }
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.RotateRight, "Rotate 90°", Color.White) {
                                    imageRotationDeg = (imageRotationDeg + 90f) % 360f
                                }
                                BarActionIcon(Icons.Rounded.Edit, "Edit Image", Color.White) {
                                    isEditingImage = true
                                }
                                BarActionIcon(Icons.Rounded.Wallpaper, "Wallpaper", Color.White) {
                                    vm.setAsWallpaper(activeItem)
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.PlaylistAdd, "Playlist", Color.White) {
                                    vm.openPlaylistPicker(listOf(activeItem.id))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.Lock, "Move to Private Safe", Color(0xFFFACC15)) {
                                    vm.moveItemsToVault(listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.requestMoveToTrash(listOf(activeItem))
                                }
                            }

                            activeItem.mediaType == MediaType.VIDEO -> {
                                BarActionIcon(Icons.Rounded.PictureInPictureAlt, "PiP", Color.White, onEnterPip)
                                Box {
                                    BarActionIcon(Icons.Rounded.Speed, "Speed (${playback.speed}x)", Color.White) {
                                        showVideoSpeedMenu = true
                                    }
                                    DropdownMenu(expanded = showVideoSpeedMenu, onDismissRequest = { showVideoSpeedMenu = false }) {
                                        listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                                            DropdownMenuItem(
                                                text = { Text("${spd}x") },
                                                onClick = { showVideoSpeedMenu = false; vm.playback.setPlaybackSpeed(spd) }
                                            )
                                        }
                                    }
                                }
                                BarActionIcon(
                                    if (playback.repeatMode == RepeatModeOption.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    "Repeat",
                                    if (playback.repeatMode != RepeatModeOption.OFF) MaterialTheme.colorScheme.primary else Color.White
                                ) { vm.playback.cycleRepeatMode() }
                                BarActionIcon(
                                    Icons.Rounded.Shuffle,
                                    "Shuffle",
                                    if (playback.shuffleEnabled) MaterialTheme.colorScheme.primary else Color.White
                                ) { vm.playback.toggleShuffle() }
                                BarActionIcon(
                                    if (activeItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    "Favorite",
                                    if (activeItem.isFavorite) Color(0xFFEF4444) else Color.White
                                ) { vm.toggleFavorites(listOf(activeItem)) }
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.Lock, "Move to Private Safe", Color(0xFFFACC15)) {
                                    vm.moveItemsToVault(listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.requestMoveToTrash(listOf(activeItem))
                                }
                                BarActionIcon(
                                    if (playback.isMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                    if (playback.isMuted) "Unmute" else "Mute",
                                    if (playback.isMuted) Color(0xFFF87171) else Color.White
                                ) {
                                    val muted = vm.playback.toggleMute()
                                    vm.updateSettings { it.copy(videoMuted = muted) }
                                }
                            }

                            isDocOrCode -> {
                                val ext = activeItem.name.substringAfterLast('.', "").lowercase()
                                val canEditText = ext in TEXT_EDITABLE_EXTS || activeItem.mediaType == MediaType.CODE
                                BarActionIcon(Icons.Rounded.Search, "Find", Color.White) {
                                    showDocSearchBar = !showDocSearchBar
                                }
                                if (canEditText) {
                                    BarActionIcon(Icons.Rounded.Edit, "Edit Text", Color.White) {
                                        isEditingText = true
                                    }
                                }
                                BarActionIcon(Icons.Rounded.Screenshot, "Save Page Screenshot", Color.White) {
                                    shotToken++
                                }
                                BarActionIcon(Icons.Rounded.AutoAwesomeMotion, "Long Screenshot", Color.White) {
                                    longShotToken++
                                }
                                BarActionIcon(
                                    if (activeItem.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    "Favorite",
                                    if (activeItem.isFavorite) Color(0xFFEF4444) else Color.White
                                ) { vm.toggleFavorites(listOf(activeItem)) }
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.Lock, "Move to Private Safe", Color(0xFFFACC15)) {
                                    vm.moveItemsToVault(listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.requestMoveToTrash(listOf(activeItem))
                                }
                            }

                            else -> {
                                BarActionIcon(Icons.Rounded.Share, "Share", Color.White) {
                                    vm.shareItems(listOf(activeItem))
                                }
                                BarActionIcon(Icons.AutoMirrored.Rounded.DriveFileMove, "Move", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.ContentCopy, "Copy", Color.White) {
                                    vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(activeItem))
                                }
                                BarActionIcon(Icons.Rounded.DeleteOutline, "Delete", Color(0xFFF87171)) {
                                    vm.requestMoveToTrash(listOf(activeItem))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Bottom 40% Info Sheet (file stays scaled cleanly above it; tapping filename opens Rename)
        state.viewerInfoSheetItem?.let { infoItem ->
            Surface(
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 4.dp,
                modifier = Modifier
                    .weight(0.4f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "File Info",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { vm.showViewerInfoSheet(null) }) {
                            Text("Close")
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(8.dp))

                    // Tapping filename opens Rename directly inside Info sheet
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !isVaultPreview && !infoItem.isTrashed) {
                                vm.openRenameDialog(infoItem)
                            }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Name (tap to rename)", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            Text(infoItem.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        }
                        if (!isVaultPreview && !infoItem.isTrashed) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Rename", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        }
                    }

                    InfoRow("Folder", infoItem.folderName)
                    InfoRow("Path", infoItem.filePath ?: infoItem.relativePath)
                    InfoRow("Size", NaturalSort.formatBytes(infoItem.sizeBytes))
                    if (infoItem.width > 0 && infoItem.height > 0) {
                        InfoRow("Resolution", "${infoItem.width} × ${infoItem.height}")
                    }
                    if (infoItem.durationMs > 0L) {
                        InfoRow("Duration", NaturalSort.formatDuration(infoItem.durationMs))
                    }
                    InfoRow("MIME", infoItem.mimeType)
                    InfoRow("Modified", DateFormat.getDateTimeInstance().format(Date(infoItem.dateModified)))
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }

    // Per-Type Viewer Settings Sheet
    state.viewerSettingsSheetItem?.let { settingsTarget ->
        PerTypeViewerSettingsSheet(
            item = settingsTarget,
            state = state,
            playback = playback,
            vm = vm,
            activity = activity,
            onRotateImage = { imageRotationDeg = (imageRotationDeg + 90f) % 360f },
            onToggleDocSearch = { showDocSearchBar = !showDocSearchBar },
            onDismiss = { vm.showViewerSettingsSheet(null) }
        )
    }
}

@Composable
private fun BarActionIcon(
    icon: ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick, modifier = Modifier.size(36.dp)) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerTypeViewerSettingsSheet(
    item: MediaRecord,
    state: DoomUiState,
    playback: PlaybackUiState,
    vm: DoomViewModel,
    activity: Activity?,
    onRotateImage: () -> Unit,
    onToggleDocSearch: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = when (item.mediaType) {
                    MediaType.IMAGE -> "Image Settings"
                    MediaType.VIDEO -> "Video Settings"
                    MediaType.AUDIO -> "Audio Settings"
                    MediaType.DOCUMENT, MediaType.CODE -> "Document Settings"
                    else -> "Viewer Settings"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(10.dp))

            Text("Swipe Navigation", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                NavDirection.entries.forEach { dir ->
                    FilterChip(
                        selected = state.settings.viewerNavDirection == dir,
                        onClick = { vm.updateSettings { it.copy(viewerNavDirection = dir) } },
                        label = { Text(dir.name.lowercase().replaceFirstChar { it.uppercase() }) }
                    )
                }
            }

            when (item.mediaType) {
                MediaType.IMAGE -> {
                    Text("Floating Bar Auto-Hide", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        listOf(2000L to "2s", 4000L to "4s", 6000L to "6s").forEach { (ms, lbl) ->
                            FilterChip(
                                selected = state.settings.floatingBarTimeoutMs == ms,
                                onClick = { vm.updateSettings { it.copy(floatingBarTimeoutMs = ms) } },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = { onRotateImage(); onDismiss() },
                            label = { Text("Rotate 90°") }
                        )
                        FilterChip(
                            selected = false,
                            onClick = { vm.setAsWallpaper(item); onDismiss() },
                            label = { Text("Set Wallpaper") }
                        )
                    }
                }

                MediaType.VIDEO -> {
                    Text("Speed (${playback.speed}x)", style = MaterialTheme.typography.titleMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp)
                    ) {
                        listOf(0.5f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            FilterChip(
                                selected = playback.speed == spd,
                                onClick = { vm.playback.setPlaybackSpeed(spd) },
                                label = { Text("${spd}x") }
                            )
                        }
                    }

                    Text("Aspect Ratio", style = MaterialTheme.typography.titleMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp)
                    ) {
                        AspectRatioOption.entries.forEach { ratio ->
                            FilterChip(
                                selected = playback.aspectRatio == ratio,
                                onClick = { vm.playback.setAspectRatio(ratio) },
                                label = { Text(ratio.label) }
                            )
                        }
                    }

                    Text("Orientation", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        OrientationOption.entries.forEach { opt ->
                            FilterChip(
                                selected = state.settings.defaultOrientation == opt,
                                onClick = {
                                    vm.updateSettings { it.copy(defaultOrientation = opt) }
                                    activity?.requestedOrientation = when (opt) {
                                        OrientationOption.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                                        OrientationOption.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                                        OrientationOption.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                                    }
                                },
                                label = { Text(opt.label) }
                            )
                        }
                    }
                }

                MediaType.AUDIO -> {
                    Text("Audio Speed (${playback.speed}x)", style = MaterialTheme.typography.titleMedium)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp)
                    ) {
                        listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f).forEach { spd ->
                            FilterChip(
                                selected = playback.speed == spd,
                                onClick = { vm.playback.setPlaybackSpeed(spd) },
                                label = { Text("${spd}x") }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        FilterChip(
                            selected = playback.equalizerEnabled,
                            onClick = { onDismiss(); vm.setEqualizerSheetVisible(true) },
                            label = { Text("Equalizer") },
                            leadingIcon = { Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(16.dp)) }
                        )
                        FilterChip(
                            selected = true,
                            onClick = { vm.playback.cycleSingleAudioMode() },
                            label = { Text("Mode: ${playback.audioModeCycle.label}") }
                        )
                    }
                }

                MediaType.DOCUMENT, MediaType.CODE -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                        FilterChip(
                            selected = false,
                            onClick = { onToggleDocSearch(); onDismiss() },
                            label = { Text("Find Word in Document") }
                        )
                    }
                }

                else -> {}
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}
