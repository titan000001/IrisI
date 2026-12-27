package dev.iris.camera

import android.graphics.Bitmap
import android.net.Uri
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GalleryBridgeTest {
    private class Reader : MediaGallery {
        var count = 0
        var onRead: suspend () -> Unit = {}
        override suspend fun latest(): MediaLibraryItem? {
            count++
            onRead()
            return null
        }
        override suspend fun load(item: MediaLibraryItem, maxEdgePx: Int): Bitmap? = error("Unexpected decode")
        override suspend fun delete(uri: Uri): Boolean = error("Unexpected delete")
    }

    @Test fun onlyNewPublicationsQueryMediaStoreAcrossAllModes() = runTest {
        val source = MutableStateFlow(CameraState())
        val reader = Reader()
        GalleryBridge(backgroundScope, source, reader) {}
        runCurrent()
        assertEquals(0, reader.count)
        source.value = source.value.copy(capture = CaptureStatus(lastSavedPath = "still"))
        runCurrent()
        source.value = source.value.copy(capture = CaptureStatus(lastSavedPath = "burst"))
        runCurrent()
        source.value = source.value.copy(video = VideoStatus(lastSavedPath = "movie"))
        runCurrent()
        source.value = source.value.copy(capture = CaptureStatus())
        runCurrent()
        source.value = source.value.copy(creative = CreativeStatus(lastSavedPath = "lapse"))
        runCurrent()
        source.value = source.value.copy(creative = CreativeStatus(lastSavedPath = "paint"))
        runCurrent()
        repeat(12) {
            source.value = source.value.copy(controls = ManualControls(iso = it + 100))
            runCurrent()
        }
        assertEquals(5, reader.count)
    }

    @Test fun fastBurstSchedulesOneTrailingReadWhileBusy() = runTest {
        val source = MutableStateFlow(CameraState())
        val pending = CompletableDeferred<Unit>()
        val reader = Reader().apply { onRead = { pending.await() } }
        val gallery = GalleryBridge(backgroundScope, source, reader) {}
        gallery.accept(CameraIntent.RefreshLatestMedia)
        runCurrent()
        repeat(20) {
            source.value = source.value.copy(capture = CaptureStatus(lastSavedPath = "burst-$it"))
            runCurrent()
        }
        assertEquals(1, reader.count)
        pending.complete(Unit)
        runCurrent()
        assertEquals(2, reader.count)
    }

    @Test fun deniedAccessCanRecoverOnRefresh() = runTest {
        val reader = Reader().apply { onRead = { throw SecurityException("Permission revoked") } }
        val gallery = GalleryBridge(backgroundScope, MutableStateFlow(CameraState()), reader) {}
        gallery.accept(CameraIntent.RefreshLatestMedia)
        runCurrent()
        assertNotNull(gallery.state.value.error)
        reader.onRead = {}
        gallery.accept(CameraIntent.RefreshLatestMedia)
        runCurrent()
        assertNull(gallery.state.value.error)
        assertEquals(2, reader.count)
    }
}
