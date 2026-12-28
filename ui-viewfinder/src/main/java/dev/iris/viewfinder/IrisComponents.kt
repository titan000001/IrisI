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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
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
import androidx.compose.ui.graphics.Brush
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun Hairline(modifier: Modifier = Modifier, color: Color = IrisPalette.Border.copy(alpha = 0.7f)) {
    Box(modifier.fillMaxWidth().padding(horizontal = 12.dp).height(0.75.dp).background(color))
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

/**
 * Continuous organic capsule track for mutually exclusive controls (modes, formats, tabs).
 */
@Composable
internal fun IrisSegmentedTrack(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .embossedSurface(
                fill = IrisPalette.Recessed.copy(alpha = 0.92f),
                borderColor = IrisPalette.Border,
                cornerRadius = 50.dp,
                borderWidth = 0.9.dp,
            )
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

/**
 * Organic capsule/squircle segment item with luminous active glow and embossed rim.
 */
@Composable
internal fun IrisSegmentItem(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    description: String = label,
    stateLabel: String? = null,
    minWidthDp: Int = 52,
    compact: Boolean = false,
    accent: Color = IrisPalette.Cyan,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> IrisPalette.InkDim
            selected -> accent
            else -> IrisPalette.InkSecondary
        },
        label = "segFg",
    )
    val bg by animateColorAsState(
        targetValue = if (selected) IrisPalette.RaisedActive else Color.Transparent,
        label = "segBg",
    )
    val border by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.85f) else Color.Transparent,
        label = "segBorder",
    )
    val radius = if (compact) 16.dp else 20.dp
    Box(
        modifier = Modifier
            .semantics {
                contentDescription = description
                if (stateLabel != null) stateDescription = stateLabel
            }
            .pressScale(interaction)
            .luminousGlow(
                color = accent,
                enabled = selected && enabled,
                radius = 9.dp,
                cornerRadius = radius,
                alpha = 0.42f,
            )
            .then(
                if (selected) {
                    Modifier.embossedSurface(
                        fill = bg,
                        borderColor = border,
                        glowAccent = if (enabled) accent else null,
                        cornerRadius = radius,
                        borderWidth = 1.dp,
                        pressed = pressed,
                    )
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(radius))
            .selectable(
                selected = selected,
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    haptics.click(hapticsOn)
                    onClick()
                },
            )
            .sizeIn(minWidth = minWidthDp.dp, minHeight = if (compact) 36.dp else 42.dp)
            .padding(horizontal = if (compact) 11.dp else 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.orientedIcon(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            }
            Text(
                text = label.uppercase(Locale.ROOT),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontSize = if (compact) 10.5.sp else 11.5.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    letterSpacing = 0.9.sp,
                    textAlign = TextAlign.Center,
                ),
            )
        }
    }
}

/**
 * Floating organic squircle HUD button (icon-led with optional numerical badge or text label).
 * Matches the Tactile Material You "Luminous HUD Controls" specification.
 */
@Composable
internal fun SquircleHudButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    accent: Color = IrisPalette.Cyan,
    badge: String? = null,
    caption: String? = null,
    stateLabel: String? = null,
    size: Dp = 44.dp,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> IrisPalette.InkDim
            active -> accent
            else -> IrisPalette.InkSecondary.copy(alpha = 0.78f)
        },
        label = "hudFg",
    )
    val rim by animateColorAsState(
        targetValue = when {
            !enabled -> IrisPalette.Border.copy(alpha = 0.45f)
            active -> accent.copy(alpha = 0.92f)
            else -> IrisPalette.Border
        },
        label = "hudRim",
    )
    val fill by animateColorAsState(
        targetValue = if (active) IrisPalette.RaisedActive else IrisPalette.GlassFill,
        label = "hudFill",
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .pressScale(interaction)
                .luminousGlow(
                    color = accent,
                    enabled = active && enabled,
                    radius = 10.dp,
                    cornerRadius = 15.dp,
                    alpha = 0.52f,
                )
                .embossedSurface(
                    fill = fill,
                    borderColor = rim,
                    glowAccent = if (active && enabled) accent else null,
                    cornerRadius = 15.dp,
                    borderWidth = if (active) 1.25.dp else 0.9.dp,
                    pressed = pressed,
                )
                .clip(HudSquircle)
                .semantics {
                    contentDescription = description
                    if (stateLabel != null) stateDescription = stateLabel
                }
                .clickable(
                    enabled = enabled,
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = {
                        haptics.click(hapticsOn)
                        onClick()
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.orientedIcon().size(20.dp),
            )
            if (badge != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = (-2).dp, y = (-2).dp)
                        .background(
                            color = if (active) accent else IrisPalette.Surface,
                            shape = CapsuleShape,
                        )
                        .border(
                            0.7.dp,
                            if (active) IrisPalette.Void.copy(alpha = 0.4f) else IrisPalette.BorderStrong,
                            CapsuleShape,
                        )
                        .padding(horizontal = 3.5.dp, vertical = 0.5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = badge.uppercase(Locale.ROOT),
                        style = MaterialTheme.typography.labelSmall.copy(
                            color = if (active) IrisPalette.Void else IrisPalette.InkSecondary,
                            fontSize = 7.5.sp,
                            lineHeight = 9.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp,
                        ),
                    )
                }
            }
        }
        if (caption != null) {
            Text(
                text = caption.uppercase(Locale.ROOT),
                maxLines = 1,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = if (active) accent else IrisPalette.InkMuted,
                    fontSize = 8.5.sp,
                    letterSpacing = 0.5.sp,
                ),
            )
        }
    }
}

/**
 * Embossed organic squircle pill button for HUD metadata controls (pipeline, audio, timer, LUT, specs).
 */
@Composable
internal fun IrisPillButton(
    title: String,
    value: String,
    enabled: Boolean,
    highlight: Boolean = false,
    icon: ImageVector? = null,
    badge: String? = null,
    accent: Color = IrisPalette.Cyan,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fg by animateColorAsState(
        targetValue = when {
            !enabled -> IrisPalette.InkMuted
            highlight -> accent
            else -> IrisPalette.Ink
        },
        label = "tagFg",
    )
    val rim by animateColorAsState(
        targetValue = when {
            !enabled -> IrisPalette.Border.copy(alpha = 0.45f)
            highlight -> accent.copy(alpha = 0.85f)
            else -> IrisPalette.Border
        },
        label = "tagRim",
    )
    Box(
        modifier = Modifier
            .semantics {
                contentDescription = title
                stateDescription = listOfNotNull(value, badge).joinToString(" · ")
            }
            .pressScale(interaction)
            .luminousGlow(
                color = accent,
                enabled = highlight && enabled,
                radius = 9.dp,
                cornerRadius = 16.dp,
                alpha = 0.42f,
            )
            .embossedSurface(
                fill = if (highlight) IrisPalette.RaisedActive else IrisPalette.Raised,
                borderColor = rim,
                glowAccent = if (highlight && enabled) accent else null,
                cornerRadius = 16.dp,
                borderWidth = if (highlight) 1.15.dp else 0.9.dp,
                pressed = pressed,
            )
            .clip(HudSquircle)
            .sizeIn(minWidth = 48.dp, minHeight = 38.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.click(hapticsOn)
                    onClick()
                },
            )
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.orientedIcon(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(14.dp))
            } else if (highlight) {
                Box(Modifier.size(5.dp).background(accent.copy(alpha = if (enabled) 1f else 0.55f), CircleShape))
            }
            Text(
                text = value.uppercase(Locale.ROOT),
                modifier = if (badge != null) Modifier.widthIn(max = 120.dp) else Modifier,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontSize = 10.sp,
                    letterSpacing = 0.7.sp,
                    fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
                    textAlign = TextAlign.Center,
                ),
            )
            if (badge != null) {
                Text(
                    text = badge.uppercase(Locale.ROOT),
                    modifier = Modifier
                        .background(accent.copy(alpha = 0.18f), CapsuleShape)
                        .border(0.75.dp, accent.copy(alpha = 0.75f), CapsuleShape)
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                    style = MaterialTheme.typography.labelSmall.copy(
                        color = accent,
                        fontSize = 8.sp,
                        letterSpacing = 0.6.sp,
                    ),
                )
            }
        }
    }
}

/**
 * Tactile embossed squircle icon trigger (Settings, Close, Torch, Edit, Delete).
 */
@Composable
internal fun IrisIconButton(
    icon: ImageVector,
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    tint: Color? = null,
    accent: Color = IrisPalette.Cyan,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val activeAccent = tint ?: accent
    val fg = tint ?: when {
        !enabled -> IrisPalette.InkDim
        active -> activeAccent
        else -> IrisPalette.Ink
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .pressScale(interaction)
            .luminousGlow(
                color = activeAccent,
                enabled = active && enabled,
                radius = 8.dp,
                cornerRadius = 14.dp,
                alpha = 0.45f,
            )
            .embossedSurface(
                fill = if (active) IrisPalette.RaisedActive else IrisPalette.Raised.copy(alpha = 0.85f),
                borderColor = if (active) activeAccent.copy(alpha = 0.85f) else IrisPalette.Border,
                glowAccent = if (active && enabled) activeAccent else null,
                cornerRadius = 14.dp,
                borderWidth = if (active) 1.15.dp else 0.85.dp,
                pressed = pressed,
            )
            .clip(RoundedCornerShape(14.dp))
            .semantics { contentDescription = description }
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.click(hapticsOn)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.orientedIcon().size(18.dp),
        )
    }
}

/**
 * Organic rounded option row with luminous cyan indicator ring.
 */
@Composable
internal fun IrisRadioRow(
    label: String,
    selected: Boolean,
    note: String? = null,
    enabled: Boolean = true,
    accent: Color = IrisPalette.Cyan,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val fg = when {
        !enabled -> IrisPalette.InkDim
        selected -> IrisPalette.Ink
        else -> IrisPalette.InkSecondary
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .luminousGlow(
                color = accent,
                enabled = selected && enabled,
                radius = 7.dp,
                cornerRadius = 16.dp,
                alpha = 0.25f,
            )
            .embossedSurface(
                fill = if (selected) IrisPalette.RaisedActive else IrisPalette.Raised.copy(alpha = 0.65f),
                borderColor = if (selected) accent.copy(alpha = 0.78f) else IrisPalette.Border.copy(alpha = 0.75f),
                glowAccent = if (selected && enabled) accent else null,
                cornerRadius = 16.dp,
                borderWidth = if (selected) 1.1.dp else 0.8.dp,
                pressed = pressed,
            )
            .clip(HudSquircle)
            .semantics { contentDescription = label }
            .selectable(
                selected = selected,
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = {
                    haptics.click(hapticsOn)
                    onClick()
                },
            )
            .sizeIn(minHeight = 50.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .luminousGlow(accent, enabled = selected && enabled, radius = 5.dp, alpha = 0.6f, isCircle = true)
                    .border(
                        width = if (selected) 2.dp else 1.5.dp,
                        color = when {
                            !enabled -> IrisPalette.InkDim
                            selected -> accent
                            else -> IrisPalette.Muted
                        },
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    Box(Modifier.size(8.dp).background(accent, CircleShape))
                }
            }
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
                            color = accent,
                            fontSize = 9.sp,
                        ),
                    )
                }
            }
        }
    }
}

/**
 * Tactile Material You capsule switch with luminous glowing thumb.
 */
@Composable
internal fun BenchSwitch(checked: Boolean, accent: Color = IrisPalette.Cyan) {
    val trackBg by animateColorAsState(if (checked) accent.copy(alpha = 0.25f) else IrisPalette.Recessed, label = "swTrack")
    val thumbX by animateDpAsState(
        targetValue = if (checked) 22.dp else 4.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "swThumb",
    )
    val border by animateColorAsState(if (checked) accent else IrisPalette.BorderStrong, label = "swBorder")
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 26.dp)
            .luminousGlow(accent, enabled = checked, radius = 8.dp, cornerRadius = 13.dp, alpha = 0.45f)
            .background(trackBg, CapsuleShape)
            .border(1.1.dp, border, CapsuleShape),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .padding(start = thumbX)
                .size(18.dp)
                .luminousGlow(accent, enabled = checked, radius = 5.dp, alpha = 0.7f, isCircle = true)
                .background(
                    brush = if (checked) {
                        Brush.radialGradient(listOf(Color.White, accent))
                    } else {
                        Brush.verticalGradient(listOf(IrisPalette.InkSecondary, IrisPalette.Muted))
                    },
                    shape = CircleShape,
                ),
        )
    }
}

/**
 * Organic squircle action button with tactile embossed rim and luminous active glow.
 */
@Composable
internal fun IrisActionButton(
    label: String,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    primary: Boolean = true,
    destructive: Boolean = false,
    description: String = label,
    accent: Color = IrisPalette.Cyan,
    onClick: () -> Unit,
) {
    val haptics = rememberTactileHaptics()
    val hapticsOn = DialFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val effectiveAccent = if (destructive) IrisPalette.Coral else accent
    val fill = when {
        !enabled -> IrisPalette.Raised.copy(alpha = 0.55f)
        destructive -> IrisPalette.CoralSoft
        primary -> effectiveAccent
        else -> IrisPalette.Raised
    }
    val rim = when {
        !enabled -> IrisPalette.Border
        destructive -> IrisPalette.Coral.copy(alpha = 0.85f)
        primary -> effectiveAccent
        else -> IrisPalette.BorderStrong
    }
    val fg = when {
        !enabled -> IrisPalette.InkDim
        destructive -> IrisPalette.Coral
        primary -> IrisPalette.Void
        else -> IrisPalette.Ink
    }
    Box(
        modifier = Modifier
            .semantics { contentDescription = description }
            .pressScale(interaction)
            .luminousGlow(
                color = effectiveAccent,
                enabled = enabled && (primary || destructive),
                radius = 10.dp,
                cornerRadius = 18.dp,
                alpha = if (primary) 0.45f else 0.32f,
            )
            .embossedSurface(
                fill = fill,
                borderColor = rim,
                glowAccent = if (enabled && destructive) IrisPalette.Coral else null,
                cornerRadius = 18.dp,
                borderWidth = 1.dp,
                pressed = pressed,
            )
            .clip(FrameRadius)
            .sizeIn(minWidth = 68.dp, minHeight = 44.dp)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptics.click(hapticsOn)
                    onClick()
                },
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.orientedIcon(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            }
            Text(
                text = label.uppercase(Locale.ROOT),
                style = MaterialTheme.typography.labelMedium.copy(
                    color = fg,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.9.sp,
                ),
            )
        }
    }
}
