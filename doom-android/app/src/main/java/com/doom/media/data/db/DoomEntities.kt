package com.doom.media.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["folderId"]),
        Index(value = ["mediaType"]),
        Index(value = ["isTrashed"]),
        Index(value = ["isVaulted"]),
        Index(value = ["dateModified"]),
        Index(value = ["contentUri"], unique = true)
    ]
)
data class MediaEntity(
    @PrimaryKey val id: String,
    val name: String,
    val mimeType: String,
    val mediaType: String,
    val contentUri: String,
    val filePath: String?,
    val folderId: String,
    val folderName: String,
    val parentGroup: String,
    val isSystemFolder: Boolean,
    val relativePath: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val dateAdded: Long,
    val dateModified: Long,
    val lastPositionMs: Long,
    val lastPlayedAt: Long,
    val isFavorite: Boolean,
    val isTrashed: Boolean,
    val trashedAtMs: Long?,
    val expiresAtMs: Long?,
    val isVaulted: Boolean,
    val artist: String?,
    val album: String?,
    val sourceKind: String
) {
    fun toModel(): MediaRecord = MediaRecord(
        id = id,
        name = name,
        mimeType = mimeType,
        mediaType = runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.DOCUMENT),
        contentUri = contentUri,
        filePath = filePath,
        folderId = folderId,
        folderName = folderName,
        parentGroup = parentGroup,
        isSystemFolder = isSystemFolder,
        relativePath = relativePath,
        sizeBytes = sizeBytes,
        durationMs = durationMs,
        width = width,
        height = height,
        dateAdded = dateAdded,
        dateModified = dateModified,
        lastPositionMs = lastPositionMs,
        lastPlayedAt = lastPlayedAt,
        isFavorite = isFavorite,
        isTrashed = isTrashed,
        trashedAtMs = trashedAtMs,
        expiresAtMs = expiresAtMs,
        isVaulted = isVaulted,
        artist = artist,
        album = album,
        sourceKind = sourceKind
    )

    companion object {
        fun fromModel(m: MediaRecord): MediaEntity = MediaEntity(
            id = m.id,
            name = m.name,
            mimeType = m.mimeType,
            mediaType = m.mediaType.name,
            contentUri = m.contentUri,
            filePath = m.filePath,
            folderId = m.folderId,
            folderName = m.folderName,
            parentGroup = m.parentGroup,
            isSystemFolder = m.isSystemFolder,
            relativePath = m.relativePath,
            sizeBytes = m.sizeBytes,
            durationMs = m.durationMs,
            width = m.width,
            height = m.height,
            dateAdded = m.dateAdded,
            dateModified = m.dateModified,
            lastPositionMs = m.lastPositionMs,
            lastPlayedAt = m.lastPlayedAt,
            isFavorite = m.isFavorite,
            isTrashed = m.isTrashed,
            trashedAtMs = m.trashedAtMs,
            expiresAtMs = m.expiresAtMs,
            isVaulted = m.isVaulted,
            artist = m.artist,
            album = m.album,
            sourceKind = m.sourceKind
        )
    }
}

@Entity(tableName = "playlists")
data class PlaylistEntity(
    @PrimaryKey val id: String,
    val name: String,
    val serializedItemIds: String,
    val createdAt: Long
)

@Entity(tableName = "bookmarks")
data class BookmarkEntity(
    @PrimaryKey val id: String,
    val mediaId: String,
    val positionMs: Long,
    val label: String,
    val createdAt: Long
)

@Entity(tableName = "app_preferences")
data class PreferenceEntry(
    @PrimaryKey val key: String,
    val value: String
)
