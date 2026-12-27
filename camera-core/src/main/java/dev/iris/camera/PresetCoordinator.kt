package dev.iris.camera

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** One consumer for discovery, database changes and applying a resolved target. A save uses the
 * immutable state from the tap, even if camera callbacks publish new settings while disk IO runs. */
internal class PresetCoordinator(
    scope: CoroutineScope,
    private val camera: StateFlow<CameraState>,
    private val store: PresetStore,
    private val rememberedVideo: () -> VideoSettings?,
    private val apply: (ResolvedPreset) -> Boolean,
    private val log: (String) -> Unit,
) {
    private data class Command(val state: CameraState, val action: CameraIntent.Preset? = null,
                               val video: VideoSettings? = null)
    private val commands = Channel<Command>(Channel.UNLIMITED)
    private val library = MutableStateFlow(PresetLibrary(busy = true))
    val state = library.asStateFlow()

    init {
        scope.launch {
            var last: LensCapabilityMap? = null
            camera.collect { snapshot ->
                if (snapshot.map !== last && snapshot.activeLens != null) {
                    last = snapshot.map
                    commands.send(Command(snapshot))
                }
            }
        }
        scope.launch {
            for (command in commands) {
                val before = library.value
                library.value = before.copy(busy = true, error = null)
                library.value = try {
                    PresetLibrary(execute(command, before.presets))
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (error: Exception) {
                    log("Preset operation failed action=${command.action} reason=$error")
                    val message = if (error is IllegalArgumentException) error.message else null
                    before.copy(busy = false, error = message ?: "Could not access preset library")
                }
            }
        }
    }

    fun accept(action: CameraIntent.Preset) {
        val old = library.value
        if (old.busy || !library.compareAndSet(old, old.copy(busy = true, error = null))) return
        commands.trySend(Command(camera.value, action, rememberedVideo()))
    }

    private fun execute(command: Command, presets: List<CameraPreset>): List<CameraPreset> {
        val snapshot = command.state
        val action = command.action
        if (action == null) {
            val loaded = store.load(PresetResolver(snapshot, log).starters())
            log("Preset library loaded count=${loaded.size} starters=${loaded.count { it.isStarter }}")
            loaded.forEach { log("Preset loaded $it") }
            return loaded
        }
        require(!snapshot.busy && snapshot.phase == CameraPhase.STREAMING) { "Wait for the camera to be ready" }
        return when (action) {
            is CameraIntent.SaveCurrentAsPreset -> {
                val rig = snapshot.snapshotPreset(action.name, command.video)
                store.save(rig).also { log("Preset saved $rig") }
            }
            is CameraIntent.RenamePreset -> store.rename(action.id, action.newName).also {
                log("Preset renamed id=${action.id} name=${action.newName.trim()}")
            }
            is CameraIntent.DeletePreset -> store.delete(action.id).also { log("Preset deleted id=${action.id}") }
            is CameraIntent.ApplyPreset -> {
                val rig = requireNotNull(presets.find { it.id == action.id }) { "Preset unavailable" }
                val target = PresetResolver(snapshot, log).resolve(rig)
                require(camera.value.map === snapshot.map && apply(target)) { "Wait for the camera to be ready" }
                log("Preset applying key=${target.lensKey} ${target.preset}")
                presets
            }
        }
    }
}
