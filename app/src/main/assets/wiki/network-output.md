# Network output (UPnP/DLNA)

Besides Bluetooth, the test signal can go to a device on the Wi-Fi: an AV receiver, a network streamer, a smart speaker, a TV or a media player such as Kodi. The app talks to it with UPnP AV, the standard behind DLNA, which almost every network audio device understands.

## Finding devices

In Settings → Audio, **Search** sends an SSDP request (a UDP multicast to 239.255.255.250, port 1900) into the network. Every media renderer answers with the address of its description, from which the app reads its name and its AVTransport service. Found devices appear in the output list with *(network, UPnP)*. The phone has to be in the same Wi-Fi as the device; guest networks and client isolation block the search.

## Playing the sweep

The output is global (see [Audio settings](audio-setup.md)): once a renderer is chosen, every tool that plays a test signal uses it, the frequency response, the [sub/top alignment](time-alignment.md), the [stepped measurement](stepped.md) and the [room map](room-map.md). The app remembers the renderer and picks it again after a restart, as soon as the search finds it.

Android can't route its audio output to a UPnP device, so the app does what a music app does: it writes the sweep as a 16-bit WAV file, serves it from the phone over HTTP and tells the renderer to play that URL (SetAVTransportURI and Play). The file starts with 1.5 s of silence, so a renderer that fades in or starts late doesn't cut the sweep.

## Latency

A renderer buffers for a moment before it plays, often a second or more, and the time changes from play to play. The microphone therefore records from before the start. As soon as the renderer reports *PLAYING*, the app knows roughly where the sweep begins and keeps the recording from 0.5 s before that point. The rest of the latency is found like Bluetooth latency: the [deconvolution](deconvolution.md) puts the impulse response peak at the true arrival time, and each repetition is aligned on its own peak before [averaging](signal-to-noise.md).

$$
t_\text{delay} = t_\text{renderer} + \frac{d}{c}
$$

The delay shown under the result includes the renderer's remaining latency, so it says nothing about the distance in this case.

## Tips

- Set the level on the device and leave the sweep level in the app as it is.
- Switch off room correction, loudness, night mode and sound programs on the receiver: they change the response that is measured.
- If a device stays silent, set the sample rate in Settings → Audio to 48 kHz: not every renderer plays 96 kHz WAV.
- *Both* channels or one of them can be chosen as for Bluetooth; the [sub/top alignment](time-alignment.md) needs a renderer that plays stereo.
