package dev.iris.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import dev.iris.camera.*
import java.io.ByteArrayInputStream
import java.io.File
import java.util.UUID

internal const val VERIFY = "CAM_VERIFY"

class GpuRenderEngine(context: Context) : RenderEngine {
    private val app = context.applicationContext
    private val imports = File(app.filesDir, "luts")
    private val bundled = listOf("Classic Film", "Slide Chrome", "2012 Digital").map {
        LutAsset("asset:$it", it, "luts/$it.cube")
    }
    private var cached: Pair<LutAsset, CubeLut>? = null

    override fun open(plan: RenderPlan): RenderSession = GpuSession(plan, app.assets, ::load)

    private fun asset(file: File) = LutAsset(file.name, file.nameWithoutExtension.substringAfter('_'), file.name)

    override fun catalog() = bundled + imports.listFiles().orEmpty().filter {
        it.isFile && it.extension == "cube"
    }.sortedByDescending { it.lastModified() }.map(::asset)

    override fun importLut(uri: Uri): LutAsset {
        val resolver = app.contentResolver
        val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment.orEmpty()
        require(name.endsWith(".cube", true)) { "Choose a .cube file" }
        val label = name.dropLast(5).replace(Regex("[^a-zA-Z0-9 ._-]"), "_").take(80).ifBlank { "Imported" }
        imports.mkdirs()
        val file = File(imports, UUID.randomUUID().toString() + "_" + label + ".cube")
        val staging = File.createTempFile("lut", ".tmp", imports)
        try {
            requireNotNull(resolver.openInputStream(uri)).use { input ->
                staging.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 32 * 1024 * 1024) { "LUT exceeds 32 MiB" }
                        output.write(buffer, 0, count)
                    }
                }
            }
            val cube = staging.reader().use(CubeLutParser::parse)
            check(staging.renameTo(file)) { "Could not save LUT" }
            val result = asset(file)
            synchronized(this) { cached = result to cube }
            Log.i(VERIFY, "Imported LUT name=$label size=" + cube.size)
            return result
        } finally {
            staging.delete()
        }
    }

    @Synchronized private fun load(lut: LutAsset): CubeLut {
        cached?.let { if (it.first == lut) return it.second }
        val stream = if (lut in bundled) app.assets.open(lut.path) else {
            require(lut in catalog())
            File(imports, lut.path).inputStream()
        }
        return stream.reader().use(CubeLutParser::parse).also { cached = lut to it }
    }

    override fun gradeJpeg(bytes: ByteArray, looks: LookSettings): ByteArray {
        if (!looks.bakeFor(ColorProfile.REC_709)) return bytes
        val cube = load(requireNotNull(looks.activeLut))
        val orientation = ExifInterface(ByteArrayInputStream(bytes)).getAttribute(ExifInterface.TAG_ORIENTATION)
        val options = BitmapFactory.Options().apply { inMutable = true }
        val bitmap = requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options))
        val temp = File.createTempFile("graded", ".jpg", app.cacheDir)
        try {
            val pixels = IntArray(bitmap.width)
            var changed = 0L
            for (row in 0 until bitmap.height) {
                bitmap.getPixels(pixels, 0, pixels.size, 0, row, pixels.size, 1)
                for (i in pixels.indices) {
                    val value = cube.apply(pixels[i])
                    if (pixels[i] != value) changed++
                    pixels[i] = value
                }
                bitmap.setPixels(pixels, 0, pixels.size, 0, row, pixels.size, 1)
            }
            temp.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it)) }
            if (orientation != null) ExifInterface(temp.absolutePath).apply {
                setAttribute(ExifInterface.TAG_ORIENTATION, orientation)
                saveAttributes()
            }
            Log.i(VERIFY, "JPEG LUT bake changedPixels=$changed orientation=$orientation")
            return temp.readBytes()
        } finally {
            bitmap.recycle()
            temp.delete()
        }
    }
}
