package dev.iris.viewfinder

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraPreset
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.ColorProfile
import dev.iris.camera.LightPaintBlendMode
import dev.iris.camera.TimelapseProfile

internal fun presetNameError(input: String, presets: List<CameraPreset>, editing: String?): String? {
    val name = input.trim()
    return when {
        name.isBlank() -> "Enter a name"
        name.length > CameraPreset.MAX_NAME_LENGTH -> "Use up to ${CameraPreset.MAX_NAME_LENGTH} characters"
        name.any(Char::isISOControl) -> "Use a single line"
        presets.any { it.id != editing && it.name.equals(name, ignoreCase = true) } -> "Name already in use"
        else -> null
    }
}

internal fun CameraPreset.summary() = buildList {
    when (mode) {
        CameraMode.PHOTO -> when (captureMode) {
            CaptureMode.RAW_DNG -> add("DNG")
            CaptureMode.CLEAN_JPEG -> add(if (lutBakeIn && activeLutId != null) "JPEG + LUT" else "JPEG")
            CaptureMode.RAW_BURST -> {
                add("DNG ×${burstLimit ?: "∞"}")
                if (burstBracketEvStep > 0) add("±${burstBracketEvStep.toString().removeSuffix(".0")} EV")
            }
        }
        CameraMode.VIDEO -> {
            add(videoPipeline.label(false))
            if (openGate) add("Open Gate")
            add(when (videoProfile) {
                ColorProfile.LOG -> "S-Log3"
                ColorProfile.HLG_10BIT -> "HLG"
                ColorProfile.REC_709 -> "Rec. 709"
            })
            add("${targetFps}p")
        }
        CameraMode.TIMELAPSE -> {
            add("Timelapse ${timelapseIntervalMs / 1000}s")
            add(if (timelapseProfile == TimelapseProfile.LOG_10BIT) "10-bit Log" else "Rec. 709")
        }
        CameraMode.LIGHT_PAINT -> add(if (lightPaintBlendMode == LightPaintBlendMode.LIGHTEN) "Lighten" else "Additive")
    }
    manual3A.iso?.let { add("ISO $it") }
    manual3A.exposureTimeNs?.let { add(it.shutter()) }
}.joinToString(" · ")

@Composable
internal fun PresetSheet(state: CameraState, send: (CameraIntent) -> Unit, dismiss: () -> Unit) {
    val presets = state.presets
    var editing by remember { mutableStateOf<CameraPreset?>(null) }
    var deleting by remember { mutableStateOf<CameraPreset?>(null) }
    var pending by remember { mutableStateOf<CameraIntent.Preset?>(null) }
    val available = !state.presetBusy && !state.busy && pending == null
    // The store may publish busy and success before the next composition. Check the actual result.
    LaunchedEffect(presets, pending, state.presetBusy, state.presetError) {
        val action = pending ?: return@LaunchedEffect
        if (state.presetBusy) return@LaunchedEffect
        val done = when (action) {
            is CameraIntent.SaveCurrentAsPreset -> presets.any { !it.isStarter && it.name == action.name }
            is CameraIntent.RenamePreset -> presets.any { it.id == action.id && it.name == action.newName }
            is CameraIntent.DeletePreset -> presets.none { it.id == action.id }
            is CameraIntent.ApplyPreset -> true
        }
        if (done) {
            pending = null
            editing = null
            deleting = null
            if (action is CameraIntent.SaveCurrentAsPreset) dismiss()
        } else if (state.presetError != null) pending = null
    }
    fun submit(intent: CameraIntent.Preset) {
        pending = intent
        send(intent)
    }
    CameraSheet("Presets", dismiss) {
        val edit = editing
        val remove = deleting
        val dialogFocus = LocalFocusManager.current
        if (remove != null) {
            BasicText("Delete “${remove.name}”?", Modifier.fillMaxWidth().padding(10.dp),
                style = ActionLabel.copy(textAlign = TextAlign.Start, fontSize = 16.sp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                SheetAction("Cancel", available, Secondary) { deleting = null }
                SheetAction("Delete", available, Alert, "Confirm delete preset") {
                    submit(CameraIntent.DeletePreset(remove.id))
                }
            }
        } else {
            PresetNameEditor(edit, presets, available,
                cancel = { dialogFocus.clearFocus(); editing = null },
                save = { name ->
                    dialogFocus.clearFocus()
                    submit(if (edit == null) CameraIntent.SaveCurrentAsPreset(name) else CameraIntent.RenamePreset(edit.id, name))
                })
        }
        state.presetError?.let { BasicText(it, Modifier.padding(8.dp), style = Mono.copy(color = Alert)) }
        if (remove == null && edit == null) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                for (starter in listOf(false, true)) {
                    val items = presets.filter { it.isStarter == starter }
                    if (items.isEmpty()) continue
                    BasicText(if (starter) "STARTERS" else "MY PRESETS", Modifier.padding(start = 8.dp, top = 14.dp),
                        style = Mono.copy(color = Accent, fontSize = 11.sp))
                    items.forEach { preset -> key(preset.id) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).semantics { contentDescription = preset.name }
                                .clickable(available, role = Role.Button, onClickLabel = "Apply preset") {
                                    dismiss()
                                    send(CameraIntent.ApplyPreset(preset.id))
                                }.sizeIn(minHeight = 56.dp).padding(8.dp), verticalArrangement = Arrangement.Center) {
                                BasicText(preset.name, style = ActionLabel.copy(fontSize = 15.sp, textAlign = TextAlign.Start),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                BasicText(preset.summary(), style = Mono.copy(color = Secondary, fontSize = 11.sp),
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (!starter) {
                                SheetAction("Rename", available, Color.White, "Rename ${preset.name}") { editing = preset }
                                SheetAction("Delete", available, Alert, "Delete ${preset.name}") {
                                    dialogFocus.clearFocus()
                                    deleting = preset
                                }
                            }
                        }
                    } }
                }
            }
        }
    }
}

@Composable
private fun PresetNameEditor(
    editing: CameraPreset?, presets: List<CameraPreset>, available: Boolean, cancel: () -> Unit, save: (String) -> Unit,
) {
    var field by remember(editing) {
        val initial = editing?.name.orEmpty()
        mutableStateOf(TextFieldValue(initial, TextRange(0, initial.length)))
    }
    val focus = remember { FocusRequester() }
    LaunchedEffect(editing) { if (editing != null) focus.requestFocus() }
    val name = field.text.trim()
    val error = presetNameError(field.text, presets, editing?.id)
    val valid = available && error == null && name != editing?.name
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(field, { field = it }, Modifier.weight(1f).focusRequester(focus)
            .semantics { contentDescription = "Preset name" }
            .border(1.dp, Divider, RoundedCornerShape(12.dp)).sizeIn(minHeight = 48.dp).padding(horizontal = 12.dp),
            enabled = available, singleLine = true, textStyle = Mono.copy(fontSize = 14.sp), cursorBrush = SolidColor(Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { if (valid) save(name) }),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (field.text.isEmpty()) BasicText(if (editing == null) "Name current setup" else "Preset name",
                        style = Mono.copy(color = Secondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    inner()
                }
            })
        if (editing != null) SheetAction("Cancel", available, Secondary, action = cancel)
        SheetAction(if (editing == null) "Save" else "Rename", valid,
            description = if (editing == null) "Save preset" else "Confirm rename preset") { save(name) }
    }
    if (field.text.isNotEmpty() && error != null) BasicText(error, Modifier.fillMaxWidth().padding(6.dp),
        style = Mono.copy(color = Alert))
}
