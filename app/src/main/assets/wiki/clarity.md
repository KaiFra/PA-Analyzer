# Clarity and definition

How clear speech and music sound depends on how much energy arrives early, within the first 50 to 80 ms, compared with what arrives later. Early reflections fuse with the direct sound and help; late ones blur the next syllable or note.

## Definitions (ISO 3382-1)

With $h(t)$ the [impulse response](impulse-response.md), starting at the direct sound:

$$
C_{50} = 10 \log_{10} \frac{\int_0^{50\,\text{ms}} h^2(t)\, dt}{\int_{50\,\text{ms}}^{\infty} h^2(t)\, dt} \qquad C_{80} = 10 \log_{10} \frac{\int_0^{80\,\text{ms}} h^2(t)\, dt}{\int_{80\,\text{ms}}^{\infty} h^2(t)\, dt}
$$

$$
D_{50} = \frac{\int_0^{50\,\text{ms}} h^2(t)\, dt}{\int_0^{\infty} h^2(t)\, dt} \qquad C_{50} = 10 \log_{10} \frac{D_{50}}{1 - D_{50}}
$$

The start is the onset of the direct sound: the first sample within 20 dB of the peak.

## Typical values

| Value | For | Good |
| --- | --- | --- |
| C50 | Speech | above 0 dB, clear above +3 dB |
| D50 | Speech | above 50 % |
| C80 | Music | -2 to +2 dB for orchestra; amplified pop and rock want more |

## Why 50 and 80 ms

Hearing integrates reflections arriving shortly after the direct sound into one event, louder and fuller (the precedence effect). For speech the window is about 50 ms, the length of a short syllable; for music it is longer, about 80 ms. Energy after that is heard as reverberation.

## What changes them

- **Distance**: close to a speaker the direct sound dominates and clarity is high. Beyond the critical distance the reverberant field takes over.
- **Directivity**: speakers that aim the sound at the listeners and away from walls and ceiling raise clarity.
- **Absorption**: shorter [reverberation](reverberation.md) means less late energy.

## See also

- [Reverberation time](reverberation.md)
- [Room map](room-map.md)
