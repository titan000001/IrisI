package dev.iris.viewfinder

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun Hairline(modifier: Modifier = Modifier, color: Color = BorderSubtle) {
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp).height(0.5.dp).background(color))
}

@Composable
internal fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium,
        ),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

@Composable
private fun tactile(onClick: () -> Unit): () -> Unit {
    val haptics = rememberTactileHaptics()
    val feedback = DialFeedback.current
    return { haptics.click(feedback); onClick() }
}

internal fun Modifier.irisChoice(active: Boolean, accent: Color = AccentPrimary, radius: Dp = RadiusControl) =
    irisSurface(
        fill = if (active) tonalContainer(accent) else Surface2,
        borderColor = if (active) accent.copy(alpha = 0.65f) else BorderSubtle,
        cornerRadius = radius,
        borderWidth = if (active) 1.dp else 0.5.dp,
    ).clip(RoundedCornerShape(radius))

@Composable
internal fun IrisSegmentedTrack(
    modifier: Modifier = Modifier,
    fill: Color = Surface1,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier.background(fill, CircleShape).border(0.5.dp, BorderSubtle, CircleShape).padding(3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp), content = content)
}

@Composable
internal fun IrisSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    description: String = label,
    stateLabel: String? = null,
    modifier: Modifier = Modifier,
    manual: Boolean = false,
    minWidthDp: Int = 52,
    compact: Boolean = false,
    accent: Color = AccentPrimary,
    onClick: () -> Unit,
) {
    val fg = when {
        !enabled -> TextDisabled
        selected -> accent
        else -> TextPrimary
    }
    Box(modifier.clip(CapsuleShape)
        .background(if (selected) Surface3 else Color.Transparent, CapsuleShape)
        .semantics(mergeDescendants = true) {
            contentDescription = description
            if (stateLabel != null) stateDescription = stateLabel
        }.selectable(selected, enabled, role = Role.RadioButton, onClick = tactile(onClick))
        .clearAndSetSemantics { }
        .sizeIn(minWidth = maxOf(48, minWidthDp).dp, minHeight = 48.dp), contentAlignment = Alignment.Center) {
        if (icon != null && label.isNotEmpty() && compact) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
            ) {
                Icon(icon, null, Modifier.orientedIcon().size(16.dp), tint = fg)
                Text(label, maxLines = 1, color = fg, style = MicroBadge)
            }
        } else if (icon != null) {
            Icon(icon, null, Modifier.orientedIcon().size(18.dp), tint = fg)
        } else {
            Text(label, Modifier.padding(horizontal = if (compact) 6.dp else 12.dp), maxLines = 1, color = fg, style = ChipLabel)
        }
        if (manual) Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 8.dp).size(5.dp).background(AccentManual, CircleShape))
    }
}

@Composable
internal fun SquircleHudButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    accent: Color = AccentPrimary,
    badge: String? = null,
    caption: String? = null,
    stateLabel: String? = null,
    size: Dp = 44.dp,
    onClick: () -> Unit,
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(size.coerceAtLeast(48.dp)).clip(CircleShape)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                if (stateLabel != null) stateDescription = stateLabel
            }.clickable(enabled, role = Role.Button, onClick = tactile(onClick)), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.orientedIcon().size(20.dp), tint = when {
                !enabled -> TextDisabled
                active -> accent
                else -> TextPrimary
            })
            if (badge != null) Text(badge, Modifier.align(Alignment.BottomCenter), color = TextSecondary, style = MicroBadge)
        }
        if (caption != null) Text(caption, color = TextSecondary, style = MicroBadge)
    }
}

@Composable
internal fun IrisPillButton(
    title: String,
    value: String,
    enabled: Boolean,
    highlight: Boolean = false,
    icon: ImageVector? = null,
    badge: String? = null,
    accent: Color = AccentPrimary,
    overlay: Boolean = false,
    disabledReason: String? = null,
    onClick: () -> Unit,
) {
    val fg = when {
        !enabled -> TextDisabled
        highlight -> accent
        else -> TextPrimary
    }
    Row(Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .semantics(mergeDescendants = true) {
            contentDescription = title
            stateDescription = listOfNotNull(value, badge, disabledReason.takeIf { !enabled })
                .joinToString(" · ")
        }.clickable(enabled, role = Role.Button, onClick = tactile(onClick))
        .clearAndSetSemantics { }
        .padding(vertical = 4.dp)
        .then(
            if (overlay) {
                if (highlight) Modifier.background(accent.copy(alpha = 0.16f), CapsuleShape) else Modifier
            } else Modifier.irisChoice(highlight, accent, RadiusPill)
        )
        .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
        if (icon != null) Icon(icon, null, Modifier.orientedIcon().size(16.dp), tint = fg)
        Text(value, color = fg, style = if (value.any(Char::isDigit)) TelemetryMono else ChipLabel, maxLines = 1)
        if (badge != null) Text(badge, style = MicroBadge, color = if (badge == "10-BIT") AccentManual else fg)
    }
}

@Composable
internal fun IrisIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    accent: Color = AccentPrimary,
    disabledReason: String? = null,
    onClick: () -> Unit,
) {
    Box(Modifier.size(48.dp).clip(CircleShape).semantics(mergeDescendants = true) {
            contentDescription = description
            disabledReason?.takeIf { !enabled }?.let { stateDescription = it }
        }
        .clickable(enabled, role = Role.Button, onClick = tactile(onClick)), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.orientedIcon().size(18.dp), tint = when {
            !enabled -> TextDisabled
            tint != null -> tint
            active -> accent
            else -> TextPrimary
        })
    }
}

@Composable
internal fun IrisRadioRow(
    label: String,
    selected: Boolean,
    note: String? = null,
    enabled: Boolean = true,
    accent: Color = AccentPrimary,
    trailing: String? = null,
    disabledReason: String? = null,
    onClick: () -> Unit,
) {
    val reason = disabledReason?.takeIf { !enabled }
    val detail = note ?: reason
    Row(Modifier.fillMaxWidth().clip(CapsuleShape)
        .background(if (selected) accent.copy(alpha = 0.12f) else Color.Transparent)
        .semantics(mergeDescendants = true) {
            contentDescription = label
            val spoken = listOfNotNull(note, reason).joinToString(" · ")
            if (spoken.isNotEmpty()) stateDescription = spoken
        }
        .selectable(selected, enabled, role = Role.RadioButton, onClick = tactile(onClick))
        .sizeIn(minHeight = 48.dp).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        // Concentric iris-ring radio indicator
        Box(Modifier.size(20.dp).border(1.5.dp, if (selected) accent else TextSecondary, CircleShape), Alignment.Center) {
            if (selected) Box(Modifier.size(9.dp).background(accent, CircleShape))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = if (!enabled) TextDisabled else if (selected) accent else TextPrimary,
                style = if (label.firstOrNull()?.isDigit() == true) TelemetryMono else BodyRow)
            if (detail != null) Text(detail, color = TextSecondary, style = ChipLabel)
        }
        if (trailing != null) Text(trailing, style = TelemetryMono, color = TextSecondary)
    }
}

@Composable
internal fun BenchSwitch(checked: Boolean, accent: Color = AccentPrimary) {
    Box(
        Modifier
            .size(48.dp, 28.dp)
            .clip(CapsuleShape)
            .background(if (checked) accent else Surface3)
            .padding(horizontal = 3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .size(22.dp)
                .background(if (checked) BgCanvas else TextSecondary, CircleShape),
        )
    }
}

@Composable
internal fun IrisActionButton(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    primary: Boolean = true,
    destructive: Boolean = false,
    description: String = label,
    accent: Color = AccentPrimary,
    modifier: Modifier = Modifier,
    tonal: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val fill = when {
        destructive -> AccentRecordContainer
        tonal -> AccentPrimaryContainer
        primary -> accent
        else -> Surface2
    }
    val ink = when {
        destructive -> AccentRecord
        tonal -> AccentPrimary
        primary -> BgCanvas
        else -> TextPrimary
    }
    val rim = when {
        !enabled -> BorderSubtle
        destructive -> AccentRecord
        primary || tonal -> accent
        else -> BorderStrong
    }
    val foreground = if (enabled) ink else TextDisabled
    Row(modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
        .clip(CapsuleShape).background(if (enabled) fill else Surface2)
        .border(if (enabled && (primary || destructive)) 1.5.dp else 1.dp, rim, CapsuleShape)
        .semantics(mergeDescendants = true) { contentDescription = description }
        .clickable(enabled, role = Role.Button, onClick = tactile(onClick))
        .clearAndSetSemantics { }
        .padding(horizontal = if (compact) 8.dp else 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        if (icon != null && (!compact || LocalDensity.current.fontScale <= 1.3f)) {
            Icon(icon, null, Modifier.padding(end = 4.dp).orientedIcon().size(16.dp), tint = foreground)
        }
        Text(label, color = foreground, style = when {
            compact -> ChipLabel.copy(fontSize = MicroBadge.fontSize)
            label.any(Char::isDigit) -> TelemetryMono
            else -> ChipLabel
        }, textAlign = TextAlign.Center)
    }
}
