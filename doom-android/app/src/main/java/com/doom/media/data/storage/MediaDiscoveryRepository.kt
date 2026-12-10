package com.doom.media.data.storage

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.doom.media.data.db.DoomDao
import com.doom.media.data.db.MediaEntity
import com.doom.media.model.DirectoryEntry
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.model.StorageVolumeInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

data class PermissionState(
    val imagesGranted: Boolean,
    val videoGranted: Boolean,
    val audioGranted: Boolean,
    val notificationsGranted: Boolean,
    val partialVisualAccess: Boolean,
    val allFilesAccess: Boolean
) {
    val hasAnyMediaAccess: Boolean
        get() = imagesGranted || videoGranted || audioGranted || partialVisualAccess

    val hasFullMediaAccess: Boolean
        get() = imagesGranted && videoGranted && audioGranted
}

class MediaDiscoveryRepository(
    private val context: Context,
    private val dao: DoomDao
) {
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun observeNonVaultedMedia(): Flow<List<MediaRecord>> =
        dao.observeAllNonVaulted().map { list -> list.map { it.toModel() } }

    fun observeTrashedMedia(): Flow<List<MediaRecord>> =
        dao.observeTrashed().map { list -> list.map { it.toModel() } }

    fun checkPermissions(): PermissionState {
        val sdk = Build.VERSION.SDK_INT
        val img: Boolean
        val vid: Boolean
        val aud: Boolean
        val notif: Boolean
        var partial = false

        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            aud = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            notif = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !img && !vid) {
                partial = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            }
        } else {
            val legacy = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            img = legacy
            vid = legacy
            aud = legacy
            notif = true
        }

        val allFiles = if (sdk >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            img
        }

        return PermissionState(
            imagesGranted = img,
            videoGranted = vid,
            audioGranted = aud,
            notificationsGranted = notif,
            partialVisualAccess = partial,
            allFilesAccess = allFiles
        )
    }

    /**
     * Emits debounced notifications whenever MediaStore inserts, modifies, or deletes files
     * (new camera shots, screenshots, downloads, file copies).
     */
    fun observeMediaStoreChanges(): Flow<Unit> = callbackFlow {
        val handler = Handler(Looper.getMainLooper())
        var pending: Runnable? = null

        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                pending?.let { handler.removeCallbacks(it) }
                val r = Runnable { trySend(Unit) }
                pending = r
                handler.postDelayed(r, 900L)
            }
        }

        val cr = context.contentResolver
        runCatching {
            cr.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
            cr.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, observer)
            cr.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
            cr.registerContentObserver(MediaStore.Files.getContentUri("external"), true, observer)
        }

        awaitClose {
            pending?.let { handler.removeCallbacks(it) }
            runCatching { cr.unregisterContentObserver(observer) }
        }
    }

    /**
     * Non-blocking progressive scan:
     * Queries Images, Videos, Audio, and Docs/Code/APKs/Archives concurrently on Dispatchers.IO,
     * then updates Room transactionally so existing cached folders stay usable without freezing UI.
     */
    suspend fun scanDeviceIncremental(safTreeUris: List<String> = emptyList()): Int = withContext(Dispatchers.IO) {
        val perm = checkPermissions()
        if (!perm.hasAnyMediaAccess && !perm.allFilesAccess && safTreeUris.isEmpty()) return@withContext 0

        val cr = context.contentResolver
        val collected = coroutineScope {
            val tasks = listOf(
                async {
                    if (perm.imagesGranted || perm.partialVisualAccess) {
                        queryMediaCollection(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaType.IMAGE)
                    } else emptyList()
                },
                async {
                    if (perm.videoGranted || perm.partialVisualAccess) {
                        queryMediaCollection(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaType.VIDEO)
                    } else emptyList()
                },
                async {
                    if (perm.audioGranted) {
                        queryMediaCollection(cr, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, MediaType.AUDIO)
                    } else emptyList()
                },
                async {
                    queryNonMediaFiles(cr)
                }
            )
            tasks.awaitAll().flatten()
        }

        if (collected.isNotEmpty()) {
            dao.reconcileScannedSource("mediastore", collected)
        }

        if (safTreeUris.isNotEmpty()) {
            val safEntities = mutableListOf<MediaEntity>()
            for (uriStr in safTreeUris) {
                runCatching {
                    val tree = DocumentFile.fromTreeUri(context, Uri.parse(uriStr))
                    if (tree != null && tree.canRead()) {
                        walkDocumentTree(tree, tree.name ?: "SAF Storage", "OTG / External SAF", safEntities)
                    }
                }
            }
            if (safEntities.isNotEmpty()) {
                dao.reconcileScannedSource("saf", safEntities)
            }
        }

        collected.size
    }

    suspend fun ingestSafTree(treeUri: Uri): Int = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val tree = DocumentFile.fromTreeUri(context, treeUri) ?: return@withContext 0
        val entities = mutableListOf<MediaEntity>()
        walkDocumentTree(tree, tree.name ?: "External Folder", "SD / OTG / SAF", entities)
        if (entities.isNotEmpty()) {
            dao.upsertMedia(entities)
        }
        entities.size
    }

    private fun queryMediaCollection(
        cr: ContentResolver,
        collectionUri: Uri,
        mediaType: MediaType
    ): List<MediaEntity> {
        val result = ArrayList<MediaEntity>(256)
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.BUCKET_ID,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
        if (mediaType == MediaType.VIDEO || mediaType == MediaType.AUDIO) {
            projection.add(MediaStore.MediaColumns.DURATION)
        }
        if (mediaType == MediaType.AUDIO) {
            projection.add(MediaStore.Audio.AudioColumns.ARTIST)
            projection.add(MediaStore.Audio.AudioColumns.ALBUM)
        }

        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        cr.query(collectionUri, projection.toTypedArray(), null, null, sortOrder)?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val sizeIdx = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val addedIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_ADDED)
            val modIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val wIdx = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val hIdx = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val bucketIdIdx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_ID)
            val bucketNameIdx = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1
            val dataIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            val durIdx = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val artistIdx = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST)
            val albumIdx = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idIdx)
                val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: "file_$id" else "file_$id"
                val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "*/*" else "*/*"
                val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                val dateAdded = (if (addedIdx >= 0) cursor.getLong(addedIdx) else 0L) * 1000L
                val dateMod = (if (modIdx >= 0) cursor.getLong(modIdx) else 0L) * 1000L
                val w = if (wIdx >= 0) cursor.getInt(wIdx) else 0
                val h = if (hIdx >= 0) cursor.getInt(hIdx) else 0
                val bucketId = if (bucketIdIdx >= 0) cursor.getString(bucketIdIdx) ?: "root" else "root"
                val rawPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                val relDir = if (relIdx >= 0) (cursor.getString(relIdx) ?: "").trim('/') else ""
                val folderName = (if (bucketNameIdx >= 0) cursor.getString(bucketNameIdx) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: relDir.substringAfterLast('/', "Storage")
                val isPrimary = NaturalSort.isPrimaryFolderName(folderName, relDir)
                val parentGroup = if (isPrimary) {
                    "Primary"
                } else {
                    relDir.substringBefore('/', folderName).ifBlank { "Internal Storage" }
                }
                val folderId = if (isPrimary) "sys:$bucketId:$folderName" else "loc:$bucketId:$folderName"
                val dur = if (durIdx >= 0) cursor.getLong(durIdx) else 0L
                val artist = if (artistIdx >= 0) cursor.getString(artistIdx) else null
                val album = if (albumIdx >= 0) cursor.getString(albumIdx) else null
                val uri = ContentUris.withAppendedId(collectionUri, id).toString()

                result.add(
                    MediaEntity(
                        id = "ms_${mediaType.name.lowercase()}_$id",
                        name = name,
                        mimeType = mime,
                        mediaType = mediaType.name,
                        contentUri = uri,
                        filePath = rawPath,
                        folderId = folderId,
                        folderName = folderName,
                        parentGroup = parentGroup,
                        isSystemFolder = isPrimary,
                        relativePath = if (relDir.isNotBlank()) "$relDir/$name" else name,
                        sizeBytes = size,
                        durationMs = dur,
                        width = w,
                        height = h,
                        dateAdded = dateAdded,
                        dateModified = if (dateMod > 0L) dateMod else dateAdded,
                        lastPositionMs = 0L,
                        lastPlayedAt = 0L,
                        isFavorite = false,
                        isTrashed = false,
                        trashedAtMs = null,
                        expiresAtMs = null,
                        isVaulted = false,
                        artist = artist,
                        album = album,
                        sourceKind = "mediastore"
                    )
                )
            }
        }
        return result
    }

    private fun queryNonMediaFiles(cr: ContentResolver): List<MediaEntity> {
        val result = ArrayList<MediaEntity>(128)
        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = mutableListOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.DATE_MODIFIED,
            MediaStore.Files.FileColumns.BUCKET_ID,
            MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.Files.FileColumns.RELATIVE_PATH)
        }

        // Indexed filter excluding already-queried image/video/audio rows
        val selection = "${MediaStore.Files.FileColumns.MEDIA_TYPE} NOT IN (1, 2, 3)"
        val sortOrder = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

        runCatching {
            cr.query(filesUri, projection.toTypedArray(), selection, null, sortOrder)?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.SIZE)
                val addedIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_ADDED)
                val modIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val bucketIdIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.BUCKET_ID)
                val bucketNameIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.BUCKET_DISPLAY_NAME)
                val relIdx = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)
                } else -1
                val dataIdx = cursor.getColumnIndex(MediaStore.Files.FileColumns.DATA)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idIdx)
                    val name = if (nameIdx >= 0) cursor.getString(nameIdx) ?: continue else continue
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx) ?: "*/*" else "*/*"
                    val detected = detectExtraMediaType(name, mime) ?: continue
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val dateAdded = (if (addedIdx >= 0) cursor.getLong(addedIdx) else 0L) * 1000L
                    val dateMod = (if (modIdx >= 0) cursor.getLong(modIdx) else 0L) * 1000L
                    val bucketId = if (bucketIdIdx >= 0) cursor.getString(bucketIdIdx) ?: "docs" else "docs"
                    val relDir = if (relIdx >= 0) (cursor.getString(relIdx) ?: "").trim('/') else ""
                    val rawPath = if (dataIdx >= 0) cursor.getString(dataIdx) else null
                    val folderName = (if (bucketNameIdx >= 0) cursor.getString(bucketNameIdx) else null)
                        ?.takeIf { it.isNotBlank() }
                        ?: relDir.substringAfterLast('/', "Documents")
                    val isPrimary = NaturalSort.isPrimaryFolderName(folderName, relDir)
                    val parentGroup = if (isPrimary) {
                        "Primary"
                    } else {
                        relDir.substringBefore('/', folderName).ifBlank { "Documents & Code" }
                    }
                    val folderId = if (isPrimary) "sys:$bucketId:$folderName" else "loc:$bucketId:$folderName"
                    val uri = ContentUris.withAppendedId(filesUri, id).toString()

                    result.add(
                        MediaEntity(
                            id = "ms_file_$id",
                            name = name,
                            mimeType = mime,
                            mediaType = detected.name,
                            contentUri = uri,
                            filePath = rawPath,
                            folderId = folderId,
                            folderName = folderName,
                            parentGroup = parentGroup,
                            isSystemFolder = isPrimary,
                            relativePath = if (relDir.isNotBlank()) "$relDir/$name" else name,
                            sizeBytes = size,
                            durationMs = 0L,
                            width = 0,
                            height = 0,
                            dateAdded = dateAdded,
                            dateModified = if (dateMod > 0L) dateMod else dateAdded,
                            lastPositionMs = 0L,
                            lastPlayedAt = 0L,
                            isFavorite = false,
                            isTrashed = false,
                            trashedAtMs = null,
                            expiresAtMs = null,
                            isVaulted = false,
                            artist = null,
                            album = null,
                            sourceKind = "mediastore"
                        )
                    )
                }
            }
        }
        return result
    }

    private fun walkDocumentTree(
        dir: DocumentFile,
        relPrefix: String,
        parentGroup: String,
        out: MutableList<MediaEntity>
    ) {
        for (child in dir.listFiles()) {
            val name = child.name ?: continue
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                walkDocumentTree(child, "$relPrefix/$name", parentGroup, out)
            } else {
                val mime = child.type ?: "application/octet-stream"
                val type = detectAnyMediaType(name, mime) ?: continue
                val folderName = dir.name ?: "SAF Folder"
                val uriStr = child.uri.toString()
                out.add(
                    MediaEntity(
                        id = "saf_${uriStr.hashCode()}",
                        name = name,
                        mimeType = mime,
                        mediaType = type.name,
                        contentUri = uriStr,
                        filePath = null,
                        folderId = "saf:$folderName",
                        folderName = folderName,
                        parentGroup = parentGroup,
                        isSystemFolder = false,
                        relativePath = "$relPrefix/$name",
                        sizeBytes = child.length(),
                        durationMs = 0L,
                        width = 0,
                        height = 0,
                        dateAdded = child.lastModified(),
                        dateModified = child.lastModified(),
                        lastPositionMs = 0L,
                        lastPlayedAt = 0L,
                        isFavorite = false,
                        isTrashed = false,
                        trashedAtMs = null,
                        expiresAtMs = null,
                        isVaulted = false,
                        artist = null,
                        album = null,
                        sourceKind = "saf"
                    )
                )
            }
        }
    }

    suspend fun getStorageVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val list = mutableListOf<StorageVolumeInfo>()
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
        val volumes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) sm.storageVolumes else emptyList()

        if (volumes.isNotEmpty()) {
            for ((idx, vol) in volumes.withIndex()) {
                val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) vol.directory else null
                val path = dir?.absolutePath ?: if (vol.isPrimary) Environment.getExternalStorageDirectory().absolutePath else continue
                val stat = runCatching { StatFs(path) }.getOrNull() ?: continue
                val total = stat.totalBytes
                val free = stat.availableBytes
                val desc = vol.getDescription(context) ?: ""
                val kind = when {
                    vol.isPrimary -> "internal"
                    desc.contains("usb", ignoreCase = true) || desc.contains("otg", ignoreCase = true) -> "otg"
                    else -> "sd"
                }
                val canRead = dir?.canRead() ?: false
                list.add(
                    StorageVolumeInfo(
                        id = vol.uuid ?: "vol_$idx",
                        name = desc.ifBlank { if (kind == "internal") "Internal Storage" else "External Volume" },
                        kind = kind,
                        path = path,
                        totalBytes = total,
                        usedBytes = (total - free).coerceAtLeast(0L),
                        freeBytes = free,
                        isAccessible = canRead
                    )
                )
            }
        }

        if (list.isEmpty()) {
            val root = Environment.getExternalStorageDirectory()
            val stat = StatFs(root.absolutePath)
            val total = stat.totalBytes
            val free = stat.availableBytes
            list.add(
                StorageVolumeInfo(
                    id = "internal",
                    name = "Internal Storage",
                    kind = "internal",
                    path = root.absolutePath,
                    totalBytes = total,
                    usedBytes = (total - free).coerceAtLeast(0L),
                    freeBytes = free,
                    isAccessible = root.canRead()
                )
            )
        }
        list
    }

    suspend fun listDirectory(path: String): List<DirectoryEntry> = withContext(Dispatchers.IO) {
        val dir = File(path)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return@withContext emptyList()
        val children = dir.listFiles() ?: return@withContext emptyList()
        children
            .filter { !it.name.startsWith(".") }
            .sortedWith { a, b ->
                when {
                    a.isDirectory && !b.isDirectory -> -1
                    !a.isDirectory && b.isDirectory -> 1
                    else -> NaturalSort.compare(a.name, b.name)
                }
            }
            .map { f ->
                DirectoryEntry(
                    name = f.name,
                    path = f.absolutePath,
                    contentUri = null,
                    isDirectory = f.isDirectory,
                    sizeBytes = if (f.isDirectory) 0L else f.length(),
                    dateModified = f.lastModified(),
                    childCount = if (f.isDirectory) (f.list()?.size ?: 0) else 0,
                    mediaType = if (f.isDirectory) null else detectAnyMediaType(f.name, "")
                )
            }
    }

    companion object {
        private val docExts = setOf("pdf", "doc", "docx", "txt", "md", "markdown", "log", "csv", "tsv", "rtf")
        private val codeExts = setOf(
            "py", "java", "kt", "kts", "js", "jsx", "ts", "tsx", "json", "xml",
            "html", "htm", "css", "sql", "sh", "yaml", "yml", "c", "cpp", "h", "hpp",
            "rs", "go", "swift", "dart", "ipynb", "gradle", "properties", "toml"
        )
        private val archiveExts = setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz")

        fun detectExtraMediaType(name: String, mime: String): MediaType? {
            val ext = name.substringAfterLast('.', "").lowercase()
            val lowerMime = mime.lowercase()
            return when {
                ext == "apk" || lowerMime == "application/vnd.android.package-archive" -> MediaType.APK
                ext in archiveExts -> MediaType.ARCHIVE
                ext in codeExts || lowerMime.startsWith("text/x-") || lowerMime == "application/json" -> MediaType.CODE
                ext in docExts || lowerMime == "application/pdf" || lowerMime.startsWith("text/") -> MediaType.DOCUMENT
                else -> null
            }
        }

        fun detectAnyMediaType(name: String, mime: String): MediaType? {
            val ext = name.substringAfterLast('.', "").lowercase()
            val lowerMime = mime.lowercase()
            return when {
                lowerMime.startsWith("image/") || ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "avif") -> MediaType.IMAGE
                lowerMime.startsWith("video/") || ext in setOf("mp4", "mkv", "webm", "mov", "avi", "m4v", "3gp") -> MediaType.VIDEO
                lowerMime.startsWith("audio/") || ext in setOf("mp3", "m4a", "wav", "flac", "aac", "ogg", "opus") -> MediaType.AUDIO
                else -> detectExtraMediaType(name, mime)
            }
        }
    }
}
