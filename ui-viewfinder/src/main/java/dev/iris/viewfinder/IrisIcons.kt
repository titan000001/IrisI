package dev.iris.viewfinder

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Custom Tactile Material You iconography on a 24x24 viewport.
 * Consistent ~2.1–2.2dp rounded strokes with soft organic joins matching the reference spec.
 */
internal object IrisIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private fun ImageVector.Builder.stroke(
        width: Float = 2.1f,
        block: PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }

    private fun ImageVector.Builder.filled(
        fillType: PathFillType = PathFillType.NonZero,
        block: PathBuilder.() -> Unit,
    ) {
        path(
            fill = SolidColor(Color.White),
            pathFillType = fillType,
            pathBuilder = block,
        )
    }

    val Sensitivity = icon("Sensitivity") {
        stroke {
            moveTo(3f, 19f); lineTo(3f, 16f)
            moveTo(9f, 19f); lineTo(9f, 12f)
            moveTo(15f, 19f); lineTo(15f, 8f)
            moveTo(21f, 19f); lineTo(21f, 4f)
        }
    }

    /** Torch beam cone ON */
    val TorchOn: ImageVector by lazy {
        icon("IrisTorchOn") {
            stroke(2.0f) {
                moveTo(8f, 4f); lineTo(16f, 4f)
                lineTo(14.5f, 9f); lineTo(9.5f, 9f); close()
                moveTo(9.5f, 9f); lineTo(9.5f, 18.5f)
                arcTo(2.5f, 2.5f, 0f, false, false, 14.5f, 18.5f)
                lineTo(14.5f, 9f)
                moveTo(12f, 13f); lineTo(12f, 14.5f)
            }
            stroke(1.6f) {
                moveTo(7f, 1.5f); lineTo(6f, 0.5f)
                moveTo(12f, 1.2f); lineTo(12f, 0.2f)
                moveTo(17f, 1.5f); lineTo(18f, 0.5f)
            }
        }
    }

    /** Torch beam cone OFF (slashed) */
    val TorchOff: ImageVector by lazy {
        icon("IrisTorchOff") {
            stroke(2.0f) {
                moveTo(8f, 4.5f); lineTo(16f, 4.5f)
                lineTo(14.5f, 9f); lineTo(9.5f, 9f); close()
                moveTo(9.5f, 9f); lineTo(9.5f, 18.5f)
                arcTo(2.5f, 2.5f, 0f, false, false, 14.5f, 18.5f)
                lineTo(14.5f, 9f)
            }
            stroke(2.1f) {
                moveTo(4f, 4f); lineTo(20f, 20f)
            }
        }
    }

    /** Self-timer circular stopwatch */
    val Timer: ImageVector by lazy {
        icon("IrisTimer") {
            stroke(2.0f) {
                moveTo(9.5f, 3f); lineTo(14.5f, 3f)
                moveTo(12f, 3f); lineTo(12f, 5.5f)
                moveTo(17.5f, 6.5f); lineTo(19.2f, 4.8f)
                moveTo(12f, 5.5f)
                arcTo(7.5f, 7.5f, 0f, true, true, 11.99f, 5.5f)
                close()
                moveTo(12f, 13f); lineTo(15f, 10f)
            }
        }
    }

    /** 3x3 Rule of Thirds grid */
    val Grid3x3: ImageVector by lazy {
        icon("IrisGrid3x3") {
            stroke(1.8f) {
                // Rounded outer frame
                moveTo(6f, 4f); lineTo(18f, 4f)
                quadTo(20f, 4f, 20f, 6f); lineTo(20f, 18f)
                quadTo(20f, 20f, 18f, 20f); lineTo(6f, 20f)
                quadTo(4f, 20f, 4f, 18f); lineTo(4f, 6f)
                quadTo(4f, 4f, 6f, 4f); close()
                moveTo(9.5f, 4f); lineTo(9.5f, 20f)
                moveTo(14.5f, 4f); lineTo(14.5f, 20f)
                moveTo(4f, 9.5f); lineTo(20f, 9.5f)
                moveTo(4f, 14.5f); lineTo(20f, 14.5f)
            }
        }
    }

    /** Golden ratio spiral */
    val GoldenSpiral: ImageVector by lazy {
        icon("IrisGoldenSpiral") {
            stroke(1.85f) {
                moveTo(6f, 4.5f); lineTo(18f, 4.5f)
                quadTo(20f, 4.5f, 20f, 6.5f); lineTo(20f, 17.5f)
                quadTo(20f, 19.5f, 18f, 19.5f); lineTo(6f, 19.5f)
                quadTo(4f, 19.5f, 4f, 17.5f); lineTo(4f, 6.5f)
                quadTo(4f, 4.5f, 6f, 4.5f); close()
                moveTo(13.5f, 4.5f); lineTo(13.5f, 19.5f)
                moveTo(13.5f, 12.5f); lineTo(20f, 12.5f)
                moveTo(4f, 19.5f); quadTo(4f, 4.5f, 13.5f, 4.5f)
                quadTo(20f, 4.5f, 20f, 12.5f)
                quadTo(20f, 19.5f, 13.5f, 19.5f)
                quadTo(10f, 19.5f, 10f, 15.5f)
            }
        }
    }

    /** Interactive gyroscope horizon leveler */
    val Level: ImageVector by lazy {
        icon("IrisLevel") {
            stroke(2.0f) {
                moveTo(3f, 12f); lineTo(8.5f, 12f)
                moveTo(15.5f, 12f); lineTo(21f, 12f)
                moveTo(12f, 8.5f)
                arcTo(3.5f, 3.5f, 0f, true, true, 11.99f, 8.5f)
                close()
                moveTo(12f, 5f); lineTo(12f, 6.8f)
                moveTo(12f, 17.2f); lineTo(12f, 19f)
            }
            filled {
                moveTo(12f, 10.6f)
                arcTo(1.4f, 1.4f, 0f, true, true, 11.99f, 10.6f)
                close()
            }
        }
    }

    /** Crosshair reticle */
    val Crosshair: ImageVector by lazy {
        icon("IrisCrosshair") {
            stroke(2.0f) {
                moveTo(12f, 5.5f)
                arcTo(6.5f, 6.5f, 0f, true, true, 11.99f, 5.5f)
                close()
                moveTo(12f, 2.5f); lineTo(12f, 7.5f)
                moveTo(12f, 16.5f); lineTo(12f, 21.5f)
                moveTo(2.5f, 12f); lineTo(7.5f, 12f)
                moveTo(16.5f, 12f); lineTo(21.5f, 12f)
            }
            filled {
                moveTo(12f, 10.6f)
                arcTo(1.4f, 1.4f, 0f, true, true, 11.99f, 10.6f)
                close()
            }
        }
    }

    /** Histogram stepped luma bars */
    val Histogram: ImageVector by lazy {
        icon("IrisHistogram") {
            stroke(2.1f) {
                moveTo(4f, 19f); lineTo(20f, 19f)
                moveTo(6f, 19f); lineTo(6f, 13f)
                moveTo(10f, 19f); lineTo(10f, 7f)
                moveTo(14f, 19f); lineTo(14f, 10f)
                moveTo(18f, 19f); lineTo(18f, 5f)
            }
        }
    }

    /** Highlight zebras (diagonal hatched organic box) */
    val Zebra: ImageVector by lazy {
        icon("IrisZebra") {
            stroke(1.9f) {
                moveTo(6.5f, 4.5f); lineTo(17.5f, 4.5f)
                quadTo(19.5f, 4.5f, 19.5f, 6.5f); lineTo(19.5f, 17.5f)
                quadTo(19.5f, 19.5f, 17.5f, 19.5f); lineTo(6.5f, 19.5f)
                quadTo(4.5f, 19.5f, 4.5f, 17.5f); lineTo(4.5f, 6.5f)
                quadTo(4.5f, 4.5f, 6.5f, 4.5f); close()
                moveTo(5f, 11.5f); lineTo(11.5f, 5f)
                moveTo(5.5f, 17.5f); lineTo(17.5f, 5.5f)
                moveTo(11.5f, 19f); lineTo(19f, 11.5f)
            }
        }
    }

    /** Focus peaking sparkles inside organic brackets */
    val FocusPeaking: ImageVector by lazy {
        icon("IrisFocusPeaking") {
            stroke(2.0f) {
                moveTo(4f, 8.5f); lineTo(4f, 6f); quadTo(4f, 4f, 6f, 4f); lineTo(8.5f, 4f)
                moveTo(15.5f, 4f); lineTo(18f, 4f); quadTo(20f, 4f, 20f, 6f); lineTo(20f, 8.5f)
                moveTo(20f, 15.5f); lineTo(20f, 18f); quadTo(20f, 20f, 18f, 20f); lineTo(15.5f, 20f)
                moveTo(8.5f, 20f); lineTo(6f, 20f); quadTo(4f, 20f, 4f, 18f); lineTo(4f, 15.5f)
            }
            filled {

                moveTo(12f, 7f)
                quadTo(12.8f, 11.2f, 17f, 12f)
                quadTo(12.8f, 12.8f, 12f, 17f)
                quadTo(11.2f, 12.8f, 7f, 12f)
                quadTo(11.2f, 11.2f, 12f, 7f)
                close()
            }
        }
    }

    /** Exposure compensation (+/- diagonal split square) */
    val EvBadge: ImageVector by lazy {
        icon("IrisEvBadge") {
            stroke(1.9f) {
                moveTo(6.5f, 4.5f); lineTo(17.5f, 4.5f)
                quadTo(19.5f, 4.5f, 19.5f, 6.5f); lineTo(19.5f, 17.5f)
                quadTo(19.5f, 19.5f, 17.5f, 19.5f); lineTo(6.5f, 19.5f)
                quadTo(4.5f, 19.5f, 4.5f, 17.5f); lineTo(4.5f, 6.5f)
                quadTo(4.5f, 4.5f, 6.5f, 4.5f); close()
                moveTo(5.5f, 18.5f); lineTo(18.5f, 5.5f)
                // Plus top-left
                moveTo(7.3f, 8.8f); lineTo(10.7f, 8.8f)
                moveTo(9f, 7.1f); lineTo(9f, 10.5f)
                // Minus bottom-right
                moveTo(13.3f, 15.4f); lineTo(16.7f, 15.4f)
            }
        }
    }

    /** AE/AF lock inside corner brackets */
    val FocusLock: ImageVector by lazy {
        icon("IrisFocusLock") {
            stroke(1.9f) {
                moveTo(3.5f, 8.5f); lineTo(3.5f, 5.8f); quadTo(3.5f, 3.5f, 5.8f, 3.5f); lineTo(8.5f, 3.5f)
                moveTo(15.5f, 3.5f); lineTo(18.2f, 3.5f); quadTo(20.5f, 3.5f, 20.5f, 5.8f); lineTo(20.5f, 8.5f)
                moveTo(20.5f, 15.5f); lineTo(20.5f, 18.2f); quadTo(20.5f, 20.5f, 18.2f, 20.5f); lineTo(15.5f, 20.5f)
                moveTo(8.5f, 20.5f); lineTo(5.8f, 20.5f); quadTo(3.5f, 20.5f, 3.5f, 18.2f); lineTo(3.5f, 15.5f)
                // Padlock body
                moveTo(9.2f, 11.5f); lineTo(14.8f, 11.5f)
                quadTo(15.8f, 11.5f, 15.8f, 12.5f); lineTo(15.8f, 16f)
                quadTo(15.8f, 17f, 14.8f, 17f); lineTo(9.2f, 17f)
                quadTo(8.2f, 17f, 8.2f, 16f); lineTo(8.2f, 12.5f)
                quadTo(8.2f, 11.5f, 9.2f, 11.5f); close()
                // Shackle
                moveTo(9.8f, 11.5f); lineTo(9.8f, 9.6f)
                arcTo(2.2f, 2.2f, 0f, false, true, 14.2f, 9.6f)
                lineTo(14.2f, 11.5f)
            }
        }
    }

    /** Unlocked bracket icon */
    val FocusUnlock: ImageVector by lazy {
        icon("IrisFocusUnlock") {
            stroke(1.9f) {
                moveTo(3.5f, 8.5f); lineTo(3.5f, 5.8f); quadTo(3.5f, 3.5f, 5.8f, 3.5f); lineTo(8.5f, 3.5f)
                moveTo(15.5f, 3.5f); lineTo(18.2f, 3.5f); quadTo(20.5f, 3.5f, 20.5f, 5.8f); lineTo(20.5f, 8.5f)
                moveTo(20.5f, 15.5f); lineTo(20.5f, 18.2f); quadTo(20.5f, 20.5f, 18.2f, 20.5f); lineTo(15.5f, 20.5f)
                moveTo(8.5f, 20.5f); lineTo(5.8f, 20.5f); quadTo(3.5f, 20.5f, 3.5f, 18.2f); lineTo(3.5f, 15.5f)
                moveTo(9.2f, 11.5f); lineTo(14.8f, 11.5f)
                quadTo(15.8f, 11.5f, 15.8f, 12.5f); lineTo(15.8f, 16f)
                quadTo(15.8f, 17f, 14.8f, 17f); lineTo(9.2f, 17f)
                quadTo(8.2f, 17f, 8.2f, 16f); lineTo(8.2f, 12.5f)
                quadTo(8.2f, 11.5f, 9.2f, 11.5f); close()
                moveTo(9.8f, 11.5f); lineTo(9.8f, 9.4f)
                arcTo(2.2f, 2.2f, 0f, false, true, 13.8f, 8.6f)
            }
        }
    }

    /** Daylight sun icon (WB) */
    val WbSun: ImageVector by lazy {
        icon("IrisWbSun") {
            stroke(2.0f) {
                moveTo(12f, 8.2f)
                arcTo(3.8f, 3.8f, 0f, true, true, 11.99f, 8.2f); close()
                moveTo(12f, 3.2f); lineTo(12f, 5.2f)
                moveTo(12f, 18.8f); lineTo(12f, 20.8f)
                moveTo(3.2f, 12f); lineTo(5.2f, 12f)
                moveTo(18.8f, 12f); lineTo(20.8f, 12f)
                moveTo(5.8f, 5.8f); lineTo(7.2f, 7.2f)
                moveTo(16.8f, 16.8f); lineTo(18.2f, 18.2f)
                moveTo(5.8f, 18.2f); lineTo(7.2f, 16.8f)
                moveTo(16.8f, 7.2f); lineTo(18.2f, 5.8f)
            }
        }
    }

    /** Cloudy icon (WB) */
    val WbCloud: ImageVector by lazy {
        icon("IrisWbCloud") {
            stroke(2.0f) {
                moveTo(7.5f, 17.5f); lineTo(17f, 17.5f)
                arcTo(3.5f, 3.5f, 0f, false, false, 17.3f, 10.5f)
                arcTo(5f, 5f, 0f, false, false, 7.8f, 9.5f)
                arcTo(3.6f, 3.6f, 0f, false, false, 7.5f, 17.5f)
                close()
            }
        }
    }

    /** Tungsten bulb icon (WB) */
    val WbTungsten: ImageVector by lazy {
        icon("IrisWbTungsten") {
            stroke(2.0f) {
                moveTo(9.5f, 16.5f); lineTo(14.5f, 16.5f)
                moveTo(10.2f, 19.5f); lineTo(13.8f, 19.5f)
                moveTo(9.5f, 14.5f)
                arcTo(5.2f, 5.2f, 0f, true, true, 14.5f, 14.5f)
                lineTo(14.2f, 16.5f)
                moveTo(9.8f, 16.5f); lineTo(9.5f, 14.5f)
            }
        }
    }

    /** Fluorescent tube icon (WB) */
    val WbFluorescent: ImageVector by lazy {
        icon("IrisWbFluorescent") {
            stroke(2.0f) {
                moveTo(6f, 10f); lineTo(18f, 10f)
                quadTo(19.5f, 10f, 19.5f, 12f)
                quadTo(19.5f, 14f, 18f, 14f)
                lineTo(6f, 14f)
                quadTo(4.5f, 14f, 4.5f, 12f)
                quadTo(4.5f, 10f, 6f, 10f); close()
                moveTo(12f, 4.5f); lineTo(12f, 6.8f)
                moveTo(7.5f, 6f); lineTo(8.5f, 7.5f)
                moveTo(16.5f, 6f); lineTo(15.5f, 7.5f)
                moveTo(12f, 17.2f); lineTo(12f, 19.5f)
                moveTo(7.5f, 18f); lineTo(8.5f, 16.5f)
                moveTo(16.5f, 18f); lineTo(15.5f, 16.5f)
            }
        }
    }

    /** Aperture / Iris blades icon (LUT / Pro / Settings accent) */
    val Aperture: ImageVector by lazy {
        icon("IrisAperture") {
            stroke(1.9f) {
                moveTo(12f, 3.2f)
                arcTo(8.8f, 8.8f, 0f, true, true, 11.99f, 3.2f); close()
                moveTo(14.3f, 8f); lineTo(20f, 17.5f)
                moveTo(9.7f, 8f); lineTo(19.2f, 8f)
                moveTo(7.4f, 12f); lineTo(12.2f, 3.5f)
                moveTo(9.7f, 16f); lineTo(4f, 6.5f)
                moveTo(14.3f, 16f); lineTo(4.8f, 16f)
                moveTo(16.6f, 12f); lineTo(11.8f, 20.5f)
            }
        }
    }

    /** Multi-lens optical concentric mark */
    val OpticalRings: ImageVector by lazy {
        icon("IrisOpticalRings") {
            stroke(2.0f) {
                moveTo(12f, 4.5f)
                arcTo(7.5f, 7.5f, 0f, true, true, 11.99f, 4.5f); close()
                moveTo(12f, 8.2f)
                arcTo(3.8f, 3.8f, 0f, true, true, 11.99f, 8.2f); close()
            }
        }
    }

    /** Action gear / settings with subtle rounded teeth */
    val Settings: ImageVector by lazy {
        icon("IrisSettings") {
            stroke(2.0f) {
                moveTo(12f, 8.5f)
                arcTo(3.5f, 3.5f, 0f, true, true, 11.99f, 8.5f); close()
                moveTo(19.2f, 12f)
                lineTo(21f, 10.7f); lineTo(19.5f, 8f); lineTo(17.5f, 8.5f)
                lineTo(15.6f, 6.7f); lineTo(16f, 4.6f); lineTo(13.2f, 3.2f); lineTo(12f, 4.8f)
                lineTo(10.8f, 3.2f); lineTo(8f, 4.6f); lineTo(8.4f, 6.7f)
                lineTo(6.5f, 8.5f); lineTo(4.5f, 8f); lineTo(3f, 10.7f); lineTo(4.8f, 12f)
                lineTo(3f, 13.3f); lineTo(4.5f, 16f); lineTo(6.5f, 15.5f)
                lineTo(8.4f, 17.3f); lineTo(8f, 19.4f); lineTo(10.8f, 20.8f); lineTo(12f, 19.2f)
                lineTo(13.2f, 20.8f); lineTo(16f, 19.4f); lineTo(15.6f, 17.3f)
                lineTo(17.5f, 15.5f); lineTo(19.5f, 16f); lineTo(21f, 13.3f); close()
            }
        }
    }

    /** Preset drawer (gear + quick stack motif) */
    val Presets: ImageVector by lazy {
        icon("IrisPresets") {
            stroke(2.0f) {
                moveTo(5f, 7f); lineTo(19f, 7f)
                moveTo(5f, 12f); lineTo(19f, 12f)
                moveTo(5f, 17f); lineTo(19f, 17f)
            }
            filled {
                moveTo(9f, 5.2f); arcTo(1.8f, 1.8f, 0f, true, true, 8.99f, 5.2f); close()
                moveTo(15.5f, 10.2f); arcTo(1.8f, 1.8f, 0f, true, true, 15.49f, 10.2f); close()
                moveTo(10.5f, 15.2f); arcTo(1.8f, 1.8f, 0f, true, true, 10.49f, 15.2f); close()
            }
        }
    }

    /** Audio mic icon */
    val Mic: ImageVector by lazy {
        icon("IrisMic") {
            stroke(2.0f) {
                moveTo(9.2f, 6.5f)
                arcTo(2.8f, 2.8f, 0f, false, true, 14.8f, 6.5f)
                lineTo(14.8f, 11.5f)
                arcTo(2.8f, 2.8f, 0f, false, true, 9.2f, 11.5f); close()
                moveTo(6.2f, 11.5f)
                arcTo(5.8f, 5.8f, 0f, false, false, 17.8f, 11.5f)
                moveTo(12f, 17.3f); lineTo(12f, 20.5f)
                moveTo(9f, 20.5f); lineTo(15f, 20.5f)
            }
        }
    }

    /** Rounded close cross */
    val Close: ImageVector by lazy {
        icon("IrisClose") {
            stroke(2.2f) {
                moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
            }
        }
    }

    /** Rounded checkmark */
    val Check: ImageVector by lazy {
        icon("IrisCheck") {
            stroke(2.3f) {
                moveTo(5.2f, 12.5f); lineTo(10f, 17.3f); lineTo(19f, 7.2f)
            }
        }
    }

    /** Aspect ratio frame icon */
    val AspectRatio: ImageVector by lazy {
        icon("IrisAspectRatio") {
            stroke(1.9f) {
                moveTo(5f, 6f); lineTo(19f, 6f)
                quadTo(21f, 6f, 21f, 8f); lineTo(21f, 16f)
                quadTo(21f, 18f, 19f, 18f); lineTo(5f, 18f)
                quadTo(3f, 18f, 3f, 16f); lineTo(3f, 8f)
                quadTo(3f, 6f, 5f, 6f); close()
                moveTo(7f, 11.5f); lineTo(7f, 9f); lineTo(9.5f, 9f)
                moveTo(17f, 12.5f); lineTo(17f, 15f); lineTo(14.5f, 15f)
            }
        }
    }

    /** Chevron right */
    val ChevronRight: ImageVector by lazy {
        icon("IrisChevronRight") {
            stroke(2.2f) {
                moveTo(9.5f, 6f); lineTo(15.5f, 12f); lineTo(9.5f, 18f)
            }
        }
    }

    /** Edit pen */
    val Edit: ImageVector by lazy {
        icon("IrisEdit") {
            stroke(2.0f) {
                moveTo(14.8f, 5.2f); lineTo(18.8f, 9.2f)
                moveTo(5f, 19f); lineTo(6.2f, 14f); lineTo(16.2f, 4f)
                quadTo(17.5f, 2.8f, 19f, 4.3f)
                lineTo(19.7f, 5f)
                quadTo(21.2f, 6.5f, 20f, 7.8f)
                lineTo(10f, 17.8f); close()
            }
        }
    }

    /** Delete bin */
    val Delete: ImageVector by lazy {
        icon("IrisDelete") {
            stroke(2.0f) {
                moveTo(4.5f, 6.5f); lineTo(19.5f, 6.5f)
                moveTo(9.5f, 4f); lineTo(14.5f, 4f)
                moveTo(6.8f, 6.5f); lineTo(7.6f, 18.2f)
                quadTo(7.8f, 20f, 9.6f, 20f); lineTo(14.4f, 20f)
                quadTo(16.2f, 20f, 16.4f, 18.2f); lineTo(17.2f, 6.5f)
                moveTo(10.3f, 10.5f); lineTo(10.5f, 16f)
                moveTo(13.7f, 10.5f); lineTo(13.5f, 16f)
            }
        }
    }

    /** Share node */
    val Share: ImageVector by lazy {
        icon("IrisShare") {
            stroke(2.0f) {
                moveTo(17f, 3.8f); arcTo(2.4f, 2.4f, 0f, true, true, 16.99f, 3.8f); close()
                moveTo(6.5f, 9.6f); arcTo(2.4f, 2.4f, 0f, true, true, 6.49f, 9.6f); close()
                moveTo(17f, 15.4f); arcTo(2.4f, 2.4f, 0f, true, true, 16.99f, 15.4f); close()
                moveTo(8.7f, 10.8f); lineTo(14.8f, 7.2f)
                moveTo(8.7f, 13.2f); lineTo(14.8f, 16.8f)
            }
        }
    }

    /** Play triangle */
    val Play: ImageVector by lazy {
        icon("IrisPlay") {
            stroke(2.0f) {
                moveTo(8f, 5.5f); lineTo(18.5f, 12f); lineTo(8f, 18.5f); close()
            }
        }
    }

    /** Open external */
    val OpenExternal: ImageVector by lazy {
        icon("IrisOpenExternal") {
            stroke(2.0f) {
                moveTo(13.5f, 4.5f); lineTo(19.5f, 4.5f); lineTo(19.5f, 10.5f)
                moveTo(19.5f, 4.5f); lineTo(10.5f, 13.5f)
                moveTo(17f, 14f); lineTo(17f, 17.5f)
                quadTo(17f, 19.5f, 15f, 19.5f); lineTo(6.5f, 19.5f)
                quadTo(4.5f, 19.5f, 4.5f, 17.5f); lineTo(4.5f, 9f)
                quadTo(4.5f, 7f, 6.5f, 7f); lineTo(10f, 7f)
            }
        }
    }

    /** Shutter speed / Stopwatch mini icon for dual dial center */
    val ShutterDial: ImageVector by lazy {
        icon("IrisShutterDial") {
            stroke(2.0f) {
                moveTo(9.5f, 2.8f); lineTo(14.5f, 2.8f)
                moveTo(12f, 2.8f); lineTo(12f, 5.2f)
                moveTo(12f, 5.2f); arcTo(7.4f, 7.4f, 0f, true, true, 11.99f, 5.2f); close()
                moveTo(12f, 12.6f); lineTo(15.2f, 9.4f)
            }
        }
    }

    /** ISO light-sensitivity sensor gauge icon */
    val IsoBadge: ImageVector by lazy {
        icon("IrisIsoBadge") {
            stroke(1.75f) {
                moveTo(5.5f, 4.5f); lineTo(18.5f, 4.5f)
                quadTo(20.5f, 4.5f, 20.5f, 6.5f); lineTo(20.5f, 17.5f)
                quadTo(20.5f, 19.5f, 18.5f, 19.5f); lineTo(5.5f, 19.5f)
                quadTo(3.5f, 19.5f, 3.5f, 17.5f); lineTo(3.5f, 6.5f)
                quadTo(3.5f, 4.5f, 5.5f, 4.5f); close()
                moveTo(7f, 16.5f); lineTo(17f, 7.5f)
                moveTo(7f, 9f); lineTo(10.5f, 9f)
                moveTo(8.75f, 7.25f); lineTo(8.75f, 10.75f)
                moveTo(13.5f, 15.2f); lineTo(17f, 15.2f)
            }
        }
    }

    /** Distinct RAW sensor chip icon with Bayer mosaic nodes */
    val RawSensor: ImageVector by lazy {
        icon("IrisRawSensor") {
            stroke(1.8f) {
                moveTo(7f, 5.5f); lineTo(17f, 5.5f)
                quadTo(18.5f, 5.5f, 18.5f, 7f); lineTo(18.5f, 17f)
                quadTo(18.5f, 18.5f, 17f, 18.5f); lineTo(7f, 18.5f)
                quadTo(5.5f, 18.5f, 5.5f, 17f); lineTo(5.5f, 7f)
                quadTo(5.5f, 5.5f, 7f, 5.5f); close()
                moveTo(9.5f, 2.8f); lineTo(9.5f, 5.5f)
                moveTo(14.5f, 2.8f); lineTo(14.5f, 5.5f)
                moveTo(9.5f, 18.5f); lineTo(9.5f, 21.2f)
                moveTo(14.5f, 18.5f); lineTo(14.5f, 21.2f)
                moveTo(2.8f, 9.5f); lineTo(5.5f, 9.5f)
                moveTo(2.8f, 14.5f); lineTo(5.5f, 14.5f)
                moveTo(18.5f, 9.5f); lineTo(21.2f, 9.5f)
                moveTo(18.5f, 14.5f); lineTo(21.2f, 14.5f)
            }
            filled {
                moveTo(9.2f, 9.2f); arcTo(1.2f, 1.2f, 0f, true, true, 9.19f, 9.2f); close()
                moveTo(14.8f, 9.2f); arcTo(1.2f, 1.2f, 0f, true, true, 14.79f, 9.2f); close()
                moveTo(9.2f, 14.8f); arcTo(1.2f, 1.2f, 0f, true, true, 9.19f, 14.8f); close()
                moveTo(14.8f, 14.8f); arcTo(1.2f, 1.2f, 0f, true, true, 14.79f, 14.8f); close()
            }
        }
    }

    /** Distinct LUT color-grading overlapping triad icon */
    val LutGrade: ImageVector by lazy {
        icon("IrisLutGrade") {
            stroke(1.75f) {
                moveTo(12f, 4.2f); arcTo(4.6f, 4.6f, 0f, true, true, 11.99f, 4.2f); close()
                moveTo(8.1f, 10.9f); arcTo(4.6f, 4.6f, 0f, true, true, 8.09f, 10.9f); close()
                moveTo(15.9f, 10.9f); arcTo(4.6f, 4.6f, 0f, true, true, 15.89f, 10.9f); close()
            }
        }
    }

    /** Star outline for unfavorited LUTs */
    val StarOutline: ImageVector by lazy {
        icon("IrisStarOutline") {
            stroke(1.85f) {
                moveTo(12f, 3.2f)
                lineTo(14.7f, 8.7f)
                lineTo(20.8f, 9.6f)
                lineTo(16.4f, 13.9f)
                lineTo(17.4f, 20f)
                lineTo(12f, 17.1f)
                lineTo(6.6f, 20f)
                lineTo(7.6f, 13.9f)
                lineTo(3.2f, 9.6f)
                lineTo(9.3f, 8.7f)
                close()
            }
        }
    }

    /** Filled star for favorited LUTs */
    val StarFilled: ImageVector by lazy {
        icon("IrisStarFilled") {
            filled {
                moveTo(12f, 3.2f)
                lineTo(14.7f, 8.7f)
                lineTo(20.8f, 9.6f)
                lineTo(16.4f, 13.9f)
                lineTo(17.4f, 20f)
                lineTo(12f, 17.1f)
                lineTo(6.6f, 20f)
                lineTo(7.6f, 13.9f)
                lineTo(3.2f, 9.6f)
                lineTo(9.3f, 8.7f)
                close()
            }
        }
    }
}
