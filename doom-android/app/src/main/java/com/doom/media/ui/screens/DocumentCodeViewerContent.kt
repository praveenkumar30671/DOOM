package com.doom.media.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.document.CodeTokenType
import com.doom.media.document.DocumentParser
import com.doom.media.document.NotebookCell
import com.doom.media.document.PdfSearchResult
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.NaturalSort
import com.doom.media.ui.theme.DoomColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Full-viewport Document & Code Viewer:
 * - Zero top dead gap, zero right-edge clipping
 * - Continuous multi-page scrollable LazyColumn PDF + pinch-zoom (NO +/- buttons or top page arrows)
 * - Right-edge longer & thinner theme-colored vertical scrubber with square thumb + Up/Down file arrows
 * - Built-in Text/Code Edit mode with phone keyboard & Cancel/Save -> Replace or Copy
 * - Visible-page & Long full-document Screenshot export into Pictures/Screenshots + Share sheet
 */
@Composable
fun DocumentCodeViewerContent(
    item: MediaRecord,
    hasPreviousFile: Boolean,
    hasNextFile: Boolean,
    showSearchBar: Boolean,
    isEditingText: Boolean,
    screenshotRequestToken: Int,
    longScreenshotRequestToken: Int,
    onCloseSearchBar: () -> Unit,
    onFinishEdit: () -> Unit,
    onSaveEditedText: (String, Boolean) -> Unit,
    onCaptureScreenshot: (Bitmap) -> Unit,
    onPreviousFile: () -> Unit,
    onNextFile: () -> Unit,
    onToggleChrome: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ext = remember(item.name) { item.name.substringAfterLast('.', "").lowercase() }
    val isPdf = ext == "pdf" || item.mimeType == "application/pdf"
    val isDocx = ext == "docx"
    val isIpynb = ext == "ipynb"
    val isCsv = ext == "csv" || ext == "tsv"

    var searchQuery by remember(item.id) { mutableStateOf("") }
    var caseSensitive by remember(item.id) { mutableStateOf(false) }
    var wholeWord by remember(item.id) { mutableStateOf(false) }
    var activeMatchIdx by remember(item.id) { mutableIntStateOf(0) }

    var pdfZoom by remember(item.id) { mutableFloatStateOf(1f) }
    var pdfSearchResults by remember(item.id) { mutableStateOf<List<PdfSearchResult>>(emptyList()) }
    val pdfLazyState = rememberLazyListState()
    val pageCache = remember(item.id) { mutableStateMapOf<Int, Bitmap>() }

    val pdfPageCount by produceState(initialValue = 0, key1 = item.id) {
        if (isPdf) {
            value = DocumentParser.getPdfPageCount(context, item.contentUri, item.filePath)
        }
    }

    val textContent by produceState<String?>(initialValue = null, key1 = item.id, key2 = item.dateModified) {
        value = when {
            isPdf -> null
            isDocx -> DocumentParser.extractDocxText(context, item.contentUri, item.filePath)
            else -> DocumentParser.readPlainText(context, item.contentUri, item.filePath)
        }
    }

    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    // Text Editor overlay when triggered
    if (isEditingText && !isPdf && textContent != null) {
        TextDocumentEditorOverlay(
            initialText = textContent.orEmpty(),
            fileName = item.name,
            onCancel = onFinishEdit,
            onCommit = onSaveEditedText
        )
        return
    }

    // Handle Visible Screenshot request
    LaunchedEffect(screenshotRequestToken) {
        if (screenshotRequestToken > 0) {
            val bmp = withContext(Dispatchers.IO) {
                if (isPdf) {
                    val idx = pdfLazyState.firstVisibleItemIndex
                    pageCache[idx] ?: DocumentParser.renderPdfPage(context, item.contentUri, item.filePath, idx)?.second
                } else {
                    renderTextToBitmap(textContent.orEmpty(), maxHeightPx = 2400)
                }
            }
            if (bmp != null) onCaptureScreenshot(bmp)
        }
    }

    // Handle Long Full-Document Screenshot request
    LaunchedEffect(longScreenshotRequestToken) {
        if (longScreenshotRequestToken > 0) {
            val bmp = withContext(Dispatchers.IO) {
                if (isPdf) {
                    DocumentParser.renderPdfLongScreenshot(context, item.contentUri, item.filePath, maxPages = 20)
                } else {
                    renderTextToBitmap(textContent.orEmpty(), maxHeightPx = 12000)
                }
            }
            if (bmp != null) onCaptureScreenshot(bmp)
        }
    }

    LaunchedEffect(searchQuery, caseSensitive, wholeWord, isPdf) {
        if (isPdf && searchQuery.isNotBlank()) {
            pdfSearchResults = DocumentParser.searchPdfTextStreams(
                context, item.contentUri, item.filePath, searchQuery, caseSensitive, wholeWord
            )
            activeMatchIdx = 0
        } else {
            pdfSearchResults = emptyList()
        }
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { onToggleChrome() })
                }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(end = 20.dp)
            ) {
                // Inline Search Bar ONLY when user opens Find
                if (showSearchBar) {
                    val matchCount = if (isPdf) pdfSearchResults.size else countTextMatches(textContent.orEmpty(), searchQuery, caseSensitive, wholeWord)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(8.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it; activeMatchIdx = 0 },
                                label = { Text("Search inside file") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (matchCount > 0) "${activeMatchIdx + 1}/$matchCount" else "0/0",
                                style = MaterialTheme.typography.labelMedium
                            )
                            IconButton(
                                onClick = {
                                    if (matchCount > 0) {
                                        activeMatchIdx = (activeMatchIdx - 1 + matchCount) % matchCount
                                        if (isPdf) {
                                            val page = pdfSearchResults.getOrNull(activeMatchIdx)?.pageIndex ?: 0
                                            scope.launch { pdfLazyState.animateScrollToItem(page) }
                                        }
                                    }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Prev Match")
                            }
                            IconButton(
                                onClick = {
                                    if (matchCount > 0) {
                                        activeMatchIdx = (activeMatchIdx + 1) % matchCount
                                        if (isPdf) {
                                            val page = pdfSearchResults.getOrNull(activeMatchIdx)?.pageIndex ?: 0
                                            scope.launch { pdfLazyState.animateScrollToItem(page) }
                                        }
                                    }
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next Match")
                            }
                            IconButton(onClick = { searchQuery = ""; onCloseSearchBar() }, modifier = Modifier.size(32.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close Search")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = caseSensitive, onClick = { caseSensitive = !caseSensitive }, label = { Text("Aa Case") })
                            FilterChip(selected = wholeWord, onClick = { wholeWord = !wholeWord }, label = { Text("Whole Word") })
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }

                // Document Content Body filling full height/width cleanly
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        isPdf -> {
                            if (pdfPageCount <= 0) {
                                CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                            } else {
                                LazyColumn(
                                    state = pdfLazyState,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color(0xFF1E293B))
                                        .pointerInput(Unit) {
                                            detectTransformGestures { _, _, zoom, _ ->
                                                pdfZoom = (pdfZoom * zoom).coerceIn(1f, 3.2f)
                                            }
                                        },
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(pdfPageCount, key = { it }) { pageIdx ->
                                        LaunchedEffect(item.id, pageIdx) {
                                            if (!pageCache.containsKey(pageIdx)) {
                                                val rendered = DocumentParser.renderPdfPage(context, item.contentUri, item.filePath, pageIdx)
                                                rendered?.second?.let { pageCache[pageIdx] = it }
                                            }
                                        }
                                        val bmp = pageCache[pageIdx]
                                        if (bmp != null) {
                                            Image(
                                                bitmap = bmp.asImageBitmap(),
                                                contentDescription = "Page ${pageIdx + 1}",
                                                contentScale = ContentScale.FillWidth,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .aspectRatio(bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat())
                                                    .graphicsLayer {
                                                        scaleX = pdfZoom
                                                        scaleY = pdfZoom
                                                    }
                                            )
                                        } else {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(440.dp)
                                                    .background(Color(0xFF334155)),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text("Page ${pageIdx + 1}", color = Color.White.copy(alpha = 0.7f))
                                            }
                                        }
                                    }
                                }

                                // Subtle page badge in bottom-left during multi-page PDF scroll
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.Black.copy(alpha = 0.50f),
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(10.dp)
                                ) {
                                    Text(
                                        text = "${pdfLazyState.firstVisibleItemIndex + 1} / $pdfPageCount",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }

                        textContent == null -> {
                            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                        }

                        isIpynb -> {
                            val cells = remember(textContent) { DocumentParser.parseJupyterNotebook(textContent.orEmpty()) }
                            if (cells == null) {
                                PlainHighlightedText(textContent.orEmpty(), searchQuery, caseSensitive, wholeWord, vScroll)
                            } else {
                                Column(
                                    modifier = Modifier.fillMaxSize().verticalScroll(vScroll).padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    cells.forEach { cell ->
                                        NotebookCellCard(cell, searchQuery, caseSensitive, wholeWord)
                                    }
                                }
                            }
                        }

                        isCsv -> {
                            val table = remember(textContent) {
                                DocumentParser.parseDelimitedTable(textContent.orEmpty(), if (ext == "tsv") '\t' else ',')
                            }
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(vScroll).horizontalScroll(hScroll).padding(6.dp)) {
                                table.forEachIndexed { rowIdx, cols ->
                                    Row(
                                        modifier = Modifier
                                            .background(if (rowIdx == 0) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                            .border(0.5.dp, MaterialTheme.colorScheme.outline)
                                    ) {
                                        cols.forEach { cell ->
                                            Text(
                                                text = cell,
                                                fontSize = 12.sp,
                                                fontWeight = if (rowIdx == 0) FontWeight.Bold else FontWeight.Normal,
                                                modifier = Modifier.width(120.dp).padding(6.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        item.mediaType == MediaType.CODE -> {
                            val lines = remember(textContent) { textContent.orEmpty().lines() }
                            Column(modifier = Modifier.fillMaxSize().verticalScroll(vScroll).horizontalScroll(hScroll).padding(10.dp)) {
                                lines.forEachIndexed { idx, line ->
                                    Row {
                                        Text(
                                            text = "${idx + 1}".padStart(4, ' '),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(end = 10.dp)
                                        )
                                        Text(
                                            text = buildSyntaxAndSearchString(line, searchQuery, caseSensitive, wholeWord),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.5.sp
                                        )
                                    }
                                }
                            }
                        }

                        else -> {
                            PlainHighlightedText(textContent.orEmpty(), searchQuery, caseSensitive, wholeWord, vScroll)
                        }
                    }
                }
            }

            // Right-edge longer & thinner theme-colored vertical scrubber with square thumb + Up Arrow (Prev File) / Down Arrow (Next File)
            val scrollFraction by remember(isPdf, pdfPageCount, vScroll.maxValue) {
                derivedStateOf {
                    if (isPdf && pdfPageCount > 1) {
                        (pdfLazyState.firstVisibleItemIndex.toFloat() / (pdfPageCount - 1).coerceAtLeast(1)).coerceIn(0f, 1f)
                    } else if (!isPdf && vScroll.maxValue > 0) {
                        (vScroll.value.toFloat() / vScroll.maxValue.toFloat()).coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight(0.68f)
                    .width(20.dp)
                    .padding(vertical = 8.dp, horizontal = 2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                // Up Arrow = Previous file
                Surface(
                    shape = CircleShape,
                    color = if (hasPreviousFile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(18.dp)
                ) {
                    IconButton(onClick = onPreviousFile, enabled = hasPreviousFile, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Previous File",
                            tint = if (hasPreviousFile) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }

                // Long, slim theme-colored vertical scrubber track + square thumb
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 6.dp)
                        .pointerInput(isPdf, pdfPageCount, vScroll.maxValue) {
                            detectVerticalDragGestures { change, _ ->
                                change.consume()
                                val frac = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                                if (isPdf && pdfPageCount > 1) {
                                    val targetPage = (frac * (pdfPageCount - 1)).roundToInt().coerceIn(0, pdfPageCount - 1)
                                    scope.launch { pdfLazyState.scrollToItem(targetPage) }
                                } else if (!isPdf && vScroll.maxValue > 0) {
                                    val targetY = (frac * vScroll.maxValue).roundToInt()
                                    scope.launch { vScroll.scrollTo(targetY) }
                                }
                            }
                        },
                    contentAlignment = Alignment.TopCenter
                ) {
                    val trackH = constraints.maxHeight.toFloat()
                    val thumbSizePx = 28f
                    val thumbOffsetY = (scrollFraction * (trackH - thumbSizePx).coerceAtLeast(1f)).roundToInt()

                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
                    )
                    // Square thumb on slim theme-colored track
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(0, thumbOffsetY) }
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                // Down Arrow = Next file
                Surface(
                    shape = CircleShape,
                    color = if (hasNextFile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.size(18.dp)
                ) {
                    IconButton(onClick = onNextFile, enabled = hasNextFile, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowDownward,
                            contentDescription = "Next File",
                            tint = if (hasNextFile) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TextDocumentEditorOverlay(
    initialText: String,
    fileName: String,
    onCancel: () -> Unit,
    onCommit: (String, Boolean) -> Unit
) {
    var draft by remember { mutableStateOf(initialText) }
    var showSaveDialog by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Editing: $fileName", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        BasicTextField(
            value = draft,
            onValueChange = { draft = it },
            textStyle = TextStyle(
                color = MaterialTheme.colorScheme.onBackground,
                fontFamily = FontFamily.Monospace,
                fontSize = 13.sp,
                lineHeight = 20.sp
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp)
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
            Button(onClick = { showSaveDialog = true }) { Text("Save") }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Document Changes") },
            text = { Text("Replace original file or save as a new copy?") },
            confirmButton = {
                Button(onClick = { showSaveDialog = false; onCommit(draft, true) }) {
                    Text("Replace original")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
                    OutlinedButton(onClick = { showSaveDialog = false; onCommit(draft, false) }) {
                        Text("Save copy")
                    }
                }
            }
        )
    }
}

private fun renderTextToBitmap(text: String, maxHeightPx: Int): Bitmap {
    val width = 1080
    val pad = 40
    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = 32f
        typeface = Typeface.MONOSPACE
    }
    val safeText = text.take(18_000).ifBlank { "(Empty document)" }
    val layout = StaticLayout.Builder.obtain(safeText, 0, safeText.length, paint, width - pad * 2)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(4f, 1.15f)
        .build()
    val height = (layout.height + pad * 2).coerceIn(480, maxHeightPx)
    val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    canvas.drawColor(android.graphics.Color.WHITE)
    canvas.save()
    canvas.translate(pad.toFloat(), pad.toFloat())
    layout.draw(canvas)
    canvas.restore()
    return bmp
}

@Composable
private fun PlainHighlightedText(
    text: String,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean,
    vScroll: androidx.compose.foundation.ScrollState
) {
    Column(modifier = Modifier.fillMaxSize().verticalScroll(vScroll).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(
            text = buildSearchAnnotated(text, query, caseSensitive, wholeWord),
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 22.sp
        )
    }
}

@Composable
private fun NotebookCellCard(
    cell: NotebookCell,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(
                text = if (cell.cellType == "markdown") "Markdown" else "In [${cell.executionCount ?: " "}]",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildSearchAnnotated(cell.source, query, caseSensitive, wholeWord),
                fontFamily = if (cell.cellType == "code") FontFamily.Monospace else FontFamily.SansSerif,
                fontSize = 12.5.sp
            )
            if (cell.outputs.isNotEmpty()) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    text = cell.outputs.joinToString("\n"),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.5.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun buildSearchAnnotated(
    text: String,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean
): AnnotatedString = buildAnnotatedString {
    append(text)
    if (query.isBlank()) return@buildAnnotatedString
    val flags = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
    val escaped = Regex.escape(query)
    val regex = if (wholeWord) Regex("\\b$escaped\\b", flags) else Regex(escaped, flags)
    regex.findAll(text).forEach { m ->
        addStyle(
            style = SpanStyle(background = DoomColors.DocHighlightBlue, fontWeight = FontWeight.Bold),
            start = m.range.first,
            end = m.range.last + 1
        )
    }
}

private fun buildSyntaxAndSearchString(
    line: String,
    query: String,
    caseSensitive: Boolean,
    wholeWord: Boolean
): AnnotatedString = buildAnnotatedString {
    val tokens = DocumentParser.tokenizeCodeLine(line)
    tokens.forEach { tok ->
        val start = length
        append(tok.text)
        val color = when (tok.type) {
            CodeTokenType.KEYWORD -> Color(0xFF7C3AED)
            CodeTokenType.STRING -> Color(0xFF16A34A)
            CodeTokenType.COMMENT -> Color(0xFF64748B)
            CodeTokenType.NUMBER -> Color(0xFFEA580C)
            CodeTokenType.TYPE -> Color(0xFF0284C7)
            CodeTokenType.PLAIN -> Color.Unspecified
        }
        if (color != Color.Unspecified) {
            addStyle(SpanStyle(color = color), start, length)
        }
    }
    if (query.isNotBlank()) {
        val flags = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
        val escaped = Regex.escape(query)
        val regex = if (wholeWord) Regex("\\b$escaped\\b", flags) else Regex(escaped, flags)
        regex.findAll(line).forEach { m ->
            addStyle(SpanStyle(background = DoomColors.DocHighlightBlue), m.range.first, m.range.last + 1)
        }
    }
}

private fun countTextMatches(text: String, query: String, caseSensitive: Boolean, wholeWord: Boolean): Int {
    if (query.isBlank() || text.isBlank()) return 0
    val flags = if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE)
    val escaped = Regex.escape(query)
    val regex = if (wholeWord) Regex("\\b$escaped\\b", flags) else Regex(escaped, flags)
    return regex.findAll(text).count()
}

@Composable
fun ArchiveApkInfoContent(item: MediaRecord, onShare: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(item.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("${NaturalSort.formatBytes(item.sizeBytes)} · ${item.mimeType}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(16.dp))
            Button(onClick = onShare) {
                Icon(Icons.Rounded.Share, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open / Install via Android")
            }
        }
    }
}
