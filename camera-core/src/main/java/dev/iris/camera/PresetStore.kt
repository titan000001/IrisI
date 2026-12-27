package dev.iris.camera

import com.google.gson.GsonBuilder
import com.google.gson.InstanceCreator
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** App-private versioned JSON. An activity recreation can briefly leave two controllers alive,
 * so read the most recent committed snapshot inside the same lock as every mutation. */
internal class PresetStore(
    directory: File,
    private val log: (String) -> Unit = {},
    private val replace: (File, File) -> Unit = { source, destination ->
        Files.move(source.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING)
    },
) {
    private val file = File(directory, "presets.json")
    private data class Document(val version: Int, val presets: List<CameraPreset>)
    private val gson = GsonBuilder().setStrictness(Strictness.STRICT)
        .registerTypeAdapter(CameraPreset::class.java, InstanceCreator { CameraPreset("", "") }).create()

    /** Regenerate immutable defaults for the current camera map, preserving all user choices. */
    fun load(starters: List<CameraPreset>): List<CameraPreset> = synchronized(lock) {
        require(starters.all { it.isStarter })
        val saved = if (file.exists()) {
            try {
                read()
            } catch (invalid: JsonParseException) {
                // A malformed file from outside the atomic write protocol must remain recoverable.
                val backup = File(file.parentFile, "presets-${UUID.randomUUID()}.broken")
                Files.move(file.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
                log("Preset invalid JSON retained as ${backup.name} reason=${invalid.message}")
                emptyList()
            }
        } else emptyList()
        val result = starters + saved.filterNot { it.isStarter }
        if (saved != result || !file.exists()) write(result)
        result
    }

    fun save(preset: CameraPreset): List<CameraPreset> = edit { presets ->
        require(!preset.isStarter && !preset.id.startsWith("starter:") && presets.none { it.id == preset.id }) {
            "Preset ID already in use"
        }
        presets + preset.copy(name = validName(preset.name, presets))
    }

    fun rename(id: String, name: String): List<CameraPreset> = edit { presets ->
        val old = presets.userPreset(id)
        val next = old.copy(name = validName(name, presets.filterNot { it.id == id }))
        presets.map { if (it.id == id) next else it }
    }

    fun delete(id: String): List<CameraPreset> = edit { presets -> presets - presets.userPreset(id) }

    private fun List<CameraPreset>.userPreset(id: String): CameraPreset {
        val preset = requireNotNull(find { it.id == id }) { "Preset unavailable" }
        require(!preset.isStarter) { "Starter presets are read-only" }
        return preset
    }

    private fun validName(raw: String, others: List<CameraPreset>): String {
        val name = raw.trim()
        require(name.isNotBlank() && name.length <= CameraPreset.MAX_NAME_LENGTH && name.none { it.isISOControl() }) {
            "Use a single line of up to ${CameraPreset.MAX_NAME_LENGTH} characters"
        }
        require(others.none { it.name.equals(name, ignoreCase = true) }) { "Name already in use" }
        return name
    }

    private fun edit(transform: (List<CameraPreset>) -> List<CameraPreset>): List<CameraPreset> = synchronized(lock) {
        val previous = read()
        val next = transform(previous)
        if (previous != next) write(next)
        next
    }

    private fun read(): List<CameraPreset> {
        val json = file.readText()
        try {
            val document = requireNotNull(gson.fromJson(json, Document::class.java))
            if (document.version > VERSION) throw IOException("Presets saved by a newer app version")
            require(document.version == VERSION)
            val ids = mutableSetOf<String>()
            document.presets.forEach { preset ->
                // Gson can set unknown enum constants to null, bypassing Kotlin constructor checks.
                preset.copy(preferredLensRole = preset.preferredLensRole.copy(),
                    audioSettings = preset.audioSettings.copy(), monitoring = preset.monitoring.copy())
                require(preset.id.isNotBlank() && ids.add(preset.id))
                require(preset.isStarter == preset.id.startsWith("starter:"))
                require(preset.name == validName(preset.name, emptyList()))
                require(preset.preferredLensRole.opticalRatio.let { it.isFinite() && it > 0f })
                require(preset.manual3A.meteringPoint == null)
            }
            return document.presets.toList()
        } catch (error: RuntimeException) {
            throw JsonParseException("Invalid preset data", error)
        }
    }

    private fun write(presets: List<CameraPreset>) {
        val bytes = gson.toJson(Document(VERSION, presets)).toByteArray(Charsets.UTF_8)
        val temporary = File.createTempFile("presets-", ".tmp", file.parentFile)
        try {
            FileOutputStream(temporary).use { output ->
                output.write(bytes)
                output.flush()
                output.fd.sync()
            }
            // The destination is never removed before the replacement is complete.
            replace(temporary, file)
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    private companion object {
        const val VERSION = 1
        val lock = Any()
    }
}
