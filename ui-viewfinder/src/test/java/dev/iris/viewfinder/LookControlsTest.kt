package dev.iris.viewfinder

import dev.iris.camera.AudioSettings
import dev.iris.camera.CameraMode
import dev.iris.camera.CameraIntent
import dev.iris.camera.CameraState
import dev.iris.camera.CaptureMode
import dev.iris.camera.CaptureStatus
import dev.iris.camera.ColorProfile
import dev.iris.camera.Dimensions
import dev.iris.camera.GpuTelemetry
import dev.iris.camera.LensRoute
import dev.iris.camera.LookSettings
import dev.iris.camera.LutAsset
import dev.iris.camera.VideoOption
import dev.iris.camera.VideoPipelineMode
import dev.iris.camera.VideoSettings
import dev.iris.camera.VideoStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LookControlsTest {
    private val look = LookSettings(LutAsset("asset", "Test", "test.cube"), lutBakeIn = true)
    private val size = Dimensions(64, 48)
    private fun video(profile: ColorProfile): VideoStatus {
        val route = LensRoute.DirectOpen("fixture", listOf(size), null)
        val option = VideoOption(size, true, 24, profile, "encoder", "video/hevc", 1..10, route, main10 = true)
        return VideoStatus(VideoSettings(option, 5, AudioSettings()))
    }

    @Test fun comparisonRestoresBothTheSelectedLookAndItsBakeOverride() {
        val lut = requireNotNull(look.activeLut)
        val commands = mutableListOf<CameraIntent>()
        for (bake in listOf(false, true)) {
            commands.clear()
            LutPreviewSession(null, !bake, lut, comparing = true, selectedBake = bake).restoreSelection { commands += it }
            assertEquals(listOf(CameraIntent.SelectLut(lut), CameraIntent.SetLutBakeIn(bake)), commands)
        }
        commands.clear()
        LutPreviewSession(lut, true, null).restoreSelection { commands += it }
        assertEquals(listOf(CameraIntent.SelectLut(null)), commands)
    }

    @Test fun rawFilesAreAlwaysPreviewOnly() {
        fun still(mode: CaptureMode) = CameraState(looks = look, capture = CaptureStatus(mode = mode))
        assertFalse(still(CaptureMode.RAW_DNG).canBake())
        assertFalse(still(CaptureMode.RAW_BURST).canBake())
        assertTrue(still(CaptureMode.CLEAN_JPEG).canBake())
        assertFalse(still(CaptureMode.CLEAN_JPEG).copy(looks = LookSettings()).canBake())
    }

    @Test fun switchingProfilesHonorsRenderPolicy() {
        ColorProfile.entries.forEach { profile ->
            val state = CameraState(mode = CameraMode.VIDEO, looks = look, video = video(profile))
            assertEquals(look.bakeFor(profile), state.canBake())
        }
    }

    @Test fun targetIsNeverReportedAsLive() {
        val status = video(ColorProfile.REC_709)
        assertEquals("Target CLEAN 10-BIT · 64×48", status.readout())
        val stats = GpuTelemetry(VideoPipelineMode.CLEAN_GPU, size, size, 10, 2, 12f, 10, ColorProfile.REC_709, false)
        assertEquals("Live CLEAN GPU · 10-bit · 64×48 · 2 dropped", status.copy(gpu = stats).readout())
    }

    @Test fun cleanWithoutMain10MakesNoDepthClaim() {
        assertEquals("CLEAN GPU", VideoPipelineMode.CLEAN_GPU.label(false))
        assertEquals("RAW ISP", VideoPipelineMode.RAW_ISP.label(true))
    }
}
