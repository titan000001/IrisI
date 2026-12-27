package dev.iris.viewfinder

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import dev.iris.camera.CameraIntent
import dev.iris.camera.MediaLibraryItem
import dev.iris.camera.MediaPreviewLoader
import java.util.Locale
import kotlinx.coroutines.CancellationException

internal fun reviewBadge(name: String, type: String, video: Boolean, depth: Int?) = when {
    video -> if (depth == 10) "10-BIT" else "VID"
    type.equals("image/x-adobe-dng", true) || name.endsWith(".dng", true) -> "DNG"
    else -> null
}

internal fun Long.fileSize(): String? = when {
    this <= 0 -> null
    this < 1_000 -> "$this B"
    this < 1_000_000 -> String.format(Locale.ROOT, "%.1f KB", this / 1e3)
    this < 1_000_000_000 -> String.format(Locale.ROOT, "%.1f MB", this / 1e6)
    else -> String.format(Locale.ROOT, "%.2f GB", this / 1e9)
}

private data class PreviewImage(val bitmap: Bitmap? = null, val loading: Boolean = true)

@Composable
private fun preview(item: MediaLibraryItem, loader: MediaPreviewLoader, edge: Int): PreviewImage =
    key(item, loader, edge) {
        produceState(PreviewImage()) {
            val bitmap = try {
                loader.load(item, edge)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                Log.w("CAM_VERIFY", "Gallery preview unavailable for ${item.displayName}", failure)
                null
            }
            value = PreviewImage(bitmap, loading = false)
        }.value
    }

@Composable
internal fun ReviewButton(item: MediaLibraryItem, loader: MediaPreviewLoader, error: String?, send: (CameraIntent) -> Unit) {
    // Bind the dialog and its deletion confirmation to the same URI. It closes on removal or replacement.
    var open by remember(item.uri) { mutableStateOf(false) }
    val edge = with(LocalDensity.current) { 72.dp.roundToPx() }
    val image = preview(item, loader, edge)
    val badge = reviewBadge(item.displayName, item.mimeType, item.isVideo, item.bitDepth)
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.size(56.dp).clip(shape).border(1.dp, Divider, shape)
        .semantics { contentDescription = "Quick review"; stateDescription = item.displayName }
        .clickable(role = Role.Button) {
            open = true
            send(CameraIntent.RefreshLatestMedia)
        }, contentAlignment = Alignment.Center) {
        val bitmap = image.bitmap
        if (bitmap != null) Image(remember(bitmap) { bitmap.asImageBitmap() }, null,
            Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else if (!image.loading) BasicText("View", Modifier.oriented(), style = ActionLabel)
        if (badge != null) BasicText(badge,
            Modifier.align(Alignment.BottomCenter).background(Color(0xCC000000), RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp),
            style = Mono.copy(fontSize = 9.sp, fontWeight = FontWeight.Bold, lineHeight = 12.sp))
    }
    if (open) QuickReviewSheet(item, loader, error, send) { open = false }
}

@Composable
private fun QuickReviewSheet(
    item: MediaLibraryItem, loader: MediaPreviewLoader, error: String?, send: (CameraIntent) -> Unit, dismiss: () -> Unit,
) {
    var confirm by remember(item.uri) { mutableStateOf(false) }
    CameraSheet("Quick Review", dismiss, fullScreen = true) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.Center) {
            // Keep the image and current zoom when a confirmation row appears or the sheet rotates.
            val edge = remember(item.uri) { maxOf(constraints.maxHeight, constraints.maxWidth) }
            val image = preview(item, loader, edge)
            val bitmap = image.bitmap
            if (bitmap != null) {
                ReviewImage(bitmap, item.displayName, !item.isVideo)
                LaunchedEffect(item, bitmap) {
                    Log.i("CAM_VERIFY", "QuickReviewSheet file=${item.displayName} mime=${item.mimeType} " +
                        "dimensions=${item.dimensions} bytes=${item.sizeBytes} summary=${item.summary} " +
                        "preview=${bitmap.width}x${bitmap.height}")
                }
            } else BasicText(if (image.loading) "Loading preview…" else "Preview unavailable",
                style = ActionLabel.copy(color = Secondary))
        }
        Column(Modifier.fillMaxWidth().weight(.35f, fill = false).verticalScroll(rememberScrollState())
            .padding(vertical = 12.dp, horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            BasicText(item.displayName, style = Mono.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp))
            val format = listOfNotNull(item.dimensions?.let { "${it.width}×${it.height}" },
                item.sizeBytes.fileSize(), item.mimeType.takeIf { it.isNotBlank() }).joinToString(" · ")
            if (format.isNotBlank()) BasicText(format, style = Mono.copy(color = Accent))
            item.summary?.let { BasicText(it, style = Mono.copy(color = Secondary)) }
            error?.let { BasicText(it, style = Mono.copy(color = Alert)) }
        }
        if (confirm) BasicText("Delete this file from the device?", style = ActionLabel)
        Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (confirm) {
                SheetAction("Cancel", color = Color.White) { confirm = false }
                SheetAction("Delete", color = Alert, description = "Confirm delete file") {
                    confirm = false
                    send(CameraIntent.DeleteMedia(item.uri))
                }
            } else {
                SheetAction(if (item.isVideo) "Play" else "Open in Gallery") { send(CameraIntent.OpenMedia(item.uri)) }
                SheetAction("Share", color = Color.White) { send(CameraIntent.ShareMedia(item.uri)) }
                SheetAction("Delete", color = Alert) { confirm = true }
            }
        }
    }
}

/** Keep the image point under the pinch centroid fixed. Clamp against the fitted image, excluding letterbox bars. */
internal data class ReviewTransform(val zoom: Float = 1f, val offset: Offset = Offset.Zero) {
    fun change(view: Size, photo: Size, centroid: Offset, pan: Offset, factor: Float): ReviewTransform {
        if (view.isEmpty() || photo.isEmpty() || !factor.isFinite()) return this
        val next = (zoom * factor).coerceIn(1f, 8f)
        if (next == 1f) return ReviewTransform()
        val scale = minOf(view.width / photo.width, view.height / photo.height) * next
        val limitX = ((photo.width * scale - view.width) / 2f).coerceAtLeast(0f)
        val limitY = ((photo.height * scale - view.height) / 2f).coerceAtLeast(0f)
        val pivot = centroid - Offset(view.width / 2f, view.height / 2f)
        val moved = pivot + (offset - pivot) * (next / zoom) + pan
        // Packed offsets distinguish -0f from 0f. Keep a locked axis exactly centered when dragging either way.
        fun clamp(distance: Float, limit: Float) = if (limit == 0f) 0f else distance.coerceIn(-limit, limit)
        return ReviewTransform(next, Offset(clamp(moved.x, limitX), clamp(moved.y, limitY)))
    }
}

@Composable
private fun ReviewImage(bitmap: Bitmap, description: String, zoomable: Boolean) {
    val photo = remember(bitmap) { Size(bitmap.width.toFloat(), bitmap.height.toFloat()) }
    var transform by remember(bitmap) { mutableStateOf(ReviewTransform()) }
    val gestures = if (!zoomable) Modifier else Modifier.pointerInput(bitmap) {
        var loggedPan = false
        detectTransformGestures { center, pan, zoom, _ ->
            val old = transform
            transform = old.change(size.toSize(), photo, center, pan, zoom)
            if (transform.zoom == 1f) loggedPan = false
            val moved = !loggedPan && pan != Offset.Zero && old.offset != transform.offset
            if (old.zoom == 1f && transform.zoom > 1f || moved) {
                Log.i("CAM_VERIFY", "QuickReviewSheet gesture zoom=${transform.zoom} pan=${transform.offset}")
                if (moved) loggedPan = true
            }
        }
    }.pointerInput(bitmap) {
        detectTapGestures(onDoubleTap = { tap ->
            transform = if (transform.zoom > 1f) ReviewTransform()
                else transform.change(size.toSize(), photo, tap, Offset.Zero, 2f)
            Log.i("CAM_VERIFY", "QuickReviewSheet double tap zoom=${transform.zoom}")
        })
    }
    Image(remember(bitmap) { bitmap.asImageBitmap() }, description, Modifier.fillMaxSize().then(gestures)
        .graphicsLayer {
            scaleX = transform.zoom
            scaleY = transform.zoom
            translationX = transform.offset.x
            translationY = transform.offset.y
        }, contentScale = ContentScale.Fit)
}
