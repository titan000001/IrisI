package dev.iris.viewfinder

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin

/**
 * True continuous superellipse (squircle) shape matching Material You organic hardware geometry.
 * Exponent n ≈ 4.0 gives smooth G2 curvature continuity with no harsh rectangle transitions.
 */
internal class SquircleShape(
    private val cornerRatio: Float = 0.36f,
    private val exponent: Float = 3.8f,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        if (size.width <= 0f || size.height <= 0f) return Outline.Rectangle(Rect(Offset.Zero, size))
        val hw = size.width / 2f
        val hh = size.height / 2f
        val minDim = minOf(size.width, size.height)
        val r = (minDim * cornerRatio).coerceAtMost(minDim / 2f)
        // Wide capsules fall back to smooth rounded rect so ends stay symmetric
        if (size.width > size.height * 1.45f || size.height > size.width * 1.45f) {
            return Outline.Rounded(androidx.compose.ui.geometry.RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
        }
        val path = Path()
        val steps = 64
        val inv = 2f / exponent
        for (i in 0..steps) {
            val theta = (2.0 * Math.PI * i / steps).toFloat()
            val c = cos(theta)
            val s = sin(theta)
            val x = hw + hw * sign(c) * abs(c).pow(inv)
            val y = hh + hh * sign(s) * abs(s).pow(inv)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

internal val ChipSquircle = SquircleShape(cornerRatio = 0.38f, exponent = 4.0f)
internal val HudSquircle = RoundedCornerShape(16.dp)
internal val SheetSquircle = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
internal val ContainerSquircle = RoundedCornerShape(22.dp)
internal val CapsuleShape = RoundedCornerShape(50)
internal val FrameRadius = RoundedCornerShape(18.dp)
internal val SharpShape = RoundedCornerShape(16.dp)
internal val PillShape = CapsuleShape
internal val CardShape = ContainerSquircle
internal val ControlShape = RoundedCornerShape(16.dp)
internal val BadgeShape = CircleShape

/**
 * Draws a soft luminous outer bloom around a rounded/squircle surface using native BlurMaskFilter.
 * Renders cleanly with GPU/software canvas and zero extra dependencies.
 */
internal fun Modifier.luminousGlow(
    color: Color,
    enabled: Boolean = true,
    radius: Dp = 10.dp,
    cornerRadius: Dp = 16.dp,
    alpha: Float = 0.55f,
    isCircle: Boolean = false,
): Modifier = if (!enabled || alpha <= 0f) this else drawBehind {
    val glowPx = radius.toPx().coerceAtLeast(1f)
    val cr = cornerRadius.toPx()
    drawIntoCanvas { canvas ->
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = BlurMaskFilter(glowPx, BlurMaskFilter.Blur.NORMAL)
        }
        if (isCircle) {
            canvas.nativeCanvas.drawCircle(
                center.x,
                center.y,
                size.minDimension / 2f,
                paint,
            )
        } else {
            canvas.nativeCanvas.drawRoundRect(
                0f,
                0f,
                size.width,
                size.height,
                cr,
                cr,
                paint,
            )
        }
    }
}

/**
 * Draws a subtle tactile embossed bevel rim (brighter top sheen, deeper bottom shadow)
 * and optional inner accent glow for physical-digital hybrid hardware chips.
 */
internal fun Modifier.embossedSurface(
    fill: Color = IrisPalette.Raised,
    borderColor: Color = IrisPalette.Border,
    glowAccent: Color? = null,
    cornerRadius: Dp = 16.dp,
    borderWidth: Dp = 1.dp,
    pressed: Boolean = false,
): Modifier = drawBehind {
    val cr = CornerRadius(cornerRadius.toPx(), cornerRadius.toPx())
    val stroke = borderWidth.toPx()

    // Base fill with subtle physical lighting gradient (top lighter -> bottom deeper)
    val topFill = if (pressed) fill.copy(alpha = 0.85f) else Color(
        red = (fill.red + 0.035f).coerceAtMost(1f),
        green = (fill.green + 0.035f).coerceAtMost(1f),
        blue = (fill.blue + 0.045f).coerceAtMost(1f),
        alpha = fill.alpha,
    )
    val bottomFill = Color(
        red = (fill.red - 0.02f).coerceAtLeast(0f),
        green = (fill.green - 0.02f).coerceAtLeast(0f),
        blue = (fill.blue - 0.02f).coerceAtLeast(0f),
        alpha = fill.alpha,
    )
    drawRoundRect(
        brush = Brush.verticalGradient(listOf(topFill, bottomFill)),
        cornerRadius = cr,
    )

    // Subtle inner luminous wash when active
    if (glowAccent != null) {
        drawRoundRect(
            brush = Brush.radialGradient(
                colors = listOf(glowAccent.copy(alpha = 0.24f), Color.Transparent),
                center = Offset(size.width / 2f, size.height * 0.42f),
                radius = size.maxDimension * 0.85f,
            ),
            cornerRadius = cr,
        )
    }

    // Fine embossed outer contour
    drawRoundRect(
        color = borderColor,
        cornerRadius = cr,
        style = Stroke(stroke),
    )

    // Micro bevel top specular sheen
    if (!pressed) {
        drawRoundRect(
            brush = Brush.verticalGradient(
                0f to (glowAccent?.copy(alpha = 0.45f) ?: Color(0x22FFFFFF)),
                0.45f to Color.Transparent,
            ),
            cornerRadius = cr,
            style = Stroke(stroke * 0.85f),
        )
    }
}

/**
 * Tactile haptic feedback helper using Android VibrationEffect (API 29+ predefined effects,
 * with graceful fallback to HapticFeedbackConstants on API 28).
 */
internal class TactileHaptics(private val view: View) {
    private val vibrator: Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = view.context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            view.context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    fun tick(enabled: Boolean) {
        if (!enabled) return
        val v = vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && v?.hasVibrator() == true) {
            runCatching { v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)) }
                .onFailure { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }

    fun click(enabled: Boolean) {
        if (!enabled) return
        val v = vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && v?.hasVibrator() == true) {
            runCatching { v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)) }
                .onFailure { view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY) }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        }
    }

    fun bump(enabled: Boolean) {
        if (!enabled) return
        val v = vibrator
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && v?.hasVibrator() == true) {
            runCatching { v.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)) }
                .onFailure { view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS) }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
        }
    }
}

@Composable
internal fun rememberTactileHaptics(): TactileHaptics {
    val view = LocalView.current
    return remember(view) { TactileHaptics(view) }
}
