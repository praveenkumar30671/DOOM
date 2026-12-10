package com.doom.media

import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.webkit.MimeTypeMap
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import com.getcapacitor.Bridge
import com.getcapacitor.BridgeActivity
import com.getcapacitor.BridgeWebViewClient
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import kotlin.math.min

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(EdithMediaPlugin::class.java)
        registerPlugin(EdithPlaybackPlugin::class.java)
        registerPlugin(EdithVaultPlugin::class.java)
        super.onCreate(savedInstanceState)

        val capBridge = this.bridge
        if (capBridge != null) {
            capBridge.webView.webViewClient = DoomWebViewClient(capBridge)
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
    }
}

private class DoomWebViewClient(bridge: Bridge) : BridgeWebViewClient(bridge) {

    override fun shouldInterceptRequest(
        view: WebView?,
        request: WebResourceRequest?
    ): WebResourceResponse? {
        val reqUrl = request?.url ?: return super.shouldInterceptRequest(view, request)
        if (reqUrl.path == "/_doom_content_") {
            return handleNativeContentRequest(reqUrl, request)
        }
        return super.shouldInterceptRequest(view, request)
    }

    private fun handleNativeContentRequest(
        reqUrl: Uri,
        request: WebResourceRequest
    ): WebResourceResponse {
        val target = reqUrl.getQueryParameter("uri")
        if (target.isNullOrBlank()) {
            return emptyError(400, "Bad Request")
        }

        val ctx = bridge.context
        val cr = ctx.contentResolver

        var mime = reqUrl.getQueryParameter("mime")?.takeIf { it.isNotBlank() && it != "*/*" }
        var pfd: ParcelFileDescriptor? = null

        try {
            if (target.startsWith("content://")) {
                val targetUri = Uri.parse(target)
                if (mime == null) {
                    mime = cr.getType(targetUri)
                }
                pfd = cr.openFileDescriptor(targetUri, "r")
                    ?: cr.openAssetFileDescriptor(targetUri, "r")?.parcelFileDescriptor
            } else {
                val rawPath = if (target.startsWith("file://")) Uri.parse(target).path ?: target else target
                val file = File(rawPath)
                if (!file.exists() || !file.isFile) {
                    return emptyError(404, "Not Found")
                }
                if (mime == null) {
                    val ext = file.extension.lowercase()
                    if (ext.isNotEmpty()) {
                        mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                    }
                }
                pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            }
        } catch (_: Exception) {
            try {
                pfd?.close()
            } catch (_: Exception) {}
            return emptyError(404, "Not Found")
        }

        if (pfd == null) {
            return emptyError(404, "Not Found")
        }

        val resolvedMime = mime ?: "application/octet-stream"
        val totalSize = pfd.statSize

        val rangeHeader = request.requestHeaders?.entries
            ?.firstOrNull { it.key.equals("Range", ignoreCase = true) }
            ?.value

        if (!rangeHeader.isNullOrBlank() && rangeHeader.startsWith("bytes=") && totalSize > 0) {
            val spec = rangeHeader.removePrefix("bytes=").split(',')[0].trim()
            val parts = spec.split('-', limit = 2)
            var start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            var end = parts.getOrNull(1)?.toLongOrNull() ?: (totalSize - 1)
            if (parts.getOrNull(0).isNullOrEmpty() && parts.getOrNull(1)?.toLongOrNull() != null) {
                val suffixLen = parts[1].toLong()
                start = maxOf(0L, totalSize - suffixLen)
                end = totalSize - 1
            }
            start = start.coerceIn(0L, totalSize - 1)
            end = end.coerceIn(start, totalSize - 1)
            val contentLength = (end - start + 1).coerceAtLeast(0L)

            val headers = mapOf(
                "Accept-Ranges" to "bytes",
                "Content-Range" to "bytes $start-$end/$totalSize",
                "Content-Length" to contentLength.toString(),
                "Access-Control-Allow-Origin" to "*",
                "Cache-Control" to "no-store"
            )
            val stream = RangedPfdInputStream(pfd, start, contentLength)
            return WebResourceResponse(resolvedMime, null, 206, "Partial Content", headers, stream)
        }

        val headers = HashMap<String, String>().apply {
            put("Accept-Ranges", "bytes")
            put("Access-Control-Allow-Origin", "*")
            put("Cache-Control", "no-store")
            if (totalSize > 0) put("Content-Length", totalSize.toString())
        }
        val stream = RangedPfdInputStream(pfd, 0L, if (totalSize > 0) totalSize else Long.MAX_VALUE)
        return WebResourceResponse(resolvedMime, null, 200, "OK", headers, stream)
    }

    private fun emptyError(code: Int, reason: String): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            code,
            reason,
            mapOf("Access-Control-Allow-Origin" to "*"),
            ByteArrayInputStream(ByteArray(0))
        )
    }
}

private class RangedPfdInputStream(
    private val pfd: ParcelFileDescriptor,
    startOffset: Long,
    private var remaining: Long
) : InputStream() {

    private val fis = FileInputStream(pfd.fileDescriptor)

    init {
        if (startOffset > 0) {
            try {
                fis.channel.position(startOffset)
            } catch (_: Exception) {
                var toSkip = startOffset
                val buf = ByteArray(8192)
                while (toSkip > 0) {
                    val read = fis.read(buf, 0, min(buf.size.toLong(), toSkip).toInt())
                    if (read <= 0) break
                    toSkip -= read
                }
            }
        }
    }

    override fun read(): Int {
        if (remaining <= 0) return -1
        val b = fis.read()
        if (b != -1) remaining--
        return b
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (remaining <= 0) return -1
        val maxRead = min(len.toLong(), remaining).toInt()
        val count = fis.read(b, off, maxRead)
        if (count > 0) remaining -= count
        return count
    }

    override fun close() {
        try {
            fis.close()
        } finally {
            try {
                pfd.close()
            } catch (_: Exception) {}
        }
    }
}
