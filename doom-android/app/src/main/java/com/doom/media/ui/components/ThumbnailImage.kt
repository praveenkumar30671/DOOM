package com.doom.media.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.doom.media.data.storage.ThumbnailEngine
import com.doom.media.model.MediaRecord
import com.doom.media.model.MediaType
import com.doom.media.model.ThumbnailQuality

/**
 * Renders fast cached thumbnails WITHOUT displaying any video play icon overlay
 * on folder tiles, gallery tiles, or the active playback bar.
 */
@Composable
fun ThumbnailImage(
    item: MediaRecord,
    thumbnailEngine: ThumbnailEngine,
    quality: ThumbnailQuality,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val initialMem = thumbnailEngine.getFromMemory(item, quality)
    val bitmap by produceState<Bitmap?>(
        initialValue = initialMem,
        key1 = item.id,
        key2 = quality,
        key3 = item.dateModified
    ) {
        if (value == null) {
            value = thumbnailEngine.loadThumbnail(item, quality)
        }
    }

    Box(
        modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = item.name,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale
            )
        } else {
            Icon(
                imageVector = iconForMediaType(item.mediaType),
                contentDescription = item.name,
                tint = tintForMediaType(item.mediaType),
                modifier = Modifier.size(28.dp)
            )
        }
    }
}

fun iconForMediaType(type: MediaType?): ImageVector = when (type) {
    MediaType.IMAGE -> Icons.Rounded.Image
    MediaType.VIDEO -> Icons.Rounded.VideoFile
    MediaType.AUDIO -> Icons.Rounded.AudioFile
    MediaType.DOCUMENT -> Icons.Rounded.Description
    MediaType.CODE -> Icons.Rounded.Code
    MediaType.APK -> Icons.Rounded.Android
    MediaType.ARCHIVE -> Icons.Rounded.Archive
    null -> Icons.Rounded.Description
}

fun tintForMediaType(type: MediaType?): Color = when (type) {
    MediaType.IMAGE -> Color(0xFF0284C7)
    MediaType.VIDEO -> Color(0xFF7C3AED)
    MediaType.AUDIO -> Color(0xFF16A34A)
    MediaType.DOCUMENT -> Color(0xFFDC2626)
    MediaType.CODE -> Color(0xFF0F766E)
    MediaType.APK -> Color(0xFF65A30D)
    MediaType.ARCHIVE -> Color(0xFFD97706)
    null -> Color(0xFF64748B)
}
