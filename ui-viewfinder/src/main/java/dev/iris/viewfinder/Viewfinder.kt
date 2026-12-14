package dev.iris.viewfinder

import android.content.Context
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraState
import dev.iris.camera.CameraTelemetry
import dev.iris.camera.Dimensions
import dev.iris.camera.Facing
import dev.iris.camera.LensCapabilities
import dev.iris.camera.PreviewSpec
import java.util.concurrent.atomic.AtomicLong

@Composable
fun Viewfinder(state: CameraState, onIntent: (CameraIntent) -> Unit) {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        state.preview?.let { Preview(it, onIntent) }
        Box(Modifier.fillMaxSize().safeDrawingPadding().padding(vertical = 12.dp)) {
            val status = listOfNotNull(state.telemetry?.readout(), state.message).joinToString("\n")
            if (status.isNotBlank()) {
                BasicText(
                    status,
                    Modifier.padding(horizontal = 16.dp)
                        .background(Color(0xB8000000), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    style = TextStyle(color = Color.White, fontSize = 12.sp,
                        lineHeight = 17.sp, fontFamily = FontFamily.Monospace)
                )
            }
            LensSelector(state.map.lenses, state.selectedKey, Modifier.align(Alignment.BottomCenter)) {
                onIntent(CameraIntent.SwitchLens(it))
            }
        }
    }
}

private fun CameraTelemetry.readout(): String {
    val focal = focalLengthMm?.let { "${it.short()} mm" } ?: "—"
    val zoom = zoomRatio?.let { "${it.short()}×" } ?: "—"
    val array = activeArray?.let { "${it.width}×${it.height}" } ?: "—"
    val output = outputPhysicalId?.takeIf { it != activePhysicalId }?.let { "Output $it  ·  " }.orEmpty()
    return "Camera $openedId  ·  Physical ${activePhysicalId ?: "—"}\n" + output +
        "$focal  ·  Zoom $zoom  ·  Sensor $array"
}

private fun Float.short() = toString().removeSuffix(".0")

private fun LensCapabilities.label(): String {
    val focal = focalLengthsMm.joinToString("/") { it.short() }
    val side = when (facing) {
        Facing.BACK -> if (focal.isBlank()) "Rear" else ""
        Facing.FRONT -> "Front"
        Facing.EXTERNAL -> "External"
        Facing.UNKNOWN -> "Camera"
    }
    return if (focal.isBlank()) side else "$side $focal mm".trim()
}

@Composable
private fun LensSelector(
    lenses: List<LensCapabilities>,
    selectedKey: String?,
    modifier: Modifier,
    choose: (String) -> Unit
) {
    val labels = remember(lenses) {
        val available = lenses.filter { it.routes.isNotEmpty() }
        val counts = available.groupingBy { it.label() }.eachCount()
        available.associate { lens ->
            val label = lens.label()
            lens.key to if (counts[label] == 1) label else "$label · ${lens.key}"
        }
    }
    Row(
        modifier.horizontalScroll(rememberScrollState()).selectableGroup().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEach { (lensKey, label) ->
            val active = lensKey == selectedKey
            val shape = RoundedCornerShape(50)
            Box(
                Modifier.clip(shape)
                    .selectable(active, role = Role.RadioButton) { choose(lensKey) }
                    .sizeIn(minWidth = 48.dp, minHeight = 48.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    label,
                    Modifier.background(if (active) Color.White else Color(0xDB212121), shape)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    style = TextStyle(color = if (active) Color.Black else Color.White,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium)
                )
            }
        }
    }
}

@Composable
private fun Preview(spec: PreviewSpec, onIntent: (CameraIntent) -> Unit) {
    val send by rememberUpdatedState(onIntent)
    val host = LocalView.current
    val rotation = remember(host, LocalConfiguration.current) {
        when (host.display?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
    }
    // SurfaceView handles the camera buffer transform. Only swap the layout axes.
    val sensor = spec.sensorOrientation
    val display = if (spec.facing == Facing.FRONT) -rotation else rotation
    val swap = sensor != null && (sensor - display) % 180 != 0
    val size = spec.size
    val ratio = if (swap) size.height.toFloat() / size.width else size.width.toFloat() / size.height
    key(size) {
        AndroidView(
            factory = { context -> PreviewSurface(context, size) { send(it) } },
            modifier = Modifier.aspectRatio(ratio),
            onReset = null,
            onRelease = { it.dispose() }
        )
    }
}

private val surfaceIds = AtomicLong()

private class PreviewSurface(
    context: Context,
    size: Dimensions,
    private val send: (CameraIntent) -> Unit
) : SurfaceView(context), SurfaceHolder.Callback {
    private var token: Long? = null

    init {
        holder.setFixedSize(size.width, size.height)
        holder.addCallback(this)
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        token = surfaceIds.incrementAndGet()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        val id = token ?: return
        if (holder.surface.isValid && width > 0 && height > 0) {
            send(CameraIntent.AttachPreview(holder.surface, Dimensions(width, height), id))
        }
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        token?.let { send(CameraIntent.DetachPreview(it)) }
        token = null
    }

    fun dispose() {
        holder.removeCallback(this)
        surfaceDestroyed(holder)
    }
}
