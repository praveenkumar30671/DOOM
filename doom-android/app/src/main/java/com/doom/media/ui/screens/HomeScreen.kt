package com.doom.media.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.data.storage.ThumbnailEngine
import com.doom.media.model.AlbumPreviewStyle
import com.doom.media.model.DirectoryEntry
import com.doom.media.model.FolderSummary
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.model.SortOption
import com.doom.media.model.TopZoneFilter
import com.doom.media.ui.DoomRoute
import com.doom.media.ui.DoomUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.PendingOperationMode
import com.doom.media.ui.components.DoomHomeTopBar
import com.doom.media.ui.components.SlimRightEdgeScrollbar
import com.doom.media.ui.components.ThumbnailImage
import com.doom.media.ui.components.TopCategoryZone
import com.doom.media.ui.components.iconForMediaType
import com.doom.media.ui.components.tintForMediaType
import com.doom.media.ui.theme.DoomColors
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
    state: DoomUiState,
    vm: DoomViewModel,
    onRequestSafTree: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        val totalFiles = state.organizedFolders.allOrderedFolders.sumOf { it.items.size }
        val totalFolders = state.organizedFolders.allOrderedFolders.size

        DoomHomeTopBar(
            folderCount = totalFolders,
            fileCount = totalFiles,
            showCounts = state.settings.showFolderCounts,
            layoutMode = state.layoutMode,
            isScanning = state.isScanning,
            onSelectLayout = { vm.setLayoutMode(it) },
            onRefresh = { vm.triggerIncrementalScan() },
            onSearch = { vm.navigateTo(DoomRoute.Search) },
            onSettings = { vm.navigateTo(DoomRoute.Settings) }
        )

        // Top Category Zone (Visible in Grid & List; hidden in File Manager mode)
        if (state.layoutMode != HomeLayoutMode.FILE_MANAGER && state.settings.showTopZone) {
            TopCategoryZone(
                selected = state.topZoneFilter,
                onSelect = { vm.setTopZoneFilter(it) }
            )
        }

        // Horizontal Left/Right swipe switches cleanly across Grid <-> List <-> File Manager
        var swipeAccumX by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(state.layoutMode) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeAccumX = 0f },
                        onDragEnd = {
                            if (swipeAccumX < -130f) vm.swipeHomeLayout(1)
                            else if (swipeAccumX > 130f) vm.swipeHomeLayout(-1)
                            swipeAccumX = 0f
                        },
                        onDragCancel = { swipeAccumX = 0f }
                    ) { _, dragAmount ->
                        swipeAccumX += dragAmount
                    }
                }
        ) {
            when (state.layoutMode) {
                HomeLayoutMode.GRID -> {
                    when (state.topZoneFilter) {
                        TopZoneFilter.ALL -> HomeGridContent(state, vm)
                        TopZoneFilter.RECENT -> QuickCategoryGrid(
                            title = "Recent Files",
                            items = state.allMedia.filter { !it.isTrashed && !it.isVaulted }.sortedByDescending { it.dateModified }.take(120),
                            state = state,
                            vm = vm
                        )
                        TopZoneFilter.FAVORITES -> QuickCategoryGrid(
                            title = "Favorites",
                            items = state.allMedia.filter { !it.isTrashed && !it.isVaulted && it.isFavorite },
                            state = state,
                            vm = vm
                        )
                        TopZoneFilter.CONTINUE -> QuickCategoryGrid(
                            title = "Continue Watching",
                            items = state.allMedia
                                .filter { !it.isTrashed && !it.isVaulted && it.lastPositionMs > 1500L }
                                .sortedByDescending { it.lastPlayedAt },
                            state = state,
                            vm = vm
                        )
                        else -> HomeGridContent(state, vm)
                    }
                }

                HomeLayoutMode.LIST -> HomeListContent(state, vm)

                HomeLayoutMode.FILE_MANAGER -> FileManagerContent(
                    state = state,
                    vm = vm,
                    onRequestSafTree = onRequestSafTree
                )
            }
        }
    }
}

@Composable
private fun HomeGridContent(state: DoomUiState, vm: DoomViewModel) {
    val organized = state.organizedFolders
    val cols = state.settings.gridColumns.coerceIn(2, 6)
    val saved = state.scrollMemory["home_grid"]
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = saved?.first ?: 0,
        initialFirstVisibleItemScrollOffset = saved?.second ?: 0
    )

    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        vm.saveScrollPosition("home_grid", gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
    }

    val isClipboardActive = state.clipboard != null

    // Right-hand side slider intentionally removed on Home Grid
    LazyVerticalGrid(
        state = gridState,
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 92.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        if (organized.primaryFolders.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "Primary Folders",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
                )
            }
            items(organized.primaryFolders, key = { it.id }, contentType = { "folder_tile" }) { folder ->
                FolderGridTile(
                    folder = folder,
                    thumbnailEngine = vm.thumbnailEngine,
                    settings = state.settings,
                    onClick = { vm.openFolder(folder) }
                )
            }
        }

        if (organized.localGroups.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = "Local Folders",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                )
            }
            organized.localGroups.forEachIndexed { groupIdx, group ->
                item(span = { GridItemSpan(maxLineSpan) }, key = "grp_${group.groupName}") {
                    // Plain background matching Primary/Local typography (no box card!)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = group.groupName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f)
                        )
                        if (isClipboardActive) {
                            IconButton(
                                onClick = { vm.openCreateFolderForGroup(group.groupName) },
                                modifier = Modifier.size(30.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "New Folder in ${group.groupName}",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { vm.moveLocalGroupOrder(group.groupName, moveUp = true) },
                            enabled = groupIdx > 0,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Rounded.KeyboardArrowUp,
                                contentDescription = "Move Up",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        IconButton(
                            onClick = { vm.moveLocalGroupOrder(group.groupName, moveUp = false) },
                            enabled = groupIdx < organized.localGroups.lastIndex,
                            modifier = Modifier.size(30.dp)
                        ) {
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = "Move Down",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                items(group.folders, key = { it.id }, contentType = { "folder_tile" }) { folder ->
                    FolderGridTile(
                        folder = folder,
                        thumbnailEngine = vm.thumbnailEngine,
                        settings = state.settings,
                        onClick = { vm.openFolder(folder) }
                    )
                }
            }
        }

        // Recently Deleted Tile Section at bottom of Home Grid
        item(span = { GridItemSpan(maxLineSpan) }) {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    .clickable { vm.navigateTo(DoomRoute.Trash) }
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Recently Deleted",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "${state.trashedMedia.size} · 30-day retention",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderGridTile(
    folder: FolderSummary,
    thumbnailEngine: ThumbnailEngine,
    settings: com.doom.media.model.AppSettings,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
        ) {
            val previews = folder.previewItems
            if (settings.albumPreviewStyle == AlbumPreviewStyle.COLLAGE_2X2 && previews.size >= 4) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ThumbnailImage(previews[0], thumbnailEngine, settings.thumbnailQuality, Modifier.weight(1f).fillMaxSize())
                        ThumbnailImage(previews[1], thumbnailEngine, settings.thumbnailQuality, Modifier.weight(1f).fillMaxSize())
                    }
                    Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        ThumbnailImage(previews[2], thumbnailEngine, settings.thumbnailQuality, Modifier.weight(1f).fillMaxSize())
                        ThumbnailImage(previews[3], thumbnailEngine, settings.thumbnailQuality, Modifier.weight(1f).fillMaxSize())
                    }
                }
            } else if (previews.isNotEmpty()) {
                ThumbnailImage(
                    item = previews.first(),
                    thumbnailEngine = thumbnailEngine,
                    quality = settings.thumbnailQuality,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Icon(
                    imageVector = Icons.Rounded.Folder,
                    contentDescription = folder.name,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.align(Alignment.Center).size(34.dp)
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = folder.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (settings.showFolderCounts) {
            Text(
                text = "${folder.items.size}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickCategoryGrid(
    title: String,
    items: List<MediaRecord>,
    state: DoomUiState,
    vm: DoomViewModel
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No files in $title", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val cols = state.settings.gridColumns.coerceIn(2, 6)
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        contentPadding = PaddingValues(start = 2.dp, end = 2.dp, top = 4.dp, bottom = 92.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(items, key = { _, it -> it.id }, contentType = { _, _ -> "media_tile" }) { _, item ->
            val selected = item.id in state.selectedIds
            Box(
                modifier = Modifier
                    .aspectRatio(1f)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .combinedClickable(
                        onClick = {
                            if (state.selectedIds.isNotEmpty()) vm.toggleSelection(item.id)
                            else vm.openFileInSharedViewer(item, items, title)
                        },
                        onLongClick = { vm.toggleSelection(item.id) }
                    )
            ) {
                ThumbnailImage(
                    item = item,
                    thumbnailEngine = vm.thumbnailEngine,
                    quality = state.settings.thumbnailQuality,
                    modifier = Modifier.fillMaxSize()
                )
                if (selected) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    )
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * LIST MODE:
 * - Shorter, closer, rounded transparent outlined badges in group colors (Primary shares one consistent color;
 *   Local groups retain their own group color even when dragged/reordered!)
 * - Active selected badge flips to solid filled matte (NO black border!)
 * - Top Category Zone filters WITHIN the currently selected folder badge!
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeListContent(state: DoomUiState, vm: DoomViewModel) {
    val baseFolders = remember(state.organizedFolders, state.settings.customListBadgeOrder) {
        val raw = state.organizedFolders.primaryFolders + state.organizedFolders.localGroups.flatMap { it.folders }
        val rank = state.settings.customListBadgeOrder.withIndex().associate { (i, id) -> id to i }
        raw.sortedWith { a, b ->
            val rA = rank[a.id]
            val rB = rank[b.id]
            when {
                rA != null && rB != null -> rA.compareTo(rB)
                rA != null -> -1
                rB != null -> 1
                else -> 0
            }
        }
    }

    // Assign stable per-group colors so dragging a badge never changes its color
    val localGroupNames = remember(state.organizedFolders) {
        state.organizedFolders.localGroups.map { it.groupName }
    }
    fun colorForFolderBadge(folder: FolderSummary): Color {
        if (folder.isSystemFolder) return DoomColors.PrimaryGroupBadgeColor
        val gIdx = localGroupNames.indexOf(folder.parentGroup).coerceAtLeast(0)
        return DoomColors.LocalGroupBadgePalette[gIdx % DoomColors.LocalGroupBadgePalette.size]
    }

    val mutableBadges = remember(baseFolders) { mutableStateListOf<FolderSummary>().apply { addAll(baseFolders) } }
    var draggedIndex by remember { mutableIntStateOf(-1) }
    var dragDeltaX by remember { mutableFloatStateOf(0f) }

    val selectedId = state.selectedListBadgeId ?: mutableBadges.firstOrNull()?.id ?: "__TRASH__"
    val currentItems = remember(
        selectedId,
        mutableBadges.toList(),
        state.trashedMedia,
        state.topZoneFilter,
        state.settings.defaultFileSort
    ) {
        val rawItems = if (selectedId == "__TRASH__") {
            state.trashedMedia
        } else {
            mutableBadges.firstOrNull { it.id == selectedId }?.items.orEmpty()
        }
        val filtered = when (state.topZoneFilter) {
            TopZoneFilter.FAVORITES -> rawItems.filter { it.isFavorite }
            TopZoneFilter.RECENT -> rawItems.sortedByDescending { it.dateModified }.take(50)
            TopZoneFilter.CONTINUE -> rawItems.filter { it.lastPositionMs > 1500L }.sortedByDescending { it.lastPlayedAt }
            else -> rawItems
        }
        NaturalSort.sortMedia(filtered, state.settings.defaultFileSort)
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            mutableBadges.forEachIndexed { idx, folder ->
                val badgeColor = colorForFolderBadge(folder)
                val isSelected = selectedId == folder.id
                val isDragged = draggedIndex == idx
                val activeTextColor = if (badgeColor.luminance() > 0.5f) Color(0xFF0F172A) else Color.White

                Box(
                    modifier = Modifier
                        .graphicsLayer {
                            translationX = if (isDragged) dragDeltaX else 0f
                            scaleX = if (isDragged) 1.06f else 1f
                            scaleY = if (isDragged) 1.06f else 1f
                        }
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (isSelected) badgeColor else Color.Transparent)
                        .border(
                            width = 1.3.dp,
                            color = badgeColor,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .pointerInput(mutableBadges.size) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = {
                                    draggedIndex = idx
                                    dragDeltaX = 0f
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragDeltaX += dragAmount.x
                                    val stepPx = 110f
                                    if (dragDeltaX > stepPx && draggedIndex < mutableBadges.lastIndex) {
                                        val moving = mutableBadges.removeAt(draggedIndex)
                                        draggedIndex += 1
                                        mutableBadges.add(draggedIndex, moving)
                                        dragDeltaX -= stepPx
                                    } else if (dragDeltaX < -stepPx && draggedIndex > 0) {
                                        val moving = mutableBadges.removeAt(draggedIndex)
                                        draggedIndex -= 1
                                        mutableBadges.add(draggedIndex, moving)
                                        dragDeltaX += stepPx
                                    }
                                },
                                onDragEnd = {
                                    draggedIndex = -1
                                    dragDeltaX = 0f
                                    vm.updateListBadgeOrder(mutableBadges.map { it.id })
                                },
                                onDragCancel = {
                                    draggedIndex = -1
                                    dragDeltaX = 0f
                                }
                            )
                        }
                        .clickable {
                            if (state.clipboard != null) vm.openFolder(folder)
                            else vm.selectListBadge(folder.id)
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${folder.name} (${folder.items.size})",
                        color = if (isSelected) activeTextColor else badgeColor,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Recently Deleted Badge
            val trashSelected = selectedId == "__TRASH__"
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (trashSelected) DoomColors.TrashBadgeBg else Color.Transparent)
                    .border(1.3.dp, DoomColors.TrashBadgeBg, RoundedCornerShape(14.dp))
                    .clickable { vm.selectListBadge("__TRASH__") }
                    .padding(horizontal = 10.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Deleted (${state.trashedMedia.size})",
                    color = if (trashSelected) DoomColors.TrashBadgeFg else MaterialTheme.colorScheme.onSurface,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (currentItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("No matching files", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(start = 12.dp, end = 20.dp, top = 6.dp, bottom = 92.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(currentItems, key = { _, it -> it.id }, contentType = { _, _ -> "list_row" }) { _, item ->
                        val isSelected = item.id in state.selectedIds
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                    else Color.Transparent
                                )
                                .combinedClickable(
                                    onClick = {
                                        if (state.selectedIds.isNotEmpty()) vm.toggleSelection(item.id)
                                        else vm.openFileInSharedViewer(item, currentItems, item.folderName)
                                    },
                                    onLongClick = { vm.toggleSelection(item.id) }
                                )
                                .padding(vertical = 8.dp, horizontal = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ThumbnailImage(
                                item = item,
                                thumbnailEngine = vm.thumbnailEngine,
                                quality = state.settings.thumbnailQuality,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(6.dp))
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val subtitle = buildString {
                                    append(NaturalSort.formatBytes(item.sizeBytes))
                                    if (item.durationMs > 0L) {
                                        append(" · ")
                                        append(NaturalSort.formatDuration(item.durationMs))
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                    }
                }
                SlimRightEdgeScrollbar(
                    firstVisibleIndex = listState.firstVisibleItemIndex,
                    totalCount = currentItems.size,
                    onScrubToIndex = { target -> scope.launch { listState.scrollToItem(target) } },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}

/**
 * FILE MANAGER MODE:
 * - Long-press multi-select for both files AND folders
 * - Compact colored action badges right under Filter Current Directory:
 *   Copy (Blue), Move (Orange), Paste (Green), Cancel (Red)
 * - Category tiles open full shared Viewer & synced Media3 queue!
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileManagerContent(
    state: DoomUiState,
    vm: DoomViewModel,
    onRequestSafTree: () -> Unit
) {
    val active = remember(state.allMedia) { state.allMedia.filter { !it.isTrashed && !it.isVaulted } }
    val photos = remember(active) { active.filter { it.mediaType == MediaType.IMAGE } }
    val videos = remember(active) { active.filter { it.mediaType == MediaType.VIDEO } }
    val audio = remember(active) { active.filter { it.mediaType == MediaType.AUDIO } }
    val docs = remember(active) { active.filter { it.mediaType == MediaType.DOCUMENT || it.mediaType == MediaType.CODE } }
    val apks = remember(active) { active.filter { it.mediaType == MediaType.APK } }
    val archives = remember(active) { active.filter { it.mediaType == MediaType.ARCHIVE } }

    var activeCategoryRecords by remember { mutableStateOf<Pair<String, List<MediaRecord>>?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val filteredEntries = remember(state.fmEntries, state.fmSearchQuery, state.fmSort) {
        val searched = if (state.fmSearchQuery.isBlank()) state.fmEntries else {
            state.fmEntries.filter { it.name.contains(state.fmSearchQuery, ignoreCase = true) }
        }
        val dirs = searched.filter { it.isDirectory }
        val files = searched.filter { !it.isDirectory }
        val sortedFiles = when (state.fmSort) {
            SortOption.NATURAL_ASC -> files.sortedWith { a, b -> NaturalSort.compare(a.name, b.name) }
            SortOption.NAME_DESC -> files.sortedWith { a, b -> NaturalSort.compare(b.name, a.name) }
            SortOption.DATE_MODIFIED_DESC -> files.sortedByDescending { it.dateModified }
            SortOption.DATE_MODIFIED_ASC -> files.sortedBy { it.dateModified }
            SortOption.SIZE_DESC -> files.sortedByDescending { it.sizeBytes }
            SortOption.SIZE_ASC -> files.sortedBy { it.sizeBytes }
            else -> files
        }
        dirs + sortedFiles
    }

    val currentDirMediaQueue = remember(filteredEntries, active) {
        filteredEntries.filter { !it.isDirectory }.map { entry ->
            active.firstOrNull { it.filePath == entry.path } ?: MediaRecord(
                id = "fs_${entry.path.hashCode()}",
                name = entry.name,
                mimeType = "*/*",
                mediaType = entry.mediaType ?: MediaType.DOCUMENT,
                contentUri = android.net.Uri.fromFile(java.io.File(entry.path)).toString(),
                filePath = entry.path,
                folderId = "fs_${java.io.File(entry.path).parent.orEmpty().hashCode()}",
                folderName = java.io.File(entry.path).parentFile?.name ?: "Storage",
                parentGroup = "Storage",
                isSystemFolder = false,
                relativePath = entry.path,
                sizeBytes = entry.sizeBytes,
                dateModified = entry.dateModified,
                sourceKind = "filesystem"
            )
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(state.storageVolumes, key = { it.id }) { vol ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                    .clickable {
                        if (vol.isAccessible) {
                            activeCategoryRecords = null
                            vm.loadDirectory(vol.path)
                        } else {
                            onRequestSafTree()
                        }
                    }
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val icon = when (vol.kind) {
                            "otg" -> Icons.Rounded.Usb
                            "sd" -> Icons.Rounded.SdStorage
                            else -> Icons.Rounded.Storage
                        }
                        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(vol.name, style = MaterialTheme.typography.titleMedium)
                            val subtitle = if (vol.isAccessible) {
                                "${NaturalSort.formatBytes(vol.usedBytes)} / ${NaturalSort.formatBytes(vol.totalBytes)}"
                            } else {
                                "Tap to connect via Android SAF"
                            }
                            Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (vol.totalBytes > 0L) {
                        Spacer(Modifier.height(8.dp))
                        val frac = (vol.usedBytes.toFloat() / vol.totalBytes.toFloat()).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { frac },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp))
                        )
                    }
                }
            }
        }

        // 6 Category Tiles
        item {
            Text("Categories", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FmCategoryCard("Photos", photos.size, Icons.Rounded.Image, Color(0xFF0284C7), Modifier.weight(1f)) {
                        activeCategoryRecords = "Photos" to photos
                    }
                    FmCategoryCard("Videos", videos.size, Icons.Rounded.VideoLibrary, Color(0xFF7C3AED), Modifier.weight(1f)) {
                        activeCategoryRecords = "Videos" to videos
                    }
                    FmCategoryCard("Audio", audio.size, Icons.Rounded.AudioFile, Color(0xFF16A34A), Modifier.weight(1f)) {
                        activeCategoryRecords = "Audio" to audio
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    FmCategoryCard("Documents", docs.size, Icons.Rounded.Description, Color(0xFFDC2626), Modifier.weight(1f)) {
                        activeCategoryRecords = "Documents" to docs
                    }
                    FmCategoryCard("APKs", apks.size, Icons.Rounded.Android, Color(0xFF65A30D), Modifier.weight(1f)) {
                        activeCategoryRecords = "APKs" to apks
                    }
                    FmCategoryCard("Archives", archives.size, Icons.Rounded.Archive, Color(0xFFD97706), Modifier.weight(1f)) {
                        activeCategoryRecords = "Archives" to archives
                    }
                }
            }
        }

        val categoryView = activeCategoryRecords
        if (categoryView != null) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = { activeCategoryRecords = null }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to Directory")
                    }
                    Text("${categoryView.first} (${categoryView.second.size})", style = MaterialTheme.typography.titleMedium)
                }
            }
            items(categoryView.second, key = { it.id }, contentType = { "fm_cat_item" }) { item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { vm.openFileInSharedViewer(item, categoryView.second, categoryView.first) }
                        .padding(vertical = 8.dp, horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ThumbnailImage(item, vm.thumbnailEngine, state.settings.thumbnailQuality, Modifier.size(44.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("${NaturalSort.formatBytes(item.sizeBytes)} · ${item.folderName}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
            }
        } else {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    IconButton(onClick = {
                        val parent = java.io.File(state.currentFmPath).parent
                        if (!parent.isNullOrBlank()) vm.loadDirectory(parent)
                    }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Parent Directory")
                    }
                    Text(
                        text = state.currentFmPath,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { vm.openCreateFolderForGroup(null) }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New Folder")
                    }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "Sort")
                        }
                        DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                            SortOption.entries.forEach { opt ->
                                DropdownMenuItem(
                                    text = { Text(opt.label) },
                                    onClick = {
                                        showSortMenu = false
                                        vm.setFmSort(opt)
                                    }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = state.fmSearchQuery,
                    onValueChange = { vm.setFmSearchQuery(it) },
                    label = { Text("Filter current directory") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                // Compact color-coded File Manager Copy/Move/Paste/Cancel badges directly beneath Filter Current Directory
                val hasSelection = state.fmSelectedPaths.isNotEmpty()
                val hasClipboard = state.clipboard != null
                if (hasSelection || hasClipboard) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (hasSelection) {
                            FmCompactBadge("Copy (${state.fmSelectedPaths.size})", Color(0xFF2563EB)) {
                                vm.beginFmClipboardCopyOrMove(PendingOperationMode.COPY)
                            }
                            FmCompactBadge("Move (${state.fmSelectedPaths.size})", Color(0xFFF97316)) {
                                vm.beginFmClipboardCopyOrMove(PendingOperationMode.MOVE)
                            }
                        }
                        if (hasClipboard) {
                            FmCompactBadge("Paste (${state.clipboard?.totalCount ?: 0})", Color(0xFF16A34A)) {
                                vm.pasteClipboardIntoCurrentFmDirectory()
                            }
                        }
                        FmCompactBadge("Cancel", Color(0xFFDC2626)) {
                            if (hasSelection) vm.clearSelection()
                            else vm.cancelClipboard()
                        }
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item {
                    Text(
                        text = "Directory empty or restricted by Android storage scope.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            } else {
                items(filteredEntries, key = { it.path }, contentType = { "dir_entry" }) { entry ->
                    val isSelected = entry.path in state.fmSelectedPaths
                    DirectoryEntryRow(
                        entry = entry,
                        isSelected = isSelected,
                        hasAnySelection = state.fmSelectedPaths.isNotEmpty(),
                        currentDirMediaQueue = currentDirMediaQueue,
                        vm = vm
                    )
                }
            }
        }

        // Bottom Private Safe Card
        item {
            Spacer(Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF0F172A),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { vm.navigateTo(DoomRoute.Vault) }
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color(0xFFFACC15))
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Private Safe", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text(
                            if (state.vaultPinConfigured) "PIN Protected Folder" else "Tap to set 6-digit PIN",
                            color = Color(0xFF94A3B8),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FmCompactBadge(label: String, bgColor: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bgColor)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun FmCategoryCard(
    title: String,
    count: Int,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
            .clickable { onClick() }
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
            Text("$count", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DirectoryEntryRow(
    entry: DirectoryEntry,
    isSelected: Boolean,
    hasAnySelection: Boolean,
    currentDirMediaQueue: List<MediaRecord>,
    vm: DoomViewModel
) {
    var menuOpen by remember { mutableStateOf(false) }
    val matchedRecord = remember(entry.path, currentDirMediaQueue) {
        currentDirMediaQueue.firstOrNull { it.filePath == entry.path }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f) else Color.Transparent)
            .combinedClickable(
                onClick = {
                    if (hasAnySelection) {
                        vm.toggleFmSelection(entry.path)
                    } else if (entry.isDirectory) {
                        vm.loadDirectory(entry.path)
                    } else {
                        val rec = matchedRecord ?: return@combinedClickable
                        vm.openFileInSharedViewer(rec, currentDirMediaQueue, rec.folderName)
                    }
                },
                onLongClick = { vm.toggleFmSelection(entry.path) }
            )
            .padding(vertical = 8.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (entry.isDirectory) Icons.Rounded.Folder else iconForMediaType(entry.mediaType),
            contentDescription = null,
            tint = if (entry.isDirectory) MaterialTheme.colorScheme.primary else tintForMediaType(entry.mediaType),
            modifier = Modifier.size(26.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
            val meta = if (entry.isDirectory) "${entry.childCount} entries" else NaturalSort.formatBytes(entry.sizeBytes)
            Text(meta, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (isSelected) {
            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        } else if (!entry.isDirectory && matchedRecord != null) {
            Box {
                IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Options")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuOpen = false; vm.openRenameDialog(matchedRecord) })
                    DropdownMenuItem(text = { Text("Copy") }, onClick = { menuOpen = false; vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, listOf(matchedRecord)) })
                    DropdownMenuItem(text = { Text("Move") }, onClick = { menuOpen = false; vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, listOf(matchedRecord)) })
                    DropdownMenuItem(text = { Text("Share") }, onClick = { menuOpen = false; vm.shareItems(listOf(matchedRecord)) })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menuOpen = false; vm.requestMoveToTrash(listOf(matchedRecord)) })
                }
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f))
}
