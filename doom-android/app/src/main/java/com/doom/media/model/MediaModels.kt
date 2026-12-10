package com.doom.media.model

enum class MediaType {
    IMAGE,
    VIDEO,
    AUDIO,
    DOCUMENT,
    CODE,
    APK,
    ARCHIVE
}

enum class SortOption(val label: String) {
    NATURAL_ASC("Name (1–9 / A–Z)"),
    NAME_DESC("Name (Z–A)"),
    DATE_MODIFIED_DESC("Modified (Newest)"),
    DATE_MODIFIED_ASC("Modified (Oldest)"),
    SIZE_DESC("Largest First"),
    SIZE_ASC("Smallest First"),
    DURATION_DESC("Longest Duration")
}

enum class HomeLayoutMode {
    GRID,
    LIST,
    FILE_MANAGER
}

enum class TopZoneFilter(val label: String) {
    ALL("All"),
    RECENT("Recent Files"),
    FAVORITES("Favorites"),
    CONTINUE("Continue Watching"),
    PLAYLISTS("Playlists"),
    PROTECTED("Protected")
}

enum class NavDirection {
    VERTICAL,
    HORIZONTAL
}

enum class RepeatModeOption {
    OFF,
    ALL,
    ONE
}

enum class AspectRatioOption(val label: String) {
    FIT("Fit"),
    FILL("Fill"),
    STRETCH("Stretch"),
    RATIO_16_9("16:9"),
    RATIO_4_3("4:3")
}

enum class OrientationOption(val label: String) {
    AUTO("Auto"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Landscape")
}

enum class AlbumPreviewStyle {
    SINGLE,
    COLLAGE_2X2
}

enum class ThumbnailQuality(val maxPx: Int, val jpegQuality: Int) {
    FAST(240, 72),
    BALANCED(360, 82),
    HIGH(512, 90)
}

enum class LockScreenMode {
    BOTH,
    AUDIO_ONLY,
    VIDEO_ONLY
}

enum class ThemeMode(val label: String) {
    LIGHT("Light"),
    DARK("Dark"),
    BLUEVISION("BlueVision")
}

enum class AccentPaletteOption(val label: String, val colorHex: Long) {
    CYBERPUNK_YELLOW("Cyber Yellow", 0xFFFACC15),
    LIGHT_GREEN("Light Green", 0xFF4ADE80),
    DARK_GREEN("Dark Green", 0xFF15803D),
    WHITE("Crisp White", 0xFFF8FAFC),
    LIGHT_BLUE("Light Blue", 0xFF38BDF8),
    DARK_BLUE("Dark Blue", 0xFF1D4ED8),
    RED("Red", 0xFFEF4444),
    ORANGE("Orange", 0xFFF97316),
    PINK("Pink", 0xFFEC4899)
}

data class MediaRecord(
    val id: String,
    val name: String,
    val mimeType: String,
    val mediaType: MediaType,
    val contentUri: String,
    val filePath: String? = null,
    val folderId: String,
    val folderName: String,
    val parentGroup: String,
    val isSystemFolder: Boolean,
    val relativePath: String,
    val sizeBytes: Long,
    val durationMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val dateAdded: Long = 0L,
    val dateModified: Long = 0L,
    val lastPositionMs: Long = 0L,
    val lastPlayedAt: Long = 0L,
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val trashedAtMs: Long? = null,
    val expiresAtMs: Long? = null,
    val isVaulted: Boolean = false,
    val artist: String? = null,
    val album: String? = null,
    val sourceKind: String = "mediastore"
)

data class FolderSummary(
    val id: String,
    val name: String,
    val parentGroup: String,
    val isSystemFolder: Boolean,
    val items: List<MediaRecord>,
    val previewItems: List<MediaRecord>,
    val totalSizeBytes: Long
)

data class LocalFolderGroup(
    val groupName: String,
    val folders: List<FolderSummary>
)

data class OrganizedFolders(
    val primaryFolders: List<FolderSummary>,
    val localGroups: List<LocalFolderGroup>,
    val allOrderedFolders: List<FolderSummary>
)

data class StorageVolumeInfo(
    val id: String,
    val name: String,
    val kind: String, // "internal" | "sd" | "otg"
    val path: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val isAccessible: Boolean
)

data class DirectoryEntry(
    val name: String,
    val path: String,
    val contentUri: String? = null,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val dateModified: Long,
    val childCount: Int,
    val mediaType: MediaType?
)

data class FileOperationProgress(
    val operationLabel: String,
    val completed: Int,
    val total: Int,
    val currentFileName: String,
    val bytesTransferred: Long = 0L,
    val totalBytes: Long = 0L,
    val failures: List<String> = emptyList(),
    val done: Boolean = false
) {
    val fraction: Float
        get() = when {
            totalBytes > 0L -> (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            total > 0 -> (completed.toFloat() / total.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
}

data class AppSettings(
    val themeMode: ThemeMode = ThemeMode.LIGHT,
    val accentColor: AccentPaletteOption = AccentPaletteOption.LIGHT_BLUE,
    val defaultHomeLayout: HomeLayoutMode = HomeLayoutMode.GRID,
    val defaultStartupSection: TopZoneFilter = TopZoneFilter.ALL,
    val gridColumns: Int = 4,
    val albumPreviewStyle: AlbumPreviewStyle = AlbumPreviewStyle.COLLAGE_2X2,
    val showTopZone: Boolean = true,
    val folderSort: SortOption = SortOption.NATURAL_ASC,
    val defaultFileSort: SortOption = SortOption.NATURAL_ASC,
    val thumbnailQuality: ThumbnailQuality = ThumbnailQuality.BALANCED,
    val showFilenames: Boolean = false,
    val showFolderCounts: Boolean = true,
    val viewerNavDirection: NavDirection = NavDirection.VERTICAL,
    val defaultOrientation: OrientationOption = OrientationOption.AUTO,
    val gestureSensitivity: Float = 1.0f,
    val gestureConflictProtection: Boolean = true,
    val floatingBarTimeoutMs: Long = 4000L,
    val reducedMotion: Boolean = false,
    val defaultVideoSpeed: Float = 1.0f,
    val defaultAudioSpeed: Float = 1.0f,
    val aspectRatio: AspectRatioOption = AspectRatioOption.FIT,
    val autoPlayNext: Boolean = true,
    val repeatMode: RepeatModeOption = RepeatModeOption.OFF,
    val shuffleEnabled: Boolean = false,
    val videoMuted: Boolean = false,
    val backgroundPlaybackEnabled: Boolean = true,
    val backgroundVideoAudioEnabled: Boolean = true,
    val lockScreenControlsEnabled: Boolean = true,
    val lockScreenMode: LockScreenMode = LockScreenMode.BOTH,
    val pipEnabled: Boolean = true,
    val audioFocusEnabled: Boolean = true,
    val pauseOnHeadphoneDisconnect: Boolean = true,
    val equalizerEnabled: Boolean = false,
    val equalizerBandsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val excludedFolderIds: Set<String> = emptySet(),
    val customGroupOrder: List<String> = emptyList(),
    val customListBadgeOrder: List<String> = emptyList(),
    val safTreeUris: List<String> = emptyList(),
    val appLockEnabled: Boolean = false,
    val autoLockOnBackground: Boolean = true
)
