package de.flkaiser.audioanalyzer.audio

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.projection.MediaProjection
import android.os.Build
import androidx.annotation.RequiresApi
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import androidx.core.content.ContextCompat
import de.flkaiser.audioanalyzer.audio.upnp.UpnpControl
import de.flkaiser.audioanalyzer.audio.upnp.UpnpRenderer
import de.flkaiser.audioanalyzer.audio.upnp.Wav
import de.flkaiser.audioanalyzer.audio.upnp.WavServer
import de.flkaiser.audioanalyzer.live.LiveInput
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

class AudioException(message: String) : Exception(message)

/**
 * Plays test signals on the chosen output (usually Bluetooth, or a UPnP/DLNA renderer on the network)
 * while recording the microphone. Every tool goes through here with the global [AudioSetup].
 */
class AudioEngine(private val context: Context) {

    private val audioManager = context.getSystemService(AudioManager::class.java)

    fun outputDevices(): List<AudioDeviceInfo> = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()

    fun inputDevices(): List<AudioDeviceInfo> = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS).toList()

    /** The connected Android device behind [option], null for a network renderer or a device that is gone. */
    fun outputDevice(option: DeviceOption?): AudioDeviceInfo? =
        option?.takeIf { !it.isNetwork }?.let { o -> outputDevices().firstOrNull { it.id == o.id } }

    fun inputDevice(option: DeviceOption?): AudioDeviceInfo? = option?.let { i -> inputDevices().firstOrNull { it.id == i.id } }

    /** True when the device offers the unprocessed source (no AGC, noise suppression or EQ). */
    val supportsUnprocessed: Boolean
        get() = audioManager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"

    val micSourceLabel: String get() = if (supportsUnprocessed) "unprocessed" else "voice recognition"

    /** What [source] means on this phone, e.g. "unprocessed" for [MicSource.AUTO]. */
    fun micSourceLabel(source: MicSource): String = if (source == MicSource.AUTO) micSourceLabel else source.label.lowercase()

    /**
     * Starts recording, then plays [signal] (mono) and keeps recording until
     * [recordSamples] samples are captured. Runs on [Dispatchers.IO]; cancellation stops both streams.
     */
    suspend fun playAndRecord(
        signal: FloatArray,
        sampleRate: Int,
        recordSamples: Int,
        channel: OutputChannel,
        output: DeviceOption?,
        input: DeviceOption?,
        micSource: MicSource = MicSource.AUTO,
        onProgress: (Double) -> Unit,
    ): FloatArray = playFramesAndRecord(signal.size, { from, count, out -> channel.interleave(signal, from, count, out) }, sampleRate, recordSamples, output, input, micSource, onProgress)

    /**
     * Like [playAndRecord], but plays interleaved stereo frames ([stereo] holds left, right,
     * left, ...), e.g. a sweep on the left channel followed by one on the right.
     */
    suspend fun playStereoAndRecord(
        stereo: FloatArray,
        sampleRate: Int,
        recordSamples: Int,
        output: DeviceOption?,
        input: DeviceOption?,
        micSource: MicSource = MicSource.AUTO,
        onProgress: (Double) -> Unit,
    ): FloatArray = playFramesAndRecord(stereo.size / 2, { from, count, out -> stereo.copyInto(out, 0, 2 * from, 2 * (from + count)) }, sampleRate, recordSamples, output, input, micSource, onProgress)

    private suspend fun playFramesAndRecord(
        frames: Int,
        fill: (from: Int, count: Int, out: FloatArray) -> Unit,
        sampleRate: Int,
        recordSamples: Int,
        output: DeviceOption?,
        input: DeviceOption?,
        micSource: MicSource,
        onProgress: (Double) -> Unit,
    ): FloatArray = withContext(Dispatchers.IO) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw AudioException("Microphone permission is required.")
        }
        output?.renderer?.let { renderer ->
            return@withContext playNetworkAndRecord(renderer, frames, fill, sampleRate, recordSamples, inputDevice(input), micSource, onProgress)
        }
        val record = createRecord(sampleRate, inputDevice(input), micSource)
        val track = try {
            createTrack(sampleRate, outputDevice(output))
        } catch (e: Exception) {
            record.release()
            throw e
        }
        try {
            val recording = FloatArray(recordSamples)
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw AudioException("The microphone could not be started. Is another app using it?")
            }
            // Make sure audio is actually flowing before playback starts.
            var recorded = readInto(record, recording, 0, min(recordSamples, sampleRate / 50))
            coroutineScope {
                val playback = async(Dispatchers.IO) { play(track, frames, fill) }
                while (recorded < recordSamples) {
                    ensureActive()
                    recorded += readInto(record, recording, recorded, min(recordSamples - recorded, sampleRate / 10))
                    onProgress(recorded.toDouble() / recordSamples)
                }
                playback.await()
            }
            recording
        } finally {
            runCatching { track.pause(); track.flush(); track.stop() }
            track.release()
            runCatching { record.stop() }
            record.release()
        }
    }

    /**
     * Plays the frames on a network renderer: they are written to a WAV file that the phone serves
     * over HTTP, and the renderer is told to play its URL. The renderer buffers for an unknown time
     * before it plays, so the microphone records from before the start; once the renderer reports
     * PLAYING, the returned window starts [NETWORK_LEAD_SEC] (the silence in front of the signal)
     * minus [NETWORK_MARGIN_SEC] later. What is left of the renderer's latency then shows up as delay,
     * like Bluetooth latency, and the deconvolution finds it.
     */
    private suspend fun playNetworkAndRecord(
        renderer: UpnpRenderer,
        frames: Int,
        fill: (from: Int, count: Int, out: FloatArray) -> Unit,
        sampleRate: Int,
        recordSamples: Int,
        input: AudioDeviceInfo?,
        micSource: MicSource,
        onProgress: (Double) -> Unit,
    ): FloatArray = coroutineScope {
        val stereo = FloatArray(2 * frames)
        val chunk = FloatArray(2 * 4_096)
        var position = 0
        while (position < frames) {
            val count = min(4_096, frames - position)
            fill(position, count, chunk)
            chunk.copyInto(stereo, 2 * position, 0, 2 * count)
            position += count
        }
        val lead = (NETWORK_LEAD_SEC * sampleRate).toInt()
        val wav = Wav.stereo16(stereo, sampleRate, leadFrames = lead, trailFrames = sampleRate / 2)
        val address = try {
            WavServer.localAddressFor(renderer.host)
        } catch (e: Exception) {
            throw AudioException("${renderer.name} can't be reached. Is the phone on the same Wi-Fi?")
        }
        val maxSamples = recordSamples + lead + (NETWORK_START_TIMEOUT_SEC * sampleRate).toInt()
        val recording = FloatArray(maxSamples)
        val record = createRecord(sampleRate, input, micSource)
        val control = UpnpControl(renderer)
        val server = WavServer(wav, address)
        // Written by the recorder, read by the code that starts the renderer.
        val recorded = AtomicInteger(0)
        val windowStart = AtomicInteger(-1)
        var recorder: Job? = null
        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw AudioException("The microphone could not be started. Is another app using it?")
            }
            // Recording runs on its own while the renderer is set up and started.
            val recorderJob = async(Dispatchers.IO) {
                while (isActive) {
                    val start = windowStart.get()
                    val end = if (start >= 0) start + recordSamples else maxSamples
                    val done = recorded.get()
                    if (done >= end) break
                    if (start < 0 && done >= maxSamples) throw AudioException("${renderer.name} did not start playing in time.")
                    recorded.addAndGet(readInto(record, recording, done, min(end - done, sampleRate / 20)))
                    if (start >= 0) onProgress(((recorded.get() - start).toDouble() / recordSamples).coerceIn(0.0, 1.0))
                }
            }
            recorder = recorderJob
            try {
                runCatching { control.stop() }
                control.setUri(server.url, "Audio Analyzer test signal", WavServer.MIME)
                control.play()
            } catch (e: Exception) {
                throw AudioException(e.message ?: "${renderer.name} could not be started.")
            }
            val playedAt = recorded.get()
            val rate = "%.1f kHz".format(sampleRate / 1000.0)
            var startedAt = -1
            val deadline = System.currentTimeMillis() + NETWORK_START_TIMEOUT_SEC * 1000L - 500
            while (startedAt < 0 && System.currentTimeMillis() < deadline) {
                when (runCatching { control.transportState() }.getOrElse { "UNKNOWN" }) {
                    "PLAYING" -> startedAt = recorded.get()
                    // Renderers that don't answer GetTransportInfo: assume playback began with Play.
                    "UNKNOWN", null -> startedAt = playedAt
                    "STOPPED", "NO_MEDIA_PRESENT" -> if (server.requests > 0 && recorded.get() - playedAt > sampleRate * 3) {
                        throw AudioException("${renderer.name} stopped right away. It may not play WAV at $rate; try 48 kHz.")
                    }
                }
                if (startedAt < 0) delay(80)
            }
            if (startedAt < 0) {
                throw AudioException(
                    if (server.requests == 0) "${renderer.name} never fetched the test signal. A firewall or guest Wi-Fi may block it."
                    else "${renderer.name} did not start playing. It may not play WAV at $rate; try 48 kHz.",
                )
            }
            val start = (startedAt + lead - (NETWORK_MARGIN_SEC * sampleRate).toInt()).coerceIn(0, maxSamples - recordSamples)
            windowStart.set(start)
            recorderJob.await()
            recording.copyOfRange(start, start + recordSamples)
        } finally {
            withContext(NonCancellable) {
                recorder?.cancelAndJoin()
                runCatching { control.stop() }
            }
            server.close()
            runCatching { record.stop() }
            record.release()
        }
    }

    /** Opens the chosen microphone for the live analyzer (same source and processing as for measurements). */
    fun openLiveMic(sampleRate: Int, input: AudioDeviceInfo?, source: MicSource): LiveInput =
        LiveInput(createRecord(sampleRate, input, source), float = true)

    /** Microphone sources this phone offers. */
    val micSources: List<MicSource> get() = MicSource.available(supportsUnprocessed)

    /**
     * Opens what the phone plays (media, games and unknown usages of other apps) through a granted
     * capture. Apps that opt out of capture stay silent.
     */
    @RequiresApi(Build.VERSION_CODES.Q)
    fun openPlaybackCapture(projection: MediaProjection, sampleRate: Int): LiveInput {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw AudioException("Microphone permission is required.")
        }
        val config = AudioPlaybackCaptureConfiguration.Builder(projection)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build()
        // Float if the device supports it for capture, otherwise 16 bit.
        for (encoding in listOf(AudioFormat.ENCODING_PCM_FLOAT, AudioFormat.ENCODING_PCM_16BIT)) {
            val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, encoding)
            if (minBuffer <= 0) continue
            val record = try {
                AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(encoding)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build(),
                    )
                    .setAudioPlaybackCaptureConfig(config)
                    .setBufferSizeInBytes(max(minBuffer * 4, sampleRate * 4))
                    .build()
            } catch (e: UnsupportedOperationException) {
                null
            } catch (e: IllegalArgumentException) {
                null
            } catch (e: SecurityException) {
                throw AudioException("Microphone permission is required.")
            }
            if (record != null && record.state == AudioRecord.STATE_INITIALIZED) {
                return LiveInput(record, float = encoding == AudioFormat.ENCODING_PCM_FLOAT)
            }
            record?.release()
        }
        throw AudioException("Phone audio can't be captured at $sampleRate Hz.")
    }

    private fun readInto(record: AudioRecord, buffer: FloatArray, offset: Int, count: Int): Int {
        if (count <= 0) return 0
        val n = record.read(buffer, offset, count, AudioRecord.READ_BLOCKING)
        if (n < 0) throw AudioException("Recording failed (error $n).")
        return n
    }

    private suspend fun play(track: AudioTrack, total: Int, fill: (from: Int, count: Int, out: FloatArray) -> Unit) = coroutineScope {
        val chunk = 4_096
        val frames = FloatArray(2 * chunk)
        track.play()
        var position = 0
        while (position < total) {
            ensureActive()
            val count = min(chunk, total - position)
            fill(position, count, frames)
            var written = 0
            while (written < 2 * count) {
                ensureActive() // an output that takes nothing must not keep Stop waiting
                val n = track.write(frames, written, 2 * count - written, AudioTrack.WRITE_BLOCKING)
                if (n < 0) throw AudioException("Playback failed (error $n).")
                written += n
            }
            position += count
        }
    }

    private fun createRecord(sampleRate: Int, input: AudioDeviceInfo?, micSource: MicSource = MicSource.AUTO): AudioRecord {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
            .build()
        val minBuffer = AudioRecord.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBuffer <= 0) throw AudioException("The microphone does not support $sampleRate Hz.")
        val source = micSource.androidSource(supportsUnprocessed)
        val record = try {
            if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw AudioException("Microphone permission is required.")
            }
            AudioRecord.Builder()
                .setAudioSource(source)
                .setAudioFormat(format)
                .setBufferSizeInBytes(max(minBuffer * 4, sampleRate * 4))
                .build()
        } catch (e: UnsupportedOperationException) {
            throw AudioException("The microphone does not support $sampleRate Hz.")
        } catch (e: SecurityException) {
            throw AudioException("Microphone permission is required.")
        }
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw AudioException("The microphone could not be opened at $sampleRate Hz.")
        }
        if (input != null) record.setPreferredDevice(input)
        return record
    }

    private fun createTrack(sampleRate: Int, output: AudioDeviceInfo?): AudioTrack {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minBuffer = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        if (minBuffer <= 0) throw AudioException("Playback at $sampleRate Hz is not supported.")
        val track = try {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(max(minBuffer * 2, sampleRate * 2 * 4 / 4))
                .build()
        } catch (e: UnsupportedOperationException) {
            throw AudioException("Playback at $sampleRate Hz is not supported.")
        }
        if (track.state != AudioTrack.STATE_INITIALIZED) {
            track.release()
            throw AudioException("Playback could not be started at $sampleRate Hz.")
        }
        if (output != null) track.setPreferredDevice(output)
        return track
    }

    companion object {
        /** Silence in front of the signal on network renderers, so a slow start doesn't cut it. */
        const val NETWORK_LEAD_SEC = 1.5

        /** How much earlier than the expected start the returned recording begins. */
        const val NETWORK_MARGIN_SEC = 0.5

        /** Longest time a renderer may take from Play until it plays. */
        const val NETWORK_START_TIMEOUT_SEC = 12
    }
}
