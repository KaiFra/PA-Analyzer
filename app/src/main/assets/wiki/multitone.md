# Multitone distortion

A multitone plays many sine tones at once, so the speaker works the way it does with music. Everything the microphone hears between the tones is distortion: harmonics and, much more of it, intermodulation between the tones. One measurement gives the response and the total distortion over frequency. The method follows the sparse multitone of IEC 60268-21 and the multi-tone distortion (MTD) of Klippel measurement systems.

## The test signal

$K$ tones, $R$ per octave, logarithmically spaced between the lowest and highest frequency, all with the same amplitude $a$:

$$
x(t) = \sum_{i=1}^{K} a \cos\left(2\pi f_i t + \varphi_i\right)
$$

- **On the FFT grid.** The signal repeats every $N$ samples (a power of two, set by the period). Each tone sits exactly on a bin of an FFT that is one period long: $f_i = k_i \, f_s / N$.
- **Odd bins only.** All $k_i$ are odd. Then every even-order product (second and fourth harmonic, $f_1 + f_2$, $f_1 - f_2$) lands on an even bin, between the tones, and never hides in a tone.
- **Pink like music.** Equal amplitudes on a logarithmic grid put the same power into every octave, as pink noise does.
- **Crest factor.** The phases $\varphi_i$ are pseudo-random with a fixed seed, so the same settings always give the same signal. They are chosen for the crest factor $C = \hat{x} / x_\text{RMS}$ of the settings: 12 dB is about what music and pink noise have. With sparse tones about 10 dB is the lowest that can be reached (the clipping algorithm gains only about 1 dB over the best random phases).

The test plays two periods of silence (the noise floor), then the tone for one period more than is averaged. The first period lets the speaker, its limiter and the room's reverberation settle.

## What a nonlinear system adds

A speaker's output can be written as a power series of its input, $y = h_1 x + h_2 x^2 + h_3 x^3 + \ldots$ With two tones $f_1$ and $f_2$, the square adds $2 f_1$, $2 f_2$, $f_1 + f_2$ and $f_2 - f_1$; the cube adds $3 f_1$, $2 f_1 \pm f_2$, $2 f_2 \pm f_1$ and more. With $K$ tones the number of products grows with $K^2$ and $K^3$: they fill the spectrum between the tones.

A [sweep](sweep.md) shows only the harmonics $2f$, $3f$ of a single tone. With music, intermodulation is most of the distortion: a large cone excursion in the bass ($Bl(x)$, suspension stiffness) modulates the mids and highs, the Doppler effect of the moving cone shifts them, and the voice coil inductance $L(x)$ changes with position. A multitone shows all of it at once, so its distortion is usually much higher than the THD of a sweep at the same level.

## Separating fundamental and distortion

The periods are averaged and transformed with one FFT of exactly $N$ points, without a window. As the signal is periodic in $N$, every tone falls on its own bin with no leakage:

- The **excited bins** $k_i$ are the fundamental.
- **All other bins** hold distortion and noise.

Some odd-order products, such as $2 f_1 - f_2$ or $f_1 + f_2 - f_3$, can land on an excited bin. Only $K$ of many thousand bins are excited, so their share is negligible.

## The results

All levels are in dB re full scale out and full scale in, like the [frequency response](frequency-response.md) of the sweep. With a [microphone calibration](mic-calibration.md), the microphone's deviation at each tone is removed.

**Fundamental** at each tone, the transfer function:

$$
L_\text{F}(f_i) = 20 \lg \frac{|Y(k_i)|}{|X(k_i)|}
$$

**Distortion**: the power of all unexcited bins between the two neighbouring tones, on the same scale:

$$
L_\text{D}(f_i) = 10 \lg \frac{\sum_{k_{i-1} < k < k_{i+1}, \, k \ne k_i} |Y(k)|^2}{|X(k_i)|^2}
$$

The first and the last tone have only one neighbour and get no distortion value.

**Relative distortion** is the distance between the two curves, $L_\text{D} - L_\text{F}$ in dB, or in percent $100 \cdot 10^{(L_\text{D} - L_\text{F})/20}$. -40 dB is 1 %.

**Total distortion** over the whole range, one number:

$$
\text{TMD} = 100 \% \cdot \sqrt{\frac{\sum_{k \notin \{k_i\}} |Y(k)|^2}{\sum_{i} |Y(k_i)|^2}}
$$

summed from the lowest to the highest tone.

**Noise floor**: the same sums over the recording of the silence. The **noise limit** is what the total distortion would read with noise alone, the lowest value this measurement can show.

The **Spectrum** view shows single FFT bins: the tones, and the highest bin between them in each 1/96 octave. Single strong products, such as the second harmonic of a bass tone, stand out there.

> The distortion sum depends on how many tones there are and how far apart. Compare multitone measurements only with the same tones per octave, range and crest factor.

## Averaging and noise

The periods are averaged sample by sample (synchronous averaging). Fundamental and distortion repeat in every period and stay; noise does not, and its power drops by the number of periods $M$, $10 \lg M$ dB: four periods give 6 dB, sixteen give 12 dB. See [signal-to-noise ratio](signal-to-noise.md).

The noise floor is measured in two silent periods before the tone and divided by $M$, so it matches the averaged result. Where the distortion is less than 6 dB above the noise floor, it is mostly noise: raise the level, measure closer or average more periods.

## Bluetooth and network speakers: the clock offset

The phone records with its own clock. A Bluetooth receiver or a [network renderer](network-output.md) plays with its own, which runs slightly faster or slower, typically by tens of ppm (parts per million). A period of $N$ played samples then arrives as $N (1 + \varepsilon)$ recorded samples. That matters: at 100 ppm and a 1.4 s period, a 10 kHz tone moves by 1 Hz, more than one FFT bin. Its leakage spreads over the neighbouring bins and would read as several percent of distortion.

The app measures and removes the offset before the analysis:

1. **Coarse**: the cross-correlation of the first and the last averaged period shows how far apart they really are, to a fraction of a sample: $\varepsilon = \Delta n / ((M - 1) N)$.
2. **Fine**: with a remaining error $\delta$, the phase of the tone at bin $k_i$ advances by $\Delta\varphi_i = -2\pi k_i \delta$ from period to period. A weighted fit over all tones gives $\delta$ to about 0.01 ppm.
3. **Resampling**: the recording is read at the corrected positions with a windowed sinc interpolator (Kaiser window, 48 taps), so every period is exactly $N$ samples again.

The result shows the offset found, e.g. "clock +23.4 ppm" (positive: the output runs fast). Two checks compare how much the periods differ from each other with the noise floor: if the tones change between periods (dropouts, a limiter, a clock that wanders) or the distortion does not repeat (a lossy codec), the result says so.

If the first and the last period don't resemble each other at all, there is no offset to find: the output dropped out for a moment, or a burst of noise covered a period. The measurement then ends with "The test signal was not received cleanly"; measure again. A [stepped measurement](stepped.md) tries such a step up to three times by itself.

## What a phone can resolve

- **Bluetooth codecs** (SBC, AAC, aptX, LDAC) are lossy. They hide their quantization noise next to loud tones, which is exactly where multitone distortion is measured. Over Bluetooth, low distortion values show the codec, not the speaker. A cable from the phone to the mixer or amplifier, or a UPnP/DLNA renderer that gets a lossless WAV, avoids it.
- **The microphone** distorts and finally clips near loud speakers; its distortion is then part of the result. Keep the input peak well below 0 dBFS and use the unprocessed source (see [microphone processing](mic-processing.md)), as automatic gain control or noise suppression change the signal.
- **Noise** from the room and the microphone sets the floor; the noise limit shows where it is.
- **Bass**: tones closer than a few FFT bins (low frequencies, short periods) leave little room for distortion between them. A longer period resolves the bass better.

## Settings

- **Level (RMS)** of the whole signal; peaks reach level plus crest factor.
- **Crest factor**: 10, 12 or 14 dB.
- **From / To**: range of the tones. The highest tone stays below 0.418 times the sample rate (about 20 kHz at 48 kHz, 18.4 kHz at 44.1 kHz).
- **Tones per octave**: 3 to 24. More tones give more points, but each tone gets less level.
- **Period**: 0.7, 1.4 or 2.7 s; the FFT resolution is $f_s / N$, about 0.73 Hz for 1.4 s at 48 kHz.
- **Averages**: 2 to 16 periods.

> High levels can damage speakers and hearing. Start low and raise the level step by step.

## See also

- [Harmonic distortion and THD](harmonic-distortion.md)
- [Stepped measurement and maximum level](stepped.md)
- [FFT, resolution and windows](fft-and-windows.md)
- [Signal-to-noise ratio and averaging](signal-to-noise.md)
- [Network output (UPnP/DLNA)](network-output.md)
- [Measurement databases](database.md)
