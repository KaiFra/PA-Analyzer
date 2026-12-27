package de.flkaiser.audioanalyzer

import android.media.AudioDeviceInfo
import de.flkaiser.audioanalyzer.audio.AudioSetup
import de.flkaiser.audioanalyzer.audio.DeviceOption
import de.flkaiser.audioanalyzer.audio.DeviceSelection
import de.flkaiser.audioanalyzer.audio.MicSource
import de.flkaiser.audioanalyzer.audio.OutputChannel
import de.flkaiser.audioanalyzer.audio.upnp.UpnpRenderer
import de.flkaiser.audioanalyzer.settings.AudioSettings
import de.flkaiser.audioanalyzer.settings.AudioSettingsCodec
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AudioSettingsTest {

    private val renderer = UpnpRenderer("uuid:receiver-1", "Living room AVR", "http://192.168.1.20:8080/desc.xml", "urn:schemas-upnp-org:service:AVTransport:1", "/ctl")
    private val network = DeviceOption.of(renderer)
    private val speaker = DeviceOption(1, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, "Phone")
    private val a2dp = DeviceOption(4, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, "Speaker")
    private val builtinMic = DeviceOption(10, AudioDeviceInfo.TYPE_BUILTIN_MIC, "Mic")
    private val usbMic = DeviceOption(11, AudioDeviceInfo.TYPE_USB_DEVICE, "UMIK-1")

    @Test
    fun codecRoundTrip() {
        val s = AudioSettings(OutputChannel.RIGHT, 96_000, MicSource.VOICE_RECOGNITION, network.key, usbMic.key)
        assertEquals(s, AudioSettingsCodec.decode(AudioSettingsCodec.encode(s)))
        assertEquals(AudioSettings(), AudioSettingsCodec.decode(AudioSettingsCodec.encode(AudioSettings())))
    }

    @Test
    fun takesOverTheValuesOfOlderVersions() {
        // Channel and sample rate used to belong to the sweep, the microphone source to the live analyzer.
        val old = mapOf("channel" to "LEFT", "sampleRate" to "44100", "live.micSource" to "UNPROCESSED")
        assertEquals(AudioSettings(OutputChannel.LEFT, 44_100, MicSource.UNPROCESSED), AudioSettingsCodec.decode(old))
        // Once saved, the new keys win.
        val both = old + AudioSettingsCodec.encode(AudioSettings(sampleRate = 48_000))
        assertEquals(48_000, AudioSettingsCodec.decode(both).sampleRate)
        assertEquals(OutputChannel.BOTH, AudioSettingsCodec.decode(both).channel)
    }

    @Test
    fun unreadableValuesFallBack() {
        val decoded = AudioSettingsCodec.decode(mapOf("audio.sampleRate" to "12345", "audio.channel" to "MIDDLE", "audio.micSource" to "TELEPATHY", "audio.output" to ""))
        assertEquals(AudioSettings(), decoded)
        assertNull(decoded.outputKey)
    }

    @Test
    fun deviceKeysSurviveNewIds() {
        // Android gives a reconnected device a new id; the key stays.
        assertEquals(a2dp.key, a2dp.copy(id = 99).key)
        assertEquals("upnp:uuid:receiver-1", network.key)
        assertTrue(network.key != a2dp.key)
    }

    @Test
    fun rememberedNetworkOutputIsPickedAgain() {
        val outputs = DeviceSelection.visibleOutputs(listOf(speaker, a2dp), listOf(renderer))
        // Without a remembered choice Bluetooth wins and a renderer is never picked on its own.
        assertEquals(a2dp, DeviceSelection.chooseOutput(outputs, currentId = null))
        // After a restart the renderer chosen before comes back once the search finds it.
        assertEquals(network, DeviceSelection.chooseOutput(outputs, currentId = null, savedKey = network.key))
        // Not found (yet): fall back to Bluetooth rather than the phone speaker.
        assertEquals(a2dp, DeviceSelection.chooseOutput(listOf(speaker, a2dp), currentId = null, savedKey = network.key))
        // ... and take it as soon as the search has found it: Bluetooth only stood in.
        assertEquals(network, DeviceSelection.chooseOutput(outputs, currentId = a2dp.id, savedKey = network.key))
        // While it is gone, the one standing in stays.
        assertEquals(speaker, DeviceSelection.chooseOutput(listOf(speaker, a2dp), currentId = speaker.id, savedKey = network.key))
    }

    @Test
    fun rememberedInputIsPickedAgain() {
        val inputs = listOf(builtinMic, usbMic)
        assertEquals(usbMic, DeviceSelection.chooseInput(inputs, currentId = null))
        assertEquals(builtinMic, DeviceSelection.chooseInput(inputs, currentId = null, savedKey = builtinMic.copy(id = 77).key))
        // Plugged in again while the phone's microphone stood in.
        assertEquals(usbMic, DeviceSelection.chooseInput(inputs, currentId = builtinMic.id, savedKey = usbMic.key))
        // Two microphones of the phone with the same name: the chosen one stays.
        val second = builtinMic.copy(id = 78)
        assertEquals(second, DeviceSelection.chooseInput(listOf(builtinMic, second), currentId = 78, savedKey = second.key))
    }

    @Test
    fun setupDescribesThePath() {
        val setup = AudioSetup(network, usbMic, OutputChannel.LEFT, 44_100, MicSource.UNPROCESSED)
        assertTrue(setup.wirelessOutput)
        assertEquals("44.1 kHz, out: Living room AVR (network, UPnP) left, in: UMIK-1 (USB), unprocessed", setup.summary())
        assertEquals("44.1 kHz, in: UMIK-1 (USB), unprocessed", setup.summary(withOutput = false))
        assertFalse(AudioSetup(speaker).wirelessOutput)
        assertTrue(setup.externalOutput)
        assertFalse(AudioSetup(speaker).externalOutput || AudioSetup().externalOutput)
        assertEquals("48 kHz", AudioSetup.formatRate(48_000))
        assertEquals("96 kHz", AudioSetup.formatRate(96_000))
    }

    @Test
    fun onlyRecordingChangesRestartTheLiveTools() {
        val base = AudioSetup(a2dp, usbMic)
        assertEquals(base.recordingKey, base.copy(output = network, channel = OutputChannel.LEFT).recordingKey)
        assertTrue(base.recordingKey != base.copy(sampleRate = 96_000).recordingKey)
        assertTrue(base.recordingKey != base.copy(micSource = MicSource.MIC).recordingKey)
        assertTrue(base.recordingKey != base.copy(input = builtinMic).recordingKey)
    }
}
