package dev.iris.camera

import android.content.Context
import android.hardware.camera2.CameraManager
import android.util.Log
import android.view.Surface
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex

internal const val VERIFY = "CAM_VERIFY"

class CameraSessionController(context: Context) : AutoCloseable {
    private val manager = context.getSystemService(CameraManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val engine = SessionEngine<Surface>(
        scope, deviceLock, CameraDiscovery(manager)::discover,
        CameraPreview(manager, context.mainExecutor)::stream,
    ) { text ->
        // Logcat truncates long entries, especially the complete stream size lists.
        text.chunked(2500).forEachIndexed { index, part -> Log.i(VERIFY, "[$index] $part") }
    }
    val state: StateFlow<CameraState> = engine.state

    fun accept(intent: CameraIntent) {
        when (intent) {
            CameraIntent.Start -> engine.start()
            CameraIntent.Stop -> engine.stop()
            is CameraIntent.SwitchLens -> engine.select(intent.lensKey)
            is CameraIntent.AttachPreview -> engine.attach(intent.surface, intent.size, intent.token)
            is CameraIntent.DetachPreview -> engine.detach(intent.token)
        }
    }

    override fun close() {
        scope.cancel()
    }

    private companion object {
        // An Activity can be recreated before its predecessor receives onClosed.
        val deviceLock = Mutex()
    }
}
