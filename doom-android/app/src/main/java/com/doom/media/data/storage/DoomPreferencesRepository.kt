package com.doom.media.data.storage

import com.doom.media.data.db.BookmarkEntity
import com.doom.media.data.db.DoomDao
import com.doom.media.data.db.PlaylistEntity
import com.doom.media.data.db.PreferenceEntry
import com.doom.media.model.AccentPaletteOption
import com.doom.media.model.AlbumPreviewStyle
import com.doom.media.model.AppSettings
import com.doom.media.model.AspectRatioOption
import com.doom.media.model.HomeLayoutMode
import com.doom.media.model.LockScreenMode
import com.doom.media.model.NavDirection
import com.doom.media.model.OrientationOption
import com.doom.media.model.RepeatModeOption
import com.doom.media.model.SortOption
import com.doom.media.model.ThemeMode
import com.doom.media.model.ThumbnailQuality
import com.doom.media.model.TopZoneFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

data class PlaylistModel(
    val id: String,
    val name: String,
    val itemIds: List<String>,
    val createdAt: Long
)

class DoomPreferencesRepository(private val dao: DoomDao) {

    suspend fun loadSettings(): AppSettings = withContext(Dispatchers.IO) {
        val map = dao.getAllPreferences().associate { it.key to it.value }
        if (map.isEmpty()) return@withContext AppSettings()

        val legacyLight = map["lightMode"]?.toBooleanStrictOrNull()
        val theme = enumOrDefault(
            map["themeMode"],
            if (legacyLight == false) ThemeMode.DARK else ThemeMode.LIGHT
        )

        AppSettings(
            themeMode = theme,
            accentColor = enumOrDefault(map["accentColor"], AccentPaletteOption.LIGHT_BLUE),
            defaultHomeLayout = enumOrDefault(map["defaultHomeLayout"], HomeLayoutMode.GRID),
            defaultStartupSection = enumOrDefault(map["defaultStartupSection"], TopZoneFilter.ALL),
            gridColumns = map["gridColumns"]?.toIntOrNull()?.coerceIn(2, 6) ?: 4,
            albumPreviewStyle = enumOrDefault(map["albumPreviewStyle"], AlbumPreviewStyle.COLLAGE_2X2),
            showTopZone = map["showTopZone"]?.toBooleanStrictOrNull() ?: true,
            folderSort = enumOrDefault(map["folderSort"], SortOption.NATURAL_ASC),
            defaultFileSort = enumOrDefault(map["defaultFileSort"], SortOption.NATURAL_ASC),
            thumbnailQuality = enumOrDefault(map["thumbnailQuality"], ThumbnailQuality.BALANCED),
            showFilenames = map["showFilenames"]?.toBooleanStrictOrNull() ?: false,
            showFolderCounts = map["showFolderCounts"]?.toBooleanStrictOrNull() ?: true,
            viewerNavDirection = enumOrDefault(map["viewerNavDirection"], NavDirection.VERTICAL),
            defaultOrientation = enumOrDefault(map["defaultOrientation"], OrientationOption.AUTO),
            gestureSensitivity = map["gestureSensitivity"]?.toFloatOrNull()?.coerceIn(0.4f, 2.0f) ?: 1.0f,
            gestureConflictProtection = map["gestureConflictProtection"]?.toBooleanStrictOrNull() ?: true,
            floatingBarTimeoutMs = map["floatingBarTimeoutMs"]?.toLongOrNull()?.coerceIn(1500L, 12000L) ?: 4000L,
            reducedMotion = map["reducedMotion"]?.toBooleanStrictOrNull() ?: false,
            defaultVideoSpeed = map["defaultVideoSpeed"]?.toFloatOrNull()?.coerceIn(0.25f, 3.0f) ?: 1.0f,
            defaultAudioSpeed = map["defaultAudioSpeed"]?.toFloatOrNull()?.coerceIn(0.25f, 3.0f) ?: 1.0f,
            aspectRatio = enumOrDefault(map["aspectRatio"], AspectRatioOption.FIT),
            autoPlayNext = map["autoPlayNext"]?.toBooleanStrictOrNull() ?: true,
            repeatMode = enumOrDefault(map["repeatMode"], RepeatModeOption.OFF),
            shuffleEnabled = map["shuffleEnabled"]?.toBooleanStrictOrNull() ?: false,
            videoMuted = map["videoMuted"]?.toBooleanStrictOrNull() ?: false,
            backgroundPlaybackEnabled = map["backgroundPlaybackEnabled"]?.toBooleanStrictOrNull() ?: true,
            backgroundVideoAudioEnabled = map["backgroundVideoAudioEnabled"]?.toBooleanStrictOrNull() ?: true,
            lockScreenControlsEnabled = map["lockScreenControlsEnabled"]?.toBooleanStrictOrNull() ?: true,
            lockScreenMode = enumOrDefault(map["lockScreenMode"], LockScreenMode.BOTH),
            pipEnabled = map["pipEnabled"]?.toBooleanStrictOrNull() ?: true,
            audioFocusEnabled = map["audioFocusEnabled"]?.toBooleanStrictOrNull() ?: true,
            pauseOnHeadphoneDisconnect = map["pauseOnHeadphoneDisconnect"]?.toBooleanStrictOrNull() ?: true,
            equalizerEnabled = map["equalizerEnabled"]?.toBooleanStrictOrNull() ?: false,
            equalizerBandsMb = parseIntList(map["equalizerBandsMb"], listOf(0, 0, 0, 0, 0)),
            excludedFolderIds = parseStringSet(map["excludedFolderIds"]),
            customGroupOrder = parseStringList(map["customGroupOrder"]),
            customListBadgeOrder = parseStringList(map["customListBadgeOrder"]),
            safTreeUris = parseStringList(map["safTreeUris"]),
            appLockEnabled = map["appLockEnabled"]?.toBooleanStrictOrNull() ?: false,
            autoLockOnBackground = map["autoLockOnBackground"]?.toBooleanStrictOrNull() ?: true
        )
    }

    suspend fun saveSettings(s: AppSettings) = withContext(Dispatchers.IO) {
        val entries = listOf(
            PreferenceEntry("themeMode", s.themeMode.name),
            PreferenceEntry("accentColor", s.accentColor.name),
            PreferenceEntry("defaultHomeLayout", s.defaultHomeLayout.name),
            PreferenceEntry("defaultStartupSection", s.defaultStartupSection.name),
            PreferenceEntry("gridColumns", s.gridColumns.toString()),
            PreferenceEntry("albumPreviewStyle", s.albumPreviewStyle.name),
            PreferenceEntry("showTopZone", s.showTopZone.toString()),
            PreferenceEntry("folderSort", s.folderSort.name),
            PreferenceEntry("defaultFileSort", s.defaultFileSort.name),
            PreferenceEntry("thumbnailQuality", s.thumbnailQuality.name),
            PreferenceEntry("showFilenames", s.showFilenames.toString()),
            PreferenceEntry("showFolderCounts", s.showFolderCounts.toString()),
            PreferenceEntry("viewerNavDirection", s.viewerNavDirection.name),
            PreferenceEntry("defaultOrientation", s.defaultOrientation.name),
            PreferenceEntry("gestureSensitivity", s.gestureSensitivity.toString()),
            PreferenceEntry("gestureConflictProtection", s.gestureConflictProtection.toString()),
            PreferenceEntry("floatingBarTimeoutMs", s.floatingBarTimeoutMs.toString()),
            PreferenceEntry("reducedMotion", s.reducedMotion.toString()),
            PreferenceEntry("defaultVideoSpeed", s.defaultVideoSpeed.toString()),
            PreferenceEntry("defaultAudioSpeed", s.defaultAudioSpeed.toString()),
            PreferenceEntry("aspectRatio", s.aspectRatio.name),
            PreferenceEntry("autoPlayNext", s.autoPlayNext.toString()),
            PreferenceEntry("repeatMode", s.repeatMode.name),
            PreferenceEntry("shuffleEnabled", s.shuffleEnabled.toString()),
            PreferenceEntry("videoMuted", s.videoMuted.toString()),
            PreferenceEntry("backgroundPlaybackEnabled", s.backgroundPlaybackEnabled.toString()),
            PreferenceEntry("backgroundVideoAudioEnabled", s.backgroundVideoAudioEnabled.toString()),
            PreferenceEntry("lockScreenControlsEnabled", s.lockScreenControlsEnabled.toString()),
            PreferenceEntry("lockScreenMode", s.lockScreenMode.name),
            PreferenceEntry("pipEnabled", s.pipEnabled.toString()),
            PreferenceEntry("audioFocusEnabled", s.audioFocusEnabled.toString()),
            PreferenceEntry("pauseOnHeadphoneDisconnect", s.pauseOnHeadphoneDisconnect.toString()),
            PreferenceEntry("equalizerEnabled", s.equalizerEnabled.toString()),
            PreferenceEntry("equalizerBandsMb", s.equalizerBandsMb.joinToString(",")),
            PreferenceEntry("excludedFolderIds", s.excludedFolderIds.joinToString("\n")),
            PreferenceEntry("customGroupOrder", s.customGroupOrder.joinToString("\n")),
            PreferenceEntry("customListBadgeOrder", s.customListBadgeOrder.joinToString("\n")),
            PreferenceEntry("safTreeUris", s.safTreeUris.joinToString("\n")),
            PreferenceEntry("appLockEnabled", s.appLockEnabled.toString()),
            PreferenceEntry("autoLockOnBackground", s.autoLockOnBackground.toString())
        )
        dao.savePreferences(entries)
    }

    fun observePlaylists(): Flow<List<PlaylistModel>> =
        dao.observePlaylists().map { list ->
            list.map { p ->
                PlaylistModel(
                    id = p.id,
                    name = p.name,
                    itemIds = p.serializedItemIds.split("\n").filter { it.isNotBlank() },
                    createdAt = p.createdAt
                )
            }
        }

    suspend fun savePlaylist(id: String, name: String, itemIds: List<String>) = withContext(Dispatchers.IO) {
        dao.upsertPlaylist(
            PlaylistEntity(
                id = id,
                name = name.trim(),
                serializedItemIds = itemIds.distinct().joinToString("\n"),
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun deletePlaylist(id: String) = withContext(Dispatchers.IO) {
        dao.deletePlaylist(id)
    }

    fun observeBookmarks(mediaId: String): Flow<List<BookmarkEntity>> =
        dao.observeBookmarksForMedia(mediaId)

    suspend fun addBookmark(mediaId: String, positionMs: Long, label: String) = withContext(Dispatchers.IO) {
        dao.upsertBookmark(
            BookmarkEntity(
                id = "bm_${System.currentTimeMillis()}",
                mediaId = mediaId,
                positionMs = positionMs,
                label = label,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun removeBookmark(id: String) = withContext(Dispatchers.IO) {
        dao.deleteBookmark(id)
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }

    private fun parseIntList(raw: String?, fallback: List<Int>): List<Int> {
        if (raw.isNullOrBlank()) return fallback
        val parsed = raw.split(",").mapNotNull { it.trim().toIntOrNull() }
        return if (parsed.size == 5) parsed else fallback
    }

    private fun parseStringList(raw: String?): List<String> =
        raw?.split("\n")?.filter { it.isNotBlank() } ?: emptyList()

    private fun parseStringSet(raw: String?): Set<String> =
        raw?.split("\n")?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
}
