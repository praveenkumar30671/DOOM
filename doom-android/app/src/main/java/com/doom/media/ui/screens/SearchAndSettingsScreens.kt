package com.doom.media.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.AccentPaletteOption
import com.doom.media.model.AlbumPreviewStyle
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.LockScreenMode
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.model.NavDirection
import com.doom.media.model.ThemeMode
import com.doom.media.model.ThumbnailQuality
import com.doom.media.ui.DoomRoute
import com.doom.media.ui.DoomUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.components.ThumbnailImage
import kotlin.math.roundToInt

@Composable
fun SearchScreen(state: DoomUiState, vm: DoomViewModel) {
    val results = remember(state.allMedia, state.searchQuery, state.searchTypeFilter, state.settings.defaultFileSort) {
        val q = state.searchQuery.trim()
        val filtered = state.allMedia.filter { item ->
            !item.isTrashed && !item.isVaulted &&
                (state.searchTypeFilter == null || item.mediaType == state.searchTypeFilter) &&
                (q.isEmpty() ||
                    item.name.contains(q, ignoreCase = true) ||
                    item.folderName.contains(q, ignoreCase = true) ||
                    (item.artist?.contains(q, ignoreCase = true) == true) ||
                    (item.album?.contains(q, ignoreCase = true) == true))
        }
        NaturalSort.sortMedia(filtered, state.settings.defaultFileSort)
    }

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.handleBackPress() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = { vm.setSearchQuery(it) },
                        label = { Text("Search files, folders, artists…") },
                        singleLine = true,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = state.searchTypeFilter == null,
                        onClick = { vm.setSearchTypeFilter(null) },
                        label = { Text("All") }
                    )
                    MediaType.entries.forEach { t ->
                        FilterChip(
                            selected = state.searchTypeFilter == t,
                            onClick = { vm.setSearchTypeFilter(t) },
                            label = { Text(t.name.lowercase().replaceFirstChar(Char::uppercase)) }
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        if (results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No matching files", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(results, key = { it.id }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { vm.openFileInSharedViewer(item, results, "Search") }
                            .padding(vertical = 7.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ThumbnailImage(
                            item = item,
                            thumbnailEngine = vm.thumbnailEngine,
                            quality = state.settings.thumbnailQuality,
                            modifier = Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${item.folderName} · ${NaturalSort.formatBytes(item.sizeBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: DoomUiState,
    vm: DoomViewModel,
    onRequestSafTree: () -> Unit
) {
    val s = state.settings

    Column(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Surface(color = MaterialTheme.colorScheme.surface) {
            Column {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { vm.handleBackPress() }) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Text("Settings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
                HorizontalDivider(thickness = 1.2.dp, color = MaterialTheme.colorScheme.outline)
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            // Theme & Accent Palette
            item {
                SettingsSectionHeader("Theme & Palette")
                Spacer(Modifier.height(6.dp))

                // Rounded Theme Segmented Toggle (Light / Dark / BlueVision)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ThemeMode.entries.forEach { mode ->
                        val active = s.themeMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (active) MaterialTheme.colorScheme.primary else Color.Transparent)
                                .clickable { vm.updateSettings { it.copy(themeMode = mode) } }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                fontSize = 13.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    text = if (s.themeMode == ThemeMode.BLUEVISION) {
                        "Accent Color (BlueVision uses water-blue)"
                    } else {
                        "Accent Color"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))

                // 9 Round Radio Swatches
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AccentPaletteOption.entries.forEach { option ->
                        val swatchColor = Color(option.colorHex)
                        val selected = s.accentColor == option
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(
                                    width = if (selected) 2.5.dp else 1.2.dp,
                                    color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                                .clickable {
                                    vm.updateSettings { it.copy(accentColor = option) }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = option.label,
                                    tint = if (swatchColor.luminance() > 0.55f) Color(0xFF0F172A) else Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // General & Interface
            item {
                SettingsSectionHeader("General & Interface")
                CompactSwitchRow("Show Top Category Zone", s.showTopZone) { checked ->
                    vm.updateSettings { it.copy(showTopZone = checked) }
                }
                CompactSwitchRow("Show Folder & File Counts", s.showFolderCounts) { checked ->
                    vm.updateSettings { it.copy(showFolderCounts = checked) }
                }
                CompactSwitchRow("Show Filenames on Grid Tiles", s.showFilenames) { checked ->
                    vm.updateSettings { it.copy(showFilenames = checked) }
                }
                Spacer(Modifier.height(4.dp))
                Text("Default Home Layout", style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(top = 4.dp)
                ) {
                    HomeLayoutMode.entries.forEach { mode ->
                        FilterChip(
                            selected = s.defaultHomeLayout == mode,
                            onClick = { vm.updateSettings { it.copy(defaultHomeLayout = mode) } },
                            label = { Text(mode.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) }
                        )
                    }
                }
            }

            // Grid & Thumbnails
            item {
                SettingsSectionHeader("Grid & Thumbnails")
                Text("Grid Columns: ${s.gridColumns}", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = s.gridColumns.toFloat(),
                    onValueChange = { v -> vm.updateSettings { it.copy(gridColumns = v.roundToInt().coerceIn(2, 6)) } },
                    valueRange = 2f..6f,
                    steps = 3,
                    modifier = Modifier.height(24.dp)
                )
                Spacer(Modifier.height(6.dp))
                Text("Album Folder Cover Preview", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = s.albumPreviewStyle == AlbumPreviewStyle.COLLAGE_2X2,
                        onClick = { vm.updateSettings { it.copy(albumPreviewStyle = AlbumPreviewStyle.COLLAGE_2X2) } },
                        label = { Text("2×2 Collage") }
                    )
                    FilterChip(
                        selected = s.albumPreviewStyle == AlbumPreviewStyle.SINGLE,
                        onClick = { vm.updateSettings { it.copy(albumPreviewStyle = AlbumPreviewStyle.SINGLE) } },
                        label = { Text("Single Cover") }
                    )
                }
                Text("Thumbnail Quality", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThumbnailQuality.entries.forEach { q ->
                        FilterChip(
                            selected = s.thumbnailQuality == q,
                            onClick = { vm.updateSettings { it.copy(thumbnailQuality = q) } },
                            label = { Text(q.name.lowercase().replaceFirstChar(Char::uppercase)) }
                        )
                    }
                }
            }

            // Shared Viewer & Gestures
            item {
                SettingsSectionHeader("Viewer & Navigation")
                Text("Default File Scroll Direction", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NavDirection.entries.forEach { dir ->
                        FilterChip(
                            selected = s.viewerNavDirection == dir,
                            onClick = { vm.updateSettings { it.copy(viewerNavDirection = dir) } },
                            label = { Text(if (dir == NavDirection.VERTICAL) "Vertical Reels" else "Horizontal Swipe") }
                        )
                    }
                }
                CompactSwitchRow("Gesture Conflict Protection", s.gestureConflictProtection) { c ->
                    vm.updateSettings { it.copy(gestureConflictProtection = c) }
                }
                CompactSwitchRow("Reduced Motion", s.reducedMotion) { c ->
                    vm.updateSettings { it.copy(reducedMotion = c) }
                }
            }

            // Playback & Lock-Screen
            item {
                SettingsSectionHeader("Media Playback & Lock-Screen")
                CompactSwitchRow("Background Playback", s.backgroundPlaybackEnabled) { c ->
                    vm.updateSettings { it.copy(backgroundPlaybackEnabled = c) }
                }
                CompactSwitchRow("Continue Video Audio in Background", s.backgroundVideoAudioEnabled) { c ->
                    vm.updateSettings { it.copy(backgroundVideoAudioEnabled = c) }
                }
                CompactSwitchRow("Lock-Screen Media Card", s.lockScreenControlsEnabled) { c ->
                    vm.updateSettings { it.copy(lockScreenControlsEnabled = c) }
                }
                Text("Lock-Screen Active Types", style = MaterialTheme.typography.labelMedium)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp)
                ) {
                    LockScreenMode.entries.forEach { lm ->
                        FilterChip(
                            selected = s.lockScreenMode == lm,
                            onClick = { vm.updateSettings { it.copy(lockScreenMode = lm) } },
                            label = { Text(lm.name.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)) }
                        )
                    }
                }
                CompactSwitchRow("Picture-in-Picture (PiP)", s.pipEnabled) { c ->
                    vm.updateSettings { it.copy(pipEnabled = c) }
                }
                CompactSwitchRow("Auto-Play Next Track/Video", s.autoPlayNext) { c ->
                    vm.updateSettings { it.copy(autoPlayNext = c) }
                }
                CompactSwitchRow("Pause on Headphone / Bluetooth Disconnect", s.pauseOnHeadphoneDisconnect) { c ->
                    vm.updateSettings { it.copy(pauseOnHeadphoneDisconnect = c) }
                }
            }

            // Storage & Cache
            item {
                SettingsSectionHeader("Storage & Cache")
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.triggerIncrementalScan() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Rescan Storage")
                    }
                    OutlinedButton(onClick = onRequestSafTree) {
                        Text("Add SD / OTG Folder")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Thumbnail Cache: ${NaturalSort.formatBytes(state.cacheSizeBytes)}")
                    OutlinedButton(onClick = { vm.clearThumbnailCache() }) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Clear Cache")
                    }
                }
            }

            // Security & Private Safe
            item {
                SettingsSectionHeader("Security & Private Safe")
                CompactSwitchRow("Require 6-Digit PIN on App Launch", s.appLockEnabled) { c ->
                    if (c && !state.vaultPinConfigured) {
                        vm.emitMsg("Set a 6-digit Private Safe PIN first")
                        vm.navigateTo(DoomRoute.Vault)
                    } else {
                        vm.updateSettings { it.copy(appLockEnabled = c) }
                    }
                }
                CompactSwitchRow("Auto-Lock Vault When Backgrounded", s.autoLockOnBackground) { c ->
                    vm.updateSettings { it.copy(autoLockOnBackground = c) }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedButton(onClick = { vm.navigateTo(DoomRoute.Vault) }) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Private Safe")
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        fontSize = 18.sp,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 6.dp, bottom = 4.dp)
    )
    HorizontalDivider(
        thickness = 1.4.dp,
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.85f)
    )
}

@Composable
private fun CompactSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.scale(0.80f)
        )
    }
}
