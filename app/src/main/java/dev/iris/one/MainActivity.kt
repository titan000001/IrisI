package dev.iris.one

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraSessionController
import dev.iris.viewfinder.Viewfinder
import dev.iris.render.GpuRenderEngine

class MainActivity : ComponentActivity() {
    private lateinit var level: DeviceLevelSensor
    private lateinit var camera: CameraSessionController
    private var granted by mutableStateOf(false)
    private var pendingLut by mutableStateOf<android.net.Uri?>(null)
    private val lutPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingLut = uri
    }
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) camera.accept(CameraIntent.SetMode(CameraMode.VIDEO))
        else Toast.makeText(this, "Microphone permission is required for video with audio.", Toast.LENGTH_LONG).show()
    }
    private val legacyStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // The dialog can stop the camera. Never fire a delayed shutter on return.
        val message = if (allowed) "Ready to save. Tap the shutter again." else "Storage access is required to save in DCIM."
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (granted && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            camera.accept(CameraIntent.Start)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        camera = CameraSessionController(applicationContext, GpuRenderEngine(applicationContext))
        granted = hasCameraPermission()
        level = DeviceLevelSensor(this, camera::accept)
        setContent {
            val state by camera.state.collectAsStateWithLifecycle()
            androidx.compose.runtime.LaunchedEffect(state.gpuAvailable, pendingLut) {
                if (state.gpuAvailable) pendingLut?.let {
                    camera.accept(CameraIntent.ImportLut(it))
                    pendingLut = null
                }
            }
            val visible = if (granted) state else state.copy(message = "Camera permission required")
            Viewfinder(visible, ::dispatch)
        }
        if (!granted && savedInstanceState == null) permission.launch(Manifest.permission.CAMERA)
    }

    private fun dispatch(intent: CameraIntent) {
        if (intent == CameraIntent.PickLut) {
            lutPicker.launch(arrayOf("*/*"))
        } else if (intent == CameraIntent.SetMode(CameraMode.VIDEO) &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        } else if (Build.VERSION.SDK_INT == 28 &&
            (intent == CameraIntent.CaptureStill || intent == CameraIntent.StartBurst ||
                intent == CameraIntent.StartRecording || intent == CameraIntent.StartTimelapse ||
                intent == CameraIntent.StartLightPaint) &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else camera.accept(intent)
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        level.resume()
        granted = hasCameraPermission()
        if (granted) camera.accept(CameraIntent.Start)
    }

    override fun onPause() {
        level.pause()
        camera.accept(CameraIntent.Stop)
        super.onPause()
    }

    override fun onDestroy() {
        camera.close()
        super.onDestroy()
    }
}
