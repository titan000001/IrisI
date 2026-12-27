package dev.iris.viewfinder

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

internal val FrameRadius = RoundedCornerShape(4.dp)
internal val SharpShape = RoundedCornerShape(2.dp)
internal val PillShape = RoundedCornerShape(4.dp)
internal val CardShape = RoundedCornerShape(0.dp)
internal val ControlShape = RoundedCornerShape(3.dp)

@Composable
internal fun Hairline(modifier: Modifier = Modifier, color: Color = Bench.Hairline) {
    Box(modifier.fillMaxWidth().height(0.75.dp).background(color))
}

@Composable
internal fun Modifier.pressScale(interaction: MutableInteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "pressScale",
    )
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Borderless flat typographic rail for mutually exclusive controls (modes, formats, manual strip).
 * No floating pill soup — active item is marked by bone ink + an engraved brass index bar.
 */
@Composable
internal fun IrisSegmentedTrack(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
internal fun IrisSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null,
    description: String = label,
    stateLabel: String? = null,
    minWidthDp: Int = 52,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> Bench.InkDim
            selected -> Bench.Bone
            else -> Bench.InkMuted
        },
        label = "segFg",
    )
    val barColor by animateColorAsState(
        targetValue = if (selected) Bench.Brass else Color.Transparent,
        label = "segBar",
    )
    val barWidth by animateDpAsState(
        targetValue = if (selected) 16.dp else 0.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "segBarW",
    )
    Box(
        modifier = Modifier
            .semantics {
                contentDescription = description
                if (stateLabel != null) stateDescription = stateLabel
            }
            .pressScale(interaction)
            .selectable(
                selected = selected,
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .sizeIn(minWidth = minWidthDp.dp, minHeight = if (compact) 42.dp else 46.dp)
            .padding(horizontal = if (compact) 10.dp else 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.orientedIcon(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                text = label.uppercase(Locale.ROOT),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 1.4.sp,
                    textAlign = TextAlign.Center,
                ),
            )
            Box(Modifier.width(barWidth).height(2.dp).background(barColor))
        }
    }
}

/**
 * Engraved instrument tag button (pipeline, audio, timer, LUT, video specs).
 * Pure monospace nomenclature with crisp 2dp corners and optional brass index dot.
 */
@Composable
internal fun IrisPillButton(
    title: String,
    value: String,
    enabled: Boolean,
    highlight: Boolean = false,
    @Suppress("UNUSED_PARAMETER") icon: ImageVector? = null,
    badge: String? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> Bench.InkDim
            highlight -> Bench.Brass
            else -> Bench.Bone
        },
        label = "tagFg",
    )
    Box(
        modifier = Modifier
            .semantics {
                contentDescription = title
                stateDescription = listOfNotNull(value, badge).joinToString(" · ")
            }
            .pressScale(interaction)
            .sizeIn(minWidth = 48.dp, minHeight = 42.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.orientedIcon(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (highlight) {
                Box(Modifier.size(4.5.dp).background(Bench.Brass, CircleShape))
            }
            Text(
                text = value.uppercase(Locale.ROOT),
                modifier = if (badge != null) Modifier.widthIn(max = 128.dp) else Modifier,
                maxLines = if (badge == null) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontSize = 10.5.sp,
                    letterSpacing = 1.1.sp,
                    fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
            )
            if (badge != null) {
                Text(
                    text = badge.uppercase(Locale.ROOT),
                    modifier = Modifier
                        .border(0.75.dp, Bench.Brass.copy(alpha = 0.7f), SharpShape)
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = Bench.Brass,
                        fontSize = 8.5.sp,
                        letterSpacing = 1.0.sp,
                    ),
                )
            }
        }
    }
}

/**
 * Minimal unboxed optical glyph trigger (Settings, Close, Torch, Edit, Delete).
 */
@Composable
internal fun IrisIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val fg = tint ?: when {
        !enabled -> Bench.InkDim
        active -> Bench.Brass
        else -> Bench.Bone
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressScale(interaction)
            .clip(SharpShape)
            .semantics { contentDescription = description }
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.orientedIcon().size(19.dp),
        )
    }
}

/**
 * Architectural monograph option row with hairline divider and brass index dot.
 */
@Composable
internal fun IrisRadioRow(
    label: String,
    selected: Boolean,
    note: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(
        targetValue = if (selected) Bench.BrassSoft else Color.Transparent,
        label = "radioBg",
    )
    val fg = when {
        !enabled -> Bench.InkDim
        selected -> Bench.Bone
        else -> Bench.Bone.copy(alpha = 0.84f)
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(bg)
                .semantics { contentDescription = label }
                .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .sizeIn(minHeight = 52.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (selected) Bench.Brass else Color.Transparent, CircleShape)
                    .border(
                        1.dp,
                        when {
                            !enabled -> Bench.InkDim
                            selected -> Bench.Brass
                            else -> Bench.HairlineStrong
                        },
                        CircleShape,
                    ),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        color = fg,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    ),
                )
                if (note != null) {
                    Text(
                        text = note.uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = Bench.Brass,
                            fontSize = 9.5.sp,
                        ),
                    )
                }
            }
        }
        Hairline(color = Bench.Hairline.copy(alpha = 0.7f))
    }
}

/**
 * Crisp rectangular machined switch for the Settings monograph.
 */
@Composable
internal fun BenchSwitch(checked: Boolean) {
    val trackBg by animateColorAsState(if (checked) Bench.Brass else Bench.Raised, label = "swTrack")
    val thumbX by animateDpAsState(if (checked) 18.dp else 2.dp, label = "swThumb")
    val border by animateColorAsState(if (checked) Bench.Brass else Bench.HairlineStrong, label = "swBorder")
    Box(
        modifier = Modifier
            .size(width = 38.dp, height = 20.dp)
            .background(trackBg, SharpShape)
            .border(0.75.dp, border, SharpShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = thumbX)
                .size(width = 16.dp, height = 14.dp)
                .background(if (checked) Bench.Void else Bench.Bone, SharpShape),
        )
    }
}

/**
 * Sharp machined action button for primary/secondary/destructive actions.
 */
@Composable
internal fun IrisActionButton(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    primary: Boolean = true,
    destructive: Boolean = false,
    description: String = label,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val bg = when {
        !enabled -> Bench.Raised
        destructive -> Color(0xFF2C110E)
        primary -> Bench.Bone
        else -> Color.Transparent
    }
    val border = when {
        !enabled -> Bench.Hairline
        destructive -> Bench.Vermilion.copy(alpha = 0.7f)
        primary -> Bench.Bone
        else -> Bench.HairlineStrong
    }
    val fg = when {
        !enabled -> Bench.InkDim
        destructive -> Bench.Vermilion
        primary -> Bench.Void
        else -> Bench.Bone
    }
    Box(
        modifier = Modifier
            .semantics { contentDescription = description }
            .pressScale(interaction)
            .sizeIn(minWidth = 64.dp, minHeight = 44.dp)
            .background(bg, FrameRadius)
            .border(0.75.dp, border, FrameRadius)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.orientedIcon(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(15.dp))
            }
            Text(
                text = label.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp,
                ),
            )
        }
    }
}
