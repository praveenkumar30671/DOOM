package com.doom.media

import android.Manifest
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.MediaType
import com.doom.media.ui.DoomRoute
import com.doom.media.ui.DoomViewModel
import com.doom.media.ui.OneShotUiEvent
import com.doom.media.ui.components.AppLockOverlay
import com.doom.media.ui.components.ClipboardPasteFloatingBar
import com.doom.media.ui.components.GlobalDialogsAndSheets
import com.doom.media.ui.components.MiniPlaybackBar
import com.doom.media.ui.components.MultiSelectFloatingBar
import com.doom.media.ui.components.TrashOrVaultMultiSelectBar
import com.doom.media.ui.screens.FolderDetailScreen
import com.doom.media.ui.screens.HomeScreen
import com.doom.media.ui.screens.PlaylistsScreen
import com.doom.media.ui.screens.SearchScreen
import com.doom.media.ui.screens.SettingsScreen
import com.doom.media.ui.screens.TrashScreen
import com.doom.media.ui.screens.VaultScreen
import com.doom.media.ui.screens.ViewerHostScreen
import com.doom.media.ui.theme.DoomTheme
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {

    private val vm: DoomViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.onPermissionsUpdated()
    }

    private val intentSenderLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        vm.onOsConsentResult(result.resultCode == RESULT_OK)
    }

    private val safTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            if (vm.uiState.value.clipboard != null) {
                vm.pasteClipboardToSafTree(uri)
            } else {
                vm.ingestSafTree(uri)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleViewIntent(intent)
        requestInitialMediaPermissionsIfNeeded()

        setContent {
            val state by vm.uiState.collectAsState()
            val playback by vm.playback.state.collectAsState()
            val snackbarHostState = remember { SnackbarHostState() }

            // Recent Apps switcher privacy & screenshot shielding ONLY while Private Safe (or its preview) is open
            LaunchedEffect(state.isVaultSecuritySensitiveScreen) {
                if (state.isVaultSecuritySensitiveScreen) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setRecentsScreenshotEnabled(false)
                    }
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        setRecentsScreenshotEnabled(true)
                    }
                }
            }

            LaunchedEffect(Unit) {
                vm.events.collectLatest { evt ->
                    when (evt) {
                        is OneShotUiEvent.LaunchIntentSender -> {
                            intentSenderLauncher.launch(IntentSenderRequest.Builder(evt.sender).build())
                        }
                        is OneShotUiEvent.LaunchIntent -> {
                            runCatching { startActivity(evt.intent) }
                        }
                        is OneShotUiEvent.ShowMessage -> {
                            snackbarHostState.showSnackbar(evt.message)
                        }
                    }
                }
            }

            BackHandler(enabled = true) {
                val handled = vm.handleBackPress()
                if (!handled) {
                    finish()
                }
            }

            DoomTheme(
                themeMode = state.settings.themeMode,
                accentColor = state.settings.accentColor
            ) {
                val blurVaultSwitcher = state.isVaultSecuritySensitiveScreen && !state.isWindowFocused

                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(if (blurVaultSwitcher) 26.dp else 0.dp)
                    ) {
                        if (state.appLockPending) {
                            AppLockOverlay(
                                errorText = state.vaultError,
                                onUnlockPin = { pin -> vm.unlockVaultOrApp(pin, unlockAppLockToo = true) }
                            )
                        } else {
                            Scaffold(
                                snackbarHost = { SnackbarHost(snackbarHostState) }
                            ) { innerPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(innerPadding)
                                ) {
                                    Column(modifier = Modifier.fillMaxSize()) {
                                        Box(modifier = Modifier.weight(1f)) {
                                            when (val route = state.route) {
                                                is DoomRoute.Home -> HomeScreen(
                                                    state = state,
                                                    vm = vm,
                                                    onRequestSafTree = { safTreeLauncher.launch(null) }
                                                )

                                                is DoomRoute.FolderDetail -> FolderDetailScreen(
                                                    folderId = route.folderId,
                                                    title = route.title,
                                                    explicitPath = route.explicitPath,
                                                    state = state,
                                                    vm = vm
                                                )

                                                is DoomRoute.Viewer -> ViewerHostScreen(
                                                    queue = route.queue,
                                                    initialIndex = route.initialIndex,
                                                    sourceTitle = route.sourceTitle,
                                                    isVaultPreview = route.isVaultPreview,
                                                    state = state,
                                                    playback = playback,
                                                    vm = vm,
                                                    onEnterPip = ::enterVideoPipMode
                                                )

                                                is DoomRoute.Search -> SearchScreen(state, vm)
                                                is DoomRoute.Settings -> SettingsScreen(
                                                    state = state,
                                                    vm = vm,
                                                    onRequestSafTree = { safTreeLauncher.launch(null) }
                                                )
                                                is DoomRoute.Trash -> TrashScreen(state, vm)
                                                is DoomRoute.Vault -> VaultScreen(state, vm)
                                                is DoomRoute.Playlists -> PlaylistsScreen(state, vm)
                                            }
                                        }

                                        // Persistent MiniPlayer Bar outside fullscreen Viewer
                                        val activePlayback = playback.activeItem
                                        val showMini = activePlayback != null && state.route !is DoomRoute.Viewer && !state.isInPip
                                        if (showMini && activePlayback != null) {
                                            MiniPlaybackBar(
                                                playback = playback,
                                                thumbnailEngine = vm.thumbnailEngine,
                                                onOpenNowPlaying = {
                                                    val q = playback.queue.ifEmpty { listOf(activePlayback) }
                                                    vm.openFileInSharedViewer(activePlayback, q, activePlayback.folderName)
                                                },
                                                onPrevious = { vm.playback.previousTrack() },
                                                onTogglePlayPause = { vm.playback.togglePlayPause() },
                                                onNext = { vm.playback.nextTrack() },
                                                onClose = { vm.playback.stopPlayback() }
                                            )
                                        }
                                    }

                                    // Context-Aware Floating Multi-Select Bar
                                    if (state.selectedIds.isNotEmpty() && state.route !is DoomRoute.Viewer) {
                                        when (state.route) {
                                            is DoomRoute.Trash -> {
                                                val trashedSelected = state.trashedMedia.filter { it.id in state.selectedIds }
                                                TrashOrVaultMultiSelectBar(
                                                    isVault = false,
                                                    selectedItems = trashedSelected,
                                                    state = state,
                                                    vm = vm,
                                                    modifier = Modifier.align(Alignment.BottomCenter)
                                                )
                                            }
                                            is DoomRoute.Vault -> {
                                                val safeSelected = vm.getSafeMediaRecords().filter { it.id in state.selectedIds }
                                                TrashOrVaultMultiSelectBar(
                                                    isVault = true,
                                                    selectedItems = safeSelected,
                                                    state = state,
                                                    vm = vm,
                                                    modifier = Modifier.align(Alignment.BottomCenter)
                                                )
                                            }
                                            else -> {
                                                val selectedItems = state.allMedia.filter { it.id in state.selectedIds }
                                                MultiSelectFloatingBar(
                                                    selectedItems = selectedItems,
                                                    vm = vm,
                                                    modifier = Modifier.align(Alignment.BottomCenter)
                                                )
                                            }
                                        }
                                    } else if (state.clipboard != null && state.route !is DoomRoute.Viewer) {
                                        // Persistent Copy/Move Paste + Cancel bar across Grid/List Home, FolderDetail, and Private Safe
                                        val clip = state.clipboard!!
                                        val currentRoute = state.route
                                        val showFloatingClipboard = currentRoute is DoomRoute.FolderDetail ||
                                            currentRoute is DoomRoute.Vault ||
                                            (currentRoute is DoomRoute.Home && state.layoutMode != HomeLayoutMode.FILE_MANAGER)

                                        if (showFloatingClipboard) {
                                            val canPaste = currentRoute is DoomRoute.FolderDetail ||
                                                (currentRoute is DoomRoute.Vault && state.vaultUnlocked)
                                            val pasteLabel = when (currentRoute) {
                                                is DoomRoute.Vault -> "Paste to Safe"
                                                else -> "Paste Here"
                                            }
                                            ClipboardPasteFloatingBar(
                                                clipboard = clip,
                                                canPasteHere = canPaste,
                                                pasteLabel = pasteLabel,
                                                onPaste = {
                                                    when (currentRoute) {
                                                        is DoomRoute.FolderDetail -> vm.pasteClipboardIntoFolder(
                                                            currentRoute.folderId,
                                                            currentRoute.title,
                                                            currentRoute.explicitPath
                                                        )
                                                        is DoomRoute.Vault -> vm.pasteClipboardIntoPrivateSafe()
                                                        else -> {}
                                                    }
                                                },
                                                onCancel = { vm.cancelClipboard() },
                                                modifier = Modifier.align(Alignment.BottomCenter)
                                            )
                                        }
                                    }

                                    GlobalDialogsAndSheets(state = state, playback = playback, vm = vm)
                                }
                            }
                        }
                    }

                    // Translucent Privacy Shield when switching apps / opening Recents over Private Safe
                    if (blurVaultSwitcher) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xD907090F)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = "Private Safe Protected",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        vm.setWindowFocused(hasFocus)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleViewIntent(intent)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val state = vm.uiState.value
        val playback = vm.playback.state.value
        if (state.settings.pipEnabled &&
            state.route is DoomRoute.Viewer &&
            playback.activeItem?.mediaType == MediaType.VIDEO &&
            playback.isPlaying
        ) {
            enterVideoPipMode()
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        vm.setPipActive(isInPictureInPictureMode)
    }

    override fun onStop() {
        super.onStop()
        vm.playback.onActivityStopped(inPip = isInPictureInPictureMode)
        if (!isChangingConfigurations) {
            vm.onAppBackgrounded()
        }
    }

    private fun enterVideoPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            runCatching { enterPictureInPictureMode(params) }
        }
    }

    private fun handleViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri -> vm.openExternalUri(uri) }
        }
    }

    private fun requestInitialMediaPermissionsIfNeeded() {
        val perms = vm.mediaRepo.checkPermissions()
        if (!perms.hasAnyMediaAccess) {
            launchGranularPermissions()
        }
    }

    private fun launchGranularPermissions() {
        val toRequest = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_AUDIO,
                Manifest.permission.POST_NOTIFICATIONS
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(toRequest)
    }
}
