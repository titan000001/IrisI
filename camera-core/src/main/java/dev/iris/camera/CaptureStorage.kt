package dev.iris.camera

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** Publish only after the completed file is durable. The pending MediaStore row is the temp file. */
internal class CaptureStorage(private val context: Context) {
    data class Output(val path: String, val bytes: Long, val dimensions: Dimensions)

    fun publish(raw: Boolean, write: (FileOutputStream) -> Dimensions): Output {
        val name = "IRIS_${System.currentTimeMillis()}_${UUID.randomUUID()}." + if (raw) "dng" else "jpg"
        val mime = if (raw) "image/x-adobe-dng" else "image/jpeg"
        if (Build.VERSION.SDK_INT < 29) return publishLegacy(name, mime, write)
        val dir = "${Environment.DIRECTORY_DCIM}/Iris1"
        val resolver = context.contentResolver
        val entry = ContentValues().apply {
            put(MediaColumns.DISPLAY_NAME, "pending_$name")
            put(MediaColumns.MIME_TYPE, mime)
            put(MediaColumns.RELATIVE_PATH, dir)
            put(MediaColumns.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, entry))
        try {
            val fd = checkNotNull(resolver.openFileDescriptor(uri, "rw"))
            val output = writeSynced(fd, "$dir/$name", write)
            val publish = ContentValues().apply {
                put(MediaColumns.DISPLAY_NAME, name)
                put(MediaColumns.IS_PENDING, 0)
            }
            check(resolver.update(uri, publish, null, null) == 1) { "Cannot publish $name" }
            return output
        } catch (failure: Throwable) {
            runCatching { resolver.delete(uri, null, null) }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }

    private fun writeSynced(fd: ParcelFileDescriptor, path: String, write: (FileOutputStream) -> Dimensions) =
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { stream ->
            val dimensions = write(stream)
            stream.flush()
            stream.fd.sync()
            val count = stream.channel.size()
            check(count > 0) { "Empty capture" }
            Output(path, count, dimensions)
        }

    @Suppress("DEPRECATION")
    private fun publishLegacy(name: String, mime: String, write: (FileOutputStream) -> Dimensions): Output {
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Iris1")
        check(dir.isDirectory || dir.mkdirs()) { "DCIM/Iris1 unavailable" }
        val destination = File(dir, name)
        val temp = File.createTempFile(".iris", ".part", dir)
        try {
            val fd = ParcelFileDescriptor.open(temp, ParcelFileDescriptor.MODE_READ_WRITE)
            val output = writeSynced(fd, destination.path, write)
            check(temp.renameTo(destination)) { "Cannot finalize $name" }
            runCatching { MediaScannerConnection.scanFile(context, arrayOf(destination.path), arrayOf(mime), null) }
                .onFailure { Log.w(VERIFY, "Media scan failed for $name", it) }
            return output
        } finally {
            if (temp.exists()) temp.delete()
        }
    }
}
