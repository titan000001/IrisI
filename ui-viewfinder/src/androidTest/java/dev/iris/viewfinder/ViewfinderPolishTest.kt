package dev.iris.viewfinder

import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import dev.iris.camera.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ViewfinderPolishTest {
    @get:Rule val ui = createAndroidComposeRule<ComponentActivity>()
    private val size = Dimensions(1280, 720)
    private val route = LensRoute.DirectOpen("fixture", listOf(size), 90)
    private val option = VideoOption(size, false, 30, ColorProfile.REC_709, "fixture", "video/hevc", 1_000_000..100_000_000, route)
    private val audio = AudioCapabilities(listOf(AudioInput(42, "Test mic", listOf(48000))),
        listOf(MicSource.MIC), listOf(48000), listOf(192000))
    private val lens = LensCapabilities("fixture", null, null, Facing.FRONT, emptyList(), size, listOf(route),
        true, emptySet(), null, null, flashAvailable = true, jpegSupported = true,
        manual = ManualCapabilities(true, 100..800, 1000L..10000000L, supportsAeLock = true, supportsAfLock = true,
            aeCompensationRange = -3..3, aeCompensationStep = 1f, maxAfRegions = 1),
        video = VideoCapabilities(listOf(option, option.copy(size = Dimensions(1920, 1080))), audio = audio))
    private val base = CameraState(phase = CameraPhase.STREAMING, map = LensCapabilityMap(listOf(lens)),
        capture = CaptureStatus(availableModes = CaptureMode.entries.toSet()),
        selectedKey = lens.key, activeLens = lens, gpuAvailable = true, preview = PreviewSpec(size, 90, lens.facing),
        video = VideoStatus(VideoSettings(option, 50_000_000, AudioSettings()), levels = List(2) { AudioLevel(-12f, -24f) }))

    private fun node(label: String) = ui.onNodeWithContentDescription(label)
    private fun bounds(tag: String) = ui.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test fun recordingPinchZoomDoesNotMeterOrDismissManualControls() {
        val state = mutableStateOf(base.copy(mode = CameraMode.VIDEO, activeLens = lens.copy(maxDigitalZoom = 2f),
            video = base.video.copy(phase = RecordingPhase.RECORDING)))
        val sent = mutableListOf<CameraIntent>()
        ui.setContent { Viewfinder(state.value, { event ->
            sent.add(event)
            if (event is CameraIntent.SetVideoZoom) {
                state.value = state.value.copy(video = state.value.video.copy(zoomTarget = event.factor))
            }
        }) }
        fun spread() = ui.onNodeWithTag("PreviewStage").performTouchInput {
            down(0, percentOffset(.4f, .35f))
            down(1, percentOffset(.6f, .35f))
            for (i in 1..8) {
                updatePointerTo(0, percentOffset(.4f - i * .025f, .35f))
                updatePointerTo(1, percentOffset(.6f + i * .025f, .35f))
                move()
            }
            up(1)
            up(0)
        }
        spread()
        ui.runOnIdle {
            assertEquals(2f, state.value.video.zoomTarget, 0f)
            assertTrue(sent.none { it is CameraIntent.TapToFocus })
        }
        node("Reset video zoom").performClick()
        node("ISO sensitivity").performClick()
        node("ISO sensitivity dial").assertIsDisplayed()
        spread()
        node("ISO sensitivity dial").assertIsDisplayed()
        node("Stop recording").assertIsDisplayed()
        ui.runOnIdle { assertEquals(2f, state.value.video.zoomTarget, 0f) }
    }

    @Test fun zoomStaysOnTheImageAndLeavesToolbarAndMetersInPlace() {
        val bins = List(256) { 0.1f }
        val state = mutableStateOf(base.copy(mode = CameraMode.VIDEO, activeLens = lens.copy(maxDigitalZoom = 4f),
            monitoring = MonitoringSettings(showHistogram = true), histogram = HistogramData(bins, bins, bins, bins)))
        ui.setContent { Viewfinder(state.value, { event ->
            if (event is CameraIntent.SetVideoZoom) state.value = state.value.copy(
                video = state.value.video.copy(zoomTarget = event.factor))
        }) }
        fun rect(label: String) = node(label).fetchSemanticsNode().boundsInRoot
        assertEquals(bounds("Viewfinder"), rect("Video zoom"))
        val buttons = listOf("Monitoring tools", "Video format", "Pipeline and audio", "LUT")
        val positions = buttons.map(::rect)
        node("Video zoom").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(8f) }
        ui.runOnIdle { assertEquals(4f, state.value.video.zoomTarget, 0f) }
        assertEquals(positions, buttons.map(::rect))
        val reset = rect("Reset video zoom")
        assertTrue(reset.right <= bounds("AudioMeter").left)
        assertTrue(reset.bottom < rect("RGB and luma histogram").top)
        node("Reset video zoom").performClick()
        node("Reset video zoom").assertDoesNotExist()
        ui.runOnIdle { state.value = base.copy(mode = CameraMode.VIDEO) }
        node("Video zoom").assertDoesNotExist()
    }

    @Test fun precisionZoomAndLensLockStayAvailableDuringATake() {
        val other = lens.copy(key = "second")
        val state = mutableStateOf(base.copy(mode = CameraMode.VIDEO, activeLens = lens.copy(maxDigitalZoom = 3.57f),
            map = LensCapabilityMap(listOf(lens, other)),
            lensPills = listOf(LensPill(lens.key, "Front", true), LensPill(other.key, "Rear", false))))
        ui.setContent { Viewfinder(state.value, { event ->
            val video = state.value.video
            state.value = state.value.copy(video = when (event) {
                is CameraIntent.SetVideoZoom -> video.copy(zoomTarget = event.factor)
                is CameraIntent.SetLensSelectionLocked -> video.copy(lensSelectionLocked = event.locked)
                CameraIntent.StartRecording -> video.copy(phase = RecordingPhase.RECORDING)
                else -> video
            })
        }) }
        val image = bounds("Viewfinder")
        node("Lock lens selection").performClick()
        node("Rear").assertIsNotEnabled()
        node("Precision zoom").performClick()
        node("Start recording").performClick()
        node("Video zoom dial").performTouchInput { swipeLeft() }
        ui.runOnIdle { assertTrue(state.value.video.zoomTarget > 1f) }
        node("Video zoom dial").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) { it(10000f) }
        ui.runOnIdle { assertEquals(3.57f, state.value.video.zoomTarget, 0f) }
        node("Reset video zoom").performClick()
        node("Precision zoom").performClick()
        node("Unlock lens selection").performClick()
        node("Rear").assertIsEnabled()
        node("Stop recording").assertIsDisplayed()
        assertEquals(image, bounds("Viewfinder"))
    }

    @Test fun manualDialsRemainInteractiveAcrossRecordingStart() {
        val state = mutableStateOf(base.copy(mode = CameraMode.VIDEO))
        val sent = mutableListOf<CameraIntent>()
        ui.setContent { Viewfinder(state.value, { sent.add(it) }) }
        val preview = bounds("Viewfinder")
        node("ISO sensitivity").performTouchInput { click() }
        node("ISO sensitivity dial").assertIsDisplayed()
        node("Start recording").performTouchInput { click() }
        ui.runOnIdle {
            assertTrue(CameraIntent.StartRecording in sent)
            state.value = state.value.copy(video = base.video.copy(phase = RecordingPhase.RECORDING))
        }
        node("ISO sensitivity dial").assertIsDisplayed().performTouchInput { click(percentOffset(.5f, .38f)) }
        ui.runOnIdle {
            assertTrue(sent.any { it is CameraIntent.SetIso && it.iso != null })
            state.value = state.value.copy(video = state.value.video.copy(elapsedMs = 2000))
        }
        node("Shutter speed").performTouchInput { click() }
        node("Shutter speed dial").assertIsDisplayed().performTouchInput { click(percentOffset(.5f, .38f)) }
        node("Shutter speed").performTouchInput { click() }
        node("Shutter speed dial").assertDoesNotExist()
        node("ISO sensitivity").performTouchInput { click() }
        node("ISO sensitivity dial").assertIsDisplayed()
        node("Video format").assertDoesNotExist()
        assertEquals(preview, bounds("Viewfinder"))
        node("Stop recording").performTouchInput { click() }
        ui.runOnIdle {
            assertTrue(sent.any { it is CameraIntent.SetShutter && it.exposureTimeNs != null })
            assertTrue(CameraIntent.StopRecording in sent)
            state.value = state.value.copy(video = base.video.copy(phase = RecordingPhase.STOPPING))
        }
        node("ISO sensitivity dial").assertDoesNotExist()
    }

    private fun safeBottom(): Int = ui.runOnIdle {
        val view = ui.activity.window.decorView
        view.height - view.rootWindowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
    }

    @Test fun reviewActionsAndConfirmationClearNavigation() {
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        val item = MediaLibraryItem(Uri.EMPTY, "sample.jpg", "image/jpeg", false, 0, 200, size)
        val sent = mutableListOf<CameraIntent>()
        val video = mutableStateOf(false)
        ui.setContent { IrisTheme {
            QuickReviewSheet(item.copy(isVideo = video.value), MediaPreviewLoader { _, _ -> null }, null, { sent.add(it) }) {}
        } }
        for (label in listOf("Open in Gallery", "Share", "Delete", "Cancel", "Delete", "Confirm delete file", "Play")) {
            if (label == "Play") ui.runOnIdle { video.value = true }
            val action = node(label).assertHasClickAction().assertHeightIsAtLeast(48.dp)
            val bottom = action.fetchSemanticsNode().boundsInRoot.bottom
            assertTrue("$label bottom $bottom", bottom < safeBottom())
            action.performClick()
        }
        ui.runOnIdle { assertEquals(4, sent.size) }
    }

    @Test fun settingsClearNavigationAndOfferInputs() {
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        ui.setContent { Viewfinder(base, {}) }
        node("Settings").performClick()
        val list = ui.onNode(hasScrollToIndexAction())
        list.performScrollToIndex(6)
        val last = ui.onNodeWithText("FRONT · ID fixture", substring = true).performScrollTo()
        assertTrue(last.fetchSemanticsNode().boundsInRoot.bottom <= safeBottom() - 20)
        list.performScrollToIndex(5)
        node("Preferred input").performScrollTo().performClick()
        node("Test mic").assertHasClickAction()
    }

    @Test fun actionableSemanticsTrackAvailability() {
        val manual = mutableStateOf(false)
        ui.setContent { IrisTheme { Column {
            ManualStrip(lens, null, {}, if (manual.value) ManualControls(iso = 200, focusDistance = 1f) else ManualControls(), null) {}
            PresetNameEditor(null, emptyList(), true, {}) {}
            BitratePicker(option, 50_000_000) {}
        } } }
        val labels = listOf("AE/AF lock", "Exposure compensation", "Apply bitrate")
        labels.forEach { node(it).assertHasClickAction().assertIsEnabled().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp) }
        node("Save preset").assertHasClickAction().assertIsNotEnabled()
        node("Preset name").performTextInput("Test")
        node("Custom Mbps").performTextClearance()
        ui.runOnIdle { manual.value = true }
        labels.forEach { node(it).assertHasClickAction().assertIsNotEnabled() }
        node("Save preset").assertHasClickAction().assertIsEnabled()
    }

    @Test fun bracketSheetShowsRequestedGroupAndSendsExplicitChoices() {
        val sent = mutableListOf<CameraIntent>()
        ui.setContent { IrisTheme {
            CaptureOptions(listOf(CaptureMode.RAW_BURST), CaptureStatus(mode = CaptureMode.RAW_BURST, burstLimit = 5), true) { sent.add(it) }
        } }
        node("Exposure bracketing").performClick()
        ui.onNodeWithContentDescription("2 EV step").performClick()
        node("Burst limit").performClick()
        ui.onNodeWithContentDescription("3 frames").performClick()
        ui.runOnIdle { assertEquals(listOf(CameraIntent.SetBurstBracketEvStep(2f), CameraIntent.SetBurstLimit(3)), sent) }
    }

    @Test fun previewFitsSafeStageAndMetersInImageCoordinates() {
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        val sent = mutableListOf<CameraIntent>()
        val state = mutableStateOf(base)
        ui.setContent { Viewfinder(state.value, { sent.add(it) }) }
        for (frame in listOf(Dimensions(1440, 1080), size)) {
            ui.runOnIdle { state.value = base.copy(
                mode = if (frame == size) CameraMode.VIDEO else CameraMode.PHOTO,
                preview = PreviewSpec(size, 90, lens.facing, outputSize = frame)) }
            val stage = bounds("PreviewStage")
            val image = bounds("Viewfinder")
            val portrait = ui.activity.window.decorView.height > ui.activity.window.decorView.width
            if (portrait) assertEquals(safeBottom().toFloat(), stage.bottom, 1f)
            val aspect = if (portrait) frame.height.toFloat() / frame.width else frame.width.toFloat() / frame.height
            assertEquals(minOf(stage.width, stage.height * aspect), image.width, 1f)
            assertEquals(minOf(stage.height, stage.width / aspect), image.height, 1f)
            assertEquals(image, stage.intersect(image))
            ui.onNodeWithTag("Viewfinder").performTouchInput { click(percentOffset(.35f, .45f)) }
            ui.runOnIdle {
                val point = sent.filterIsInstance<CameraIntent.TapToFocus>().single().point
                assertEquals(.35f, point.x, .002f)
                assertEquals(.45f, point.y, .002f)
                assertEquals(Dimensions(image.width.toInt(), image.height.toInt()), point.viewSize)
                sent.clear()
            }
        }
    }

    @Test fun panelsPreservePreviewAndSeparateMeters() {
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        val state = mutableStateOf(base.copy(mode = CameraMode.VIDEO))
        val sent = mutableListOf<CameraIntent>()
        ui.setContent { Viewfinder(state.value, { sent.add(it) }) }
        val preview = bounds("Viewfinder")
        for (label in listOf("Settings", "Turn torch on", "Pro status", "Monitoring tools", "Video format", "LUT")) {
            val target = node(label)
            if (label in listOf("Monitoring tools", "Video format", "LUT")) target.performScrollTo()
            target.assertHeightIsAtLeast(48.dp)
        }
        ui.onNode((hasText("VIDEO") or hasText("VID")) and hasAnyAncestor(hasContentDescription("Pro status")),
            useUnmergedTree = true).assertIsDisplayed()
        node("Change video resolution").performClick()
        node("1080p FHD").performClick()
        ui.runOnIdle { assertTrue(CameraIntent.SetVideoSize(Dimensions(1920, 1080)) in sent) }
        for (label in listOf("Video format", "Pipeline and audio", "Pro status", "Monitoring tools")) {
            node(label).performClick()
            assertEquals(preview, bounds("Viewfinder"))
            assertTrue("$label: ${bounds("TopOverlay")}", bounds("TopOverlay").height > 0)
            assertEquals(node("Monitoring tools").fetchSemanticsNode().boundsInRoot.bottom, bounds("TopOverlay").top, 0f)
            assertTrue(bounds("TopOverlay").bottom < bounds("AudioMeter").top)
        }
        val bins = List(256) { 0.1f }
        ui.runOnIdle { state.value = base.copy(monitoring = MonitoringSettings(showHistogram = true), histogram = HistogramData(bins, bins, bins, bins)) }
        node("Monitoring tools").performClick()
        assertTrue(bounds("TopOverlay").bottom < node("RGB and luma histogram").fetchSemanticsNode().boundsInRoot.top)
        for (label in listOf("ISO sensitivity", "Exposure compensation", "Self-timer", "LUT")) {
            node(label).performClick()
            assertEquals(preview, bounds("Viewfinder"))
        }
    }

    @Test fun previewStaysFixedDuringDrawerMotionInEveryMode() {
        ui.runOnUiThread { ui.activity.enableEdgeToEdge() }
        val state = mutableStateOf(base)
        ui.setContent { Viewfinder(state.value, {}) }
        for (mode in CameraMode.entries) {
            ui.runOnIdle { state.value = base.copy(mode = mode) }
            val start = bounds("Viewfinder")
            ui.mainClock.autoAdvance = false
            repeat(2) {
                node("Monitoring tools").performClick()
                repeat(6) {
                    ui.mainClock.advanceTimeBy(64)
                    assertEquals(start, bounds("Viewfinder"))
                }
            }
            ui.mainClock.autoAdvance = true
        }
    }
}
