package com.doom.media.ui.components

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.MediaRecord
import com.doom.media.model.NaturalSort
import com.doom.media.playback.PlaybackUiState
import com.doom.media.ui.ClipboardPayload
import com.doom.media.ui.DoomUiState
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.PendingOperationMode
import kotlin.math.roundToInt

/**
 * Floating Multi-Select Action Bar:
 * - NO item count (shown centered in the top bar!)
 * - NO Lock icon (removed per Q&A Decision Q4)
 * - Ultra-clean transparent floating surface
 */
@Composable
fun MultiSelectFloatingBar(
    selectedItems: List<MediaRecord>,
    vm: DoomViewModel,
    modifier: Modifier = Modifier
) {
    if (selectedItems.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xCC0F172A),
        shadowElevation = 6.dp,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = { vm.beginClipboardCopyOrMove(PendingOperationMode.COPY, selectedItems) }) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = Color.White)
            }
            IconButton(onClick = { vm.beginClipboardCopyOrMove(PendingOperationMode.MOVE, selectedItems) }) {
                Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move", tint = Color.White)
            }
            IconButton(onClick = { vm.toggleFavorites(selectedItems) }) {
                Icon(Icons.Rounded.Favorite, contentDescription = "Favorite", tint = Color(0xFFFB7185))
            }
            IconButton(onClick = { vm.openPlaylistPicker(selectedItems.map { it.id }) }) {
                Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, contentDescription = "Playlist", tint = Color.White)
            }
            IconButton(onClick = { vm.shareItems(selectedItems) }) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = { vm.requestMoveToTrash(selectedItems) }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = Color(0xFFF87171))
            }
            IconButton(onClick = { vm.clearSelection() }) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = Color(0xFF94A3B8))
            }
        }
    }
}

/**
 * Multi-Select Bar inside Recently Deleted or Unlocked Private Safe:
 * Restore · Move · Copy · Share · Delete
 */
@Composable
fun TrashOrVaultMultiSelectBar(
    isVault: Boolean,
    selectedItems: List<MediaRecord>,
    state: DoomUiState,
    vm: DoomViewModel,
    modifier: Modifier = Modifier
) {
    if (selectedItems.isEmpty()) return
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xCC0F172A),
        shadowElevation = 6.dp,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 10.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconButton(onClick = {
                if (isVault) {
                    val entries = state.vaultItems.filter { v -> selectedItems.any { it.id == v.id } }
                    vm.restoreFromSafe(entries)
                } else {
                    vm.restoreFromTrash(selectedItems)
                }
                vm.clearSelection()
            }) {
                Icon(Icons.Rounded.RestoreFromTrash, contentDescription = "Restore", tint = Color(0xFF4ADE80))
            }
            IconButton(onClick = {
                vm.beginClipboardCopyOrMove(
                    PendingOperationMode.MOVE,
                    selectedItems,
                    originFromTrash = !isVault,
                    originFromVault = isVault
                )
            }) {
                Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move", tint = Color.White)
            }
            IconButton(onClick = {
                vm.beginClipboardCopyOrMove(
                    PendingOperationMode.COPY,
                    selectedItems,
                    originFromTrash = !isVault,
                    originFromVault = isVault
                )
            }) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = Color.White)
            }
            IconButton(onClick = { vm.shareItems(selectedItems) }) {
                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
            }
            IconButton(onClick = {
                if (isVault) {
                    val entries = state.vaultItems.filter { v -> selectedItems.any { it.id == v.id } }
                    vm.deletePermanentlyFromSafe(entries)
                    vm.clearSelection()
                } else {
                    vm.requestPermanentDelete(selectedItems)
                }
            }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = Color(0xFFF87171))
            }
            IconButton(onClick = { vm.clearSelection() }) {
                Icon(Icons.Rounded.Close, contentDescription = "Clear", tint = Color(0xFF94A3B8))
            }
        }
    }
}

/**
 * Persistent Copy / Move Floating Paste + Cancel Bar across Home, FolderDetail, and Private Safe
 */
@Composable
fun ClipboardPasteFloatingBar(
    clipboard: ClipboardPayload,
    canPasteHere: Boolean,
    pasteLabel: String,
    onPaste: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val actionWord = if (clipboard.mode == PendingOperationMode.MOVE) "Moving" else "Copying"
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xD90F172A),
        shadowElevation = 6.dp,
        modifier = modifier.padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (canPasteHere) "$actionWord ${clipboard.totalCount}" else "$actionWord ${clipboard.totalCount} · Select folder",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            if (canPasteHere) {
                Button(
                    onClick = onPaste,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF16A34A),
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(pasteLabel, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
            IconButton(onClick = onCancel, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Rounded.Close, contentDescription = "Cancel", tint = Color(0xFFF87171))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlobalDialogsAndSheets(
    state: DoomUiState,
    playback: PlaybackUiState,
    vm: DoomViewModel
) {
    // 1. Rename Dialog
    state.renameTarget?.let { target ->
        var text by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { vm.dismissRenameDialog() },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("New Filename") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = { vm.confirmRename(target, text) }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { vm.dismissRenameDialog() }) { Text("Cancel") }
            }
        )
    }

    // 2. Create Folder Dialog (supports Local Group "+" subfolder creation & File Manager)
    if (state.showCreateFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        val groupLabel = state.createFolderParentGroup
        AlertDialog(
            onDismissRequest = { vm.setCreateFolderDialogVisible(false) },
            title = { Text(if (groupLabel != null) "New Folder in $groupLabel" else "Create Folder") },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = { vm.confirmCreateFolder(folderName) }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { vm.setCreateFolderDialogVisible(false) }) { Text("Cancel") }
            }
        )
    }

    // 3. Multi-GB Byte-Level Copy / Move / Delete Progress Dialog
    state.fileOpProgress?.let { prog ->
        val pct = (prog.fraction * 100f).roundToInt().coerceIn(0, 100)
        AlertDialog(
            onDismissRequest = { if (prog.done) vm.dismissFileOpProgress() },
            title = { Text("${prog.operationLabel} · $pct%") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${prog.completed} / ${prog.total} files", style = MaterialTheme.typography.bodyMedium)
                        if (prog.totalBytes > 0L) {
                            Text(
                                "${NaturalSort.formatBytes(prog.bytesTransferred)} / ${NaturalSort.formatBytes(prog.totalBytes)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (prog.currentFileName.isNotBlank()) {
                        Text(prog.currentFileName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    LinearProgressIndicator(
                        progress = { prog.fraction },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (prog.failures.isNotEmpty()) {
                        Text("Failures (${prog.failures.size}):", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                        prog.failures.take(5).forEach { err ->
                            Text("• $err", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            },
            confirmButton = {
                if (prog.done) {
                    Button(onClick = { vm.dismissFileOpProgress() }) { Text("Done") }
                }
            }
        )
    }

    // 4. Add to Playlist Sheet
    if (state.showPlaylistPickerForIds.isNotEmpty()) {
        var newPlName by remember { mutableStateOf("") }
        ModalBottomSheet(onDismissRequest = { vm.dismissPlaylistPicker() }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Add ${state.showPlaylistPickerForIds.size} item(s) to Playlist", style = MaterialTheme.typography.titleMedium)
                state.playlists.forEach { pl ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.addItemsToPlaylist(pl, state.showPlaylistPickerForIds) }
                    ) {
                        Text(
                            "${pl.name} (${pl.itemIds.size})",
                            modifier = Modifier.padding(12.dp),
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newPlName,
                        onValueChange = { newPlName = it },
                        label = { Text("New Playlist") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (newPlName.isNotBlank()) {
                                vm.createPlaylist(newPlName, state.showPlaylistPickerForIds)
                            }
                        }
                    ) { Text("Save") }
                }
                Spacer(Modifier.height(14.dp))
            }
        }
    }

    // 5. Real Android Audio Equalizer Sheet
    if (state.showEqualizerSheet) {
        ModalBottomSheet(onDismissRequest = { vm.setEqualizerSheetVisible(false) }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("5-Band Equalizer", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(
                        checked = playback.equalizerEnabled,
                        onCheckedChange = { en ->
                            vm.playback.setEqualizer(en, playback.bandLevelsMb)
                            vm.updateSettings { it.copy(equalizerEnabled = en) }
                        }
                    )
                }
                playback.bandLevelsMb.forEachIndexed { idx, level ->
                    val freqHz = playback.bandFreqsHz.getOrElse(idx) { 1000 }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (freqHz >= 1000) "${freqHz / 1000}kHz" else "${freqHz}Hz",
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.width(56.dp)
                        )
                        Slider(
                            value = level.toFloat(),
                            onValueChange = { v ->
                                val next = playback.bandLevelsMb.toMutableList()
                                next[idx] = v.toInt()
                                vm.playback.setEqualizer(true, next)
                                vm.updateSettings { it.copy(equalizerEnabled = true, equalizerBandsMb = next) }
                            },
                            valueRange = -1500f..1500f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    // 6. Live Playback Queue Sheet
    if (state.showQueueSheet) {
        ModalBottomSheet(onDismissRequest = { vm.setQueueSheetVisible(false) }) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                Text("Playback Queue (${playback.queue.size})", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                LazyColumn(modifier = Modifier.height(340.dp)) {
                    itemsIndexed(playback.queue) { idx, rec ->
                        val active = idx == playback.activeIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (active) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable {
                                    vm.playback.jumpToQueueIndex(idx)
                                    vm.setQueueSheetVisible(false)
                                }
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("${idx + 1}. ", style = MaterialTheme.typography.labelMedium)
                            Text(rec.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    }
                }
            }
        }
    }
}

@Composable
fun AppLockOverlay(
    errorText: String?,
    onUnlockPin: (String) -> Unit
) {
    var pin by remember { mutableStateOf("") }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text("DOOM Locked", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = pin,
                onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) pin = it },
                label = { Text("Enter 6-Digit PIN") },
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            errorText?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { onUnlockPin(pin); pin = "" },
                enabled = pin.length == 6,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Unlock") }
        }
    }
}
