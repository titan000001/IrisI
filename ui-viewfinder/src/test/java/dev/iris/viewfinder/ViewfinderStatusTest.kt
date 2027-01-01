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
        assertEquals("SLOG3…", video.profileLabel())
        assertEquals("SLOG3!", video.copy(logAccepted = false).profileLabel())
        assertEquals("SLOG3", video.copy(logAccepted = true).profileLabel())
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
}
