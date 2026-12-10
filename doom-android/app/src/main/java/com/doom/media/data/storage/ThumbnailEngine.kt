package com.doom.media.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import android.util.Size
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.ThumbnailQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

/**
 * Bounded two-tier Thumbnail Engine:
 * - Tier 1: JVM LruCache sized cleanly to 1/8th available VM heap (OOM-safe on Snapdragon 680).
 * - Tier 2: Disk cache in cacheDir/doom_thumbs for normal media ONLY (never writes Private Safe items to disk).
 * - Bounded concurrency (6 permits on Dispatchers.IO), cancellable per coroutine job.
 */
class ThumbnailEngine(private val context: Context) {

    private val semaphore = Semaphore(6)
    private val diskDir = File(context.cacheDir, "doom_thumbs").apply { mkdirs() }
    private val pdfCacheDir = File(context.cacheDir, "doom_pdf").apply { mkdirs() }

    private val memoryCache: LruCache<String, Bitmap> = run {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024L).toInt()
        val cacheSizeKb = (maxKb / 8).coerceIn(8 * 1024, 64 * 1024)
        object : LruCache<String, Bitmap>(cacheSizeKb) {
            override fun sizeOf(key: String, bitmap: Bitmap): Int = bitmap.byteCount / 1024
        }
    }

    fun cacheKeyFor(item: MediaRecord, quality: ThumbnailQuality): String =
        "${item.id}_${item.dateModified}_${item.sizeBytes}_${quality.name}"

    fun getFromMemory(item: MediaRecord, quality: ThumbnailQuality): Bitmap? =
        memoryCache.get(cacheKeyFor(item, quality))

    suspend fun loadThumbnail(item: MediaRecord, quality: ThumbnailQuality): Bitmap? {
        val key = cacheKeyFor(item, quality)
        memoryCache.get(key)?.let { return it }

        return withContext(Dispatchers.IO) {
            semaphore.withPermit {
                memoryCache.get(key)?.let { return@withPermit it }

                val diskFile = if (!item.isVaulted) File(diskDir, "${key.hashCode()}.jpg") else null
                if (diskFile != null && diskFile.exists() && diskFile.length() > 0L) {
                    BitmapFactory.decodeFile(diskFile.absolutePath)?.let { bmp ->
                        memoryCache.put(key, bmp)
                        return@withPermit bmp
                    }
                }

                val extracted = extractRealThumbnail(item, quality.maxPx) ?: return@withPermit null
                memoryCache.put(key, extracted)

                if (diskFile != null) {
                    runCatching {
                        FileOutputStream(diskFile).use { fos ->
                            extracted.compress(Bitmap.CompressFormat.JPEG, quality.jpegQuality, fos)
                        }
                    }
                }
                extracted
            }
        }
    }

    private fun extractRealThumbnail(item: MediaRecord, maxPx: Int): Bitmap? {
        val uri = runCatching { Uri.parse(item.contentUri) }.getOrNull() ?: return null

        return when (item.mediaType) {
            MediaType.IMAGE -> {
                if (!item.isVaulted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && item.sourceKind == "mediastore") {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(maxPx, maxPx), null)
                    }.getOrNull()
                } else {
                    null
                } ?: decodeDownsampledBitmap(uri, item.filePath, maxPx)
            }

            MediaType.VIDEO -> {
                if (!item.isVaulted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && item.sourceKind == "mediastore") {
                    runCatching {
                        context.contentResolver.loadThumbnail(uri, Size(maxPx, maxPx), null)
                    }.getOrNull()
                } else {
                    null
                } ?: extractVideoFrame(uri, item.filePath, maxPx)
            }

            MediaType.AUDIO -> {
                extractEmbeddedAlbumArt(uri, item.filePath, maxPx)
            }

            MediaType.DOCUMENT -> {
                if (item.name.endsWith(".pdf", ignoreCase = true) || item.mimeType == "application/pdf") {
                    renderPdfThumbnail(uri, item.filePath, maxPx)
                } else {
                    null
                }
            }

            else -> null
        }
    }

    private fun decodeDownsampledBitmap(uri: Uri, filePath: String?, maxPx: Int): Bitmap? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                BitmapFactory.decodeFile(filePath, opts)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            }
            if (opts.outWidth <= 0 || opts.outHeight <= 0) return@runCatching null

            var sample = 1
            while (opts.outWidth / sample > maxPx * 2 || opts.outHeight / sample > maxPx * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                BitmapFactory.decodeFile(filePath, decodeOpts)
            } else {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            }
        }.getOrNull()
    }

    private fun extractVideoFrame(uri: Uri, filePath: String?, maxPx: Int): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                mmr.setDataSource(filePath)
            } else {
                mmr.setDataSource(context, uri)
            }
            val frame = mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: mmr.frameAtTime
                ?: return null
            scaleBitmapToFit(frame, maxPx)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    fun extractEmbeddedAlbumArt(uri: Uri, filePath: String?, maxPx: Int): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                mmr.setDataSource(filePath)
            } else {
                mmr.setDataSource(context, uri)
            }
            val pic = mmr.embeddedPicture ?: return null
            val raw = BitmapFactory.decodeByteArray(pic, 0, pic.size) ?: return null
            scaleBitmapToFit(raw, maxPx)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun renderPdfThumbnail(uri: Uri, filePath: String?, maxPx: Int): Bitmap? {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        return try {
            pfd = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(uri, "r")
            } ?: return null
            renderer = PdfRenderer(pfd)
            if (renderer.pageCount == 0) return null
            val page = renderer.openPage(0)
            val w = maxPx.coerceAtLeast(120)
            val h = ((page.height.toFloat() / page.width.coerceAtLeast(1)) * w).toInt().coerceAtLeast(120)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            bmp
        } catch (_: Exception) {
            null
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    private fun scaleBitmapToFit(src: Bitmap, maxPx: Int): Bitmap {
        val maxDim = maxOf(src.width, src.height)
        if (maxDim <= maxPx) return src
        val ratio = maxPx.toFloat() / maxDim.toFloat()
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, w, h, true)
        if (scaled != src) src.recycle()
        return scaled
    }

    fun getCacheSizeBytes(): Long {
        val t1 = diskDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        val t2 = pdfCacheDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return t1 + t2
    }

    suspend fun clearCacheOnly(): Long = withContext(Dispatchers.IO) {
        memoryCache.evictAll()
        val freed = getCacheSizeBytes()
        diskDir.deleteRecursively()
        pdfCacheDir.deleteRecursively()
        diskDir.mkdirs()
        pdfCacheDir.mkdirs()
        freed
    }
}
