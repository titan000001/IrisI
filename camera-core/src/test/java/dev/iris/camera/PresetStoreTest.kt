package dev.iris.camera

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PresetStoreTest {
    @get:Rule val directory = TemporaryFolder()
    private val store get() = PresetStore(directory.root)
    private val document get() = File(directory.root, "presets.json")
    private val starter = CameraPreset("starter:paint", "Light Painting", true, CameraMode.LIGHT_PAINT)
    private val rig = CameraPreset("custom", "Night \"Dawn\" 🌕", mode = CameraMode.VIDEO,
        preferredLensRole = LensRole(Facing.BACK, .55f, "rear/aux"), captureMode = CaptureMode.RAW_BURST,
        videoPipeline = VideoPipelineMode.RAW_ISP, videoProfile = ColorProfile.LOG, openGate = true,
        videoSize = Dimensions(4096, 3072), targetFps = 60, videoBitrateBps = 100_000_000,
        audioSettings = AudioSettings(MicSource.MIC, 26, 44100, 128000), burstLimit = 3, burstBracketEvStep = 2f,
        manual3A = ManualControls(50, 8_400_000_000L, 2.25f, WhiteBalance(5700, -10), -3), evStepSize = 1f / 3,
        activeLutId = "test/bronze", lutBakeIn = true, crispness = true,
        monitoring = MonitoringSettings(true, true, 72, true, true, FrameGuide.RATIO_2_39),
        timelapseIntervalMs = 30000, timelapseProfile = TimelapseProfile.REC_709, timelapseOutputFps = 30,
        timelapseBitrate = 75000000, lightPaintBlendMode = LightPaintBlendMode.ADDITIVE)

    @Test fun completeSnapshotSurvivesReloadRenameAndDeleteAcrossControllers() {
        assertEquals(listOf(starter), store.load(listOf(starter)))
        val original = store.save(rig.copy(name = "  ${rig.name} "))
        assertEquals(listOf(starter, rig), original)
        assertEquals(original, store.load(listOf(starter)))
        val updated = store.rename(rig.id, "New Name")
        assertEquals(rig.copy(name = "New Name"), updated.last())
        assertEquals(updated, store.load(listOf(starter)))
        assertEquals(listOf(starter), store.delete(rig.id))
        assertEquals(listOf(starter), store.load(listOf(starter)))
        assertEquals(rig, original.last())
    }

    @Test fun validationProtectsStartersAndDoesNotAllowAmbiguousNames() {
        store.load(listOf(starter))
        store.save(rig)
        val before = document.readText()
        listOf("", "   ", "first\nsecond", "x".repeat(CameraPreset.MAX_NAME_LENGTH + 1), "LIGHT PAINTING").forEach {
            assertThrows(IllegalArgumentException::class.java) { store.rename(rig.id, it) }
        }
        assertThrows(IllegalArgumentException::class.java) { store.save(rig.copy(id = "other")) }
        assertThrows(IllegalArgumentException::class.java) { store.save(starter) }
        assertThrows(IllegalArgumentException::class.java) { store.rename(starter.id, "Override") }
        assertThrows(IllegalArgumentException::class.java) { store.delete(starter.id) }
        assertEquals(before, document.readText())
    }

    @Test fun startersRevalidateWithoutChangingPortableUserSettings() {
        store.load(listOf(starter))
        store.save(rig)
        assertEquals(listOf(rig), store.load(emptyList()))
        val revised = starter.copy(preferredLensRole = LensRole(Facing.FRONT))
        assertEquals(listOf(revised, rig), store.load(listOf(revised)))
    }

    @Test fun failedReplacementKeepsCommittedDataAndRemovesTemporaryFile() {
        store.load(listOf(starter))
        val original = document.readText()
        val failing = PresetStore(directory.root) { source, target ->
            assertEquals(source.parentFile, target.parentFile)
            assertTrue(source.readText().contains(rig.id))
            throw IOException("out of space")
        }
        assertThrows(IOException::class.java) { failing.save(rig) }
        assertEquals(original, document.readText())
        assertFalse(directory.root.listFiles()!!.any { it.extension == "tmp" })
    }

    @Test fun interruptedWriteAndMalformedDocumentPreserveRecoverableBytes() {
        store.load(listOf(starter))
        val committed = store.save(rig)
        File(directory.root, "presets-interrupted.tmp").writeText("partial write")
        assertEquals(committed, store.load(listOf(starter)))
        val broken = document.readText().replace("RAW_ISP", "unknown_enum")
        document.writeText(broken)
        assertEquals(listOf(starter), store.load(listOf(starter)))
        assertEquals(broken, directory.root.listFiles()!!.single { it.extension == "broken" }.readText())
        assertEquals(listOf(starter), store.load(listOf(starter)))
    }

    @Test fun futureSchemaIsLeftUntouched() {
        val newer = """{"version":999,"presets":[]}"""
        document.writeText(newer)
        assertThrows(IOException::class.java) { store.load(listOf(starter)) }
        assertEquals(newer, document.readText())
    }
}
