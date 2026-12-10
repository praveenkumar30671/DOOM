package com.doom.media.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.NaturalSort
import com.doom.media.model.SortOption
import com.doom.media.ui.DoomUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.components.SlimRightEdgeScrollbar
import com.doom.media.ui.components.ThumbnailImage
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FolderDetailScreen(
    folderId: String,
    title: String,
    explicitPath: String?,
    state: DoomUiState,
    vm: DoomViewModel
) {
    var localSort by remember(folderId) { mutableStateOf(state.settings.defaultFileSort) }
    var sortMenuOpen by remember { mutableStateOf(false) }

    val orderedItems = remember(state.allMedia, folderId, localSort) {
        val matching = state.allMedia.filter { !it.isTrashed && !it.isVaulted && it.folderId == folderId }
        NaturalSort.sortMedia(matching, localSort)
    }

    val scrollKey = "folder_$folderId"
    val saved = state.scrollMemory[scrollKey]
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = saved?.first ?: 0,
        initialFirstVisibleItemScrollOffset = saved?.second ?: 0
    )
    val scope = rememberCoroutineScope()

    LaunchedEffect(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset) {
        vm.saveScrollPosition(scrollKey, gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset)
    }

    var swipeRightAccum by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .pointerInput(folderId) {
                detectHorizontalDragGestures(
                    onDragStart = { swipeRightAccum = 0f },
                    onDragEnd = {
                        if (swipeRightAccum > 140f) vm.handleBackPress()
                        swipeRightAccum = 0f
                    },
                    onDragCancel = { swipeRightAccum = 0f }
                ) { _, dragAmount ->
                    if (dragAmount > 0f) swipeRightAccum += dragAmount
                }
            }
    ) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.handleBackPress() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }

                    // Show selected count centered in Top Bar when multi-selecting; otherwise show Title + Sort/SelectAll
                    if (state.selectedIds.isNotEmpty()) {
                        Text(
                            text = "${state.selectedIds.size} selected",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.selectAll(orderedItems.map { it.id }) }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Select All")
                        }
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${orderedItems.size}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        IconButton(onClick = { vm.selectAll(orderedItems.map { it.id }) }) {
                            Icon(Icons.Rounded.SelectAll, contentDescription = "Select All")
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort")
                            }
                            DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                                SortOption.entries.forEach { opt ->
                                    DropdownMenuItem(
                                        text = { Text(opt.label) },
                                        onClick = {
                                            localSort = opt
                                            sortMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        if (orderedItems.isEmpty()) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(
                    text = if (state.clipboard != null) "Tap Paste below to add files here" else "Folder is empty",
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val cols = state.settings.gridColumns.coerceIn(2, 6)
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(start = 2.dp, end = 14.dp, top = 2.dp, bottom = 92.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(orderedItems, key = { _, it -> it.id }, contentType = { _, _ -> "folder_media" }) { _, item ->
                        val isSelected = item.id in state.selectedIds
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .combinedClickable(
                                    onClick = {
                                        if (state.selectedIds.isNotEmpty()) vm.toggleSelection(item.id)
                                        else vm.openFileInSharedViewer(item, orderedItems, title)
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

                            // Crisp duration text ONLY (no black rectangle box behind it!)
                            if (item.durationMs > 0L) {
                                Text(
                                    text = NaturalSort.formatDuration(item.durationMs),
                                    style = TextStyle(
                                        color = Color.White,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        shadow = Shadow(color = Color.Black, offset = Offset(1f, 1f), blurRadius = 4f)
                                    ),
                                    modifier = Modifier
                                        .align(Alignment.BottomEnd)
                                        .padding(4.dp)
                                )
                            }

                            if (state.settings.showFilenames) {
                                Text(
                                    text = item.name,
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }

                            if (isSelected) {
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

                SlimRightEdgeScrollbar(
                    firstVisibleIndex = gridState.firstVisibleItemIndex,
                    totalCount = orderedItems.size,
                    onScrubToIndex = { idx -> scope.launch { gridState.scrollToItem(idx) } },
                    modifier = Modifier.align(Alignment.CenterEnd)
                )
            }
        }
    }
}
