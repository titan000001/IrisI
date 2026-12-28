package dev.iris.one

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import android.view.OrientationEventListener
import dev.iris.camera.CaptureMode
import dev.iris.camera.RecordingPhase
import dev.iris.camera.TimedStill
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.currentStateAsState
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPhase
import dev.iris.camera.CameraSessionController
import dev.iris.camera.MediaGalleryRepository
import dev.iris.render.GpuRenderEngine
import dev.iris.viewfinder.CameraAccessRequired
import dev.iris.viewfinder.Viewfinder
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private lateinit var level: DeviceLevelSensor
    private lateinit var camera: CameraSessionController
    private lateinit var gallery: MediaGalleryRepository
    private lateinit var orientation: OrientationEventListener
    private var lastQuadrant: Int? = null
    private var pendingQuadrant: Int? = null
    private val commitRotation = Runnable {
        val next = pendingQuadrant ?: return@Runnable
        pendingQuadrant = null
        val pitch = camera.state.value.deviceLevel?.pitchDegrees
        // A nearly horizontal device has no reliable up direction in the display plane.
        if (pitch != null && abs(pitch) > 70f) return@Runnable
        lastQuadrant = next
        updateUiRotation()
    }
    private var uiRotation by mutableStateOf(0)
    private var batteryPercent by mutableStateOf<Int?>(null)
    private val battery = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            batteryPercent = if (scale > 0 && level in 0..scale) (100f * level / scale).roundToInt() else null
        }
    }
    private var granted by mutableStateOf(false)
    private var cameraRequestDenied by mutableStateOf(false)
    private var countdownSec by mutableStateOf<Int?>(null)
    private var timedStill by mutableStateOf<TimedStill?>(null, androidx.compose.runtime.referentialEqualityPolicy())

    private fun cancelTimer() {
        countdownSec = null
        timedStill = null
    }

    private var pendingLut by mutableStateOf<Uri?>(null)
    private var pendingLuts by mutableStateOf<List<Uri>>(emptyList())
    private val lutPicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        pendingLut = uri
    }
    private val lutsPicker = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        pendingLuts = uris
    }
    private var requestedVideo: CameraIntent? = null
    private var pendingVideo by mutableStateOf<CameraIntent?>(null)
    private val microphone = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) pendingVideo = requestedVideo
        else notifyUser("Microphone permission is required for video with audio.")
        requestedVideo = null
    }
    private var deleteConsent: CompletableDeferred<Boolean>? = null
    private val deleteRequest = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        deleteConsent?.complete(it.resultCode == RESULT_OK)
    }
    private val legacyStorage = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        // The dialog can stop the camera. Never fire a delayed shutter on return.
        val message = if (allowed) "Ready to save. Tap the shutter again." else "Storage access is required to save in DCIM."
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        cameraRequestDenied = !it
        if (granted && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            camera.accept(CameraIntent.Start)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        gallery = MediaGalleryRepository(applicationContext, ::confirmDelete)
        camera = CameraSessionController(applicationContext, GpuRenderEngine(applicationContext), gallery)
        granted = hasCameraPermission()
        cameraRequestDenied = savedInstanceState?.getBoolean("cameraRequestDenied") == true
        level = DeviceLevelSensor(this, camera::accept)
        orientation = object : OrientationEventListener(this) {
            override fun onOrientationChanged(orientation: Int) {
                // A batch of late samples can cover several quadrants in one UI frame.
                // Only commit a stable direction outside the dead band around a diagonal.
                val old = lastQuadrant
                val next = when {
                    orientation == ORIENTATION_UNKNOWN -> null
                    old != null && abs((orientation - old + 540) % 360 - 180) < 55 -> null
                    else -> (orientation + 45) / 90 * 90 % 360
                }
                if (next == pendingQuadrant) return
                window.decorView.removeCallbacks(commitRotation)
                pendingQuadrant = next
                if (next != null) window.decorView.postDelayed(commitRotation, 180)
            }
        }
        setContent {
            val state by camera.state.collectAsStateWithLifecycle()
            LaunchedEffect(state.preferences.keepAwake) {
                val flag = WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                if (state.preferences.keepAwake) window.addFlags(flag) else window.clearFlags(flag)
            }
            val activityState by lifecycle.currentStateAsState()
            LaunchedEffect(state.gpuAvailable, pendingLut, pendingLuts) {
                if (state.gpuAvailable) {
                    pendingLut?.let {
                        camera.accept(CameraIntent.ImportLut(it))
                        pendingLut = null
                    }
                    if (pendingLuts.isNotEmpty()) {
                        camera.accept(CameraIntent.ImportLuts(pendingLuts))
                        pendingLuts = emptyList()
                    }
                }
            }
            // A permission dialog may stop the camera. Wait for both the session and library
            // before applying the original command, and never replay a shutter command.
            LaunchedEffect(pendingVideo, activityState, state.phase, state.presetBusy, state.presets) {
                val command = pendingVideo ?: return@LaunchedEffect
                if (activityState != Lifecycle.State.RESUMED || state.phase != CameraPhase.STREAMING) return@LaunchedEffect
                if (command is CameraIntent.ApplyPreset &&
                    (state.presetBusy || state.presets.none { it.id == command.id })) return@LaunchedEffect
                pendingVideo = null
                camera.accept(command)
            }
            val timer = timedStill
            BackHandler(enabled = timer != null) { cancelTimer() }
            val timerReady = timer?.validFor(state) == true && activityState == Lifecycle.State.RESUMED
            LaunchedEffect(timer, countdownSec, timerReady) {
                val left = countdownSec ?: return@LaunchedEffect
                if (!timerReady) {
                    cancelTimer()
                    return@LaunchedEffect
                }
                kotlinx.coroutines.delay(1_000L)
                if (timedStill !== timer) return@LaunchedEffect
                if (left > 1) countdownSec = left - 1 else {
                    cancelTimer()
                    if (lifecycle.currentState == Lifecycle.State.RESUMED && timer.validFor(camera.state.value)) {
                        camera.accept(timer.command)
                    }
                }
            }
            if (granted) {
                val visible = state.copy(uiRotationDegrees = uiRotation, batteryPercent = batteryPercent,
                    countdownSec = countdownSec)
                Viewfinder(visible, ::dispatch, mediaLoader = gallery)
            } else {
                val settingsOnly = cameraRequestDenied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)
                CameraAccessRequired(settingsOnly) {
                    if (settingsOnly) {
                        try {
                            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
                        } catch (_: ActivityNotFoundException) {
                            notifyUser("Allow camera access in Android settings under Apps → IrisI → Permissions.")
                        }
                    } else permission.launch(Manifest.permission.CAMERA)
                }
            }
        }
        if (!granted && savedInstanceState == null) permission.launch(Manifest.permission.CAMERA)
    }

    @Suppress("DEPRECATION")
    private fun updateUiRotation() {
        val degrees = lastQuadrant ?: return
        // A 90-degree sensor reading puts the device's left edge at the top. Compensate
        // for any rotation already applied by the window, including on landscape tablets.
        val displayDegrees = windowManager.defaultDisplay.rotation * 90
        val target = (720 - degrees - displayDegrees) % 360
        if (target != uiRotation) {
            uiRotation = target
            Log.i("CAM_VERIFY", "Orientation sensor=$degrees display=$displayDegrees uiRotationDegrees=$target")
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateUiRotation()
    }

    private suspend fun confirmDelete(sender: IntentSender): Boolean = withContext(Dispatchers.Main.immediate) {
        if (deleteConsent != null || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@withContext false
        val answer = CompletableDeferred<Boolean>()
        deleteConsent = answer
        try {
            deleteRequest.launch(IntentSenderRequest.Builder(sender).build())
            answer.await()
        } finally {
            deleteConsent = null
        }
    }

    private fun notifyUser(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    private fun openMedia(uri: Uri, share: Boolean) {
        val state = camera.state.value
        if (state.busy) return
        val item = state.latestMedia?.takeIf { it.uri == uri }
        val intent = item?.let { gallery.externalIntent(it, share) }
        if (intent == null) {
            camera.accept(CameraIntent.RefreshLatestMedia)
            notifyUser("Selection changed. Review the latest capture.")
            return
        }
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            notifyUser("No installed app can open this file.")
        } catch (_: SecurityException) {
            camera.accept(CameraIntent.RefreshLatestMedia)
            notifyUser("Cannot access this capture. Check gallery access.")
        }
    }

    private fun triggerShutterCommand(state: dev.iris.camera.CameraState): CameraIntent = when {
        state.mode == CameraMode.VIDEO && state.video.phase == RecordingPhase.RECORDING -> CameraIntent.StopRecording
        state.mode == CameraMode.VIDEO -> CameraIntent.StartRecording
        state.capture.bursting -> CameraIntent.StopBurst
        state.capture.mode == CaptureMode.RAW_BURST -> CameraIntent.StartBurst
        else -> CameraIntent.CaptureStill
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleCameraKey(event) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleCameraKey(event) || super.onKeyUp(keyCode, event)

    private fun handleCameraKey(event: KeyEvent): Boolean {
        if (!::camera.isInitialized || !granted || !hasWindowFocus()) return false
        val state = camera.state.value
        val code = event.keyCode
        val isHardwareShutter = code == KeyEvent.KEYCODE_CAMERA ||
            code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE || code == KeyEvent.KEYCODE_HEADSETHOOK
        val isFocusKey = code == KeyEvent.KEYCODE_FOCUS
        val isVolumeKey = code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!isVolumeKey && !isHardwareShutter && !isFocusKey) return false

        if (state.mode == CameraMode.LIGHT_PAINT || state.mode == CameraMode.TIMELAPSE) {
            return false
        }
        if (isFocusKey) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                timedStill == null && state.phase == CameraPhase.STREAMING) {
                camera.accept(CameraIntent.SetLocks(afLocked = !state.controls.afLocked))
            }
            return true
        }
        if (isHardwareShutter) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
                state.phase == CameraPhase.STREAMING && state.mode in listOf(CameraMode.PHOTO, CameraMode.VIDEO)) {
                dispatch(triggerShutterCommand(state))
            }
            return true
        }
        val mode = state.preferences.effectiveVolumeKeyMode
        if (mode == dev.iris.camera.VolumeKeyMode.SYSTEM) return false
        if (event.action == KeyEvent.ACTION_DOWN && state.phase == CameraPhase.STREAMING) {
            val delta = if (code == KeyEvent.KEYCODE_VOLUME_UP) 1 else -1
            when (mode) {
                dev.iris.camera.VolumeKeyMode.SHUTTER -> if (event.repeatCount == 0 && state.mode in listOf(CameraMode.PHOTO, CameraMode.VIDEO)) {
                    val command = triggerShutterCommand(state)
                    Log.i("CAM_VERIFY", "Volume shutter key=$code command=$command")
                    dispatch(command)
                }
                dev.iris.camera.VolumeKeyMode.EV -> if (timedStill == null && !state.controls.manualExposure) {
                    val range = state.activeLens?.aeCompensationRange
                    if (range != null) {
                        val next = (state.controls.evSteps + delta).coerceIn(range.first, range.last)
                        camera.accept(CameraIntent.SetEv(next))
                    }
                }
                dev.iris.camera.VolumeKeyMode.FOCUS -> if (event.repeatCount == 0 && timedStill == null) {
                    camera.accept(CameraIntent.SetLocks(afLocked = !state.controls.afLocked))
                }
                dev.iris.camera.VolumeKeyMode.SYSTEM -> Unit
            }
        }
        return true
    }

    private fun dispatch(intent: CameraIntent) {
        if (intent == CameraIntent.CancelSelfTimer) return cancelTimer()
        if (timedStill != null && (intent is CameraIntent.SwitchLens || intent is CameraIntent.SetMode ||
                intent is CameraIntent.SetCaptureMode || intent is CameraIntent.ApplyPreset)) cancelTimer()
        val video = intent == CameraIntent.SetMode(CameraMode.VIDEO) ||
            (intent is CameraIntent.ApplyPreset && camera.state.value.presets.any {
                it.id == intent.id && it.mode == CameraMode.VIDEO
            })
        if (intent == CameraIntent.PickLut) {
            lutPicker.launch(arrayOf("*/*"))
        } else if (intent == CameraIntent.PickLuts) {
            lutsPicker.launch(arrayOf("*/*"))
        } else if (intent is CameraIntent.OpenMedia) {
            openMedia(intent.uri, share = false)
        } else if (intent is CameraIntent.ShareMedia) {
            openMedia(intent.uri, share = true)
        } else if (video && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            if (requestedVideo != null) return
            requestedVideo = intent
            microphone.launch(Manifest.permission.RECORD_AUDIO)
        } else if (Build.VERSION.SDK_INT == 28 &&
            (intent == CameraIntent.CaptureStill || intent == CameraIntent.StartBurst ||
                intent == CameraIntent.StartRecording || intent == CameraIntent.StartTimelapse ||
                intent == CameraIntent.StartLightPaint) &&
            checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            legacyStorage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else if (intent == CameraIntent.CaptureStill || intent == CameraIntent.StartBurst) {
            if (timedStill != null) return cancelTimer()
            val state = camera.state.value
            val timer = TimedStill(state.selectedKey ?: return, state.capture.mode)
            if (!timer.validFor(state) || timer.command != intent) return
            val sec = state.preferences.selfTimerSec
            if (sec > 0) {
                timedStill = timer
                countdownSec = sec
            } else camera.accept(intent)
        } else camera.accept(intent)
    }

    private fun hasCameraPermission() =
        checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("cameraRequestDenied", cameraRequestDenied)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        ContextCompat.registerReceiver(this, battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        if (orientation.canDetectOrientation()) orientation.enable()
        level.resume()
        granted = hasCameraPermission()
        if (granted) camera.accept(CameraIntent.Start)
    }

    override fun onPause() {
        cancelTimer()
        orientation.disable()
        window.decorView.removeCallbacks(commitRotation)
        pendingQuadrant = null
        unregisterReceiver(battery)
        level.pause()
        camera.accept(CameraIntent.Stop)
        super.onPause()
    }

    override fun onDestroy() {
        deleteConsent?.complete(false)
        camera.close()
        super.onDestroy()
    }
}
