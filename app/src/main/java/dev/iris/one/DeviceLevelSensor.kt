package dev.iris.one

import android.app.Activity
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.util.Log
import android.view.Surface
import dev.iris.camera.CameraIntent
import dev.iris.camera.DeviceLevelState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

/** Smooth gravity in device coordinates before projecting into the rotated view. */
internal class DeviceLevelSensor(private val activity: Activity, private val send: (CameraIntent) -> Unit) : SensorEventListener {
    private val manager = activity.getSystemService(SensorManager::class.java)
    private val gravity = FloatArray(3)
    private var active = false
    private var last = 0L

    fun resume() {
        if (active) return
        for (type in listOf(Sensor.TYPE_GRAVITY, Sensor.TYPE_ACCELEROMETER)) {
            val sensor = manager.getDefaultSensor(type) ?: continue
            if (manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)) {
                active = true
                return
            }
        }
    }

    fun pause() {
        manager.unregisterListener(this)
        active = false
        last = 0L
        send(CameraIntent.DeviceLevel(null))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    @Suppress("DEPRECATION")
    override fun onSensorChanged(event: SensorEvent) {
        if (!active) return
        val alpha = if (last == 0L) 1f else .25f
        for (i in gravity.indices) gravity[i] += alpha * (event.values[i] - gravity[i])
        val (x, y, z) = gravity
        val (right, up) = when (activity.windowManager.defaultDisplay.rotation) {
            Surface.ROTATION_90 -> -y to x
            Surface.ROTATION_180 -> -x to -y
            Surface.ROTATION_270 -> y to -x
            else -> x to y
        }
        val roll = Math.toDegrees(atan2(-right, up).toDouble()).toFloat()
        val pitch = Math.toDegrees(atan2(-z, hypot(right, up)).toDouble()).toFloat()
        val state = DeviceLevelState(roll, pitch, abs(roll) <= 1f && abs(pitch) <= 1f)
        if (last == 0L) Log.i("CAM_VERIFY", "Level sensor=${event.sensor.name} $state")
        last = event.timestamp
        send(CameraIntent.DeviceLevel(state))
    }
}
