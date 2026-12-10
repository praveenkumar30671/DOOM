package com.doom.media.ui

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.doom.media.DoomApplication
import com.doom.media.data.storage.PermissionState
import com.doom.media.data.storage.PlaylistModel
import com.doom.media.model.AppSettings
import com.doom.media.model.DirectoryEntry
import com.doom.media.model.FileOperationProgress
import com.doom.media.model.FolderSummary
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.model.OrganizedFolders
import com.doom.media.model.SortOption
import com.doom.media.model.StorageVolumeInfo
import com.doom.media.model.TopZoneFilter
import com.doom.media.security.VaultItemMetadata
import com.doom.media.security.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface DoomRoute {
    data object Home : DoomRoute
    data class FolderDetail(val folderId: String, val title: String, val explicitPath: String? = null) : DoomRoute
    data class Viewer(
        val queue: List<MediaRecord>,
        val initialIndex: Int,
        val sourceTitle: String,
        val isVaultPreview: Boolean = false
    ) : DoomRoute
    data object Search : DoomRoute
    data object Settings : DoomRoute
    data object Trash : DoomRoute
    data object Vault : DoomRoute
    data class Playlists(val selectedPlaylistId: String? = null) : DoomRoute
}

enum class PendingOperationMode { MOVE, COPY }

data class ClipboardPayload(
    val mode: PendingOperationMode,
    val mediaItems: List<MediaRecord> = emptyList(),
    val fmPaths: List<String> = emptyList(),
    val originFolderId: String? = null,
    val originFolderTitle: String? = null,
    val originFromTrash: Boolean = false,
    val originFromVault: Boolean = false
) {
    val totalCount: Int
        get() = mediaItems.size + fmPaths.size
}

sealed interface OneShotUiEvent {
    data class LaunchIntentSender(val sender: IntentSender, val pendingTrash: Boolean, val targets: List<MediaRecord>) : OneShotUiEvent
    data class LaunchIntent(val intent: Intent) : OneShotUiEvent
    data class ShowMessage(val message: String) : OneShotUiEvent
}

data class DoomUiState(
    val route: DoomRoute = DoomRoute.Home,
    val settings: AppSettings = AppSettings(),
    val layoutMode: HomeLayoutMode = HomeLayoutMode.GRID,
    val topZoneFilter: TopZoneFilter = TopZoneFilter.ALL,
    val selectedListBadgeId: String? = null,
    val permissionState: PermissionState = PermissionState(false, false, false, false, false, false),
    val isScanning: Boolean = false,
    val allMedia: List<MediaRecord> = emptyList(),
    val trashedMedia: List<MediaRecord> = emptyList(),
    val organizedFolders: OrganizedFolders = OrganizedFolders(emptyList(), emptyList(), emptyList()),
    val playlists: List<PlaylistModel> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val fmSelectedPaths: Set<String> = emptySet(),
    val clipboard: ClipboardPayload? = null,
    val fileOpProgress: FileOperationProgress? = null,
    val searchQuery: String = "",
    val searchTypeFilter: MediaType? = null,
    val searchFolderFilterId: String? = null,
    val storageVolumes: List<StorageVolumeInfo> = emptyList(),
    val currentFmPath: String = Environment.getExternalStorageDirectory().absolutePath,
    val fmEntries: List<DirectoryEntry> = emptyList(),
    val fmSort: SortOption = SortOption.NATURAL_ASC,
    val fmTypeFilter: MediaType? = null,
    val fmSearchQuery: String = "",
    val vaultPinConfigured: Boolean = false,
    val vaultUnlocked: Boolean = false,
    val vaultItems: List<VaultItemMetadata> = emptyList(),
    val vaultLockoutSec: Int = 0,
    val vaultError: String? = null,
    val cacheSizeBytes: Long = 0L,
    val renameTarget: MediaRecord? = null,
    val showCreateFolderDialog: Boolean = false,
    val createFolderParentGroup: String? = null,
    val showPlaylistPickerForIds: List<String> = emptyList(),
    val showEqualizerSheet: Boolean = false,
    val showQueueSheet: Boolean = false,
    val viewerInfoSheetItem: MediaRecord? = null,
    val viewerSettingsSheetItem: MediaRecord? = null,
    val isViewerToolbarVisible: Boolean = true,
    val isInPip: Boolean = false,
    val scrollMemory: Map<String, Pair<Int, Int>> = emptyMap(),
    val appLockPending: Boolean = false,
    val isWindowFocused: Boolean = true
) {
    val isVaultSecuritySensitiveScreen: Boolean
        get() = route is DoomRoute.Vault || (route is DoomRoute.Viewer && route.isVaultPreview)
}

class DoomViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as DoomApplication
    val dao = app.database.doomDao()
    val prefsRepo = app.preferencesRepository
    val mediaRepo = app.mediaRepository
    val thumbnailEngine = app.thumbnailEngine
    val fileOps = app.fileOperationsManager
    val vaultManager = app.vaultManager
    val playback = app.playbackCoordinator

    private val backStack = ArrayDeque<DoomRoute>()
    private var pendingOsConsentItems: List<MediaRecord> = emptyList()
    private var pendingOsConsentIsTrash: Boolean = false
    private var initialScanCompleted = false

    private val _uiState = MutableStateFlow(DoomUiState())
    val uiState: StateFlow<DoomUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<OneShotUiEvent>(extraBufferCapacity = 12)
    val events: SharedFlow<OneShotUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            val loadedSettings = prefsRepo.loadSettings()
            val perms = mediaRepo.checkPermissions()
            val pinExists = vaultManager.isPinConfigured()
            playback.updateSettings(loadedSettings)
            _uiState.update {
                it.copy(
                    settings = loadedSettings,
                    layoutMode = loadedSettings.defaultHomeLayout,
                    topZoneFilter = loadedSettings.defaultStartupSection,
                    permissionState = perms,
                    vaultPinConfigured = pinExists,
                    appLockPending = loadedSettings.appLockEnabled && pinExists,
                    cacheSizeBytes = thumbnailEngine.getCacheSizeBytes()
                )
            }
            refreshStorageVolumes()
            loadDirectory(Environment.getExternalStorageDirectory().absolutePath)
            if (!initialScanCompleted) {
                initialScanCompleted = true
                triggerIncrementalScan()
            }
        }

        viewModelScope.launch {
            combine(
                mediaRepo.observeNonVaultedMedia(),
                mediaRepo.observeTrashedMedia(),
                prefsRepo.observePlaylists()
            ) { activeMedia, trashed, playlists ->
                Triple(activeMedia, trashed, playlists)
            }.collectLatest { (activeMedia, trashed, playlists) ->
                val settings = _uiState.value.settings
                val organized = withContext(Dispatchers.Default) {
                    NaturalSort.organizeFolders(
                        items = activeMedia,
                        excludedFolderIds = settings.excludedFolderIds,
                        customGroupOrder = settings.customGroupOrder,
                        fileSort = settings.defaultFileSort
                    )
                }
                val defaultBadge = _uiState.value.selectedListBadgeId
                    ?: organized.allOrderedFolders.firstOrNull()?.id

                _uiState.update { state ->
                    state.copy(
                        allMedia = activeMedia,
                        trashedMedia = trashed,
                        playlists = playlists,
                        organizedFolders = organized,
                        selectedListBadgeId = defaultBadge
                    )
                }
            }
        }

        viewModelScope.launch {
            combine(vaultManager.isUnlocked, vaultManager.vaultItems) { unlocked, items ->
                Pair(unlocked, items)
            }.collectLatest { (unlocked, items) ->
                _uiState.update {
                    it.copy(
                        vaultUnlocked = unlocked,
                        vaultItems = items,
                        vaultPinConfigured = vaultManager.isPinConfigured()
                    )
                }
            }
        }

        // Reactive delta refresh ONLY when Android MediaStore notifies an actual file add/edit/remove
        viewModelScope.launch {
            mediaRepo.observeMediaStoreChanges().collectLatest {
                triggerIncrementalScan()
            }
        }
    }

    fun onPermissionsUpdated() {
        val perms = mediaRepo.checkPermissions()
        _uiState.update { it.copy(permissionState = perms) }
        if (perms.hasAnyMediaAccess || perms.allFilesAccess) {
            triggerIncrementalScan()
        }
    }

    fun triggerIncrementalScan() {
        if (_uiState.value.isScanning) return
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            runCatching {
                mediaRepo.scanDeviceIncremental(_uiState.value.settings.safTreeUris)
                refreshStorageVolumes()
            }
            _uiState.update {
                it.copy(
                    isScanning = false,
                    cacheSizeBytes = thumbnailEngine.getCacheSizeBytes()
                )
            }
        }
    }

    fun ingestSafTree(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isScanning = true) }
            val count = mediaRepo.ingestSafTree(uri)
            val updatedUris = (_uiState.value.settings.safTreeUris + uri.toString()).distinct()
            updateSettings { it.copy(safTreeUris = updatedUris) }
            refreshStorageVolumes()
            _uiState.update { it.copy(isScanning = false) }
            emitMsg("Added external folder ($count)")
        }
    }

    fun refreshStorageVolumes() {
        viewModelScope.launch {
            val vols = mediaRepo.getStorageVolumes()
            _uiState.update { it.copy(storageVolumes = vols) }
        }
    }

    fun saveScrollPosition(key: String, index: Int, offset: Int) {
        _uiState.update { state ->
            state.copy(scrollMemory = state.scrollMemory + (key to Pair(index, offset)))
        }
    }

    fun setWindowFocused(focused: Boolean) {
        _uiState.update { it.copy(isWindowFocused = focused) }
    }

    fun navigateTo(route: DoomRoute) {
        val current = _uiState.value.route
        if (current != route) {
            backStack.addLast(current)
            _uiState.update {
                it.copy(
                    route = route,
                    selectedIds = emptySet(),
                    fmSelectedPaths = emptySet(),
                    viewerInfoSheetItem = null,
                    viewerSettingsSheetItem = null,
                    isViewerToolbarVisible = true
                )
            }
        }
    }

    fun handleBackPress(): Boolean {
        val s = _uiState.value

        // Level 1: Bottom Info / Settings / Dialogs / Sheets
        if (s.viewerInfoSheetItem != null || s.viewerSettingsSheetItem != null ||
            s.renameTarget != null || s.showCreateFolderDialog ||
            s.showPlaylistPickerForIds.isNotEmpty() || s.showEqualizerSheet ||
            s.showQueueSheet || s.fileOpProgress?.done == true
        ) {
            _uiState.update {
                it.copy(
                    viewerInfoSheetItem = null,
                    viewerSettingsSheetItem = null,
                    renameTarget = null,
                    showCreateFolderDialog = false,
                    createFolderParentGroup = null,
                    showPlaylistPickerForIds = emptyList(),
                    showEqualizerSheet = false,
                    showQueueSheet = false,
                    fileOpProgress = null
                )
            }
            return true
        }

        // Level 2: Active selection clears first
        if (s.selectedIds.isNotEmpty() || s.fmSelectedPaths.isNotEmpty()) {
            _uiState.update { it.copy(selectedIds = emptySet(), fmSelectedPaths = emptySet()) }
            return true
        }

        // Level 3–6: Route Stack
        if (backStack.isNotEmpty()) {
            val prev = backStack.removeLast()
            _uiState.update { it.copy(route = prev, isViewerToolbarVisible = true) }
            return true
        }

        if (s.route !is DoomRoute.Home) {
            _uiState.update { it.copy(route = DoomRoute.Home) }
            return true
        }

        // Level 6b: File Manager nested path
        if (s.layoutMode == HomeLayoutMode.FILE_MANAGER) {
            val rootPath = Environment.getExternalStorageDirectory().absolutePath
            if (s.currentFmPath != rootPath && s.currentFmPath.length > rootPath.length) {
                val parent = File(s.currentFmPath).parent
                if (!parent.isNullOrBlank()) {
                    loadDirectory(parent)
                    return true
                }
            }
            setLayoutMode(HomeLayoutMode.GRID)
            return true
        }

        // Level 7: Non-ALL TopZone category
        if (s.topZoneFilter != TopZoneFilter.ALL) {
            _uiState.update { it.copy(topZoneFilter = TopZoneFilter.ALL) }
            return true
        }

        // Cancel clipboard only if user backs out from Home with active clipboard
        if (s.clipboard != null) {
            _uiState.update { it.copy(clipboard = null) }
            return true
        }

        return false
    }

    fun setLayoutMode(mode: HomeLayoutMode) {
        _uiState.update { it.copy(layoutMode = mode, selectedIds = emptySet(), fmSelectedPaths = emptySet()) }
        updateSettings { it.copy(defaultHomeLayout = mode) }
    }

    fun swipeHomeLayout(delta: Int) {
        val modes = HomeLayoutMode.entries
        val idx = modes.indexOf(_uiState.value.layoutMode)
        val target = (idx + delta).coerceIn(0, modes.lastIndex)
        if (target != idx) {
            setLayoutMode(modes[target])
        }
    }

    fun setTopZoneFilter(filter: TopZoneFilter) {
        if (filter == TopZoneFilter.PROTECTED) {
            navigateTo(DoomRoute.Vault)
            return
        }
        if (filter == TopZoneFilter.PLAYLISTS) {
            navigateTo(DoomRoute.Playlists())
            return
        }
        _uiState.update { it.copy(topZoneFilter = filter) }
    }

    fun selectListBadge(folderId: String) {
        _uiState.update { it.copy(selectedListBadgeId = folderId, selectedIds = emptySet()) }
    }

    /**
     * Fixes Local Group Up/Down reordering cleanly: builds exact visual list first so
     * customGroupOrder is populated cleanly even on the very first move!
     */
    fun moveLocalGroupOrder(groupName: String, moveUp: Boolean) {
        val currentGroups = _uiState.value.organizedFolders.localGroups.map { it.groupName }.toMutableList()
        val idx = currentGroups.indexOf(groupName)
        if (idx == -1) return
        val target = if (moveUp) idx - 1 else idx + 1
        if (target !in currentGroups.indices) return
        currentGroups.removeAt(idx)
        currentGroups.add(target, groupName)
        updateSettings { it.copy(customGroupOrder = currentGroups) }
        // Re-organize immediately without waiting for Flow roundtrip
        _uiState.update { state ->
            val updatedOrg = NaturalSort.organizeFolders(
                items = state.allMedia,
                excludedFolderIds = state.settings.excludedFolderIds,
                customGroupOrder = currentGroups,
                fileSort = state.settings.defaultFileSort
            )
            state.copy(organizedFolders = updatedOrg)
        }
    }

    fun updateListBadgeOrder(orderedFolderIds: List<String>) {
        updateSettings { it.copy(customListBadgeOrder = orderedFolderIds) }
    }

    fun openFolder(folder: FolderSummary) {
        navigateTo(DoomRoute.FolderDetail(folder.id, folder.name))
    }

    fun openFileInSharedViewer(item: MediaRecord, queue: List<MediaRecord>, sourceTitle: String, isVaultPreview: Boolean = false) {
        val ordered = if (queue.any { it.id == item.id }) queue else listOf(item)
        val idx = ordered.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
        navigateTo(DoomRoute.Viewer(ordered, idx, sourceTitle, isVaultPreview))
        if (item.mediaType == MediaType.VIDEO || item.mediaType == MediaType.AUDIO) {
            playback.playItem(item, ordered)
        }
    }

    fun openExternalUri(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val mime = app.contentResolver.getType(uri) ?: "*/*"
            var name = uri.lastPathSegment ?: "External File"
            var size = 0L
            runCatching {
                app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nIdx >= 0) name = c.getString(nIdx) ?: name
                        if (sIdx >= 0) size = c.getLong(sIdx)
                    }
                }
            }
            val type = com.doom.media.data.storage.MediaDiscoveryRepository.detectAnyMediaType(name, mime) ?: MediaType.DOCUMENT
            val record = MediaRecord(
                id = "ext_${uri.toString().hashCode()}",
                name = name,
                mimeType = mime,
                mediaType = type,
                contentUri = uri.toString(),
                filePath = uri.path?.takeIf { uri.scheme == "file" },
                folderId = "external_intent",
                folderName = "Opened File",
                parentGroup = "External",
                isSystemFolder = false,
                relativePath = name,
                sizeBytes = size,
                dateAdded = System.currentTimeMillis(),
                dateModified = System.currentTimeMillis(),
                sourceKind = "external"
            )
            withContext(Dispatchers.Main) {
                openFileInSharedViewer(record, listOf(record), "Opened File")
            }
        }
    }

    fun setViewerPageIndex(queue: List<MediaRecord>, newIndex: Int) {
        val item = queue.getOrNull(newIndex) ?: return
        val currentRoute = _uiState.value.route
        if (currentRoute is DoomRoute.Viewer) {
            _uiState.update { it.copy(route = currentRoute.copy(initialIndex = newIndex)) }
        }
        val activePlaybackId = playback.state.value.activeItem?.id
        if ((item.mediaType == MediaType.VIDEO || item.mediaType == MediaType.AUDIO) && activePlaybackId != item.id) {
            playback.playItem(item, queue)
        }
    }

    fun setViewerToolbarVisible(visible: Boolean) {
        _uiState.update { it.copy(isViewerToolbarVisible = visible) }
    }

    fun showViewerInfoSheet(item: MediaRecord?) {
        _uiState.update { it.copy(viewerInfoSheetItem = item) }
    }

    fun showViewerSettingsSheet(item: MediaRecord?) {
        _uiState.update { it.copy(viewerSettingsSheetItem = item) }
    }

    fun setPipActive(active: Boolean) {
        _uiState.update { it.copy(isInPip = active) }
    }

    // Selection & Clipboard Copy/Move/Paste Flow
    fun toggleSelection(id: String) {
        _uiState.update { state ->
            val next = if (id in state.selectedIds) state.selectedIds - id else state.selectedIds + id
            state.copy(selectedIds = next)
        }
    }

    fun selectAll(ids: Collection<String>) {
        _uiState.update { it.copy(selectedIds = it.selectedIds + ids) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet(), fmSelectedPaths = emptySet()) }
    }

    fun toggleFmSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.fmSelectedPaths) state.fmSelectedPaths - path else state.fmSelectedPaths + path
            state.copy(fmSelectedPaths = next)
        }
    }

    /**
     * Begins Copy/Move clipboard flow: stores origin folder info, clears selection,
     * and returns to the active Home layout (Grid / List / File Manager) with persistent Paste + Cancel bar!
     */
    fun beginClipboardCopyOrMove(
        mode: PendingOperationMode,
        items: List<MediaRecord>,
        originFromTrash: Boolean = false,
        originFromVault: Boolean = false
    ) {
        if (items.isEmpty()) return
        val first = items.first()
        val route = _uiState.value.route
        val originId = (route as? DoomRoute.FolderDetail)?.folderId ?: first.folderId
        val originTitle = (route as? DoomRoute.FolderDetail)?.title ?: first.folderName

        backStack.clear()
        _uiState.update {
            it.copy(
                clipboard = ClipboardPayload(
                    mode = mode,
                    mediaItems = items,
                    originFolderId = originId,
                    originFolderTitle = originTitle,
                    originFromTrash = originFromTrash,
                    originFromVault = originFromVault
                ),
                selectedIds = emptySet(),
                fmSelectedPaths = emptySet(),
                route = DoomRoute.Home
            )
        }
    }

    fun beginFmClipboardCopyOrMove(mode: PendingOperationMode) {
        val paths = _uiState.value.fmSelectedPaths.toList()
        if (paths.isEmpty()) return
        _uiState.update {
            it.copy(
                clipboard = ClipboardPayload(mode = mode, fmPaths = paths),
                fmSelectedPaths = emptySet()
            )
        }
    }

    fun cancelClipboard() {
        _uiState.update { it.copy(clipboard = null) }
    }

    /**
     * Executes Paste into an opened FolderDetail (or newly created folder under a Local Group).
     * After completing, returns cleanly to original source folder if files still remain there!
     */
    fun pasteClipboardIntoFolder(destFolderId: String, destFolderName: String, explicitDirPath: String? = null) {
        val clip = _uiState.value.clipboard ?: return
        _uiState.update { it.copy(clipboard = null) }

        val folderObj = _uiState.value.organizedFolders.allOrderedFolders.firstOrNull { it.id == destFolderId }
        val samplePath = folderObj?.items?.firstOrNull { !it.filePath.isNullOrBlank() }?.filePath?.let { File(it).parent }
        val targetPath = explicitDirPath
            ?: samplePath
            ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), destFolderName).absolutePath

        if (clip.fmPaths.isNotEmpty()) {
            viewModelScope.launch {
                fileOps.copyOrMoveFileSystemEntries(
                    sourcePaths = clip.fmPaths,
                    destDirPath = targetPath,
                    isMove = clip.mode == PendingOperationMode.MOVE
                ).collectLatest { progress ->
                    _uiState.update { it.copy(fileOpProgress = progress) }
                    if (progress.done) {
                        loadDirectory(_uiState.value.currentFmPath)
                        triggerIncrementalScan()
                    }
                }
            }
            return
        }

        val items = clip.mediaItems
        if (items.isEmpty()) return

        viewModelScope.launch {
            // If items came from unlocked Private Safe, move/copy them back out cleanly first
            val flow = if (clip.mode == PendingOperationMode.COPY) {
                fileOps.copyItemsToDirectory(items, targetPath, null)
            } else {
                fileOps.moveItemsToDirectory(
                    items = items,
                    destDirPath = targetPath,
                    destSafTreeUri = null,
                    destFolderId = destFolderId,
                    destFolderName = destFolderName,
                    destParentGroup = folderObj?.parentGroup ?: "Internal Storage",
                    destIsSystem = folderObj?.isSystemFolder ?: false
                )
            }

            flow.collectLatest { progress ->
                _uiState.update { it.copy(fileOpProgress = progress) }
                if (progress.done) {
                    if (clip.originFromVault && clip.mode == PendingOperationMode.MOVE) {
                        vaultManager.removeFromSafe(items.map { it.id }.toSet(), restoreOutDir = null, deletePermanent = false)
                    }
                    triggerIncrementalScan()
                    // Navigate back to original source folder if files still remain there!
                    navigateAfterPasteComplete(clip, destFolderId, destFolderName)
                }
            }
        }
    }

    fun pasteClipboardIntoCurrentFmDirectory() {
        val clip = _uiState.value.clipboard ?: return
        val destPath = _uiState.value.currentFmPath
        val destName = File(destPath).name.ifBlank { "Storage" }
        _uiState.update { it.copy(clipboard = null) }

        viewModelScope.launch {
            if (clip.fmPaths.isNotEmpty()) {
                fileOps.copyOrMoveFileSystemEntries(
                    sourcePaths = clip.fmPaths,
                    destDirPath = destPath,
                    isMove = clip.mode == PendingOperationMode.MOVE
                ).collectLatest { progress ->
                    _uiState.update { it.copy(fileOpProgress = progress) }
                    if (progress.done) {
                        loadDirectory(destPath)
                        triggerIncrementalScan()
                    }
                }
            } else if (clip.mediaItems.isNotEmpty()) {
                val flow = if (clip.mode == PendingOperationMode.COPY) {
                    fileOps.copyItemsToDirectory(clip.mediaItems, destPath, null)
                } else {
                    fileOps.moveItemsToDirectory(
                        items = clip.mediaItems,
                        destDirPath = destPath,
                        destSafTreeUri = null,
                        destFolderId = "fs_${destPath.hashCode()}",
                        destFolderName = destName,
                        destParentGroup = File(destPath).parentFile?.name ?: "Internal Storage",
                        destIsSystem = false
                    )
                }
                flow.collectLatest { progress ->
                    _uiState.update { it.copy(fileOpProgress = progress) }
                    if (progress.done) {
                        loadDirectory(destPath)
                        triggerIncrementalScan()
                    }
                }
            }
        }
    }

    fun pasteClipboardIntoPrivateSafe() {
        val clip = _uiState.value.clipboard ?: return
        if (!vaultManager.isPinConfigured() || !_uiState.value.vaultUnlocked) {
            emitMsg("Unlock Private Safe with your 6-digit PIN first")
            return
        }
        val items = clip.mediaItems
        if (items.isEmpty()) return
        _uiState.update { it.copy(clipboard = null) }

        viewModelScope.launch {
            val isMove = clip.mode == PendingOperationMode.MOVE
            vaultManager.moveToSafe(
                items = items,
                isMoveOperation = isMove,
                deleteOriginalAfterMove = { uriStr, filePath ->
                    fileOps.deleteRawWithoutTrash(uriStr, filePath)
                }
            )
            if (isMove) {
                dao.deleteByIds(items.map { it.id })
            }
            triggerIncrementalScan()
        }
    }

    fun moveItemsToVault(items: List<MediaRecord>) {
        if (items.isEmpty()) return
        if (!vaultManager.isPinConfigured()) {
            emitMsg("Configure your 6-digit PIN in Protected first")
            navigateTo(DoomRoute.Vault)
            return
        }
        viewModelScope.launch {
            vaultManager.moveToSafe(
                items = items,
                isMoveOperation = true,
                deleteOriginalAfterMove = { uriStr, filePath ->
                    fileOps.deleteRawWithoutTrash(uriStr, filePath)
                }
            )
            dao.deleteByIds(items.map { it.id })
            _uiState.update { it.copy(selectedIds = emptySet()) }
            triggerIncrementalScan()
        }
    }

    fun pasteClipboardToSafTree(treeUri: Uri) {
        val clip = _uiState.value.clipboard ?: return
        val items = clip.mediaItems
        if (items.isEmpty()) return
        _uiState.update { it.copy(clipboard = null) }

        viewModelScope.launch {
            val flow = if (clip.mode == PendingOperationMode.COPY) {
                fileOps.copyItemsToDirectory(items, null, treeUri)
            } else {
                fileOps.moveItemsToDirectory(items, null, treeUri, "saf_${treeUri.hashCode()}", "External", "SD / OTG", false)
            }
            flow.collectLatest { progress ->
                _uiState.update { it.copy(fileOpProgress = progress) }
                if (progress.done) triggerIncrementalScan()
            }
        }
    }

    private fun navigateAfterPasteComplete(clip: ClipboardPayload, destFolderId: String, destFolderTitle: String) {
        val origId = clip.originFolderId
        val origTitle = clip.originFolderTitle
        if (!origId.isNullOrBlank() && !origTitle.isNullOrBlank() && !clip.originFromTrash && !clip.originFromVault) {
            val remainingInOrigin = _uiState.value.allMedia.count { !it.isTrashed && !it.isVaulted && it.folderId == origId }
            val expectedRemaining = if (clip.mode == PendingOperationMode.MOVE) remainingInOrigin - clip.mediaItems.size else remainingInOrigin
            if (expectedRemaining > 0) {
                _uiState.update { it.copy(route = DoomRoute.FolderDetail(origId, origTitle)) }
                return
            }
        }
        if (clip.originFromTrash) {
            val remTrash = _uiState.value.trashedMedia.size - if (clip.mode == PendingOperationMode.MOVE) clip.mediaItems.size else 0
            if (remTrash > 0) {
                _uiState.update { it.copy(route = DoomRoute.Trash) }
                return
            }
        }
        _uiState.update { it.copy(route = DoomRoute.FolderDetail(destFolderId, destFolderTitle)) }
    }

    fun openCreateFolderForGroup(groupName: String?) {
        _uiState.update { it.copy(showCreateFolderDialog = true, createFolderParentGroup = groupName) }
    }

    fun setCreateFolderDialogVisible(visible: Boolean) {
        _uiState.update { it.copy(showCreateFolderDialog = visible, createFolderParentGroup = null) }
    }

    fun confirmCreateFolder(name: String) {
        val group = _uiState.value.createFolderParentGroup
        val clean = name.trim()
        _uiState.update { it.copy(showCreateFolderDialog = false, createFolderParentGroup = null) }
        if (clean.isBlank()) return

        viewModelScope.launch {
            val parentDir = if (group != null) {
                val baseRoot = Environment.getExternalStorageDirectory().absolutePath
                val groupDir = File(baseRoot, group)
                if (groupDir.exists() && groupDir.isDirectory) groupDir.absolutePath else baseRoot
            } else {
                _uiState.value.currentFmPath
            }
            val (ok, err) = fileOps.createFolder(parentDir, clean)
            if (!ok) {
                emitMsg(err ?: "Folder creation failed")
                return@launch
            }
            val newDir = File(parentDir, clean).absolutePath
            if (group != null) {
                // Jump directly into newly created folder ready to Paste!
                navigateTo(DoomRoute.FolderDetail("new_${newDir.hashCode()}", clean, explicitPath = newDir))
            } else {
                loadDirectory(_uiState.value.currentFmPath)
            }
        }
    }

    fun dismissFileOpProgress() {
        _uiState.update { it.copy(fileOpProgress = null) }
    }

    fun toggleFavorites(items: List<MediaRecord>) {
        if (items.isEmpty()) return
        val allFav = items.all { it.isFavorite }
        viewModelScope.launch(Dispatchers.IO) {
            dao.setFavorite(items.map { it.id }, !allFav)
        }
    }

    fun requestMoveToTrash(items: List<MediaRecord>) {
        if (items.isEmpty()) return
        val sender = fileOps.buildMediaStoreTrashIntent(items, moveToTrash = true)
        if (sender != null) {
            pendingOsConsentItems = items
            pendingOsConsentIsTrash = true
            _events.tryEmit(OneShotUiEvent.LaunchIntentSender(sender, pendingTrash = true, targets = items))
        } else {
            viewModelScope.launch {
                fileOps.recordTrashStateInDb(items, trashed = true)
                _uiState.update { it.copy(selectedIds = emptySet()) }
            }
        }
    }

    fun onOsConsentResult(approved: Boolean) {
        val items = pendingOsConsentItems
        val isTrash = pendingOsConsentIsTrash
        pendingOsConsentItems = emptyList()
        if (!approved || items.isEmpty()) {
            emitMsg("System permission declined")
            return
        }
        viewModelScope.launch {
            if (isTrash) {
                fileOps.recordTrashStateInDb(items, trashed = true)
            } else {
                dao.deleteByIds(items.map { it.id })
            }
            _uiState.update { it.copy(selectedIds = emptySet()) }
            triggerIncrementalScan()
        }
    }

    fun restoreFromTrash(items: List<MediaRecord>) {
        if (items.isEmpty()) return
        val sender = fileOps.buildMediaStoreTrashIntent(items, moveToTrash = false)
        if (sender != null) {
            _events.tryEmit(OneShotUiEvent.LaunchIntentSender(sender, pendingTrash = false, targets = items))
        }
        viewModelScope.launch {
            fileOps.recordTrashStateInDb(items, trashed = false)
            _uiState.update { it.copy(selectedIds = emptySet()) }
        }
    }

    fun requestPermanentDelete(items: List<MediaRecord>) {
        if (items.isEmpty()) return
        viewModelScope.launch {
            fileOps.deletePermanentlyWithProgress(items).collectLatest { progress ->
                _uiState.update { it.copy(fileOpProgress = progress) }
                if (progress.done && progress.failures.isNotEmpty()) {
                    val sender = fileOps.buildMediaStoreDeleteIntent(items)
                    if (sender != null) {
                        pendingOsConsentItems = items
                        pendingOsConsentIsTrash = false
                        _uiState.update { it.copy(fileOpProgress = null) }
                        _events.tryEmit(OneShotUiEvent.LaunchIntentSender(sender, pendingTrash = false, targets = items))
                    }
                } else if (progress.done) {
                    _uiState.update { it.copy(selectedIds = emptySet()) }
                    triggerIncrementalScan()
                }
            }
        }
    }

    fun shareItems(items: List<MediaRecord>) {
        val intent = fileOps.buildShareIntent(items)
        if (intent != null) {
            _events.tryEmit(OneShotUiEvent.LaunchIntent(intent))
        }
    }

    fun setAsWallpaper(item: MediaRecord) {
        viewModelScope.launch {
            val ok = fileOps.setAsWallpaper(item)
            emitMsg(if (ok) "Wallpaper updated" else "Failed to set wallpaper")
        }
    }

    fun setAsRingtone(item: MediaRecord) {
        val (ok, permIntent) = fileOps.setAsRingtone(item)
        if (permIntent != null) {
            _events.tryEmit(OneShotUiEvent.LaunchIntent(permIntent))
            emitMsg("Allow 'Modify system settings' to set Ringtone")
        } else {
            emitMsg(if (ok) "Ringtone updated" else "Unable to set Ringtone")
        }
    }

    fun saveDocScreenshotAndShare(bitmap: Bitmap, docName: String) {
        viewModelScope.launch {
            val stem = docName.substringBeforeLast('.').ifBlank { "DOOM_Doc" }
            val (_, shareIntent) = fileOps.saveBitmapToScreenshotsAndBuildShareIntent(bitmap, stem)
            if (shareIntent != null) {
                _events.tryEmit(OneShotUiEvent.LaunchIntent(shareIntent))
            }
            triggerIncrementalScan()
        }
    }

    fun saveEditedImage(item: MediaRecord, bitmap: Bitmap, replaceOriginal: Boolean) {
        viewModelScope.launch {
            val (ok, savedName) = fileOps.saveEditedImageBitmap(item, bitmap, replaceOriginal)
            emitMsg(if (ok) "Saved $savedName" else (savedName ?: "Save failed"))
            if (ok) triggerIncrementalScan()
        }
    }

    fun saveEditedText(item: MediaRecord, newText: String, replaceOriginal: Boolean) {
        viewModelScope.launch {
            val (ok, savedName) = fileOps.saveEditedTextFile(item, newText, replaceOriginal)
            emitMsg(if (ok) "Saved $savedName" else (savedName ?: "Save failed"))
            if (ok) triggerIncrementalScan()
        }
    }

    fun openRenameDialog(item: MediaRecord) {
        _uiState.update { it.copy(renameTarget = item) }
    }

    fun dismissRenameDialog() {
        _uiState.update { it.copy(renameTarget = null) }
    }

    fun confirmRename(item: MediaRecord, newName: String) {
        _uiState.update { it.copy(renameTarget = null) }
        viewModelScope.launch {
            val (ok, err) = fileOps.renameFile(item, newName)
            emitMsg(if (ok) "Renamed to $newName" else (err ?: "Rename failed"))
            if (ok) {
                val infoItem = _uiState.value.viewerInfoSheetItem
                if (infoItem?.id == item.id) {
                    _uiState.update { it.copy(viewerInfoSheetItem = infoItem.copy(name = newName)) }
                }
                loadDirectory(_uiState.value.currentFmPath)
            }
        }
    }

    // File Manager directory browsing
    fun loadDirectory(path: String) {
        viewModelScope.launch {
            val entries = mediaRepo.listDirectory(path)
            _uiState.update { it.copy(currentFmPath = path, fmEntries = entries, fmSelectedPaths = emptySet()) }
        }
    }

    fun setFmSort(sort: SortOption) {
        _uiState.update { it.copy(fmSort = sort) }
    }

    fun setFmSearchQuery(q: String) {
        _uiState.update { it.copy(fmSearchQuery = q) }
    }

    fun setSearchQuery(q: String) {
        _uiState.update { it.copy(searchQuery = q) }
    }

    fun setSearchTypeFilter(type: MediaType?) {
        _uiState.update { it.copy(searchTypeFilter = type) }
    }

    fun openPlaylistPicker(itemIds: List<String>) {
        _uiState.update { it.copy(showPlaylistPickerForIds = itemIds) }
    }

    fun dismissPlaylistPicker() {
        _uiState.update { it.copy(showPlaylistPickerForIds = emptyList()) }
    }

    fun createPlaylist(name: String, initialIds: List<String>) {
        viewModelScope.launch {
            prefsRepo.savePlaylist("pl_${System.currentTimeMillis()}", name, initialIds)
            _uiState.update { it.copy(showPlaylistPickerForIds = emptyList()) }
            emitMsg("Playlist '$name' saved")
        }
    }

    fun addItemsToPlaylist(playlist: PlaylistModel, newIds: List<String>) {
        viewModelScope.launch {
            prefsRepo.savePlaylist(playlist.id, playlist.name, playlist.itemIds + newIds)
            _uiState.update { it.copy(showPlaylistPickerForIds = emptyList()) }
            emitMsg("Added to ${playlist.name}")
        }
    }

    fun deletePlaylist(id: String) {
        viewModelScope.launch { prefsRepo.deletePlaylist(id) }
    }

    // Vault & PIN security (Instant non-encrypted hidden folder, silent moves!)
    fun configureSixDigitPin(pin: String) {
        if (vaultManager.setSixDigitPin(pin)) {
            _uiState.update {
                it.copy(
                    vaultPinConfigured = true,
                    vaultUnlocked = true,
                    vaultError = null,
                    appLockPending = false
                )
            }
        } else {
            _uiState.update { it.copy(vaultError = "Enter 6 digits") }
        }
    }

    fun unlockVaultOrApp(pin: String, unlockAppLockToo: Boolean = false) {
        viewModelScope.launch {
            when (val res = vaultManager.verifyAndUnlock(pin)) {
                is VaultManager.UnlockResult.Success -> {
                    _uiState.update {
                        it.copy(
                            vaultUnlocked = true,
                            vaultError = null,
                            vaultLockoutSec = 0,
                            appLockPending = if (unlockAppLockToo) false else it.appLockPending
                        )
                    }
                }
                is VaultManager.UnlockResult.InvalidPin -> {
                    _uiState.update { it.copy(vaultError = "Incorrect PIN") }
                }
                is VaultManager.UnlockResult.LockedOut -> {
                    _uiState.update {
                        it.copy(
                            vaultLockoutSec = res.remainingSeconds,
                            vaultError = "Too many attempts. Wait ${res.remainingSeconds}s"
                        )
                    }
                }
            }
        }
    }

    fun lockVaultImmediately() {
        vaultManager.lockVault()
    }

    fun onAppBackgrounded() {
        val settings = _uiState.value.settings
        if (settings.autoLockOnBackground) {
            vaultManager.lockVault()
            if (settings.appLockEnabled && vaultManager.isPinConfigured()) {
                _uiState.update { it.copy(appLockPending = true) }
            }
        }
    }

    fun getSafeMediaRecords(): List<MediaRecord> {
        val list = _uiState.value.vaultItems.map { it.toMediaRecord(vaultManager.safeDir) }
        return NaturalSort.sortMedia(list, _uiState.value.settings.defaultFileSort)
    }

    fun restoreFromSafe(entries: List<VaultItemMetadata>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            val outDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "DOOM_Restored"
            )
            vaultManager.removeFromSafe(entries.map { it.id }.toSet(), outDir, deletePermanent = false)
            triggerIncrementalScan()
        }
    }

    fun deletePermanentlyFromSafe(entries: List<VaultItemMetadata>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            vaultManager.removeFromSafe(entries.map { it.id }.toSet(), restoreOutDir = null, deletePermanent = true)
        }
    }

    fun setEqualizerSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showEqualizerSheet = visible) }
    }

    fun setQueueSheetVisible(visible: Boolean) {
        _uiState.update { it.copy(showQueueSheet = visible) }
    }

    fun clearThumbnailCache() {
        viewModelScope.launch {
            val freed = thumbnailEngine.clearCacheOnly()
            _uiState.update { it.copy(cacheSizeBytes = 0L) }
            emitMsg("Cleared ${NaturalSort.formatBytes(freed)} cache")
        }
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_uiState.value.settings)
        _uiState.update { it.copy(settings = next) }
        playback.updateSettings(next)
        viewModelScope.launch { prefsRepo.saveSettings(next) }
    }

    fun emitMsg(message: String) {
        _events.tryEmit(OneShotUiEvent.ShowMessage(message))
    }

    override fun onCleared() {
        playback.release()
        super.onCleared()
    }
}
