package dev.iris.camera

import android.annotation.TargetApi
import android.graphics.ImageFormat
import android.hardware.DataSpace
import android.hardware.HardwareBuffer
import android.media.ImageWriter
import android.util.Log
import android.view.Surface
import java.nio.ByteBuffer

/** Negotiate a 10-bit native buffer on the codec Surface when no RGB10 EGL config exists. */
@TargetApi(33)
internal class P010Writer(surface: Surface, option: VideoOption) : P010Sink, AutoCloseable {
    private val size = option.size
    private val space = if (option.profile == ColorProfile.HLG_10BIT)
        DataSpace.pack(DataSpace.STANDARD_BT2020, DataSpace.TRANSFER_HLG, DataSpace.RANGE_LIMITED)
        else DataSpace.DATASPACE_BT709
    private val writer = ImageWriter.Builder(surface)
        .setImageFormat(ImageFormat.YCBCR_P010)
        .setMaxImages(3)
        .setUsage(HardwareBuffer.USAGE_VIDEO_ENCODE or HardwareBuffer.USAGE_CPU_WRITE_OFTEN or
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT)
        .build()
    private var first = true

    override fun submit(buffer: ByteBuffer, timestampNs: Long): Boolean {
        val image = writer.dequeueInputImage()
        try {
            image.dataSpace = space
            image.timestamp = timestampNs
            val planes = image.planes
            check(image.format == ImageFormat.YCBCR_P010 && image.width == size.width && image.height == size.height)
            if (first) {
                Log.i(VERIFY, "P010 input size=$size space=$space planes=" +
                    planes.map { Triple(it.pixelStride, it.rowStride, it.buffer.remaining()) })
                first = false
            }
            check(planes.size >= 2 && planes[0].pixelStride == 2 && planes[1].pixelStride == 4)
            val bytes = size.width * 2
            val src = buffer.duplicate()
            check(src.remaining() == bytes * size.height * 3 / 2)
            for (i in 0..1) {
                val dst = planes[i].buffer
                val stride = planes[i].rowStride
                val rows = size.height shr i
                val start = src.position()
                val total = rows * bytes
                if (stride == bytes && dst.remaining() >= total) {
                    src.limit(start + total)
                    dst.put(src)
                } else {
                    for (row in 0 until rows) {
                        dst.position(row * stride)
                        val count = minOf(bytes, dst.remaining())
                        src.limit(start + row * bytes + count)
                        dst.put(src)
                        // A U plane may end immediately before the final interleaved V sample.
                        if (count != bytes) {
                            check(i == 1 && row == rows - 1 && count == bytes - 2)
                            src.limit(start + total)
                            val v = planes[2].buffer
                            v.position(row * planes[2].rowStride + bytes - 4)
                            v.put(src)
                        }
                    }
                }
            }
            writer.queueInputImage(image)
            return true
        } catch (failure: Throwable) {
            image.close()
            throw failure
        }
    }

    override fun close() = writer.close()
}
