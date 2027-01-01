package dev.iris.camera

import android.net.Uri
import android.view.Surface
import java.nio.ByteBuffer

data class LutAsset(val id: String, val name: String, val path: String)
data class LutBatchImportResult(
    val imported: List<LutAsset>,
    val failures: List<String> = emptyList(),
)
data class LookSettings(
    val activeLut: LutAsset? = null,
    val lutBakeIn: Boolean = false,
    val crispness: Boolean = false,
) {
    fun bakeFor(profile: ColorProfile) = lutBakeIn && profile == ColorProfile.REC_709 && activeLut != null
}

data class GpuTelemetry(
    val pipeline: VideoPipelineMode,
    val input: Dimensions,
    val output: Dimensions,
    val submitted: Long,
    val dropped: Long,
    val frameMs: Float,
    val outputBits: Int,
    val profile: ColorProfile,
    val baked: Boolean,
    val lastTimestampNs: Long = 0L,
    /** The live shader's transfer and gamut passed a reference-patch readback. */
    val gradeVerified: Boolean = false,
    /** Digital zoom actually sampled for this frame, separate from Camera2 optical routing. */
    val videoZoom: Float = 1f,
) {
    internal fun matchesOutput(option: VideoOption) = gradeVerified && pipeline == option.pipeline &&
        profile == option.profile && output == option.size && outputBits == (if (option.main10) 10 else 8)
}

/** Read-only plane lease. Black levels use sensor row-major parity order. Gains and shading are
 * R/G-even/G-odd/B. Matrix maps white-balanced RGB to linear sRGB in row-major order.
 * Timestamp uses the microphone monotonic clock after exact sensor pairing. */
class BayerFrame(
    val plane: ByteBuffer, val rowStrideBytes: Int, val timestampNs: Long,
    val cfa: BayerPattern, val black: FloatArray, val white: Float, val gains: FloatArray,
    val matrix: FloatArray, val shading: FloatArray?, val shadingSize: Dimensions?,
    val postRawGain: Float, private val release: () -> Unit,
) : AutoCloseable {
    override fun close() = release()
}
enum class BayerPattern { RGGB, GRBG, GBRG, BGGR }

/** The display buffer has preview.size. Rotation is the display rotation in degrees. */
data class RenderPlan(
    val display: Surface, val preview: PreviewSpec, val rotationDegrees: Int,
    val option: VideoOption? = null, val encoder: Surface? = null,
    val looks: () -> LookSettings, val onStats: (GpuTelemetry) -> Unit = {},
    val cleanTimestampOffsetNs: Long = 0L,
    val p010: P010Sink? = null,
    val monitoring: () -> MonitoringSettings = { MonitoringSettings() },
    val onHistogram: (HistogramData) -> Unit = {},
    /** When present, submit one frame per interval at synthetic timestamps starting at 1s. */
    val timelapseIntervalMs: Long? = null,
    val onFrameCount: (Long) -> Unit = {},
    /** Sensor-space size of the clean OES stream for light painting. */
    val lightPaintSize: Dimensions? = null,
    /** A photo preview shares the still reader and has no encoder. */
    val photoRawSize: Dimensions? = null,
    /** Video source timestamps have a known mapping to System.nanoTime(). */
    val monotonicSource: Boolean = false,
    /** Evaluate once per source frame before rendering either output. */
    val videoZoom: ((Long) -> Float)? = null,
) {
    val pipeline get() = option?.pipeline ?: if (photoRawSize != null) VideoPipelineMode.RAW_ISP else VideoPipelineMode.CLEAN_GPU
}

/** Tightly packed little-endian limited-range P010. Consume before returning. */
fun interface P010Sink {
    fun submit(buffer: ByteBuffer, timestampNs: Long): Boolean
}

interface RenderEngine {
    fun open(plan: RenderPlan): RenderSession
    fun catalog(): List<LutAsset>
    fun importLut(uri: Uri): LutAsset
    fun importLuts(uris: List<Uri>): LutBatchImportResult {
        val imported = mutableListOf<LutAsset>()
        val failures = mutableListOf<String>()
        for (uri in uris.distinct()) {
            try {
                imported += importLut(uri)
            } catch (error: Exception) {
                failures += error.message ?: "Invalid cube"
            }
        }
        return LutBatchImportResult(imported, failures)
    }
    fun removeLut(asset: LutAsset)
    /** Re-encode only explicitly baked JPEGs. Preserve EXIF orientation. */
    fun gradeJpeg(bytes: ByteArray, looks: LookSettings, quality: Int): ByteArray
}

interface LightPaintSession {
    fun startLightPaint(blend: LightPaintBlendMode)
    fun pauseLightPaint()
    fun resetLightPaint()
    /** Caller owns this unrotated, top-down, clean bitmap. */
    fun readLightPaint(): android.graphics.Bitmap
}

interface RenderSession : AutoCloseable {
    val cameraSurface: Surface?
    /** Always takes ownership, including when a bounded queue discards this frame. */
    fun submitRaw(frame: BayerFrame)
    fun checkHealth()
    /** Gate encoder submissions only. Preview and metering continue. */
    fun beginRecording()
    /** Drain old frame leases before replacing the producer. Preserve the encoder and its clock. */
    fun changeInput(option: VideoOption, facing: Facing, deviceDegrees: Int, trackDegrees: Int, offsetNs: Long)
    val lastEncodedNs: Long
    /** Wait for the render queue before signaling encoder EOS. */
    fun endRecording(): GpuTelemetry
}
