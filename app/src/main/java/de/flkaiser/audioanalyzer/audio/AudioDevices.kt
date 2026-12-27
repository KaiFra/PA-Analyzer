package de.flkaiser.audioanalyzer.audio

import android.annotation.SuppressLint
import android.media.AudioDeviceInfo
import de.flkaiser.audioanalyzer.audio.upnp.UpnpRenderer

/**
 * An audio device as shown in the UI. Plain data so the selection logic is unit-testable.
 * Network renderers (UPnP/DLNA) carry their [renderer] and the type [TYPE_UPNP].
 */
data class DeviceOption(val id: Int, val type: Int, val name: String, val renderer: UpnpRenderer? = null) {
    val isBluetooth: Boolean get() = type in BLUETOOTH_OUTPUT_TYPES
    val isNetwork: Boolean get() = renderer != null

    /** Outputs that reach the speaker without a cable. */
    val isWireless: Boolean get() = isBluetooth || isNetwork

    /** Outputs that reach a speaker other than the phone's own: Bluetooth, the network, a cable, USB or HDMI. */
    val isExternal: Boolean get() = type !in PHONE_OUTPUT_TYPES
    val label: String get() = "$name (${typeLabel(type)})"

    /**
     * Identifies the device across reconnects and restarts (Android's [id] changes when it reconnects):
     * the renderer's UDN for a network device, otherwise type and name.
     */
    val key: String get() = renderer?.let { "upnp:${it.udn}" } ?: "dev:$type:$name"

    companion object {
        /** Not an Android type: a UPnP/DLNA media renderer reached over Wi-Fi. */
        const val TYPE_UPNP = 0x10000

        fun of(renderer: UpnpRenderer) = DeviceOption(renderer.optionId, TYPE_UPNP, renderer.name, renderer)
    }
}

// Newer type constants are only compared against device types; on older Android versions
// they simply never match, so using them below their API level is safe.
@SuppressLint("InlinedApi")
private val BLUETOOTH_OUTPUT_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER,
    AudioDeviceInfo.TYPE_BLE_BROADCAST,
)

/** The phone's own loudspeaker: plays the signal, but measures the phone rather than a speaker. */
@SuppressLint("InlinedApi")
private val PHONE_OUTPUT_TYPES = setOf(
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE,
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
)

/** Cable, USB and HDMI outputs, picked when no Bluetooth output is connected. */
@SuppressLint("InlinedApi")
private val WIRED_OUTPUT_TYPES = setOf(
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_USB_ACCESSORY,
    AudioDeviceInfo.TYPE_LINE_ANALOG,
    AudioDeviceInfo.TYPE_LINE_DIGITAL,
    AudioDeviceInfo.TYPE_AUX_LINE,
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_HDMI,
)

/** Outputs that make no sense for a measurement. SCO would drag the mic onto the headset. */
@SuppressLint("InlinedApi")
private val HIDDEN_OUTPUT_TYPES = setOf(
    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_TELEPHONY,
    AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
    AudioDeviceInfo.TYPE_FM,
)

@SuppressLint("InlinedApi")
private val HIDDEN_INPUT_TYPES = setOf(
    AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
    AudioDeviceInfo.TYPE_TELEPHONY,
    AudioDeviceInfo.TYPE_REMOTE_SUBMIX,
    AudioDeviceInfo.TYPE_FM_TUNER,
    AudioDeviceInfo.TYPE_TV_TUNER,
)

private val PREFERRED_INPUT_ORDER = listOf(
    AudioDeviceInfo.TYPE_USB_DEVICE,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_BUILTIN_MIC,
)

object DeviceSelection {

    /** Android's outputs, then the network renderers found on Wi-Fi. */
    fun visibleOutputs(all: List<DeviceOption>, network: List<UpnpRenderer> = emptyList()): List<DeviceOption> =
        (all.filter { it.type !in HIDDEN_OUTPUT_TYPES } + network.map(DeviceOption::of)).distinctBy { it.id }

    fun visibleInputs(all: List<DeviceOption>): List<DeviceOption> =
        all.filter { it.type !in HIDDEN_INPUT_TYPES }.distinctBy { it.id }

    /**
     * The one remembered as [savedKey] (chosen before, e.g. in an earlier session) once it is there, until
     * then the current one while it is connected, otherwise the first Bluetooth output, then a cable or USB output.
     * Network renderers are never picked on their own: they only play when chosen.
     */
    fun chooseOutput(options: List<DeviceOption>, currentId: Int?, savedKey: String? = null): DeviceOption? =
        chosen(options, currentId, savedKey)
            ?: options.firstOrNull { it.isBluetooth }
            ?: options.firstOrNull { it.type in WIRED_OUTPUT_TYPES }

    /** The remembered or current choice as for the output, otherwise prefers a USB measurement mic over the built-in mic. */
    fun chooseInput(options: List<DeviceOption>, currentId: Int?, savedKey: String? = null): DeviceOption? {
        chosen(options, currentId, savedKey)?.let { return it }
        for (type in PREFERRED_INPUT_ORDER) options.firstOrNull { it.type == type }?.let { return it }
        return options.firstOrNull()
    }

    /** What the user chose is always remembered, so a current device with another key only stands in for it. */
    private fun chosen(options: List<DeviceOption>, currentId: Int?, savedKey: String?): DeviceOption? {
        val current = options.firstOrNull { it.id == currentId }
        // Two devices can have the same key (built-in microphones): then the current one stays.
        if (current != null && current.key == savedKey) return current
        return savedKey?.let { key -> options.firstOrNull { it.key == key } } ?: current
    }
}

@SuppressLint("InlinedApi")
fun typeLabel(type: Int): String = when (type) {
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST -> "Bluetooth LE"
    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "phone speaker"
    AudioDeviceInfo.TYPE_BUILTIN_MIC -> "built-in mic"
    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "wired headset"
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "wired headphones"
    AudioDeviceInfo.TYPE_LINE_ANALOG -> "line"
    AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB"
    AudioDeviceInfo.TYPE_HDMI -> "HDMI"
    DeviceOption.TYPE_UPNP -> "network, UPnP"
    else -> "type $type"
}
