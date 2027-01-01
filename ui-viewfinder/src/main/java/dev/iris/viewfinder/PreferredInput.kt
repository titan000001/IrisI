package dev.iris.viewfinder

import androidx.compose.runtime.Composable
import dev.iris.camera.AppSettings
import dev.iris.camera.AudioCapabilities
import dev.iris.camera.AudioInput

@Composable
internal fun InputChoices(caps: AudioCapabilities, current: Int?, choose: (AudioInput?) -> Unit) {
    Choice("Automatic (recommended)", current == null, "Uses a plugged-in mic when connected, otherwise the phone's mics.") {
        choose(null)
    }
    caps.inputs.filter { it.sampleRates.isNotEmpty() }.forEach { input ->
        Choice(input.name, current == input.id) { choose(input) }
    }
}

@Composable
internal fun PreferredInputSettings(caps: AudioCapabilities, settings: AppSettings, sampleRate: Int,
                                    save: (AppSettings) -> Unit) {
    val saved = settings.preferredAudioInput
    val input = caps.preferredInput(saved)
    val value = input?.name ?: if (saved == null) "Automatic" else "Unavailable · Automatic"
    ValuePicker("Which mic", value) { close ->
        InputChoices(caps, input?.id) {
            save(settings.copy(preferredAudioInput = it?.name))
            close()
        }
    }
    val rates = caps.ratesFor(input?.id).sortedDescending()
    if (rates.isNotEmpty()) {
        RowDivider()
        Select("Sample rate", sampleRate, rates, Int::khz) { save(settings.copy(rate = it)) }
    }
}
