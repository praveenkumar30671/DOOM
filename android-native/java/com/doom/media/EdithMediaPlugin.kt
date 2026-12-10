package com.doom.media

import android.Manifest
import android.app.Activity
import android.app.RecoverableSecurityException
import android.app.WallpaperManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.Settings
import android.util.Size
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.ActivityCallback
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.concurrent.Executors

@CapacitorPlugin(
    name = "EdithMedia",
    permissions = [
        Permission(
            alias = "mediaImages",
            strings = [Manifest.permission.READ_MEDIA_IMAGES]
        ),
        Permission(
            alias = "mediaVideo",
            strings = [Manifest.permission.READ_MEDIA_VIDEO]
        ),
        Permission(
            alias = "mediaAudio",
            strings = [Manifest.permission.READ_MEDIA_AUDIO]
        ),
        Permission(
            alias = "notifications",
            strings = [Manifest.permission.POST_NOTIFICATIONS]
        ),
        Permission(
            alias = "legacyStorage",
            strings = [Manifest.permission.READ_EXTERNAL_STORAGE]
        )
    ]
)
class EdithMediaPlugin : Plugin() {

    private val scanExecutor = Executors.newFixedThreadPool(4)
    private val thumbExecutor = Executors.newFixedThreadPool(8)
    private val pdfExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var modifyLauncher: ActivityResultLauncher<IntentSenderRequest>? = null
    private var pendingModifyCall: PluginCall? = null
    private var pendingModifyCount: Int = 0
    private var mediaObserver: ContentObserver? = null
    private var pendingNotifyRunnable: Runnable? = null

    override fun load() {
        super.load()
        try {
            modifyLauncher = bridge.registerForActivityResult(
                ActivityResultContracts.StartIntentSenderForResult()
            ) { result ->
                val saved = pendingModifyCall ?: return@registerForActivityResult
                pendingModifyCall = null
                val ok = result.resultCode == Activity.RESULT_OK
                saved.resolve(JSObject().apply {
                    put("ok", ok)
                    put("count", if (ok) pendingModifyCount else 0)
                })
            }
        } catch (_: Exception) {}

        // Auto-detect new downloads, screenshots, or copied files in real time
        mediaObserver = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                pendingNotifyRunnable?.let { mainHandler.removeCallbacks(it) }
                val runnable = Runnable {
                    notifyListeners(
                        "mediaChanged",
                        JSObject().apply { put("timestamp", System.currentTimeMillis()) }
                    )
                }
                pendingNotifyRunnable = runnable
                mainHandler.postDelayed(runnable, 900L)
            }
        }
        try {
            val cr = context.contentResolver
            mediaObserver?.let { obs ->
                cr.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, obs)
                cr.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, obs)
                cr.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, obs)
                cr.registerContentObserver(MediaStore.Files.getContentUri("external"), true, obs)
            }
        } catch (_: Exception) {}
    }

    override fun handleOnDestroy() {
        try {
            mediaObserver?.let { context.contentResolver.unregisterContentObserver(it) }
        } catch (_: Exception) {}
        super.handleOnDestroy()
    }

    private fun buildPermissionPayload(): JSObject {
        val sdk = Build.VERSION.SDK_INT
        val imagesGranted: Boolean
        val videoGranted: Boolean
        val audioGranted: Boolean
        val notificationsGranted: Boolean
        var partial = false

        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            imagesGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
            videoGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            audioGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED
            notificationsGranted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !imagesGranted && !videoGranted) {
                partial = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            }
        } else {
            val legacy = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
            imagesGranted = legacy
            videoGranted = legacy
            audioGranted = legacy
            notificationsGranted = true
        }

        val allFilesAccess = if (sdk >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            imagesGranted
        }

        val granted = imagesGranted && videoGranted && audioGranted
        return JSObject().apply {
            put("granted", granted)
            put("partial", partial)
            put("imagesGranted", imagesGranted)
            put("videoGranted", videoGranted)
            put("audioGranted", audioGranted)
            put("notificationsGranted", notificationsGranted)
            put("allFilesAccess", allFilesAccess)
            put("platform", "android")
        }
    }

    @PluginMethod
    override fun checkPermissions(call: PluginCall) {
        call.resolve(buildPermissionPayload())
    }

    @PluginMethod
    override fun requestPermissions(call: PluginCall) {
        val sdk = Build.VERSION.SDK_INT
        if (sdk >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissionForAliases(
                arrayOf("mediaImages", "mediaVideo", "mediaAudio", "notifications"),
                call,
                "onMediaPermissionsResult"
            )
        } else {
            requestPermissionForAliases(
                arrayOf("legacyStorage"),
                call,
                "onMediaPermissionsResult"
            )
        }
    }

    @PermissionCallback
    private fun onMediaPermissionsResult(call: PluginCall) {
        call.resolve(buildPermissionPayload())
    }

    @PluginMethod
    fun requestAllFilesAccess(call: PluginCall) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                }
                activity.startActivity(intent)
                call.resolve(JSObject().apply { put("ok", true) })
                return
            } catch (_: Exception) {
                try {
                    activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                    call.resolve(JSObject().apply { put("ok", true) })
                    return
                } catch (_: Exception) {}
            }
        }
        call.resolve(JSObject().apply { put("ok", false) })
    }

    /**
     * Ultra-fast MediaStore scan returning lightweight metadata + already-cached file:// thumb paths.
     * Zero blocking Base64 encoding so 10,000+ files render instantaneously.
     */
    @PluginMethod
    fun scanMediaStore(call: PluginCall) {
        scanExecutor.execute {
            try {
                val cr = context.contentResolver
                val thumbDir = File(context.cacheDir, "doom_thumbs").apply { mkdirs() }

                val imgFuture = scanExecutor.submit<List<JSObject>> {
                    queryCollectionList(cr, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image", thumbDir)
                }
                val vidFuture = scanExecutor.submit<List<JSObject>> {
                    queryCollectionList(cr, MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video", thumbDir)
                }
                val audFuture = scanExecutor.submit<List<JSObject>> {
                    queryCollectionList(cr, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "audio", thumbDir)
                }
                val docFuture = scanExecutor.submit<List<JSObject>> {
                    queryDocsAndFileManagerAssetsList(cr)
                }

                val items = JSArray()
                for (obj in imgFuture.get()) items.put(obj)
                for (obj in vidFuture.get()) items.put(obj)
                for (obj in audFuture.get()) items.put(obj)
                for (obj in docFuture.get()) items.put(obj)

                call.resolve(JSObject().apply { put("items", items) })
            } catch (e: Exception) {
                call.reject("MediaStore scan failed: ${e.message}")
            }
        }
    }

    private fun queryCollectionList(
        cr: ContentResolver,
        collectionUri: Uri,
        mediaType: String,
        thumbDir: File
    ): List<JSObject> {
        val out = ArrayList<JSObject>(512)
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
        }
        if (mediaType == "video" || mediaType == "audio") {
            projection.add(MediaStore.MediaColumns.DURATION)
        }
        if (mediaType == "audio") {
            projection.add(MediaStore.Audio.AudioColumns.ARTIST)
            projection.add(MediaStore.Audio.AudioColumns.ALBUM)
        }

        val selection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "${MediaStore.MediaColumns.SIZE} > 0 AND ${MediaStore.MediaColumns.IS_TRASHED} = 0"
        } else {
            "${MediaStore.MediaColumns.SIZE} > 0"
        }
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        cr.query(collectionUri, projection.toTypedArray(), selection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val wCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH)
            val hCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT)
            val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1
            val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
            val artistCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST)
            val albumCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM)

            while (cursor.moveToNext()) {
                val mediaId = cursor.getLong(idCol)
                val name = cursor.getString(nameCol) ?: "unknown"
                val mime = cursor.getString(mimeCol) ?: "*/*"
                val size = cursor.getLong(sizeCol)
                val dateAdded = cursor.getLong(addedCol) * 1000L
                val dateModified = cursor.getLong(modCol) * 1000L
                val width = if (wCol >= 0) cursor.getInt(wCol) else 0
                val height = if (hCol >= 0) cursor.getInt(hCol) else 0
                val bucket = (if (bucketCol >= 0) cursor.getString(bucketCol) else null) ?: "Downloads"
                val absPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val relPath = (if (relCol >= 0) cursor.getString(relCol) else null) ?: "$bucket/"
                val durationMs = if (durCol >= 0) cursor.getLong(durCol) else 0L
                val artist = if (artistCol >= 0) cursor.getString(artistCol) else null
                val album = if (albumCol >= 0) cursor.getString(albumCol) else null

                val contentUri = ContentUris.withAppendedId(collectionUri, mediaId)
                val itemId = "ms_${mediaType}_$mediaId"
                val safeKey = itemId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val thumbFile = File(thumbDir, "$safeKey.jpg")
                val cachedThumbUri = if (thumbFile.exists() && thumbFile.length() > 0L) {
                    Uri.fromFile(thumbFile).toString()
                } else null

                val meta = classifyFolder(bucket, relPath)
                val obj = JSObject().apply {
                    put("id", itemId)
                    put("name", name)
                    put("mimeType", mime)
                    put("mediaType", mediaType)
                    put("folderId", meta.folderId)
                    put("folderName", meta.folderName)
                    put("parentGroup", meta.parentGroup)
                    put("isSystemFolder", meta.isSystem)
                    put("relativePath", "${relPath.trimEnd('/')}/$name")
                    if (!absPath.isNullOrBlank()) put("filePath", absPath)
                    put("sizeBytes", size)
                    put("durationMs", durationMs)
                    put("width", width)
                    put("height", height)
                    put("dateAdded", dateAdded)
                    put("dateModified", dateModified)
                    put("lastPositionMs", 0)
                    put("lastPlayedAt", 0)
                    put("isFavorite", false)
                    put("isTrashed", false)
                    put("trashedAtMs", JSObject.NULL)
                    put("expiresAtMs", JSObject.NULL)
                    put("isVaulted", false)
                    put("contentUri", contentUri.toString())
                    put("sourceKind", "native")
                    if (cachedThumbUri != null) {
                        put("thumbFileUri", cachedThumbUri)
                    }
                    if (!artist.isNullOrBlank() && artist != "<unknown>") put("artist", artist)
                    if (!album.isNullOrBlank()) put("album", album)
                }
                out.add(obj)
            }
        }
        return out
    }

    private fun queryDocsAndFileManagerAssetsList(cr: ContentResolver): List<JSObject> {
        val out = ArrayList<JSObject>(256)
        val filesUri = MediaStore.Files.getContentUri("external")
        val projection = mutableListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.MediaColumns.DATE_MODIFIED,
            MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
            MediaStore.MediaColumns.DATA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection.add(MediaStore.MediaColumns.RELATIVE_PATH)
        }

        // Skip image/video/audio media_type rows directly using indexed MEDIA_TYPE column so Kotlin filters fast
        val docSelection = buildString {
            append("${MediaStore.MediaColumns.SIZE} > 0")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                append(" AND ${MediaStore.MediaColumns.IS_TRASHED} = 0")
            }
            append(" AND ${MediaStore.Files.FileColumns.MEDIA_TYPE} NOT IN (")
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE},")
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO},")
            append("${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO})")
        }
        val sortOrder = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
        cr.query(filesUri, projection.toTypedArray(), docSelection, null, sortOrder)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
            val nameCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.MIME_TYPE)
            val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
            val addedCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_ADDED)
            val modCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
            val bucketCol = cursor.getColumnIndex(MediaStore.MediaColumns.BUCKET_DISPLAY_NAME)
            val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
            val relCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
            } else -1

            while (cursor.moveToNext()) {
                val name = cursor.getString(nameCol) ?: continue
                val mime = cursor.getString(mimeCol) ?: "application/octet-stream"
                val mediaType = detectExtraFileType(name, mime) ?: continue

                val mediaId = cursor.getLong(idCol)
                val size = cursor.getLong(sizeCol)
                val dateAdded = cursor.getLong(addedCol) * 1000L
                val dateModified = cursor.getLong(modCol) * 1000L
                val bucket = (if (bucketCol >= 0) cursor.getString(bucketCol) else null) ?: "Downloads"
                val absPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                val relPath = (if (relCol >= 0) cursor.getString(relCol) else null) ?: "$bucket/"
                val contentUri = ContentUris.withAppendedId(filesUri, mediaId)

                val meta = classifyFolder(bucket, relPath)
                val obj = JSObject().apply {
                    put("id", "ms_${mediaType}_$mediaId")
                    put("name", name)
                    put("mimeType", mime)
                    put("mediaType", mediaType)
                    put("folderId", meta.folderId)
                    put("folderName", meta.folderName)
                    put("parentGroup", meta.parentGroup)
                    put("isSystemFolder", meta.isSystem)
                    put("relativePath", "${relPath.trimEnd('/')}/$name")
                    if (!absPath.isNullOrBlank()) put("filePath", absPath)
                    put("sizeBytes", size)
                    put("durationMs", 0)
                    put("width", 0)
                    put("height", 0)
                    put("dateAdded", dateAdded)
                    put("dateModified", dateModified)
                    put("lastPositionMs", 0)
                    put("lastPlayedAt", 0)
                    put("isFavorite", false)
                    put("isTrashed", false)
                    put("trashedAtMs", JSObject.NULL)
                    put("expiresAtMs", JSObject.NULL)
                    put("isVaulted", false)
                    put("contentUri", contentUri.toString())
                    put("sourceKind", "native")
                }
                out.add(obj)
            }
        }
        return out
    }

    private fun detectExtraFileType(name: String, mime: String): String? {
        val lower = name.lowercase()
        if (lower.endsWith(".apk")) return "apk"
        if (lower.endsWith(".zip") || lower.endsWith(".rar") || lower.endsWith(".7z") || lower.endsWith(".tar") || lower.endsWith(".gz")) {
            return "archive"
        }
        if (lower.endsWith(".ipynb") || lower.endsWith(".py") || lower.endsWith(".kt") || lower.endsWith(".kts") ||
            lower.endsWith(".java") || lower.endsWith(".ts") || lower.endsWith(".tsx") || lower.endsWith(".js") ||
            lower.endsWith(".jsx") || lower.endsWith(".json") || lower.endsWith(".cpp") || lower.endsWith(".c") ||
            lower.endsWith(".h") || lower.endsWith(".sql") || lower.endsWith(".yaml") || lower.endsWith(".yml") ||
            lower.endsWith(".sh") || lower.endsWith(".xml") || lower.endsWith(".html") || lower.endsWith(".css") ||
            lower.endsWith(".rs") || lower.endsWith(".go") || lower.endsWith(".dart")
        ) {
            return "code"
        }
        if (mime == "application/pdf" || lower.endsWith(".pdf") || lower.endsWith(".docx") || lower.endsWith(".doc") ||
            lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".markdown") ||
            lower.endsWith(".csv") || lower.endsWith(".tsv") || lower.endsWith(".log")
        ) {
            return "document"
        }
        return null
    }

    private data class FolderClass(
        val folderId: String,
        val folderName: String,
        val parentGroup: String,
        val isSystem: Boolean
    )

    private fun classifyFolder(bucket: String, relPath: String): FolderClass {
        val lower = bucket.trim().lowercase()
        val systemFolders = setOf(
            "camera", "screenshots", "downloads", "download", "whatsapp",
            "pictures", "instagram", "dcim", "telegram", "snapchat",
            "movies", "music", "recordings", "screen recordings", "bluetooth"
        )
        val isSystem = systemFolders.contains(lower) || lower.startsWith("whatsapp")
        val normalizedName = when {
            lower == "download" || lower == "downloads" -> "Downloads"
            lower == "camera" -> "Camera"
            lower == "screenshots" -> "Screenshots"
            lower.startsWith("whatsapp") -> "WhatsApp"
            lower == "pictures" -> "Pictures"
            lower == "instagram" -> "Instagram"
            lower == "dcim" -> "DCIM"
            else -> bucket.trim()
        }
        val cleanRel = relPath.trimEnd('/')
        val parentParts = cleanRel.split('/').filter { it.isNotBlank() }
        val parentGroup = if (isSystem) {
            "Primary"
        } else if (parentParts.size >= 2) {
            parentParts[parentParts.size - 2]
        } else {
            "Local Folders"
        }
        val folderId = if (isSystem) "sys:${normalizedName.lowercase()}" else "loc:$parentGroup:$normalizedName"
        return FolderClass(folderId, normalizedName, parentGroup, isSystem)
    }

    /**
     * Parallel on-demand thumbnail loader for visible viewport items.
     */
    @PluginMethod
    fun getThumbnails(call: PluginCall) {
        val reqs = call.getArray("requests") ?: return call.resolve(JSObject().apply { put("results", JSArray()) })
        thumbExecutor.execute {
            val cr = context.contentResolver
            val thumbDir = File(context.cacheDir, "doom_thumbs").apply { mkdirs() }
            val results = JSArray()
            for (i in 0 until reqs.length()) {
                val obj = reqs.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val uriStr = obj.optString("uri")
                val mediaType = obj.optString("mediaType")
                if (id.isBlank() || uriStr.isBlank()) continue
                val safeKey = id.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                val thumbFile = File(thumbDir, "$safeKey.jpg")
                if (!thumbFile.exists() || thumbFile.length() == 0L) {
                    extractAndCacheThumbnail(cr, Uri.parse(uriStr), mediaType, thumbFile)
                }
                if (thumbFile.exists() && thumbFile.length() > 0L) {
                    results.put(JSObject().apply {
                        put("id", id)
                        put("thumbFileUri", Uri.fromFile(thumbFile).toString())
                    })
                }
            }
            call.resolve(JSObject().apply { put("results", results) })
        }
    }

    private fun extractAndCacheThumbnail(
        cr: ContentResolver,
        uri: Uri,
        mediaType: String,
        outFile: File
    ) {
        try {
            var bmp: Bitmap? = null
            if (mediaType == "audio") {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, uri)
                    val art = mmr.embeddedPicture
                    if (art != null) {
                        bmp = BitmapFactory.decodeByteArray(art, 0, art.size)
                    }
                } finally {
                    mmr.release()
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    bmp = cr.loadThumbnail(uri, Size(240, 240), null)
                } catch (_: Exception) {
                    bmp = null
                }
            }

            if (bmp == null && mediaType == "image") {
                val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
                var sample = 1
                val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
                while (maxDim / sample > 320) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            }

            if (bmp != null) {
                outFile.outputStream().use { fos ->
                    bmp.compress(Bitmap.CompressFormat.JPEG, 76, fos)
                }
                bmp.recycle()
            } else if (mediaType == "video") {
                val mmr = MediaMetadataRetriever()
                try {
                    mmr.setDataSource(context, uri)
                    val frame = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    if (frame != null) {
                        outFile.outputStream().use { fos ->
                            frame.compress(Bitmap.CompressFormat.JPEG, 74, fos)
                        }
                        frame.recycle()
                    }
                } finally {
                    mmr.release()
                }
            }
        } catch (_: Exception) {
            // Skip unreadable thumbnail cleanly
        }
    }

    /**
     * Detects Internal Storage, removable SD Card, and USB OTG storage volumes + free/total GB.
     */
    @PluginMethod
    fun getStorageVolumes(call: PluginCall) {
        val arr = JSArray()
        try {
            val internalDir = Environment.getExternalStorageDirectory()
            val internalStat = StatFs(internalDir.path)
            arr.put(JSObject().apply {
                put("id", "internal")
                put("name", "Internal Storage")
                put("kind", "internal")
                put("path", internalDir.absolutePath)
                put("totalBytes", internalStat.totalBytes)
                put("freeBytes", internalStat.availableBytes)
                put("usedBytes", internalStat.totalBytes - internalStat.availableBytes)
            })

            val sm = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                for (vol in sm.storageVolumes) {
                    if (vol.isPrimary) continue
                    val dir = vol.directory ?: continue
                    if (!dir.exists()) continue
                    val stat = StatFs(dir.path)
                    val desc = vol.getDescription(context) ?: dir.name
                    val isUsb = desc.contains("USB", true) || desc.contains("OTG", true) || dir.path.contains("usb", true)
                    arr.put(JSObject().apply {
                        put("id", if (isUsb) "otg_${dir.name}" else "sd_${dir.name}")
                        put("name", desc)
                        put("kind", if (isUsb) "otg" else "sdcard")
                        put("path", dir.absolutePath)
                        put("totalBytes", stat.totalBytes)
                        put("freeBytes", stat.availableBytes)
                        put("usedBytes", stat.totalBytes - stat.availableBytes)
                    })
                }
            } else {
                val roots = context.getExternalFilesDirs(null)
                for (r in roots.drop(1)) {
                    if (r == null) continue
                    val volPath = r.absolutePath.substringBefore("/Android")
                    val dir = File(volPath)
                    if (!dir.exists()) continue
                    val stat = StatFs(dir.path)
                    val isUsb = volPath.contains("usb", true)
                    arr.put(JSObject().apply {
                        put("id", if (isUsb) "otg_${dir.name}" else "sd_${dir.name}")
                        put("name", if (isUsb) "USB OTG (${dir.name})" else "SD Card (${dir.name})")
                        put("kind", if (isUsb) "otg" else "sdcard")
                        put("path", dir.absolutePath)
                        put("totalBytes", stat.totalBytes)
                        put("freeBytes", stat.availableBytes)
                        put("usedBytes", stat.totalBytes - stat.availableBytes)
                    })
                }
            }
        } catch (_: Exception) {}

        val hasAllFiles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else true

        call.resolve(JSObject().apply {
            put("volumes", arr)
            put("allFilesAccess", hasAllFiles)
        })
    }

    @PluginMethod
    fun listDirectory(call: PluginCall) {
        val dirPath = call.getString("path") ?: Environment.getExternalStorageDirectory().absolutePath
        scanExecutor.execute {
            try {
                val dir = File(dirPath)
                val entries = JSArray()
                val files = dir.listFiles()?.sortedWith(compareBy<File>({ !it.isDirectory }, { it.name.lowercase() })) ?: emptyList()
                for (f in files) {
                    if (f.name.startsWith(".")) continue
                    entries.put(JSObject().apply {
                        put("name", f.name)
                        put("path", f.absolutePath)
                        put("isDirectory", f.isDirectory)
                        put("sizeBytes", if (f.isDirectory) 0L else f.length())
                        put("dateModified", f.lastModified())
                        put("childCount", if (f.isDirectory) (f.list()?.size ?: 0) else 0)
                        put("mediaType", if (f.isDirectory) "folder" else (detectAnyFileType(f.name) ?: "other"))
                    })
                }
                call.resolve(JSObject().apply {
                    put("ok", true)
                    put("path", dir.absolutePath)
                    put("entries", entries)
                })
            } catch (e: Exception) {
                call.resolve(JSObject().apply {
                    put("ok", false)
                    put("message", e.message)
                    put("entries", JSArray())
                })
            }
        }
    }

    private fun detectAnyFileType(name: String): String? {
        val lower = name.lowercase()
        if (lower.matches(Regex(".*\\.(png|jpe?g|webp|gif|bmp|avif|svg|heic|heif)$"))) return "image"
        if (lower.matches(Regex(".*\\.(mp4|webm|mov|mkv|m4v|avi|3gp)$"))) return "video"
        if (lower.matches(Regex(".*\\.(mp3|wav|ogg|m4a|flac|aac|opus)$"))) return "audio"
        return detectExtraFileType(name, "")
    }

    @PluginMethod
    fun createDirectory(call: PluginCall) {
        val parentPath = call.getString("parentPath") ?: return call.resolve(JSObject().apply { put("ok", false) })
        val name = call.getString("name") ?: return call.resolve(JSObject().apply { put("ok", false) })
        try {
            val target = File(parentPath, name)
            val ok = target.exists() || target.mkdirs()
            call.resolve(JSObject().apply { put("ok", ok); put("path", target.absolutePath) })
        } catch (e: Exception) {
            call.resolve(JSObject().apply { put("ok", false); put("message", e.message) })
        }
    }

    @PluginMethod
    fun copyFiles(call: PluginCall) {
        val paths = toStringList(call.getArray("paths"))
        val targetDir = call.getString("targetDir") ?: return call.resolve(JSObject().apply { put("ok", false) })
        scanExecutor.execute {
            var count = 0
            val destFolder = File(targetDir).apply { mkdirs() }
            for (srcPath in paths) {
                try {
                    val src = File(srcPath)
                    if (!src.exists()) continue
                    val dst = uniqueTargetFile(destFolder, src.name)
                    copyFileOrDir(src, dst)
                    MediaScannerConnection.scanFile(context, arrayOf(dst.absolutePath), null, null)
                    count++
                } catch (_: Exception) {}
            }
            call.resolve(JSObject().apply { put("ok", count > 0); put("count", count) })
        }
    }

    @PluginMethod
    fun moveFiles(call: PluginCall) {
        val paths = toStringList(call.getArray("paths"))
        val targetDir = call.getString("targetDir") ?: return call.resolve(JSObject().apply { put("ok", false) })
        scanExecutor.execute {
            var count = 0
            val destFolder = File(targetDir).apply { mkdirs() }
            for (srcPath in paths) {
                try {
                    val src = File(srcPath)
                    if (!src.exists()) continue
                    val dst = uniqueTargetFile(destFolder, src.name)
                    if (!src.renameTo(dst)) {
                        copyFileOrDir(src, dst)
                        src.deleteRecursively()
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
                    count++
                } catch (_: Exception) {}
            }
            call.resolve(JSObject().apply { put("ok", count > 0); put("count", count) })
        }
    }

    private fun uniqueTargetFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "${stem}_$i$ext")
            i++
        }
        return candidate
    }

    private fun copyFileOrDir(src: File, dst: File) {
        if (src.isDirectory) {
            dst.mkdirs()
            src.listFiles()?.forEach { child ->
                copyFileOrDir(child, File(dst, child.name))
            }
        } else {
            FileInputStream(src).use { input ->
                FileOutputStream(dst).use { output ->
                    input.copyTo(output)
                }
            }
        }
    }

    @PluginMethod
    fun readFileText(call: PluginCall) {
        val uriStr = call.getString("uri")
        val filePath = call.getString("filePath")
        scanExecutor.execute {
            try {
                val text = when {
                    !filePath.isNullOrBlank() && File(filePath).exists() ->
                        File(filePath).readText(Charsets.UTF_8)
                    !uriStr.isNullOrBlank() ->
                        context.contentResolver.openInputStream(Uri.parse(uriStr))?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    else -> ""
                }
                call.resolve(JSObject().apply { put("ok", true); put("text", text) })
            } catch (e: Exception) {
                call.resolve(JSObject().apply { put("ok", false); put("text", ""); put("message", e.message) })
            }
        }
    }

    /**
     * Offline Android PdfRenderer so local PDFs render crisp page images without internet or browser PDF plugin gaps.
     */
    @PluginMethod
    fun renderPdfPage(call: PluginCall) {
        val uriStr = call.getString("uri")
        val filePath = call.getString("filePath")
        val pageIndex = call.getInt("pageIndex", 0) ?: 0
        pdfExecutor.execute {
            var pfd: ParcelFileDescriptor? = null
            var renderer: PdfRenderer? = null
            try {
                pfd = when {
                    !filePath.isNullOrBlank() && File(filePath).exists() ->
                        ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
                    !uriStr.isNullOrBlank() ->
                        context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
                    else -> null
                }
                if (pfd == null) {
                    call.resolve(JSObject().apply { put("ok", false) })
                    return@execute
                }
                renderer = PdfRenderer(pfd)
                val pageCount = renderer.pageCount
                val clamped = pageIndex.coerceIn(0, maxOf(0, pageCount - 1))
                val page = renderer.openPage(clamped)
                val maxWidth = 1440
                val ratio = if (page.width > 0) minOf(2f, maxWidth.toFloat() / page.width.toFloat()) else 1.5f
                val width = maxOf(1, (page.width * ratio).toInt())
                val height = maxOf(1, (page.height * ratio).toInt())
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()

                val pdfCache = File(context.cacheDir, "doom_pdf").apply { mkdirs() }
                val key = (filePath ?: uriStr ?: "doc").hashCode()
                val outFile = File(pdfCache, "pdf_${key}_p${clamped}.png")
                outFile.outputStream().use { fos ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 90, fos)
                }
                bitmap.recycle()

                call.resolve(JSObject().apply {
                    put("ok", true)
                    put("pageCount", pageCount)
                    put("pageIndex", clamped)
                    put("pageUri", Uri.fromFile(outFile).toString())
                })
            } catch (e: Exception) {
                call.resolve(JSObject().apply { put("ok", false); put("message", e.message) })
            } finally {
                try { renderer?.close() } catch (_: Exception) {}
                try { pfd?.close() } catch (_: Exception) {}
            }
        }
    }

    @PluginMethod
    fun setScreenOrientation(call: PluginCall) {
        val mode = call.getString("mode") ?: "auto"
        activity.runOnUiThread {
            activity.requestedOrientation = when (mode) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            call.resolve(JSObject().apply { put("ok", true) })
        }
    }

    @PluginMethod
    fun pickSafFolder(call: PluginCall) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        startActivityForResult(call, intent, "onSafFolderPicked")
    }

    @ActivityCallback
    private fun onSafFolderPicked(call: PluginCall?, result: ActivityResult) {
        if (call == null) return
        val treeUri = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || treeUri == null) {
            call.resolve(JSObject().apply { put("items", JSArray()); put("folderUri", "") })
            return
        }
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Exception) {}

        scanExecutor.execute {
            val arr = JSArray()
            val root = DocumentFile.fromTreeUri(context, treeUri)
            if (root != null) {
                walkDocumentTree(root, root.name ?: "Folder", arr)
            }
            call.resolve(JSObject().apply {
                put("items", arr)
                put("folderUri", treeUri.toString())
            })
        }
    }

    private fun walkDocumentTree(dir: DocumentFile, relPrefix: String, out: JSArray) {
        for (file in dir.listFiles()) {
            val name = file.name ?: continue
            if (file.isDirectory) {
                walkDocumentTree(file, "$relPrefix/$name", out)
            } else {
                val mime = file.type ?: "application/octet-stream"
                val type = when {
                    mime.startsWith("image/") -> "image"
                    mime.startsWith("video/") -> "video"
                    mime.startsWith("audio/") -> "audio"
                    else -> detectExtraFileType(name, mime) ?: continue
                }
                val folderName = dir.name ?: "Folder"
                val obj = JSObject().apply {
                    put("id", "saf_${file.uri.toString().hashCode()}")
                    put("name", name)
                    put("mimeType", mime)
                    put("mediaType", type)
                    put("folderId", "loc:SAF:$folderName")
                    put("folderName", folderName)
                    put("parentGroup", "OTG / SAF Storage")
                    put("isSystemFolder", false)
                    put("relativePath", "$relPrefix/$name")
                    put("sizeBytes", file.length())
                    put("durationMs", 0)
                    put("width", 0)
                    put("height", 0)
                    put("dateAdded", file.lastModified())
                    put("dateModified", file.lastModified())
                    put("lastPositionMs", 0)
                    put("lastPlayedAt", 0)
                    put("isFavorite", false)
                    put("isTrashed", false)
                    put("isVaulted", false)
                    put("contentUri", file.uri.toString())
                    put("sourceKind", "saf")
                }
                out.put(obj)
            }
        }
    }

    @PluginMethod
    fun trashMedia(call: PluginCall) {
        val uris = toUriList(call.getArray("uris"))
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val launcher = modifyLauncher ?: return call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            val pi = MediaStore.createTrashRequest(context.contentResolver, uris, true)
            pendingModifyCount = uris.size
            pendingModifyCall = call
            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } else {
            call.resolve(JSObject().apply { put("ok", false); put("count", 0); put("message", "Requires Android 11+") })
        }
    }

    @PluginMethod
    fun restoreMedia(call: PluginCall) {
        val uris = toUriList(call.getArray("uris"))
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val launcher = modifyLauncher ?: return call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            val pi = MediaStore.createTrashRequest(context.contentResolver, uris, false)
            pendingModifyCount = uris.size
            pendingModifyCall = call
            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } else {
            call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
        }
    }

    @PluginMethod
    fun deletePermanently(call: PluginCall) {
        val uris = toUriList(call.getArray("uris"))
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val launcher = modifyLauncher ?: return call.resolve(JSObject().apply { put("ok", false); put("count", 0) })
            val pi = MediaStore.createDeleteRequest(context.contentResolver, uris)
            pendingModifyCount = uris.size
            pendingModifyCall = call
            launcher.launch(IntentSenderRequest.Builder(pi.intentSender).build())
        } else {
            var count = 0
            for (u in uris) {
                try {
                    count += context.contentResolver.delete(u, null, null)
                } catch (_: RecoverableSecurityException) {}
            }
            call.resolve(JSObject().apply { put("ok", count > 0); put("count", count) })
        }
    }

    @PluginMethod
    fun renameMedia(call: PluginCall) {
        val uriStr = call.getString("uri") ?: return call.resolve(JSObject().apply { put("ok", false) })
        val newName = call.getString("newName") ?: return call.resolve(JSObject().apply { put("ok", false) })
        try {
            val uri = Uri.parse(uriStr)
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, newName)
            }
            val updated = context.contentResolver.update(uri, values, null, null)
            call.resolve(JSObject().apply {
                put("ok", updated > 0)
                put("newUri", uriStr)
            })
        } catch (e: Exception) {
            call.resolve(JSObject().apply { put("ok", false); put("message", e.message) })
        }
    }

    @PluginMethod
    fun shareMedia(call: PluginCall) {
        val uris = toUriList(call.getArray("uris"))
        if (uris.isEmpty()) {
            call.resolve(JSObject().apply { put("ok", false) })
            return
        }
        val title = call.getString("title") ?: "Share Media"
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = context.contentResolver.getType(uris[0]) ?: "*/*"
                putExtra(Intent.EXTRA_STREAM, uris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        activity.startActivity(Intent.createChooser(intent, title))
        call.resolve(JSObject().apply { put("ok", true) })
    }

    @PluginMethod
    fun setWallpaper(call: PluginCall) {
        val uriStr = call.getString("uri") ?: return call.resolve(JSObject().apply { put("ok", false) })
        scanExecutor.execute {
            try {
                val uri = Uri.parse(uriStr)
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    WallpaperManager.getInstance(context).setStream(stream)
                }
                call.resolve(JSObject().apply { put("ok", true) })
            } catch (e: Exception) {
                call.resolve(JSObject().apply { put("ok", false); put("message", e.message) })
            }
        }
    }

    @PluginMethod
    fun createNomedia(call: PluginCall) {
        val relPath = call.getString("relativePath") ?: return call.resolve(JSObject().apply { put("ok", false) })
        val hide = call.getBoolean("hide", true) ?: true
        try {
            val dir = File(Environment.getExternalStorageDirectory(), File(relPath).parent ?: relPath)
            val nomedia = File(dir, ".nomedia")
            if (hide && dir.exists()) nomedia.createNewFile()
            else if (!hide && nomedia.exists()) nomedia.delete()
            MediaScannerConnection.scanFile(context, arrayOf(dir.absolutePath), null, null)
            call.resolve(JSObject().apply { put("ok", true) })
        } catch (e: Exception) {
            call.resolve(JSObject().apply { put("ok", false); put("message", e.message) })
        }
    }

    @PluginMethod
    fun openColorOsBatterySettings(call: PluginCall) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
        }
        activity.startActivity(intent)
        call.resolve()
    }

    private fun toUriList(arr: JSArray?): List<Uri> {
        if (arr == null) return emptyList()
        val list = mutableListOf<Uri>()
        for (i in 0 until arr.length()) {
            val str = arr.optString(i)
            if (!str.isNullOrBlank()) list.add(Uri.parse(str))
        }
        return list
    }

    private fun toStringList(arr: JSArray?): List<String> {
        if (arr == null) return emptyList()
        val list = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val str = arr.optString(i)
            if (!str.isNullOrBlank()) list.add(str)
        }
        return list
    }
}
