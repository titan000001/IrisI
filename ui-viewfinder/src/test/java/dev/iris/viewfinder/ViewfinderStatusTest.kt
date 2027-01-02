package dev.iris.viewfinder

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import dev.iris.camera.AudioSettings
import dev.iris.camera.CameraMode
import dev.iris.camera.CaptureStatus
import dev.iris.camera.CreativePhase
import dev.iris.camera.CreativeStatus
import dev.iris.camera.CameraPreset
import dev.iris.camera.CameraState
import dev.iris.camera.CameraTelemetry
import dev.iris.camera.CaptureMode
import dev.iris.camera.CaptureTelemetry
import dev.iris.camera.ColorProfile
import dev.iris.camera.DeviceLevelState
import dev.iris.camera.Dimensions
import dev.iris.camera.Facing
import dev.iris.camera.GpuTelemetry
import dev.iris.camera.LensPill
import dev.iris.camera.LensRoute
import dev.iris.camera.ManualControls
import dev.iris.camera.PreviewSpec
import dev.iris.camera.RecordingPhase
import dev.iris.camera.VideoOption
import dev.iris.camera.VideoPipelineMode
import dev.iris.camera.VideoSettings
import dev.iris.camera.VideoStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewfinderStatusTest {
    @Test fun afDisplayNamesAndRouteChanges() {
        assertEquals(listOf("PASSIVE", "SCAN", "LOCKED", "IDLE"),
            listOf("PASSIVE_FOCUSED", "PASSIVE_SCAN", "FOCUSED_LOCKED", "INACTIVE").map(::compactAf))
        val mic = dev.iris.camera.AudioInput(42, "External #42", listOf(48000))
        val caps = dev.iris.camera.AudioCapabilities(inputs = listOf(mic))
        assertEquals(mic, caps.preferredInput("External #15"))
        assertNull(caps.preferredInput("Other #42"))
        assertNull(caps.copy(inputs = listOf(mic, mic.copy(id = 43, name = "External #43"))).preferredInput("External #15"))
    }
    private val size = Dimensions(128, 96)
    private val route = LensRoute.DirectOpen("fixture", listOf(size), null)
    private val option = VideoOption(size, true, 30, ColorProfile.LOG, "fixture", "video/hevc", 1..10,
        route, main10 = true)
    private val video = VideoStatus(VideoSettings(option, 8, AudioSettings()))

    @Test fun openingAnotherPanelReplacesThePreviousEditorAndTheSameTapDismisses() {
        val panels = listOf(FinderPanel.Monitor, FinderPanel.Source, FinderPanel.Format,
            FinderPanel.Zoom, FinderPanel.Timer, FinderPanel.Telemetry) + FinderPanel.Manual.entries
        for (first in panels) {
            assertEquals(first, null.toggle(first))
            assertNull(first.toggle(first))
            for (other in panels.filter { it != first }) assertEquals(other, first.toggle(other))
        }
    }

    @Test fun precisionZoomIncludesFractionalEndpointsAndMonotonicTicks() {
        for (limit in listOf(1.01f, 1.2f, 2f, 3.57f, 8f, 29.75f, 100f)) {
            val ticks = ZoomTicks(limit)
            assertEquals(1f, ticks.ratio(0), 0f)
            assertEquals(limit, ticks.ratio(ticks.last), 0f)
            for (index in 1..ticks.last) {
                assertTrue(ticks.ratio(index) > ticks.ratio(index - 1))
                assertEquals(index, ticks.index(ticks.ratio(index)))
            }
        }
    }

    @Test fun captureHidesSetupButRecordingStillAllowsLiveAdjustments() {
        val photo = CameraState()
        assertTrue(photo.setupAvailable)
        val recording = photo.copy(mode = CameraMode.VIDEO, video = video.copy(phase = RecordingPhase.RECORDING))
        assertFalse(recording.setupAvailable)
        assertTrue(recording.liveAdjustments)
        for (state in listOf(photo.copy(countdownSec = 2), photo.copy(presetBusy = true),
            photo.copy(capture = CaptureStatus(bursting = true)), photo.copy(capture = CaptureStatus(inFlight = true)),
            recording.copy(video = video.copy(phase = RecordingPhase.STOPPING)),
            photo.copy(mode = CameraMode.LIGHT_PAINT, creative = CreativeStatus(phase = CreativePhase.PAUSED)),
            photo.copy(mode = CameraMode.TIMELAPSE, creative = CreativeStatus(phase = CreativePhase.ACTIVE)))) {
            assertFalse(state.setupAvailable)
            assertFalse(state.liveAdjustments)
        }
    }

    @Test fun compactSummariesFollowModeAndConfiguredOutput() {
        val state = CameraState(telemetry = CameraTelemetry("lens", null, null, null, Dimensions(256, 192)),
            capture = CaptureStatus(CaptureMode.CLEAN_JPEG, outputSize = size))
        assertEquals("128×96", state.statusFields().format)
        assertEquals("JPEG", state.formatSummary())
        assertEquals("Burst ×3 AEB", state.copy(capture = CaptureStatus(CaptureMode.RAW_BURST,
            burstLimit = 3, burstBracketEvStep = 1f)).formatSummary())
        assertEquals("1s · Log", state.copy(mode = CameraMode.TIMELAPSE).formatSummary())
        assertEquals("Lighten", state.copy(mode = CameraMode.LIGHT_PAINT).formatSummary())
        assertEquals("Log…", video.profileLabel())
        assertEquals("Log!", video.copy(logAccepted = false).profileLabel())
        assertEquals("Log", video.copy(logAccepted = true).profileLabel())
        assertNull(state.copy(mode = CameraMode.VIDEO).formatSummary())
    }

    @Test fun headerExposureRequiresAnObservedResult() {
        val state = CameraState(controls = ManualControls(iso = 1600, exposureTimeNs = 4_000_000_000))
        assertFalse(state.telemetryExpanded)
        assertEquals("—", state.statusFields().iso)
        assertEquals("—", state.statusFields().shutter)
        val sensor = CameraTelemetry("fixture", null, null, null, size,
            capture = CaptureTelemetry(iso = 200, exposureTimeNs = 8_333_333))
        val fields = state.copy(telemetry = sensor).statusFields()
        assertEquals("PHOTO", fields.mode)
        assertEquals("128×96", fields.format)
        assertEquals("200", fields.iso)
        assertEquals("1/120s", fields.shutter)
    }

    @Test fun shutterControlSeparatesLongStillTargetFromCappedLiveReadout() {
        assertEquals("SS 4s", shutterTab(4_000_000_000, 33_330_682))
        assertEquals("SS 1/20s", shutterTab(50_000_000, 33_330_682))
        assertEquals("SS", shutterTab(33_333_333, 33_330_682))
        assertEquals("SS", shutterTab(null, 33_330_682))
        assertEquals("SS", shutterTab(4_000_000_000, null))
        assertEquals("8.3s", 8_310_343_667L.shutterLabel())
        assertEquals("4s", 4_000_000_000L.shutterLabel())
        assertEquals("1/60", 16_666_667L.shutterLabel())
    }

    @Test fun compactVideoLabelsPreserveBitDepthInStatusBar() {
        assertEquals("4K", Dimensions(3840, 2160).compactVideoPixels())
        assertEquals("1080p", Dimensions(1920, 1080).compactVideoPixels())
        assertEquals("720p", Dimensions(1280, 720).compactVideoPixels())
        assertEquals("2560×1920", Dimensions(2560, 1920).compactVideoPixels())
    }

    @Test fun compactFormatFollowsLiveDepthAndDropsOnlyWarnDuringVideo() {
        val state = CameraState(mode = CameraMode.VIDEO, video = video, batteryPercent = 72)
        assertEquals("OG 128×96 30p 10b", state.statusFields().format)
        val output = Dimensions(64, 48)
        val gpu = GpuTelemetry(VideoPipelineMode.CLEAN_GPU, size, output, 12, 3, 11f, 8, ColorProfile.REC_709, false)
        val active = state.copy(video = video.copy(gpu = gpu, phase = RecordingPhase.RECORDING))
        assertEquals("OG 64×48 30p 8b", active.statusFields().format)
        assertTrue(active.statusFields().warning)
        assertEquals("↓3 72%", active.statusFields().health)
        assertFalse(state.copy(video = video.copy(gpu = gpu)).statusFields().warning)
        assertFalse(active.copy(mode = CameraMode.PHOTO).statusFields().warning)
    }

    @Test fun batteryAndCreativeModesOmitMissingMetadata() {
        assertNull(CameraState(batteryPercent = -1).statusFields().battery)
        assertNull(CameraState(batteryPercent = 101).statusFields().battery)
        assertTrue(CameraState(batteryPercent = 15).statusFields().lowBattery)
        assertFalse(CameraState(batteryPercent = 16).statusFields().lowBattery)
        val paint = CameraState(mode = CameraMode.LIGHT_PAINT, preview = PreviewSpec(size, null, Facing.BACK, size))
        assertEquals("128×96", paint.statusFields().format)
        val lapse = paint.copy(mode = CameraMode.TIMELAPSE).statusFields()
        assertEquals("LAPSE", lapse.mode)
        assertEquals("128×96 24p", lapse.format)
    }

    @Test fun interruptedAnimationsCrossZeroAlongTheShortestArc() {
        assertEquals(360f, nearestRotation(270f, 0), .001f)
        assertEquals(-90f, nearestRotation(0f, 270), .001f)
        assertEquals(450f, nearestRotation(338.5f, 90), .001f)
        assertEquals(-720f, nearestRotation(-787f, 0), .001f)
    }

    @Test fun levelIsRelativeToEachDisplayQuadrantWithoutAlteringTelemetry() {
        listOf(0f to 0, 90f to 270, -90f to 90, -180f to 180).forEach { (roll, degrees) ->
            val source = DeviceLevelState(roll + .5f, .8f, false)
            val adjusted = source.relativeTo(degrees)
            assertEquals(.5f, adjusted.rollDegrees, .001f)
            assertTrue(adjusted.isLevel)
            assertFalse(source.isLevel)
            assertFalse(source.copy(pitchDegrees = 1.5f).relativeTo(degrees).isLevel)
            assertFalse(source.copy(rollDegrees = roll - 1.5f).relativeTo(degrees).isLevel)
        }
    }

    @Test fun videoSetupLocksExplainWhyChangesAreUnavailable() {
        assertNull(RecordingPhase.IDLE.videoSetupLockReason())
        assertEquals("Stop recording to change video settings", RecordingPhase.RECORDING.videoSetupLockReason())
        assertEquals("Saving recording · wait to change video settings", RecordingPhase.STOPPING.videoSetupLockReason())

        val idle = CameraState(mode = CameraMode.VIDEO, video = video)
        assertNull(idle.videoSetupLockReason())
        assertEquals(RecordingPhase.RECORDING.videoSetupLockReason(),
            idle.copy(video = video.copy(phase = RecordingPhase.RECORDING)).videoSetupLockReason())
        assertEquals(RecordingPhase.STOPPING.videoSetupLockReason(),
            idle.copy(video = video.copy(phase = RecordingPhase.STOPPING)).videoSetupLockReason())
        assertEquals("Wait for the current capture to finish",
            idle.copy(capture = CaptureStatus(inFlight = true)).videoSetupLockReason())
        assertEquals("Wait for the current capture to finish",
            idle.copy(capture = CaptureStatus(bursting = true)).videoSetupLockReason())
    }

    @Test fun bitratePickerEstimatesVideoBytesPerMinuteInDecimalUnits() {
        assertNull(0.bytesPerMinute())
        assertNull((-1).bytesPerMinute())
        assertEquals(375_000_000L, 50_000_000.bytesPerMinute())
        assertEquals("375.0 MB", 50_000_000.bytesPerMinute()!!.fileSize())
        assertEquals("7.5 MB", 1_000_000.bytesPerMinute()!!.fileSize())
        assertEquals("7.50 GB", 1_000_000_000.bytesPerMinute()!!.fileSize())
    }
}

class PresetSheetTest {
    private val preset = CameraPreset("saved", "Night Test")
    private val library = listOf(preset, CameraPreset("starter", "Light Painting", isStarter = true))

    @Test fun savingAndRenamingMatchTheStoreNameRules() {
        assertNotNull(presetNameError("  ", library, null))
        assertNotNull(presetNameError("two\nlines", library, null))
        assertNotNull(presetNameError("Night TEST  ", library, null))
        assertNotNull(presetNameError(" light painting", library, preset.id))
        assertNull(presetNameError(" Night Test ", library, preset.id))
        assertNull(presetNameError("ঘুম", library, null))
        val longest = "A".repeat(CameraPreset.MAX_NAME_LENGTH)
        assertNull(presetNameError(longest, library, null))
        assertNotNull(presetNameError(longest + "B", library, null))
    }

    @Test fun burstAndVideoRowsDescribeTheStoredRig() {
        assertEquals("DNG ×3 · ±2 EV", preset.copy(captureMode = CaptureMode.RAW_BURST, burstLimit = 3,
            burstBracketEvStep = 2f).summary())
        assertEquals("RAW ISP · Open Gate · S-Log3 · 30p", preset.copy(mode = CameraMode.VIDEO, openGate = true,
            videoPipeline = VideoPipelineMode.RAW_ISP, videoProfile = ColorProfile.LOG).summary())
        assertEquals("DNG · ISO 400 · 4s", preset.copy(manual3A = ManualControls(400, 4_000_000_000)).summary())
        assertEquals("Lighten", preset.copy(mode = CameraMode.LIGHT_PAINT).summary())
        assertEquals("Timelapse 5s · 10-bit Log", preset.copy(mode = CameraMode.TIMELAPSE,
            timelapseIntervalMs = 5000).summary())
    }

    @Test fun stillBadgeOnlyAdvertisesAnActualBake() {
        val look = preset.copy(activeLutId = "asset", lutBakeIn = true)
        assertEquals("DNG", look.summary())
        assertEquals("JPEG + LUT", look.copy(captureMode = CaptureMode.CLEAN_JPEG).summary())
        assertEquals("JPEG", look.copy(captureMode = CaptureMode.CLEAN_JPEG, lutBakeIn = false).summary())
    }
}

class QuickReviewTest {
    private val window = Size(400f, 400f)
    private val center = Offset(200f, 200f)

    @Test fun badgeRequiresActualVideoBitDepthOrRawIdentity() {
        assertEquals("DNG", reviewBadge("still.DNG", "image/*", false, null))
        assertEquals("DNG", reviewBadge("still", "image/x-adobe-dng", false, null))
        assertNull(reviewBadge("still.jpg", "image/jpeg", false, 10))
        assertEquals("VID", reviewBadge("10bit.mp4", "video/mp4", true, null))
        assertEquals("VID", reviewBadge("clip.mp4", "video/mp4", true, 8))
        assertEquals("10-BIT", reviewBadge("clip.mp4", "video/mp4", true, 10))
    }

    @Test fun fileSizeUsesDecimalUnitsAndSkipsUnavailableValues() {
        assertNull((-1L).fileSize())
        assertNull(0L.fileSize())
        assertEquals("900 B", 900L.fileSize())
        assertEquals("8.5 KB", 8_500L.fileSize())
        assertEquals("6.4 MB", 6_400_000L.fileSize())
        assertEquals("5.12 GB", 5_120_000_000L.fileSize())
    }

    @Test fun pinchPreservesTheImagePointUnderTheFingers() {
        val gesture = ReviewTransform().change(window, window, Offset(100f, 150f), Offset(4f, 3f), 2f)
        assertEquals(Offset(104f, 53f), gesture.offset)
        assertEquals(2f, gesture.zoom, .001f)
        assertEquals(ReviewTransform(), gesture.change(window, window, center, Offset.Zero, .25f))
    }

    @Test fun letterboxBarsNeverBecomePanSpace() {
        val wide = Size(1200f, 300f)
        val moved = ReviewTransform().change(window, wide, center, Offset(900f, -900f), 2f)
        assertEquals(Offset(200f, 0f), moved.offset)
        val deep = moved.change(window, wide, center, Offset(-9999f, 9999f), 20f)
        assertEquals(8f, deep.zoom, .001f)
        assertEquals(Offset(-1400f, 200f), deep.offset)
        assertEquals(deep, deep.change(Size.Zero, wide, center, Offset.Zero, 1f))
    }

    @Test fun thermalLabelReportsOnlyModerateOrHigher() {
        assertNull(thermalLabel(null))
        assertNull(thermalLabel(0))
        assertNull(thermalLabel(1))
        assertEquals("THERMAL MOD", thermalLabel(2))
        assertEquals("THERMAL HIGH", thermalLabel(3))
        assertEquals("THERMAL CRIT", thermalLabel(4))
    }

    @Test fun widerLensPillFindsNextWiderUnlockedLens() {
        val pills = listOf(
            LensPill("3", "0.6×", selected = false),
            LensPill("2", "1×", selected = true),
            LensPill("4", "4.8×", selected = false),
        )
        val base = CameraState(mode = CameraMode.VIDEO, lensPills = pills)
        assertEquals("3", base.widerLensPill()?.key)
        assertNull(base.copy(video = VideoStatus(lensSelectionLocked = true)).widerLensPill())
        assertNull(base.copy(mode = CameraMode.PHOTO).widerLensPill())
        val onWide = base.copy(lensPills = listOf(
            LensPill("3", "0.6×", selected = true),
            LensPill("2", "1×", selected = false),
        ))
        assertNull(onWide.widerLensPill())
    }

    @Test fun unifiedZoomRoutesAcrossAllOpticalLensesWithHysteresis() {
        val stops = listOf(
            OpticalZoomStop("3", "0.6×", 0.6f, 4f),
            OpticalZoomStop("2", "1×", 1.0f, 4f),
            OpticalZoomStop("4", "4.8×", 4.8f, 4f),
        )
        // Switching forward from ultrawide -> main -> tele
        assertEquals(ZoomRoute.SwitchLens("2", 1.05f), routeUnifiedZoom(stops, "3", 1.05f, hysteresis = 0.03f))
        val stayWide = routeUnifiedZoom(stops, "3", 1.01f, hysteresis = 0.03f) as ZoomRoute.Digital
        assertEquals(1.01f / 0.6f, stayWide.factor, 0.001f)
        assertEquals(ZoomRoute.SwitchLens("4", 5.0f / 4.8f), routeUnifiedZoom(stops, "2", 5.0f, hysteresis = 0.03f))
        val stayMain = routeUnifiedZoom(stops, "2", 4.85f, hysteresis = 0.03f) as ZoomRoute.Digital
        assertEquals(4.0f, stayMain.factor, 0.001f) // clamped to active digitalLimit=4f
        // Switching backward from tele -> main -> ultrawide PRESERVES matching FOV!
        val backToMain = routeUnifiedZoom(stops, "4", 4.6f, hysteresis = 0.03f) as ZoomRoute.SwitchLens
        assertEquals("2", backToMain.key)
        assertEquals(4.0f, backToMain.handoffLocalZoom, 0.001f) // clamped to 1x lens digitalLimit=4f (no snap to 1.0x!)
        val stayTele = routeUnifiedZoom(stops, "4", 4.75f, hysteresis = 0.03f) as ZoomRoute.Digital
        assertEquals(1.0f, stayTele.factor, 0.001f)
        val backToWide = routeUnifiedZoom(stops, "2", 0.94f, hysteresis = 0.03f) as ZoomRoute.SwitchLens
        assertEquals("3", backToWide.key)
        assertEquals(0.94f / 0.6f, backToWide.handoffLocalZoom, 0.001f) // lands at ~1.57x on 0.6x lens!
        // Effective display zoom reflects active lens magnification
        assertEquals(0.6f, effectiveDisplayZoom(stops, "3", 1.0f), 0.001f)
        assertEquals(2.4f, effectiveDisplayZoom(stops, "2", 2.4f), 0.001f)
        assertEquals(7.2f, effectiveDisplayZoom(stops, "4", 1.5f), 0.001f)
        // Log-spaced ticks are strictly monotonic and label every optical stop
        val ticks = UnifiedZoomTicks(stops)
        assertTrue(ticks.labels.contains("0.6×"))
        assertTrue(ticks.labels.contains("1×"))
        assertTrue(ticks.labels.contains("4.8×"))
        for (i in 1..ticks.last) assertTrue(ticks.ratio(i) > ticks.ratio(i - 1))
    }

    @Test fun aspectRatioLabelsAndCropPercentagesAreAccurate() {
        val sensor = Dimensions(4080, 3072) // ~4:3
        val uhd = Dimensions(3840, 2160)   // 16:9
        val fhd = Dimensions(1920, 1080)
        assertEquals("4:3", sensor.aspectTag())
        assertEquals("16:9", uhd.aspectTag())
        assertEquals("4K", uhd.shortTier())
        assertEquals("1080p", fhd.shortTier())
        assertEquals(0, sensor.aspectCropPercent(sensor))
        assertTrue(uhd.aspectCropPercent(sensor) in 24..26)
        val dummyRoute = LensRoute.DirectOpen("2", listOf(uhd), 90)
        val openGateOpt = VideoOption(
            size = sensor,
            openGate = true,
            fps = 30,
            profile = ColorProfile.REC_709,
            encoderName = "c2.test.hevc",
            mime = "video/hevc",
            bitrateRange = 10_000_000..100_000_000,
            route = dummyRoute,
        )
        val uhdOpt = openGateOpt.copy(size = uhd, inputSize = uhd, openGate = false)
        assertEquals("Full", openGateOpt.ratioKey())
        assertEquals("16:9", uhdOpt.ratioKey())
        assertEquals("16:9 · 4K", uhdOpt.pillLabel())
        assertTrue(openGateOpt.pillLabel().startsWith("Full 4:3"))
        assertEquals("3072p", openGateOpt.resolutionBadge())
        assertEquals("1440p", openGateOpt.copy(size = Dimensions(1920, 1440)).resolutionBadge())
        assertEquals("1080p", openGateOpt.copy(size = Dimensions(1440, 1080)).resolutionBadge())
        assertEquals("720p", openGateOpt.copy(size = Dimensions(960, 720)).resolutionBadge())
        assertEquals("4K", uhdOpt.resolutionBadge())
        assertEquals("1836p", uhdOpt.copy(size = Dimensions(3264, 1836)).resolutionBadge())
        assertEquals("360p", uhdOpt.copy(size = Dimensions(640, 360)).resolutionBadge())
        assertEquals("< 1 Mbps", 1.bitrateBoundLabel())
        assertEquals("120 Mbps", 120_000_000.bitrateBoundLabel())
    }
}
