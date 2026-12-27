package dev.iris.camera

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal data class GalleryState(val item: MediaLibraryItem? = null, val error: String? = null)

/** Serialize deletes with refreshes. Query after publication, never on every preview frame. */
internal class GalleryBridge(
    scope: CoroutineScope,
    source: StateFlow<CameraState>,
    private val repository: MediaGallery,
    private val log: (String) -> Unit,
) {
    val state = MutableStateFlow(GalleryState())
    private val work = Channel<CameraIntent.Gallery>(Channel.UNLIMITED)
    private val refreshQueued = AtomicBoolean()

    init {
        scope.launch {
            var last = Triple<String?, String?, String?>(null, null, null)
            source.map { Triple(it.capture.lastSavedPath, it.video.lastSavedPath, it.creative.lastSavedPath) }
                .distinctUntilChanged().collect { paths ->
                    // Clearing an old capture on a mode switch is not a new publication.
                    if (paths.first != null && paths.first != last.first ||
                        paths.second != null && paths.second != last.second ||
                        paths.third != null && paths.third != last.third) accept(CameraIntent.RefreshLatestMedia)
                    last = paths
                }
        }
        scope.launch {
            for (intent in work) {
                if (intent == CameraIntent.RefreshLatestMedia) refreshQueued.set(false)
                try {
                    if (intent is CameraIntent.DeleteMedia) {
                        val item = state.value.item
                        if (item == null || item.uri != intent.uri) {
                            state.value = state.value.copy(error = "Selection changed. Review the latest capture.")
                            continue
                        }
                        if (!repository.delete(item.uri)) {
                            state.value = state.value.copy(error = "Capture kept.")
                            continue
                        }
                        log("Gallery deleted file=" + item.displayName)
                        state.value = GalleryState()
                    }
                    val latest = repository.latest()
                    state.value = GalleryState(latest)
                    log("Gallery latest=" + latest)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (failure: Exception) {
                    log("Gallery request failed $failure")
                    state.value = state.value.copy(error = if (intent is CameraIntent.DeleteMedia)
                        "Cannot remove this capture. Check gallery access." else "Cannot read the latest capture.")
                }
            }
        }
    }

    fun accept(intent: CameraIntent.Gallery) {
        // Share and Open are Activity actions. The controller only owns storage operations.
        // A burst may publish more frames while MediaStore is still reading metadata. Keep
        // one trailing query for the latest result, without dropping or merging user deletes.
        if (intent is CameraIntent.DeleteMedia ||
            intent == CameraIntent.RefreshLatestMedia && refreshQueued.compareAndSet(false, true)) work.trySend(intent)
    }
}
