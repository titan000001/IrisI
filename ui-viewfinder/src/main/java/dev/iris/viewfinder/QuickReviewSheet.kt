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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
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
internal fun ReviewButton(item: MediaLibraryItem, loader: MediaPreviewLoader, open: () -> Unit) {
    val edge = with(LocalDensity.current) { 72.dp.roundToPx() }
    val image = preview(item, loader, edge)
    val badge = reviewBadge(item.displayName, item.mimeType, item.isVideo, item.bitDepth)
    Box(
        modifier = Modifier
            .size(48.dp)
            .irisSurface(
                fill = Surface2,
                borderColor = BorderStrong,
                cornerRadius = RadiusControl,
            )
            .clip(ControlShape)
            .semantics(mergeDescendants = true) { contentDescription = "Quick review"; stateDescription = item.displayName }
            .clickable(role = Role.Button, onClick = open),
        contentAlignment = Alignment.Center,
    ) {
        val bitmap = image.bitmap
        if (bitmap != null) {
            Image(remember(bitmap) { bitmap.asImageBitmap() }, null, Modifier.fillMaxSize().orientedIcon(), contentScale = ContentScale.Crop)
        } else if (!image.loading) {
            Text("VIEW", style = MaterialTheme.typography.labelSmall.copy(color = TextPrimary))
        }
        if (badge != null) {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.2f))) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 3.dp)
                    .background(Surface1.copy(alpha = 0.85f), CapsuleShape).padding(horizontal = 4.dp, vertical = 1.dp)) {
                    Text(badge, style = MicroBadge.copy(fontSize = 8.sp), maxLines = 1, softWrap = false,
                        color = if (badge == "10-BIT") AccentManual else TextPrimary)
                }
            }
        }
        Box(Modifier.matchParentSize().border(1.dp, BorderStrong, ControlShape))
    }
}

@Composable
internal fun QuickReviewSheet(
    item: MediaLibraryItem, loader: MediaPreviewLoader, error: String?, send: (CameraIntent) -> Unit, dismiss: () -> Unit,
) {
    var confirm by remember(item.uri) { mutableStateOf(false) }
    IrisUtilityPage("Quick Review", dismiss) {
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
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary),
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().background(Surface1).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ReviewFileName(item.displayName)
            val metadata = listOfNotNull(
                item.dimensions?.let { "${it.width}×${it.height}" },
                item.sizeBytes.fileSize(),
                item.summary?.takeIf { it.isNotBlank() } ?: item.mimeType.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (metadata.isNotEmpty()) Text(metadata, Modifier.horizontalScroll(rememberScrollState()),
                style = TelemetryMono, color = TextSecondary, maxLines = 1)
            error?.let { Text(it, style = TelemetryMono, color = AccentRecord, maxLines = 2, overflow = TextOverflow.Ellipsis) }
            if (confirm) Text("Delete this file from the device?", style = BodyRow, color = TextPrimary)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val action = Modifier.weight(1f).heightIn(min = 48.dp)
                if (confirm) {
                    IrisActionButton("Cancel", primary = false, modifier = action) { confirm = false }
                    IrisActionButton("DELETE", IrisIcons.Delete, destructive = true, modifier = action,
                        description = "Confirm delete file") {
                        confirm = false
                        send(CameraIntent.DeleteMedia(item.uri))
                    }
                } else {
                    IrisActionButton(
                        label = if (item.isVideo) "PLAY" else "OPEN",
                        icon = if (item.isVideo) IrisIcons.Play else IrisIcons.OpenExternal,
                        description = if (item.isVideo) "Play" else "Open in Gallery",
                        modifier = action, compact = true,
                    ) { send(CameraIntent.OpenMedia(item.uri)) }
                    IrisActionButton("SHARE", IrisIcons.Share, primary = false, modifier = action, compact = true,
                        description = "Share") { send(CameraIntent.ShareMedia(item.uri)) }
                    IrisActionButton("DELETE", IrisIcons.Delete, destructive = true, modifier = action, compact = true,
                        description = "Delete") { confirm = true }
                }
            }
        }
    }
}

// Compose in this project only supports end ellipsis. Measure the middle cut so the
// extension remains visible, and keep the full filename available to TalkBack.
@Composable
private fun ReviewFileName(name: String) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = constraints.maxWidth
        val label = remember(name, width, measurer) {
            fun fits(text: String) = measurer.measure(text, BodyRow, maxLines = 1, softWrap = false).size.width <= width
            if (fits(name)) name else {
                var low = 0
                var high = name.codePointCount(0, name.length) - 1
                var best = "…"
                while (low <= high) {
                    val count = (low + high) / 2
                    val start = name.offsetByCodePoints(0, count / 2)
                    val end = name.offsetByCodePoints(name.length, -(count - count / 2))
                    val candidate = name.take(start) + "…" + name.substring(end)
                    if (fits(candidate)) {
                        best = candidate
                        low = count + 1
                    } else high = count - 1
                }
                best
            }
        }
        Text(label, Modifier.clearAndSetSemantics { contentDescription = name }, style = BodyRow,
            color = TextPrimary, maxLines = 1, softWrap = false)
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
