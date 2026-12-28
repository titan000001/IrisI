package dev.iris.viewfinder

import android.graphics.Rect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import java.util.Locale
import kotlin.math.abs

internal val Accent = IrisPalette.Cyan
internal val Alert = IrisPalette.Coral
internal val Secondary = IrisPalette.InkMuted
internal val Divider = IrisPalette.Border
internal val Mono = TextStyle(
    color = IrisPalette.Ink,
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontSize = 11.5.sp,
    lineHeight = 16.sp,
)
internal val ActionLabel = TextStyle(
    color = IrisPalette.Ink,
    fontSize = 12.sp,
    fontWeight = FontWeight.Medium,
    fontFeatureSettings = "tnum",
    textAlign = TextAlign.Center,
)

private val EmphasizedDecel = CubicBezierEasing(0.05f, 0.7f, 0.1f, 1.0f)

internal fun nearestRotation(from: Float, degrees: Int): Float =
    from + ((degrees - from) % 360f + 540f) % 360f - 180f

private val ControlRotation = staticCompositionLocalOf<() -> Float> { { 0f } }
private val Orientation = staticCompositionLocalOf { 0 }

@Composable
internal fun ControlOrientation(degrees: Int, content: @Composable () -> Unit) {
    val angle = remember { Animatable(degrees.toFloat()) }
    LaunchedEffect(degrees) {
        angle.animateTo(nearestRotation(angle.value, degrees), tween(260, easing = EmphasizedDecel))
    }
    val read = remember { { angle.value } }
    CompositionLocalProvider(ControlRotation provides read, Orientation provides degrees, content = content)
}

@Composable
internal fun Modifier.orientedIcon(): Modifier {
    val rotation = ControlRotation.current
    return graphicsLayer { rotationZ = rotation() }
}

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
    color: Color? = null,
    description: String = label,
    icon: ImageVector? = null,
    action: () -> Unit,
) {
    val fg = when {
        !enabled -> IrisPalette.InkDim
        color != null -> color
        else -> IrisPalette.Cyan
    }
    Box(
        modifier = Modifier
            .semantics { contentDescription = description }
            .clip(HudSquircle)
            .clickable(enabled, role = Role.Button, onClick = action)
            .sizeIn(minWidth = 48.dp, minHeight = 40.dp)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            Text(
                text = label.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelMedium.copy(color = fg, letterSpacing = 0.8.sp),
            )
        }
    }
}

/** Organic Material You dark slate sheet with 28dp superellipse top corners and embossed rim. */
@Composable
internal fun CameraSheet(
    title: String,
    dismiss: () -> Unit,
    fullScreen: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val orientation = Orientation.current
    val rotation = ControlRotation.current
    val host = LocalView.current
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val visible = remember { Rect() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (fullScreen) IrisPalette.Void else Color(0x9E000000))
                .safeDrawingPadding()
                .imePadding()
                .layout { measurable, constraints ->
                    host.getWindowVisibleDisplayFrame(visible)
                    val w = if (visible.isEmpty) constraints.maxWidth else minOf(constraints.maxWidth, visible.width())
                    val h = if (visible.isEmpty) constraints.maxHeight else minOf(constraints.maxHeight, visible.height())
                    val child = measurable.measure(
                        if (orientation % 180 == 0) Constraints.fixed(w, h) else Constraints.fixed(h, w),
                    )
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        child.placeWithLayer((constraints.maxWidth - child.width) / 2, (h - child.height) / 2) {
                            rotationZ = rotation()
                        }
                    }
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            if (!fullScreen) Box(Modifier.matchParentSize().clickable(onClick = dismiss))
            val surfaceModifier = if (fullScreen) Modifier.fillMaxSize()
            else Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .clip(SheetSquircle)
                .border(1.dp, IrisPalette.BorderStrong, SheetSquircle)
            CompositionLocalProvider(ControlRotation provides { 0f }) {
                Column(
                    modifier = surfaceModifier
                        .background(if (fullScreen) IrisPalette.Surface else IrisPalette.Deck)
                        .pointerInput(Unit) { detectTapGestures { } }
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (!fullScreen) {
                        Box(
                            Modifier
                                .padding(bottom = 12.dp)
                                .size(38.dp, 4.dp)
                                .background(IrisPalette.BorderStrong, CapsuleShape),
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(width = 4.dp, height = 18.dp)
                                    .luminousGlow(IrisPalette.Cyan, enabled = true, radius = 5.dp, cornerRadius = 2.dp, alpha = 0.6f)
                                    .background(IrisPalette.Cyan, CapsuleShape),
                            )
                            Text(
                                text = title,
                                modifier = Modifier.semantics { heading() },
                                style = MaterialTheme.typography.titleLarge.copy(
                                    color = IrisPalette.Ink,
                                    textAlign = TextAlign.Start,
                                ),
                            )
                        }
                        IrisIconButton(IrisIcons.Close, "Close", onClick = dismiss)
                    }
                    content()
                }
            }
        }
    }
}
