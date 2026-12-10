package com.doom.media.data.storage

import android.app.RecoverableSecurityException
import android.app.WallpaperManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.doom.media.data.db.DoomDao
import com.doom.media.model.FileOperationProgress
import com.doom.media.model.MediaRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * Buffered 256 KB streaming File Operations engine built for multi-GB videos/archives,
 * live byte-level progress tracking, Edit saves, Screenshot saves, Ringtone, Trash & Restore.
 */
class FileOperationsManager(
    private val context: Context,
    private val dao: DoomDao
) {
    companion object {
        const val TRASH_RETENTION_MS = 30L * 24L * 60L * 60L * 1000L
        private const val STREAM_BUFFER_SIZE = 256 * 1024
    }

    fun copyItemsToDirectory(
        items: List<MediaRecord>,
        destDirPath: String?,
        destSafTreeUri: Uri?
    ): Flow<FileOperationProgress> = flow {
        val totalCount = items.size
        val totalBytes = items.sumOf { resolveByteSize(it) }.coerceAtLeast(1L)
        val failures = mutableListOf<String>()
        var doneCount = 0
        var bytesDone = 0L

        for (item in items) {
            val itemBytes = resolveByteSize(item)
            val baseOffset = bytesDone
            var lastEmitMs = 0L

            val ok = tryCopySingleStreamed(item, destDirPath, destSafTreeUri) { copiedSoFar ->
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 120L) {
                    lastEmitMs = now
                    emit(
                        FileOperationProgress(
                            operationLabel = "Copying",
                            completed = doneCount,
                            total = totalCount,
                            currentFileName = item.name,
                            bytesTransferred = (baseOffset + copiedSoFar).coerceAtMost(totalBytes),
                            totalBytes = totalBytes,
                            failures = failures.toList(),
                            done = false
                        )
                    )
                }
            }
            if (!ok.first) {
                failures.add("${item.name}: ${ok.second}")
            }
            bytesDone += itemBytes
            doneCount++
            emit(
                FileOperationProgress(
                    operationLabel = "Copying",
                    completed = doneCount,
                    total = totalCount,
                    currentFileName = item.name,
                    bytesTransferred = bytesDone.coerceAtMost(totalBytes),
                    totalBytes = totalBytes,
                    failures = failures.toList(),
                    done = false
                )
            )
        }
        emit(
            FileOperationProgress(
                operationLabel = "Copied $doneCount file(s)",
                completed = doneCount,
                total = totalCount,
                currentFileName = "",
                bytesTransferred = totalBytes,
                totalBytes = totalBytes,
                failures = failures.toList(),
                done = true
            )
        )
    }.flowOn(Dispatchers.IO)

    fun moveItemsToDirectory(
        items: List<MediaRecord>,
        destDirPath: String?,
        destSafTreeUri: Uri?,
        destFolderId: String,
        destFolderName: String,
        destParentGroup: String,
        destIsSystem: Boolean
    ): Flow<FileOperationProgress> = flow {
        val totalCount = items.size
        val totalBytes = items.sumOf { resolveByteSize(it) }.coerceAtLeast(1L)
        val failures = mutableListOf<String>()
        var doneCount = 0
        var bytesDone = 0L

        for (item in items) {
            val itemBytes = resolveByteSize(item)
            val baseOffset = bytesDone
            var lastEmitMs = 0L

            // Fast atomic same-filesystem rename if both paths are File paths on same mount
            var fastMoved = false
            if (!item.filePath.isNullOrBlank() && !destDirPath.isNullOrBlank()) {
                val src = File(item.filePath)
                val destDir = File(destDirPath).apply { mkdirs() }
                val target = uniqueFile(destDir, item.name)
                if (src.exists() && src.renameTo(target)) {
                    fastMoved = true
                    MediaScannerConnection.scanFile(
                        context,
                        arrayOf(src.absolutePath, target.absolutePath),
                        arrayOf(item.mimeType, item.mimeType),
                        null
                    )
                    updateDbLocationAndClearTrash(
                        item = item,
                        destFolderId = destFolderId,
                        destFolderName = destFolderName,
                        destParentGroup = destParentGroup,
                        destIsSystem = destIsSystem,
                        newPath = target.absolutePath
                    )
                }
            }

            if (!fastMoved) {
                val copyRes = tryCopySingleStreamed(item, destDirPath, destSafTreeUri) { copiedSoFar ->
                    val now = System.currentTimeMillis()
                    if (now - lastEmitMs >= 120L) {
                        lastEmitMs = now
                        emit(
                            FileOperationProgress(
                                operationLabel = "Moving",
                                completed = doneCount,
                                total = totalCount,
                                currentFileName = item.name,
                                bytesTransferred = (baseOffset + copiedSoFar).coerceAtMost(totalBytes),
                                totalBytes = totalBytes,
                                failures = failures.toList(),
                                done = false
                            )
                        )
                    }
                }
                if (!copyRes.first) {
                    failures.add("${item.name}: ${copyRes.second}")
                } else {
                    val deletedOld = deleteRawWithoutTrash(item.contentUri, item.filePath)
                    if (deletedOld) {
                        val newPath = if (!destDirPath.isNullOrBlank()) File(destDirPath, item.name).absolutePath else item.filePath
                        updateDbLocationAndClearTrash(
                            item = item,
                            destFolderId = destFolderId,
                            destFolderName = destFolderName,
                            destParentGroup = destParentGroup,
                            destIsSystem = destIsSystem,
                            newPath = newPath
                        )
                    } else {
                        failures.add("${item.name}: Copied to destination, OS blocked deleting source")
                    }
                }
            }

            bytesDone += itemBytes
            doneCount++
            emit(
                FileOperationProgress(
                    operationLabel = "Moving",
                    completed = doneCount,
                    total = totalCount,
                    currentFileName = item.name,
                    bytesTransferred = bytesDone.coerceAtMost(totalBytes),
                    totalBytes = totalBytes,
                    failures = failures.toList(),
                    done = false
                )
            )
        }
        emit(
            FileOperationProgress(
                operationLabel = "Moved $doneCount file(s)",
                completed = doneCount,
                total = totalCount,
                currentFileName = "",
                bytesTransferred = totalBytes,
                totalBytes = totalBytes,
                failures = failures.toList(),
                done = true
            )
        )
    }.flowOn(Dispatchers.IO)

    fun copyOrMoveFileSystemEntries(
        sourcePaths: List<String>,
        destDirPath: String,
        isMove: Boolean
    ): Flow<FileOperationProgress> = flow {
        val sources = sourcePaths.map { File(it) }.filter { it.exists() }
        val totalBytes = sources.sumOf { computeEntrySize(it) }.coerceAtLeast(1L)
        val failures = mutableListOf<String>()
        var doneCount = 0
        var bytesDone = 0L
        val destRoot = File(destDirPath).apply { mkdirs() }

        for (src in sources) {
            val sz = computeEntrySize(src)
            val baseOffset = bytesDone
            var lastEmitMs = 0L

            val ok = runCatching {
                val target = uniqueFile(destRoot, src.name)
                if (isMove && src.renameTo(target)) {
                    MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, target.absolutePath), null, null)
                } else {
                    copyRecursiveWithProgress(src, target) { chunkBytes ->
                        val now = System.currentTimeMillis()
                        if (now - lastEmitMs >= 120L) {
                            lastEmitMs = now
                            emit(
                                FileOperationProgress(
                                    operationLabel = if (isMove) "Moving" else "Copying",
                                    completed = doneCount,
                                    total = sources.size,
                                    currentFileName = src.name,
                                    bytesTransferred = (baseOffset + chunkBytes).coerceAtMost(totalBytes),
                                    totalBytes = totalBytes,
                                    failures = failures.toList(),
                                    done = false
                                )
                            )
                        }
                    }
                    if (isMove) {
                        src.deleteRecursively()
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), null, null)
                }
            }
            if (ok.isFailure) {
                failures.add("${src.name}: ${ok.exceptionOrNull()?.message ?: "I/O error"}")
            }
            bytesDone += sz
            doneCount++
            emit(
                FileOperationProgress(
                    operationLabel = if (isMove) "Moving" else "Copying",
                    completed = doneCount,
                    total = sources.size,
                    currentFileName = src.name,
                    bytesTransferred = bytesDone.coerceAtMost(totalBytes),
                    totalBytes = totalBytes,
                    failures = failures.toList(),
                    done = false
                )
            )
        }
        emit(
            FileOperationProgress(
                operationLabel = if (isMove) "Moved $doneCount item(s)" else "Copied $doneCount item(s)",
                completed = doneCount,
                total = sources.size,
                currentFileName = "",
                bytesTransferred = totalBytes,
                totalBytes = totalBytes,
                failures = failures.toList(),
                done = true
            )
        )
    }.flowOn(Dispatchers.IO)

    fun deletePermanentlyWithProgress(items: List<MediaRecord>): Flow<FileOperationProgress> = flow {
        val total = items.size
        val totalBytes = items.sumOf { resolveByteSize(it) }.coerceAtLeast(1L)
        val failures = mutableListOf<String>()
        val removedIds = mutableListOf<String>()
        var doneCount = 0
        var bytesDone = 0L

        for (item in items) {
            emit(
                FileOperationProgress(
                    operationLabel = "Deleting",
                    completed = doneCount,
                    total = total,
                    currentFileName = item.name,
                    bytesTransferred = bytesDone.coerceAtMost(totalBytes),
                    totalBytes = totalBytes,
                    failures = failures.toList(),
                    done = false
                )
            )
            val removed = deleteRawWithoutTrash(item.contentUri, item.filePath)
            if (removed) {
                removedIds.add(item.id)
            } else {
                failures.add("${item.name}: System delete consent required")
            }
            bytesDone += resolveByteSize(item)
            doneCount++
        }
        if (removedIds.isNotEmpty()) {
            removedIds.chunked(500).forEach { dao.deleteByIds(it) }
        }
        emit(
            FileOperationProgress(
                operationLabel = "Deleted ${removedIds.size} file(s)",
                completed = doneCount,
                total = total,
                currentFileName = "",
                bytesTransferred = totalBytes,
                totalBytes = totalBytes,
                failures = failures.toList(),
                done = true
            )
        )
    }.flowOn(Dispatchers.IO)

    private suspend fun updateDbLocationAndClearTrash(
        item: MediaRecord,
        destFolderId: String,
        destFolderName: String,
        destParentGroup: String,
        destIsSystem: Boolean,
        newPath: String?
    ) {
        val newRel = "$destParentGroup/$destFolderName/${item.name}"
        dao.updateItemLocation(
            id = item.id,
            folderId = destFolderId,
            folderName = destFolderName,
            parentGroup = destParentGroup,
            isSystem = destIsSystem,
            relativePath = newRel,
            filePath = newPath
        )
        if (item.isTrashed) {
            dao.updateTrashState(listOf(item.id), trashed = false, trashedAtMs = null, expiresAtMs = null)
        }
    }

    private suspend fun tryCopySingleStreamed(
        item: MediaRecord,
        destDirPath: String?,
        destSafTreeUri: Uri?,
        onProgress: suspend (Long) -> Unit
    ): Pair<Boolean, String> {
        return try {
            val input = if (!item.filePath.isNullOrBlank() && File(item.filePath).exists()) {
                FileInputStream(File(item.filePath))
            } else {
                context.contentResolver.openInputStream(Uri.parse(item.contentUri))
            } ?: return Pair(false, "Cannot open source stream")

            input.use { src ->
                if (!destDirPath.isNullOrBlank()) {
                    val dir = File(destDirPath).apply { mkdirs() }
                    val target = uniqueFile(dir, item.name)
                    FileOutputStream(target).use { dst ->
                        streamWithCallback(src, dst, onProgress)
                    }
                    MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(item.mimeType), null)
                    Pair(true, "")
                } else if (destSafTreeUri != null) {
                    val tree = DocumentFile.fromTreeUri(context, destSafTreeUri)
                        ?: return Pair(false, "Destination SAF tree inaccessible")
                    val created = tree.createFile(item.mimeType.ifBlank { "*/*" }, item.name)
                        ?: return Pair(false, "SAF destination refused file creation")
                    context.contentResolver.openOutputStream(created.uri)?.use { dst ->
                        streamWithCallback(src, dst, onProgress)
                    } ?: return Pair(false, "Cannot write to SAF destination")
                    Pair(true, "")
                } else {
                    Pair(false, "No destination directory selected")
                }
            }
        } catch (e: Exception) {
            Pair(false, e.message ?: "I/O error")
        }
    }

    private suspend fun copyRecursiveWithProgress(
        src: File,
        dst: File,
        onBytes: suspend (Long) -> Unit
    ) {
        var totalSoFar = 0L
        if (src.isDirectory) {
            dst.mkdirs()
            src.listFiles()?.forEach { child ->
                copyRecursiveWithProgress(child, File(dst, child.name)) { delta ->
                    totalSoFar += delta
                    onBytes(totalSoFar)
                }
            }
        } else {
            FileInputStream(src).use { input ->
                FileOutputStream(dst).use { output ->
                    streamWithCallback(input, output) { written ->
                        onBytes(written)
                    }
                }
            }
        }
    }

    private suspend fun streamWithCallback(
        input: InputStream,
        output: OutputStream,
        onTotalWritten: suspend (Long) -> Unit
    ) {
        val buf = ByteArray(STREAM_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            output.write(buf, 0, read)
            total += read
            onTotalWritten(total)
        }
        output.flush()
    }

    private fun resolveByteSize(item: MediaRecord): Long {
        if (item.sizeBytes > 0L) return item.sizeBytes
        if (!item.filePath.isNullOrBlank()) {
            val f = File(item.filePath)
            if (f.exists()) return f.length().coerceAtLeast(1L)
        }
        return 1L
    }

    private fun computeEntrySize(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length().coerceAtLeast(1L)
        return file.walkTopDown().filter { it.isFile }.sumOf { it.length() }.coerceAtLeast(1L)
    }

    suspend fun renameFile(item: MediaRecord, newName: String): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val clean = newName.trim()
        if (clean.isBlank()) return@withContext Pair(false, "Invalid name")

        val path = item.filePath
        if (!path.isNullOrBlank()) {
            val src = File(path)
            if (src.exists()) {
                val dst = File(src.parentFile, clean)
                if (!dst.exists() && src.renameTo(dst)) {
                    MediaScannerConnection.scanFile(context, arrayOf(src.absolutePath, dst.absolutePath), null, null)
                    val newRel = "${File(item.relativePath).parent ?: ""}/$clean".trimStart('/')
                    dao.updateItemIdentity(item.id, clean, newRel, dst.absolutePath, System.currentTimeMillis())
                    return@withContext Pair(true, null)
                }
            }
        }

        return@withContext try {
            val uri = Uri.parse(item.contentUri)
            if (item.sourceKind == "saf") {
                val df = DocumentFile.fromSingleUri(context, uri)
                if (df != null && df.renameTo(clean)) {
                    val newRel = "${File(item.relativePath).parent ?: ""}/$clean".trimStart('/')
                    dao.updateItemIdentity(item.id, clean, newRel, null, System.currentTimeMillis())
                    Pair(true, null)
                } else {
                    Pair(false, "SAF provider refused rename")
                }
            } else {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, clean)
                }
                val rows = context.contentResolver.update(uri, values, null, null)
                if (rows > 0) {
                    val newRel = "${File(item.relativePath).parent ?: ""}/$clean".trimStart('/')
                    dao.updateItemIdentity(item.id, clean, newRel, item.filePath, System.currentTimeMillis())
                    Pair(true, null)
                } else {
                    Pair(false, "Android scoped storage rejected rename")
                }
            }
        } catch (e: Exception) {
            Pair(false, e.message ?: "Rename failed")
        }
    }

    suspend fun createFolder(parentPath: String, name: String): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        val clean = name.trim()
        if (clean.isBlank()) return@withContext Pair(false, "Empty folder name")
        return@withContext try {
            val folder = File(parentPath, clean)
            val ok = folder.exists() || folder.mkdirs()
            Pair(ok, if (ok) null else "Cannot create directory here")
        } catch (e: Exception) {
            Pair(false, e.message)
        }
    }

    fun buildMediaStoreTrashIntent(items: List<MediaRecord>, moveToTrash: Boolean): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val uris = items.filter { it.sourceKind == "mediastore" }.map { Uri.parse(it.contentUri) }
        if (uris.isEmpty()) return null
        return runCatching {
            MediaStore.createTrashRequest(context.contentResolver, uris, moveToTrash).intentSender
        }.getOrNull()
    }

    fun buildMediaStoreDeleteIntent(items: List<MediaRecord>): IntentSender? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val uris = items.filter { it.sourceKind == "mediastore" }.map { Uri.parse(it.contentUri) }
        if (uris.isEmpty()) return null
        return runCatching {
            MediaStore.createDeleteRequest(context.contentResolver, uris).intentSender
        }.getOrNull()
    }

    suspend fun recordTrashStateInDb(items: List<MediaRecord>, trashed: Boolean) {
        val now = System.currentTimeMillis()
        val expires = if (trashed) now + TRASH_RETENTION_MS else null
        dao.updateTrashState(items.map { it.id }, trashed, if (trashed) now else null, expires)
    }

    suspend fun deleteRawWithoutTrash(uriStr: String, filePath: String?): Boolean = withContext(Dispatchers.IO) {
        if (!filePath.isNullOrBlank()) {
            val f = File(filePath)
            if (f.exists() && f.delete()) {
                MediaScannerConnection.scanFile(context, arrayOf(f.absolutePath), null, null)
                return@withContext true
            }
        }
        return@withContext try {
            val uri = Uri.parse(uriStr)
            val df = DocumentFile.fromSingleUri(context, uri)
            if (df != null && df.exists() && df.delete()) {
                true
            } else {
                context.contentResolver.delete(uri, null, null) > 0
            }
        } catch (_: RecoverableSecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deletePermanentlyFromDbAndStorage(items: List<MediaRecord>): Pair<Int, List<String>> = withContext(Dispatchers.IO) {
        var deleted = 0
        val errors = mutableListOf<String>()
        val toRemoveDb = mutableListOf<String>()

        for (item in items) {
            val removed = deleteRawWithoutTrash(item.contentUri, item.filePath)
            if (removed) {
                deleted++
                toRemoveDb.add(item.id)
            } else {
                errors.add("${item.name}: System delete consent required")
            }
        }
        if (toRemoveDb.isNotEmpty()) {
            dao.deleteByIds(toRemoveDb)
        }
        Pair(deleted, errors)
    }

    fun buildShareIntent(items: List<MediaRecord>): Intent? {
        if (items.isEmpty()) return null
        val shareUris = ArrayList<Uri>()
        for (item in items) {
            val uri = resolveShareableUri(item) ?: continue
            shareUris.add(uri)
        }
        if (shareUris.isEmpty()) return null

        val intent = if (shareUris.size == 1) {
            Intent(Intent.ACTION_SEND).apply {
                type = items.first().mimeType.ifBlank { "*/*" }
                putExtra(Intent.EXTRA_STREAM, shareUris[0])
            }
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, shareUris)
            }
        }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        return Intent.createChooser(intent, "Share")
    }

    suspend fun saveBitmapToScreenshotsAndBuildShareIntent(bitmap: Bitmap, baseName: String): Pair<Boolean, Intent?> =
        withContext(Dispatchers.IO) {
            val filename = "${baseName}_${System.currentTimeMillis()}.png"
            val savedUri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Screenshots")
                }
                val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                    }
                }
                uri
            } else {
                val dir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                    "Screenshots"
                ).apply { mkdirs() }
                val file = File(dir, filename)
                FileOutputStream(file).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("image/png"), null)
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            }

            if (savedUri == null) return@withContext Pair(false, null)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, savedUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            Pair(true, Intent.createChooser(share, "Share Screenshot"))
        }

    suspend fun saveEditedImageBitmap(
        item: MediaRecord,
        bitmap: Bitmap,
        replaceOriginal: Boolean
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        return@withContext try {
            if (replaceOriginal && !item.filePath.isNullOrBlank()) {
                val target = File(item.filePath)
                FileOutputStream(target).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf("image/jpeg"), null)
                Pair(true, target.name)
            } else if (replaceOriginal && item.sourceKind == "mediastore") {
                context.contentResolver.openOutputStream(Uri.parse(item.contentUri))?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                Pair(true, item.name)
            } else {
                val stem = item.name.substringBeforeLast('.')
                val newName = "${stem}_edit_${System.currentTimeMillis()}.jpg"
                val parentDir = item.filePath?.let { File(it).parentFile }
                    ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                parentDir.mkdirs()
                val dest = File(parentDir, newName)
                FileOutputStream(dest).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 94, out)
                }
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("image/jpeg"), null)
                Pair(true, newName)
            }
        } catch (e: Exception) {
            Pair(false, e.message ?: "Failed saving edited image")
        }
    }

    suspend fun saveEditedTextFile(
        item: MediaRecord,
        newText: String,
        replaceOriginal: Boolean
    ): Pair<Boolean, String?> = withContext(Dispatchers.IO) {
        return@withContext try {
            if (replaceOriginal && !item.filePath.isNullOrBlank()) {
                val target = File(item.filePath)
                target.writeText(newText, Charsets.UTF_8)
                MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(item.mimeType), null)
                Pair(true, target.name)
            } else if (replaceOriginal) {
                context.contentResolver.openOutputStream(Uri.parse(item.contentUri), "wt")?.use { out ->
                    out.write(newText.toByteArray(Charsets.UTF_8))
                }
                Pair(true, item.name)
            } else {
                val stem = item.name.substringBeforeLast('.')
                val ext = item.name.substringAfterLast('.', "txt")
                val newName = "${stem}_copy_${System.currentTimeMillis()}.$ext"
                val parentDir = item.filePath?.let { File(it).parentFile }
                    ?: Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
                parentDir.mkdirs()
                val dest = File(parentDir, newName)
                dest.writeText(newText, Charsets.UTF_8)
                MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("text/plain"), null)
                Pair(true, newName)
            }
        } catch (e: Exception) {
            Pair(false, e.message ?: "Failed saving text edit")
        }
    }

    fun setAsRingtone(item: MediaRecord): Pair<Boolean, Intent?> {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            return Pair(false, intent)
        }
        return try {
            val uri = Uri.parse(item.contentUri)
            RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE, uri)
            Pair(true, null)
        } catch (_: Exception) {
            Pair(false, null)
        }
    }

    private fun resolveShareableUri(item: MediaRecord): Uri? {
        if (!item.filePath.isNullOrBlank()) {
            val f = File(item.filePath)
            if (f.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
                }.getOrNull() ?: Uri.parse(item.contentUri)
            }
        }
        return runCatching { Uri.parse(item.contentUri) }.getOrNull()
    }

    suspend fun setAsWallpaper(item: MediaRecord): Boolean = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(Uri.parse(item.contentUri))?.use { stream ->
                WallpaperManager.getInstance(context).setStream(stream)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    suspend fun purgeExpiredTrash(): Int = withContext(Dispatchers.IO) {
        val expired = dao.getExpiredTrash(System.currentTimeMillis())
        if (expired.isEmpty()) return@withContext 0
        val models = expired.map { it.toModel() }
        val (count, _) = deletePermanentlyFromDbAndStorage(models)
        count
    }

    private fun uniqueFile(dir: File, name: String): File {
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
}
