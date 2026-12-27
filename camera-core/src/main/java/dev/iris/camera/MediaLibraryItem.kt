package dev.iris.camera

import android.graphics.Bitmap
import android.net.Uri

/** Published media only. Timestamp uses Unix milliseconds, dimensions are encoded pixels. */
data class MediaLibraryItem(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val isVideo: Boolean,
    val timestamp: Long,
    val sizeBytes: Long,
    val dimensions: Dimensions?,
    val summary: String? = null,
    val bitDepth: Int? = null,
    val rotationDegrees: Int? = null,
)

/** The viewfinder asks for a bounded preview without touching storage or codecs. */
fun interface MediaPreviewLoader {
    suspend fun load(item: MediaLibraryItem, maxEdgePx: Int): Bitmap?
}

interface MediaGallery : MediaPreviewLoader {
    suspend fun latest(): MediaLibraryItem?
    suspend fun delete(uri: Uri): Boolean
}
