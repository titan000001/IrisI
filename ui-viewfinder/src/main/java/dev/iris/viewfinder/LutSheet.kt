package dev.iris.viewfinder

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoPipelineMode

private enum class Sheet { PIPELINE, LUT }

internal fun CameraState.canBake() = activeLut != null && when (mode) {
    CameraMode.LIGHT_PAINT, CameraMode.TIMELAPSE -> false
    CameraMode.PHOTO -> capture.mode == CaptureMode.CLEAN_JPEG
    CameraMode.VIDEO -> video.settings?.option?.profile == ColorProfile.REC_709
}

@Composable
internal fun LookPills(state: CameraState, send: (CameraIntent) -> Unit) {
    val idle = state.video.phase == RecordingPhase.IDLE && !state.capture.inFlight && !state.capture.bursting
    val option = state.video.settings?.option?.takeIf { state.mode == CameraMode.VIDEO }
    var sheet by remember(state.selectedKey, state.mode, idle) { mutableStateOf<Sheet?>(null) }
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (option != null && state.gpuAvailable) {
            Pill("Pipeline", option.pipeline.label(option.main10), idle, option.pipeline == VideoPipelineMode.RAW_ISP) {
                sheet = Sheet.PIPELINE
            }
        }
        val sound = state.activeLens?.video?.audio
        val audio = state.video.settings?.audio
        if (option != null && sound != null && sound.sources.isNotEmpty() && audio != null) {
            AudioPill(sound, audio, idle, send)
        }
        if (!state.gpuAvailable) return@Row
        val name = state.activeLut?.name
        val badge = if (state.canBake() && state.lutBakeIn) "BAKE" else "PREVIEW"
        Pill("LUT", name ?: "LUT OFF", idle, name != null, badge.takeIf { name != null }) { sheet = Sheet.LUT }
    }
    when (sheet) {
        Sheet.PIPELINE -> PickerDialog("Pipeline", { sheet = null }) {
            val options = state.activeLens?.video?.options.orEmpty()
            Group("Video source") {
                for (pipeline in VideoPipelineMode.entries) {
                    val available = options.filter { it.pipeline == pipeline }
                    val supported = available.isNotEmpty()
                    val tenBit = if (pipeline == option?.pipeline) option.main10 else available.any { it.main10 }
                    Choice(pipeline.label(tenBit), pipeline == option?.pipeline,
                        note = if (supported) null else "Unavailable on this lens", enabled = supported) {
                        sheet = null
                        if (pipeline != option?.pipeline) send(CameraIntent.SetPipeline(pipeline))
                    }
                }
            }
        }
        Sheet.LUT -> LutSheet(state, send) { sheet = null }
        null -> Unit
    }
}

@Composable
private fun LutSheet(state: CameraState, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    PickerDialog("LUT", dismiss) {
        Group("Look") {
            Choice("Off", state.activeLut == null) { send(CameraIntent.SelectLut(null)) }
            state.luts.forEach { lut ->
                Choice(lut.name, state.activeLut == lut) {
                    if (state.activeLut != lut) send(CameraIntent.SelectLut(lut))
                }
            }
        }
        BasicText("Import .cube", Modifier.fillMaxWidth().clickable(role = Role.Button) {
            dismiss()
            send(CameraIntent.PickLut)
        }.padding(horizontal = 10.dp, vertical = 14.dp), style = TextStyle(color = Accent, fontSize = 15.sp))
        BasicText("Import batch (.cube)", Modifier.fillMaxWidth().clickable(role = Role.Button) {
            dismiss()
            send(CameraIntent.PickLuts)
        }.padding(horizontal = 10.dp, vertical = 14.dp), style = TextStyle(color = Accent, fontSize = 15.sp))
        if (state.activeLut != null) Group("Output") {
            val allowed = state.canBake()
            val baked = allowed && state.lutBakeIn
            Choice("Preview only", !baked) { send(CameraIntent.SetLutBakeIn(false)) }
            Choice("Bake in", baked, "Rec. 709 video and clean JPEG only", enabled = allowed) {
                send(CameraIntent.SetLutBakeIn(true))
            }
        }
    }
}
