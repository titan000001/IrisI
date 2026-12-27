package dev.iris.camera

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** Matching raw IDs to optical roles never changes their ordered Camera2 routing plans. */
internal class OpticalLenses(map: LensCapabilityMap) {
    private val physical = map.lenses.filter { it.routes.isNotEmpty() }
    private data class Group(val ratio: Float?, val label: String, val members: List<LensCapabilities>)
    private val groups = Facing.entries.flatMap { facing ->
        val primary = map.primaryByFacing[facing] ?: return@flatMap emptyList()
        // Prefer the full sensor to any in-sensor crop with the same lens. A missing field of view
        // cannot justify a zoom label. Keep unknown cameras independently accessible by key.
        val members = physical.filter { it.facing == facing }.sortedWith(
            compareByDescending<LensCapabilities> { it.key == primary.key }
                .thenByDescending { it.sensorSizeMm?.width }
                .thenByDescending { it.activeArray?.area }
                .thenByDescending { it.rawSensorSupported }
                .thenByDescending { it.supportsManualExposure }
        )
        if (facing == Facing.FRONT) return@flatMap listOf(Group(1f, "Front", members))
        if (facing != Facing.BACK) return@flatMap members.map { lens ->
            val side = if (facing == Facing.EXTERNAL) "External" else "Camera"
            Group(null, if (members.size == 1) side else "$side ${lens.key}", listOf(lens))
        }
        val clusters = mutableListOf<MutableList<LensCapabilities>>()
        for (lens in members) {
            val match = clusters.find { sameOptic(lens, it.first(), primary) }
            if (match == null) clusters.add(mutableListOf(lens)) else match.add(lens)
        }
        clusters.map { group ->
            val ratio = group.first().ratioTo(primary)
            val label = ratio?.label() ?: if (clusters.size == 1) "Rear" else "Rear ${group.first().key}"
            Group(ratio, label, group)
        }.sortedBy { it.ratio ?: Float.MAX_VALUE }
    }

    fun pills(mode: CameraMode, all: Boolean, selectedKey: String?): List<LensPill> {
        if (all) return physical.filter { it.supports(mode) }.map { LensPill(it.key, it.key, it.key == selectedKey) }
        return groups.mapNotNull { group ->
            val selected = group.members.find { it.key == selectedKey && it.supports(mode) }
            val lens = selected ?: group.members.find { it.supports(mode) } ?: return@mapNotNull null
            LensPill(lens.key, group.label, selected != null)
        }
    }

    fun role(lens: LensCapabilities): LensRole {
        val group = groups.firstOrNull { group -> group.members.any { it.key == lens.key } }
        return LensRole(lens.facing, group?.ratio ?: 1f, lens.key)
    }

    /** A recycled camera ID on another device can describe an entirely different angle or facing. */
    fun ranked(role: LensRole): List<LensCapabilities> {
        val ratio = role.opticalRatio.takeIf { it.isFinite() && it > 0f } ?: 1f
        return groups.sortedWith(compareBy<Group> { it.members.first().facing != role.facing }
            .thenBy { it.members.first().facing }.thenBy { group ->
                val desired = if (group.members.first().facing == role.facing) ratio else 1f
                val hinted = group.members.any { it.key == role.physicalKey }
                val error = group.ratio?.let { abs(ln(it / desired)) } ?: Float.MAX_VALUE
                if (hinted && (group.ratio == null || error < 0.05f)) -1f else error
            }).flatMap { group -> group.members.sortedBy { it.key != role.physicalKey } }
    }

    private fun sameOptic(a: LensCapabilities, b: LensCapabilities, primary: LensCapabilities): Boolean {
        val af = a.focal() ?: return false
        val bf = b.focal() ?: return false
        if (abs(af / bf - 1f) <= 0.01f) return true
        val ar = a.ratioTo(primary) ?: return false
        val br = b.ratioTo(primary) ?: return false
        return abs(ar / br - 1f) <= 0.025f || ar.label() == br.label()
    }

    private fun LensCapabilities.focal() = focalLengthsMm.singleOrNull()?.takeIf { it.isFinite() && it > 0f }

    // Ratio of focal length / active sensor width approximates the relative horizontal field of view.
    // Fall back to raw focal length ratios only when the physical dimensions are absent.
    private fun LensCapabilities.ratioTo(primary: LensCapabilities): Float? {
        val base = primary.focal() ?: return null
        val focal = focal() ?: return null
        val primaryWidth = primary.sensorSizeMm?.width
        val width = sensorSizeMm?.width
        val scale = if (primaryWidth != null && width != null && primaryWidth > 0f && width > 0f)
            primaryWidth / width else 1f
        return (focal / base * scale).takeIf { it.isFinite() && it > 0f }
    }

    private fun Float.label(): String {
        val tenths = (this * 10f).roundToInt().coerceAtLeast(1)
        return if (tenths % 10 == 0) "${tenths / 10}×" else "${tenths / 10}.${tenths % 10}×"
    }
}

/** Called serially by the controller's state combiner. Telemetry frames reuse a small immutable list. */
internal class LensPillCache(private val log: (String) -> Unit) {
    private var map: LensCapabilityMap? = null
    private var mode: CameraMode? = null
    private var all = false
    private var selected: String? = null
    private var locked: VideoOption? = null
    private var result: List<LensPill> = emptyList()

    fun get(state: CameraState, showAll: Boolean): List<LensPill> {
        val recording = state.video.settings?.option?.takeIf { state.video.phase == RecordingPhase.RECORDING }
        if (locked != recording || map !== state.map || mode != state.mode || all != showAll || selected != state.selectedKey) {
            locked = recording
            map = state.map
            mode = state.mode
            all = showAll
            selected = state.selectedKey
            result = state.map.optics.pills(state.mode, all, selected).map { pill ->
                val lens = state.map.lenses.first { it.key == pill.key }
                if (recording == null || pill.selected || lens.producers(recording).isNotEmpty()) pill
                else pill.copy(unavailable = if (recording.pipeline == VideoPipelineMode.RAW_ISP)
                    "No RAW at this rate" else "Profile or fps unavailable")
            }
            if (result.isNotEmpty()) log("Lens pills mode=$mode all=$all selected=$selected " +
                result.joinToString { "${it.label}[${it.key}]" })
        }
        return result
    }
}
