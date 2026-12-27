package de.flkaiser.audioanalyzer.audio

import android.media.AudioDeviceInfo

/**
 * The audio path of every measurement, chosen once in the global settings and handed to each tool:
 * where the test signal goes, which microphone records, at which sample rate.
 */
data class AudioSetup(
    val output: DeviceOption? = null,
    val input: DeviceOption? = null,
    val channel: OutputChannel = OutputChannel.BOTH,
    val sampleRate: Int = 48_000,
    val micSource: MicSource = MicSource.AUTO,
) {
    fun input(engine: AudioEngine): AudioDeviceInfo? = engine.inputDevice(input)

    /** True when the signal reaches the speaker without a cable (Bluetooth or a network renderer). */
    val wirelessOutput: Boolean get() = output?.isWireless == true

    /** True when the signal plays on a speaker other than the phone's own (see [DeviceOption.isExternal]). */
    val externalOutput: Boolean get() = output?.isExternal == true

    /** What changes the recording: a running live tool restarts when this changes. */
    val recordingKey: Any get() = listOf(input?.id, sampleRate, micSource)

    /**
     * The microphone and its processing, i.e. what decides which sound pressure gives which level. The same
     * after a reconnect or restart. [supportsUnprocessed] resolves [MicSource.AUTO] ([AudioEngine.supportsUnprocessed]).
     */
    fun microphoneKey(supportsUnprocessed: Boolean): String = "${input?.key ?: "default"}/${micSource.androidSource(supportsUnprocessed)}"

    /** One line for the tools: "48 kHz, out: Speaker (Bluetooth), in: UMIK-1 (USB)". */
    fun summary(withOutput: Boolean = true): String = buildList {
        add(formatRate(sampleRate))
        if (withOutput) add("out: ${output?.label ?: "phone default"}" + if (channel != OutputChannel.BOTH) " ${channel.label.lowercase()}" else "")
        add("in: ${input?.label ?: "phone default"}")
        if (micSource != MicSource.AUTO) add(micSource.label.lowercase())
    }.joinToString(", ")

    companion object {
        fun formatRate(rate: Int): String = "${(rate / 1000.0).toString().removeSuffix(".0")} kHz"
    }
}
