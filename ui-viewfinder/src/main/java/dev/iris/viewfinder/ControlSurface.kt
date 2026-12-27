package dev.iris.viewfinder

import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs

internal val Accent = Color(0xFFFFD165)
internal val Alert = Color(0xFFFF6868)
internal val Secondary = Color(0xFFB4B6BA)
internal val Divider = Color(0xFF303237)
internal val Mono = TextStyle(color = Color.White, fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum", fontSize = 12.sp, lineHeight = 16.sp)
internal val ActionLabel = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum", textAlign = TextAlign.Center)

// A 270° → 0° transition must turn 90°, including when a fresh event interrupts the animation.
internal fun nearestRotation(from: Float, degrees: Int): Float =
    from + ((degrees - from) % 360f + 540f) % 360f - 180f

private val ControlRotation = staticCompositionLocalOf<() -> Float> { { 0f } }
private val Orientation = staticCompositionLocalOf { 0 }

@Composable
internal fun ControlOrientation(degrees: Int, content: @Composable () -> Unit) {
    val angle = remember { Animatable(degrees.toFloat()) }
    LaunchedEffect(degrees) { angle.animateTo(nearestRotation(angle.value, degrees), tween(200)) }
    val read = remember { { angle.value } }
    CompositionLocalProvider(ControlRotation provides read, Orientation provides degrees, content = content)
}

/** Rotate at draw time. Hit boxes and the camera surface keep their original bounds. */
@Composable
internal fun Modifier.oriented(): Modifier {
    val rotation = ControlRotation.current
    return graphicsLayer {
        rotationZ = rotation()
        val extent = abs(kotlin.math.sin(Math.toRadians(rotationZ.toDouble()))).toFloat()
        val fit = (44.dp.toPx() / size.width.coerceAtLeast(1f)).coerceAtMost(1f)
        scaleX = 1f - (1f - fit) * extent
        scaleY = scaleX
    }
}

@Composable
internal fun SheetAction(
    label: String,
    enabled: Boolean = true,
    color: Color = Accent,
    description: String = label,
    action: () -> Unit,
) {
    Box(Modifier.semantics { contentDescription = description }
        .clip(RoundedCornerShape(12.dp)).clickable(enabled, role = Role.Button, onClick = action)
        .sizeIn(minWidth = 48.dp, minHeight = 48.dp).padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center) {
        BasicText(label, style = ActionLabel.copy(color = if (enabled) color else Color.Gray))
    }
}

/** Keep the preview attached behind the sheet. The overlay owns Back and keyboard insets. */
@Composable
internal fun CameraSheet(
    title: String, dismiss: () -> Unit, fullScreen: Boolean = false, content: @Composable ColumnScope.() -> Unit,
) {
    val orientation = Orientation.current
    val rotation = ControlRotation.current
    val host = LocalView.current
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val visible = remember { Rect() }
        Box(Modifier.fillMaxSize().background(if (fullScreen) Color.Black else Color(0x66000000))
            .safeDrawingPadding().imePadding().layout { measurable, constraints ->
                // Some floating windows report the full display size despite starting below
                // the cutout. Cap the rotated content to the host's visible window as well.
                host.getWindowVisibleDisplayFrame(visible)
                val w = if (visible.isEmpty) constraints.maxWidth else minOf(constraints.maxWidth, visible.width())
                val h = if (visible.isEmpty) constraints.maxHeight else minOf(constraints.maxHeight, visible.height())
                val child = measurable.measure(if (orientation % 180 == 0) Constraints.fixed(w, h)
                    else Constraints.fixed(h, w))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    child.placeWithLayer((constraints.maxWidth - child.width) / 2, (h - child.height) / 2) {
                        rotationZ = rotation()
                    }
                }
            }, contentAlignment = Alignment.BottomCenter) {
            if (!fullScreen) Box(Modifier.matchParentSize().clickable(onClick = dismiss))
            val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
            val frame = if (fullScreen) Modifier.fillMaxSize() else Modifier.widthIn(max = 540.dp).fillMaxWidth()
                .clip(shape).border(1.dp, Divider, shape)
            CompositionLocalProvider(ControlRotation provides { 0f }) {
                Column(frame.background(Color.Black).pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (!fullScreen) Box(Modifier.size(32.dp, 3.dp).background(Divider, RoundedCornerShape(50)))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        BasicText(title, Modifier.weight(1f).padding(start = 8.dp).semantics { heading() },
                            style = ActionLabel.copy(fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Start))
                        SheetAction("Close", action = dismiss)
                    }
                    content()
                }
            }
        }
    }
}
