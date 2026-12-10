package com.doom.media.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.doom.media.model.MediaRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

private enum class CropPreset(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    THREE_FOUR("3:4", 3f / 4f)
}

@Composable
fun ImageViewerContent(
    item: MediaRecord,
    rotationDeg: Float,
    isEditing: Boolean,
    onToggleChrome: () -> Unit,
    onFinishEdit: () -> Unit,
    onSaveEditedBitmap: (Bitmap, Boolean) -> Unit
) {
    val context = LocalContext.current
    var scale by remember(item.id) { mutableFloatStateOf(1f) }
    var offset by remember(item.id) { mutableStateOf(Offset.Zero) }

    val fullBitmap by produceState<Bitmap?>(initialValue = null, key1 = item.id, key2 = item.contentUri, key3 = item.dateModified) {
        value = decodeFullResolutionImage(context, item.contentUri, item.filePath)
    }

    if (isEditing && fullBitmap != null) {
        ImageEditorOverlay(
            source = fullBitmap!!,
            initialRotationDeg = rotationDeg,
            onCancel = onFinishEdit,
            onCommit = onSaveEditedBitmap
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(item.id) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                    onTap = { onToggleChrome() }
                )
            }
            .pointerInput(item.id, scale > 1.05f) {
                if (scale > 1.05f) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(1f, 5f)
                        scale = nextScale
                        offset = if (nextScale <= 1.02f) Offset.Zero else offset + pan
                    }
                }
            }
    ) {
        val bmp = fullBitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                        rotationZ = rotationDeg
                    }
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.align(Alignment.Center), color = Color.White)
        }
    }
}

@Composable
private fun ImageEditorOverlay(
    source: Bitmap,
    initialRotationDeg: Float,
    onCancel: () -> Unit,
    onCommit: (Bitmap, Boolean) -> Unit
) {
    var editRotation by remember { mutableFloatStateOf(initialRotationDeg) }
    var brightness by remember { mutableFloatStateOf(0f) }   // -80..80
    var contrast by remember { mutableFloatStateOf(1f) }     // 0.5..1.8
    var saturation by remember { mutableFloatStateOf(1f) }   // 0..2.0
    var cropPreset by remember { mutableStateOf(CropPreset.ORIGINAL) }
    var showSaveChoice by remember { mutableStateOf(false) }

    val previewBmp = remember(source, editRotation, brightness, contrast, saturation, cropPreset) {
        renderEditedBitmap(source, editRotation, brightness, contrast, saturation, cropPreset)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top title bar
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Edit Image", color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { editRotation = (editRotation + 90f) % 360f }) {
                    Text("Rotate 90°", color = Color(0xFF38BDF8))
                }
            }

            // Live Edited Preview
            Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                Image(
                    bitmap = previewBmp.asImageBitmap(),
                    contentDescription = "Edited Preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Crop Presets + Brightness/Contrast/Saturation Sliders
            Surface(
                color = Color(0xCC0F172A),
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState())
                    ) {
                        CropPreset.entries.forEach { preset ->
                            FilterChip(
                                selected = cropPreset == preset,
                                onClick = { cropPreset = preset },
                                label = { Text(preset.label, fontSize = 11.sp) }
                            )
                        }
                    }
                    EditSliderRow("Brightness", brightness, -80f..80f) { brightness = it }
                    EditSliderRow("Contrast", contrast, 0.5f..1.8f) { contrast = it }
                    EditSliderRow("Saturation", saturation, 0f..2f) { saturation = it }

                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        OutlinedButton(onClick = onCancel) {
                            Text("Cancel", color = Color.White)
                        }
                        Button(onClick = { showSaveChoice = true }) {
                            Text("Save")
                        }
                    }
                }
            }
        }
    }

    if (showSaveChoice) {
        AlertDialog(
            onDismissRequest = { showSaveChoice = false },
            title = { Text("Save Edited Image") },
            text = { Text("Replace the original file or save a new copy alongside it?") },
            confirmButton = {
                Button(onClick = { showSaveChoice = false; onCommit(previewBmp, true) }) {
                    Text("Replace original")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { showSaveChoice = false }) { Text("Cancel") }
                    OutlinedButton(onClick = { showSaveChoice = false; onCommit(previewBmp, false) }) {
                        Text("Save copy")
                    }
                }
            }
        )
    }
}

@Composable
private fun EditSliderRow(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onChange: (Float) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color.White, style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(0.28f))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(0.72f).height(26.dp)
        )
    }
}

private fun renderEditedBitmap(
    source: Bitmap,
    rotationDeg: Float,
    brightness: Float,
    contrast: Float,
    saturation: Float,
    cropPreset: CropPreset
): Bitmap {
    // 1) Rotation
    val matrix = Matrix()
    if (rotationDeg != 0f) matrix.postRotate(rotationDeg)
    val rotated = if (rotationDeg != 0f) {
        Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    } else {
        source
    }

    // 2) Aspect crop
    val targetRatio = cropPreset.ratio
    val cropped = if (targetRatio != null && rotated.width > 0 && rotated.height > 0) {
        val currentRatio = rotated.width.toFloat() / rotated.height.toFloat()
        val cropW: Int
        val cropH: Int
        if (currentRatio > targetRatio) {
            cropH = rotated.height
            cropW = (cropH * targetRatio).roundToInt().coerceIn(1, rotated.width)
        } else {
            cropW = rotated.width
            cropH = (cropW / targetRatio).roundToInt().coerceIn(1, rotated.height)
        }
        val x = ((rotated.width - cropW) / 2).coerceAtLeast(0)
        val y = ((rotated.height - cropH) / 2).coerceAtLeast(0)
        Bitmap.createBitmap(rotated, x, y, min(cropW, rotated.width - x), min(cropH, rotated.height - y))
    } else {
        rotated
    }

    // 3) Color Adjustments
    val out = Bitmap.createBitmap(cropped.width, cropped.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
    val translate = (1f - contrast) * 128f + brightness
    val bcMatrix = ColorMatrix(
        floatArrayOf(
            contrast, 0f, 0f, 0f, translate,
            0f, contrast, 0f, 0f, translate,
            0f, 0f, contrast, 0f, translate,
            0f, 0f, 0f, 1f, 0f
        )
    )
    satMatrix.postConcat(bcMatrix)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(satMatrix)
    }
    canvas.drawBitmap(cropped, 0f, 0f, paint)
    return out
}

private suspend fun decodeFullResolutionImage(
    context: Context,
    uriStr: String,
    filePath: String?
): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val uri = Uri.parse(uriStr)
        if (!filePath.isNullOrBlank() && File(filePath).exists()) {
            BitmapFactory.decodeFile(filePath, opts)
        } else {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
        }
        val maxDim = 2048
        var sample = 1
        while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) {
            sample *= 2
        }
        val decOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        if (!filePath.isNullOrBlank() && File(filePath).exists()) {
            BitmapFactory.decodeFile(filePath, decOpts)
        } else {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decOpts) }
        }
    }.getOrNull()
}
