package dev.iris.viewfinder

import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalConfiguration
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
import androidx.compose.foundation.shape.RoundedCornerShape
import java.util.Locale

internal val Accent = AccentPrimary
internal val Alert = AccentRecord
internal val Secondary = TextSecondary
internal val Divider = BorderSubtle
internal val Mono = TextStyle(
    color = TextPrimary,
    fontFamily = FontFamily.Monospace,
    fontFeatureSettings = "tnum",
    fontSize = 11.5.sp,
    lineHeight = 16.sp,
)
internal val ActionLabel = TextStyle(
    color = TextPrimary,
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
internal fun SheetAction(
    label: String,
    enabled: Boolean = true,
    color: Color? = null,
    description: String = label,
    icon: ImageVector? = null,
    action: () -> Unit,
) {
    val fg = when {
        !enabled -> TextDisabled
        color != null -> color
        else -> AccentPrimary
    }
    Box(
        modifier = Modifier
            .semantics(mergeDescendants = true) { contentDescription = description }
            .clip(ControlShape)
            .clickable(enabled, role = Role.Button, onClick = action)
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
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

@Composable
internal fun IrisPageHeader(title: String, dismiss: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f).semantics { heading() }, style = SheetTitle, color = TextPrimary)
        Box(Modifier.clip(CapsuleShape).background(Surface2)) {
            IrisIconButton(IrisIcons.Close, "Close", onClick = dismiss)
        }
    }
}

@Composable
internal fun IrisSheetHeader(title: String, dismiss: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.padding(top = 10.dp, bottom = 2.dp).size(36.dp, 4.dp).background(BorderStrong, CapsuleShape))
        IrisPageHeader(title, dismiss)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun IrisModalBottomSheet(
    title: String, dismiss: () -> Unit, footer: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val limit = LocalConfiguration.current.screenHeightDp.dp * 0.85f
    ModalBottomSheet(onDismissRequest = dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        contentWindowInsets = { WindowInsets(0) }, containerColor = Surface1,
        shape = SheetSquircle, dragHandle = null, tonalElevation = 0.dp) {
        CompositionLocalProvider(ControlRotation provides { 0f }) {
            Column(Modifier.fillMaxWidth().heightIn(max = limit).navigationBarsPadding().imePadding()) {
                IrisSheetHeader(title, dismiss)
                Column(Modifier.fillMaxWidth().weight(1f, fill = false).verticalScroll(rememberScrollState())
                    .padding(start = 16.dp, end = 16.dp, bottom = 16.dp), content = content)
                if (footer != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { footer() }
            }
        }
    }
}

@Composable
internal fun IrisUtilityPage(title: String, dismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val orientation = Orientation.current
    CompositionLocalProvider(ControlRotation provides { 0f }) {
        Column(Modifier.fillMaxSize().background(BgCanvas)
            .pointerInput(Unit) { detectTapGestures { } }
            .statusBarsPadding().navigationBarsPadding().displayCutoutPadding().imePadding()
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val child = measurable.measure(if (orientation % 180 == 0) Constraints.fixed(w, h) else Constraints.fixed(h, w))
                layout(w, h) {
                    child.placeWithLayer((w - child.width) / 2, (h - child.height) / 2) { rotationZ = orientation.toFloat() }
                }
            }) {
            IrisPageHeader(title, dismiss)
            content()
        }
    }
}

@Composable
internal fun IrisFloatingOverlayDrawer(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(visible, enter = fadeIn() + expandVertically(expandFrom = Alignment.Top),
        exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Top)) {
        val shape = RoundedCornerShape(28.dp)
        Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp)
            .clip(shape).background(ScrimHud).border(0.5.dp, BorderSubtle, shape).pointerInput(Unit) { detectTapGestures { } }
            .padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) { content() }
    }
}

@Composable
internal fun IrisDockedTray(modifier: Modifier = Modifier, manual: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().clip(SheetSquircle).background(if (manual) ScrimHud else Surface1)
        .border(0.5.dp, BorderSubtle, SheetSquircle).navigationBarsPadding()
        .pointerInput(Unit) { detectTapGestures { } }.padding(horizontal = if (manual) 0.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(if (manual) 0.dp else 4.dp), content = content)
}
