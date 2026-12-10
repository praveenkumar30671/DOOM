package com.doom.media.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface DoomDao {

    @Query("SELECT * FROM media_items WHERE isVaulted = 0 ORDER BY dateModified DESC")
    fun observeAllNonVaulted(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media_items WHERE isVaulted = 1 ORDER BY dateModified DESC")
    fun observeVaulted(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media_items WHERE isTrashed = 1 ORDER BY trashedAtMs DESC")
    fun observeTrashed(): Flow<List<MediaEntity>>

    @Query("SELECT * FROM media_items")
    suspend fun getAllSnapshot(): List<MediaEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMedia(items: List<MediaEntity>)

    @Query("DELETE FROM media_items WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM media_items WHERE sourceKind = :sourceKind AND isTrashed = 0 AND isVaulted = 0 AND id NOT IN (:activeIds)")
    suspend fun deleteStaleFromSource(sourceKind: String, activeIds: List<String>)

    @Query("UPDATE media_items SET isFavorite = :favorite WHERE id IN (:ids)")
    suspend fun setFavorite(ids: List<String>, favorite: Boolean)

    @Query("UPDATE media_items SET isTrashed = :trashed, trashedAtMs = :trashedAtMs, expiresAtMs = :expiresAtMs, isVaulted = 0 WHERE id IN (:ids)")
    suspend fun updateTrashState(ids: List<String>, trashed: Boolean, trashedAtMs: Long?, expiresAtMs: Long?)

    @Query("UPDATE media_items SET lastPositionMs = :posMs, lastPlayedAt = :playedAtMs WHERE id = :id")
    suspend fun updatePlaybackPosition(id: String, posMs: Long, playedAtMs: Long)

    @Query("UPDATE media_items SET name = :newName, relativePath = :newRelativePath, filePath = :newFilePath, dateModified = :modifiedMs WHERE id = :id")
    suspend fun updateItemIdentity(id: String, newName: String, newRelativePath: String, newFilePath: String?, modifiedMs: Long)

    @Query("UPDATE media_items SET folderId = :folderId, folderName = :folderName, parentGroup = :parentGroup, isSystemFolder = :isSystem, relativePath = :relativePath, filePath = :filePath WHERE id = :id")
    suspend fun updateItemLocation(
        id: String,
        folderId: String,
        folderName: String,
        parentGroup: String,
        isSystem: Boolean,
        relativePath: String,
        filePath: String?
    )

    @Query("SELECT * FROM media_items WHERE isTrashed = 1 AND expiresAtMs IS NOT NULL AND expiresAtMs <= :nowMs")
    suspend fun getExpiredTrash(nowMs: Long): List<MediaEntity>

    @Transaction
    suspend fun reconcileScannedSource(sourceKind: String, scanned: List<MediaEntity>) {
        if (scanned.isEmpty()) return
        val existingByUri = getAllSnapshot().associateBy { it.contentUri }
        val merged = scanned.map { item ->
            val old = existingByUri[item.contentUri]
            if (old != null) {
                item.copy(
                    id = old.id,
                    lastPositionMs = old.lastPositionMs,
                    lastPlayedAt = old.lastPlayedAt,
                    isFavorite = old.isFavorite,
                    isTrashed = old.isTrashed,
                    trashedAtMs = old.trashedAtMs,
                    expiresAtMs = old.expiresAtMs,
                    isVaulted = old.isVaulted
                )
            } else {
                item
            }
        }
        upsertMedia(merged)
        val activeIds = merged.map { it.id }
        // Keep chunking safe under SQLite 999 bind parameter limit
        if (activeIds.size <= 900) {
            deleteStaleFromSource(sourceKind, activeIds)
        } else {
            val activeSet = activeIds.toHashSet()
            val toDelete = existingByUri.values
                .filter { it.sourceKind == sourceKind && !it.isTrashed && !it.isVaulted && !activeSet.contains(it.id) }
                .map { it.id }
            toDelete.chunked(500).forEach { chunk -> deleteByIds(chunk) }
        }
    }

    // Playlists
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observePlaylists(): Flow<List<PlaylistEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: PlaylistEntity)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun deletePlaylist(id: String)

    // Bookmarks
    @Query("SELECT * FROM bookmarks WHERE mediaId = :mediaId ORDER BY positionMs ASC")
    fun observeBookmarksForMedia(mediaId: String): Flow<List<BookmarkEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBookmark(bookmark: BookmarkEntity)

    @Query("DELETE FROM bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: String)

    // Settings Preferences
    @Query("SELECT * FROM app_preferences")
    suspend fun getAllPreferences(): List<PreferenceEntry>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePreference(entry: PreferenceEntry)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun savePreferences(entries: List<PreferenceEntry>)
}
