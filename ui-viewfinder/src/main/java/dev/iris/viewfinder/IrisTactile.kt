package dev.iris.viewfinder

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val ControlShape = RoundedCornerShape(RadiusControl)
internal val SheetSquircle = RoundedCornerShape(topStart = RadiusSheet, topEnd = RadiusSheet)
internal val CapsuleShape = RoundedCornerShape(RadiusPill)
internal val BadgeShape = CircleShape

internal fun Modifier.irisSurface(
    fill: Color = Surface2,
    borderColor: Color = BorderSubtle,
    cornerRadius: Dp = RadiusControl,
    borderWidth: Dp = 1.dp,
    pressed: Boolean = false,
): Modifier {
    val shape = RoundedCornerShape(cornerRadius)
    return background(if (pressed) Surface3 else fill, shape).border(borderWidth, borderColor, shape)
}

/** Use touch feedback so both the system haptics preference and IrisI's toggle apply. */
internal class TactileHaptics(private val view: View) {
    fun tick(enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    }

    fun click(enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
    }

    fun bump(enabled: Boolean) {
        if (enabled) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}

@Composable
internal fun rememberTactileHaptics(): TactileHaptics {
    val view = LocalView.current
    return remember(view) { TactileHaptics(view) }
}
