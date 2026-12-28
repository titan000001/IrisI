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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import dev.iris.camera.CameraIntent
import dev.iris.camera.MediaLibraryItem
import dev.iris.camera.MediaPreviewLoader
import kotlinx.coroutines.CancellationException
import java.util.Locale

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
    var open by remember(item.uri) { mutableStateOf(false) }
    val edge = with(LocalDensity.current) { 72.dp.roundToPx() }
    val image = preview(item, loader, edge)
    val badge = reviewBadge(item.displayName, item.mimeType, item.isVideo, item.bitDepth)
    Box(
        modifier = Modifier
            .size(50.dp)
            .embossedSurface(
                fill = IrisPalette.Raised,
                borderColor = IrisPalette.BorderStrong,
                cornerRadius = 16.dp,
            )
            .clip(HudSquircle)
            .semantics { contentDescription = "Quick review"; stateDescription = item.displayName }
            .clickable(role = Role.Button) {
                open = true
                send(CameraIntent.RefreshLatestMedia)
            },
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image.bitmap
        if (bitmap != null) {
            Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize().orientedIcon(), contentScale = ContentScale.Crop)
        } else if (!image.loading) {
            Text("VIEW", Modifier.orientedIcon(), style = MaterialTheme.typography.labelSmall.copy(color = Bench.Bone))
        }
        if (badge != null) {
            Text(
                badge,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color(0xD8000000))
                    .padding(vertical = 1.dp),
                style = MaterialTheme.typography.labelSmall.copy(
                    color = Bench.Brass,
                    fontSize = 7.5.sp,
                    lineHeight = 10.sp,
                    textAlign = TextAlign.Center,
                ),
            )
        }
        Box(Modifier.matchParentSize().border(1.dp, IrisPalette.BorderStrong, HudSquircle))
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
            } else {
                Text(
                    if (image.loading) "LOADING PREVIEW…" else "PREVIEW UNAVAILABLE",
                    style = MaterialTheme.typography.labelSmall.copy(color = Bench.InkMuted),
                )
            }
        }
        Hairline(modifier = Modifier.padding(top = 8.dp))
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 10.dp, horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(item.displayName, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold, color = Bench.Bone))
            val format = listOfNotNull(item.dimensions?.let { "${it.width}×${it.height}" },
                item.sizeBytes.fileSize(), item.mimeType.takeIf { it.isNotBlank() }).joinToString(" · ")
            if (format.isNotBlank()) Text(format, style = MaterialTheme.typography.bodySmall.copy(color = Bench.Brass))
            item.summary?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(color = Bench.InkMuted)) }
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall.copy(color = Bench.Vermilion)) }
        }
        if (confirm) {
            Text("Delete this file from the device?", Modifier.padding(bottom = 8.dp),
                style = MaterialTheme.typography.bodyMedium.copy(color = Bench.Bone))
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (confirm) {
                IrisActionButton("Cancel", primary = false) { confirm = false }
                IrisActionButton("Delete", IrisIcons.Delete, destructive = true, description = "Confirm delete file") {
                    confirm = false
                    send(CameraIntent.DeleteMedia(item.uri))
                }
            } else {
                IrisActionButton(
                    label = if (item.isVideo) "Play" else "Open",
                    icon = if (item.isVideo) IrisIcons.Play else IrisIcons.OpenExternal,
                    primary = true,
                    description = if (item.isVideo) "Play" else "Open in Gallery",
                ) { send(CameraIntent.OpenMedia(item.uri)) }
                IrisActionButton("Share", IrisIcons.Share, primary = false) { send(CameraIntent.ShareMedia(item.uri)) }
                IrisActionButton("Delete", IrisIcons.Delete, destructive = true) { confirm = true }
            }
        }
    }
}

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
    Image(
        remember(bitmap) { bitmap.asImageBitmap() },
        description,
        Modifier.fillMaxSize().then(gestures).graphicsLayer {
            scaleX = transform.zoom
            scaleY = transform.zoom
            translationX = transform.offset.x
            translationY = transform.offset.y
        },
        contentScale = ContentScale.Fit,
    )
}
