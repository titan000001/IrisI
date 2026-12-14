package dev.iris.one

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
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
import dev.iris.camera.CameraSessionController
import dev.iris.viewfinder.Viewfinder

class MainActivity : ComponentActivity() {
    private lateinit var camera: CameraSessionController
    private var granted by mutableStateOf(false)
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        if (granted && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            camera.accept(CameraIntent.Start)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        camera = CameraSessionController(applicationContext)
        granted = hasCameraPermission()
        setContent {
            val state by camera.state.collectAsStateWithLifecycle()
            val visible = if (granted) state else state.copy(message = "Camera permission required")
            Viewfinder(visible, camera::accept)
        }
        if (!granted && savedInstanceState == null) permission.launch(Manifest.permission.CAMERA)
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        granted = hasCameraPermission()
        if (granted) camera.accept(CameraIntent.Start)
    }

    override fun onPause() {
        camera.accept(CameraIntent.Stop)
        super.onPause()
    }

    override fun onDestroy() {
        camera.close()
        super.onDestroy()
    }
}
