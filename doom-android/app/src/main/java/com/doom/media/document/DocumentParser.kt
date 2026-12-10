package com.doom.media.document

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.Inflater
import java.util.zip.ZipInputStream

data class NotebookCell(
    val cellType: String,
    val source: String,
    val executionCount: Int?,
    val outputs: List<String>
)

enum class CodeTokenType {
    PLAIN, KEYWORD, STRING, COMMENT, NUMBER, TYPE
}

data class CodeToken(
    val text: String,
    val type: CodeTokenType
)

data class PdfSearchResult(
    val pageIndex: Int,
    val snippet: String
)

object DocumentParser {

    suspend fun readPlainText(
        context: Context,
        uriStr: String,
        filePath: String?,
        maxBytes: Int = 2 * 1024 * 1024
    ): String = withContext(Dispatchers.IO) {
        val stream: InputStream? = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
            File(filePath).inputStream()
        } else {
            runCatching { context.contentResolver.openInputStream(Uri.parse(uriStr)) }.getOrNull()
        }
        stream?.use { input ->
            val buf = ByteArray(maxBytes)
            val read = input.read(buf)
            if (read <= 0) "" else String(buf, 0, read, Charsets.UTF_8)
        } ?: ""
    }

    /**
     * Offline DOCX reader extracting paragraph text cleanly from word/document.xml.
     */
    suspend fun extractDocxText(
        context: Context,
        uriStr: String,
        filePath: String?
    ): String = withContext(Dispatchers.IO) {
        val stream: InputStream? = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
            File(filePath).inputStream()
        } else {
            runCatching { context.contentResolver.openInputStream(Uri.parse(uriStr)) }.getOrNull()
        }
        if (stream == null) return@withContext ""

        return@withContext runCatching {
            stream.use { raw ->
                ZipInputStream(raw).use { zip ->
                    var entry = zip.nextEntry
                    while (entry != null) {
                        if (entry.name == "word/document.xml") {
                            val xmlBytes = zip.readBytes()
                            return@withContext parseWordXml(xmlBytes)
                        }
                        entry = zip.nextEntry
                    }
                }
            }
            ""
        }.getOrDefault("")
    }

    private fun parseWordXml(xmlBytes: ByteArray): String {
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        val sb = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "w:t" -> sb.append(parser.nextText())
                        "w:tab" -> sb.append("    ")
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "w:p") sb.append("\n")
                }
            }
            event = parser.next()
        }
        return sb.toString().trim()
    }

    fun parseJupyterNotebook(rawJson: String): List<NotebookCell>? {
        return runCatching {
            val root = JSONObject(rawJson)
            val cells = root.optJSONArray("cells") ?: return null
            (0 until cells.length()).map { i ->
                val obj = cells.getJSONObject(i)
                val type = obj.optString("cell_type", "code")
                val srcAny = obj.opt("source")
                val src = when (srcAny) {
                    is org.json.JSONArray -> (0 until srcAny.length()).joinToString("") { srcAny.optString(it) }
                    else -> obj.optString("source", "")
                }
                val execCount = if (obj.has("execution_count") && !obj.isNull("execution_count")) {
                    obj.optInt("execution_count")
                } else null

                val outputs = mutableListOf<String>()
                val outArr = obj.optJSONArray("outputs")
                if (outArr != null) {
                    for (j in 0 until outArr.length()) {
                        val outObj = outArr.optJSONObject(j) ?: continue
                        val textArr = outObj.optJSONArray("text")
                        if (textArr != null) {
                            outputs.add((0 until textArr.length()).joinToString("") { textArr.optString(it) })
                        } else if (outObj.has("data")) {
                            val plain = outObj.getJSONObject("data").optJSONArray("text/plain")
                            if (plain != null) {
                                outputs.add((0 until plain.length()).joinToString("") { plain.optString(it) })
                            }
                        }
                    }
                }
                NotebookCell(type, src.trimEnd(), execCount, outputs)
            }
        }.getOrNull()
    }

    fun parseDelimitedTable(text: String, delimiter: Char): List<List<String>> {
        if (text.isBlank()) return emptyList()
        return text.lines().take(500).map { line ->
            val row = mutableListOf<String>()
            val cell = StringBuilder()
            var inQuotes = false
            var i = 0
            while (i < line.length) {
                val c = line[i]
                when {
                    c == '"' -> {
                        if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                            cell.append('"')
                            i++
                        } else {
                            inQuotes = !inQuotes
                        }
                    }
                    c == delimiter && !inQuotes -> {
                        row.add(cell.toString())
                        cell.clear()
                    }
                    else -> cell.append(c)
                }
                i++
            }
            row.add(cell.toString())
            row
        }
    }

    private val keywords = setOf(
        "fun", "val", "var", "class", "object", "interface", "enum", "sealed", "data",
        "if", "else", "when", "for", "while", "return", "import", "package", "private",
        "public", "override", "suspend", "async", "await", "function", "const", "let",
        "def", "lambda", "try", "catch", "finally", "throw", "true", "false", "null", "None"
    )

    fun tokenizeCodeLine(line: String): List<CodeToken> {
        if (line.isEmpty()) return emptyList()
        val tokens = mutableListOf<CodeToken>()
        var i = 0
        val n = line.length

        while (i < n) {
            val ch = line[i]
            // Line comments (// or #)
            if ((ch == '/' && i + 1 < n && line[i + 1] == '/') || ch == '#') {
                tokens.add(CodeToken(line.substring(i), CodeTokenType.COMMENT))
                break
            }
            // Strings
            if (ch == '"' || ch == '\'') {
                val quote = ch
                val start = i++
                while (i < n) {
                    if (line[i] == '\\' && i + 1 < n) {
                        i += 2
                        continue
                    }
                    if (line[i] == quote) {
                        i++
                        break
                    }
                    i++
                }
                tokens.add(CodeToken(line.substring(start, i), CodeTokenType.STRING))
                continue
            }
            // Numbers
            if (ch.isDigit()) {
                val start = i
                while (i < n && (line[i].isDigit() || line[i] == '.')) i++
                tokens.add(CodeToken(line.substring(start, i), CodeTokenType.NUMBER))
                continue
            }
            // Identifiers / Keywords / PascalCase Types
            if (ch.isLetter() || ch == '_') {
                val start = i
                while (i < n && (line[i].isLetterOrDigit() || line[i] == '_')) i++
                val word = line.substring(start, i)
                val type = when {
                    word in keywords -> CodeTokenType.KEYWORD
                    word.first().isUpperCase() -> CodeTokenType.TYPE
                    else -> CodeTokenType.PLAIN
                }
                tokens.add(CodeToken(word, type))
                continue
            }
            val start = i++
            while (i < n && !line[i].isLetterOrDigit() && line[i] != '_' && line[i] != '"' && line[i] != '\'' && line[i] != '/' && line[i] != '#') {
                i++
            }
            tokens.add(CodeToken(line.substring(start, i), CodeTokenType.PLAIN))
        }
        return tokens
    }

    /**
     * Renders a crisp high-resolution offline PDF page bitmap using Android's native PdfRenderer.
     */
    suspend fun getPdfPageCount(
        context: Context,
        uriStr: String,
        filePath: String?
    ): Int = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
            } ?: return@withContext 0
            renderer = PdfRenderer(pfd)
            renderer.pageCount
        } catch (_: Exception) {
            0
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    suspend fun renderPdfPage(
        context: Context,
        uriStr: String,
        filePath: String?,
        pageIndex: Int,
        targetWidthPx: Int = 1440
    ): Pair<Int, Bitmap?> = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
            } ?: return@withContext Pair(0, null)

            renderer = PdfRenderer(pfd)
            val totalPages = renderer.pageCount
            if (totalPages <= 0) return@withContext Pair(0, null)
            val idx = pageIndex.coerceIn(0, totalPages - 1)
            val page = renderer.openPage(idx)
            val scale = minOf(2.2f, targetWidthPx.toFloat() / page.width.coerceAtLeast(1))
            val w = (page.width * scale).toInt().coerceAtLeast(1)
            val h = (page.height * scale).toInt().coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bmp).drawColor(Color.WHITE)
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            page.close()
            Pair(totalPages, bmp)
        } catch (_: Exception) {
            Pair(0, null)
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    suspend fun renderPdfLongScreenshot(
        context: Context,
        uriStr: String,
        filePath: String?,
        targetWidthPx: Int = 1080,
        maxPages: Int = 12
    ): Bitmap? = withContext(Dispatchers.IO) {
        var pfd: ParcelFileDescriptor? = null
        var renderer: PdfRenderer? = null
        try {
            pfd = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                ParcelFileDescriptor.open(File(filePath), ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                context.contentResolver.openFileDescriptor(Uri.parse(uriStr), "r")
            } ?: return@withContext null

            renderer = PdfRenderer(pfd)
            val count = renderer.pageCount.coerceAtMost(maxPages)
            if (count <= 0) return@withContext null

            val pages = mutableListOf<Bitmap>()
            var totalHeight = 0
            for (i in 0 until count) {
                val page = renderer.openPage(i)
                val ratio = targetWidthPx.toFloat() / page.width.coerceAtLeast(1)
                val h = (page.height * ratio).toInt().coerceAtLeast(1)
                val pageBmp = Bitmap.createBitmap(targetWidthPx, h, Bitmap.Config.ARGB_8888)
                Canvas(pageBmp).drawColor(Color.WHITE)
                page.render(pageBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                pages.add(pageBmp)
                totalHeight += h + 10
            }

            val combined = Bitmap.createBitmap(targetWidthPx, totalHeight.coerceAtMost(14000), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(combined)
            canvas.drawColor(Color.LTGRAY)
            var y = 0f
            for (p in pages) {
                if (y + p.height <= combined.height) {
                    canvas.drawBitmap(p, 0f, y, null)
                }
                y += p.height + 10f
                p.recycle()
            }
            combined
        } catch (_: Exception) {
            null
        } finally {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
        }
    }

    /**
     * Lightweight pure-Kotlin PDF text stream search across FlateDecode & uncompressed text streams.
     * Note: Scanned/raster-only PDFs contain no text layer; this returns an empty list cleanly.
     */
    suspend fun searchPdfTextStreams(
        context: Context,
        uriStr: String,
        filePath: String?,
        query: String,
        caseSensitive: Boolean,
        wholeWord: Boolean
    ): List<PdfSearchResult> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val rawBytes = runCatching {
            val stream = if (!filePath.isNullOrBlank() && File(filePath).exists()) {
                File(filePath).inputStream()
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriStr))
            }
            stream?.use { it.readBytes() }
        }.getOrNull() ?: return@withContext emptyList()

        val rawAscii = String(rawBytes, Charsets.ISO_8859_1)
        val chunks = mutableListOf<String>()

        // Scan uncompressed & FlateDecode streams
        var cursor = 0
        var pageEstimate = 0
        val results = mutableListOf<PdfSearchResult>()

        while (true) {
            val streamStart = rawAscii.indexOf("stream", cursor)
            if (streamStart == -1) break
            var dataStart = streamStart + 6
            if (dataStart < rawAscii.length && rawAscii[dataStart] == '\r') dataStart++
            if (dataStart < rawAscii.length && rawAscii[dataStart] == '\n') dataStart++
            val streamEnd = rawAscii.indexOf("endstream", dataStart)
            if (streamEnd == -1) break

            val slice = rawBytes.copyOfRange(dataStart, streamEnd)
            val decoded = inflateOrRaw(slice)
            val extracted = extractPdfTextOperators(decoded)
            if (extracted.isNotBlank()) {
                if (matchesQuery(extracted, query, caseSensitive, wholeWord)) {
                    results.add(PdfSearchResult(pageEstimate, extracted.take(140)))
                }
                pageEstimate++
            }
            chunks.add(extracted)
            cursor = streamEnd + 9
        }
        results
    }

    private fun inflateOrRaw(bytes: ByteArray): String {
        val inflated = runCatching {
            val inflater = Inflater()
            inflater.setInput(bytes)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(4096)
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            inflater.end()
            out.toString("ISO-8859-1")
        }.getOrNull()
        return inflated ?: String(bytes, Charsets.ISO_8859_1)
    }

    private fun extractPdfTextOperators(content: String): String {
        if (!content.contains("BT") && !content.contains("Tj") && !content.contains("TJ")) return ""
        val sb = StringBuilder()
        var inParens = false
        var escaped = false
        for (ch in content) {
            if (inParens) {
                if (escaped) {
                    sb.append(ch)
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == ')') {
                    inParens = false
                    sb.append(' ')
                } else {
                    sb.append(ch)
                }
            } else if (ch == '(') {
                inParens = true
            }
        }
        return sb.toString().trim()
    }

    fun matchesQuery(text: String, query: String, caseSensitive: Boolean, wholeWord: Boolean): Boolean {
        val flags = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val escaped = Regex.escape(query)
        val pattern = if (wholeWord) Regex("\\b$escaped\\b", flags) else Regex(escaped, flags)
        return pattern.containsMatchIn(text)
    }
}
