# Sound level meter

The sound level meter shows how loud it is in dB SPL, with the frequency and time weightings of real sound level meters: the momentary level (LAF), the equivalent continuous level over time (LAeq) and the C-weighted peak (LCpeak). It also keeps a log for [DIN 15905-5](din-15905.md).

## Sound pressure level

$$
L_p = 20 \log_{10} \frac{p_\text{rms}}{p_0} \qquad p_0 = 20\,\mu\text{Pa}
$$

| Level | Example |
| --- | --- |
| 30 dB | Quiet bedroom |
| 60 dB | Conversation |
| 85 dB | Long exposure starts to damage hearing |
| 100 dB | Loud concert |
| 120 dB | Close to the threshold of pain |

## Readings

- **LAF / LAS**: the A-weighted level with time weighting **Fast** ($\tau = 125$ ms) or **Slow** ($\tau = 1$ s). This is what a classic meter's needle shows.
- **LAeq**: the equivalent continuous level of an interval: the steady level with the same energy.
- **LAFmax**: the highest LAF in an interval (in the log).
- **LCpeak**: the highest instantaneous C-weighted value, for impulsive sounds.
- **LCF, LCeq**: the C-weighted level and its equivalent level (in the log), which include the bass. Z stands for no weighting at all.

## Time weighting

The squared, weighted pressure is averaged with an exponential memory of time constant $\tau$:

$$
L_\tau(t) = 10 \log_{10}\left( \frac{1}{\tau\, p_0^2} \int_{-\infty}^{t} p^2(\xi)\, e^{-(t - \xi)/\tau}\, d\xi \right)
$$

After the sound stops, the reading falls by $10 \log_{10}(e) / \tau$: 34.7 dB per second for Fast, 4.3 dB per second for Slow.

## Equivalent level

$$
L_{eq,T} = 10 \log_{10}\left( \frac{1}{T} \int_{0}^{T} \frac{p^2(t)}{p_0^2}\, dt \right)
$$

Energy counts, not the average of dB: 10 minutes at 100 dB and 20 minutes at 80 dB give an LAeq of 95.3 dB over 30 minutes, dominated by the loud part. Every +3 dB doubles the energy, so the same hearing dose is reached in half the time.

## Calibration

A phone microphone has no known sensitivity, so the meter needs an offset: the SPL a full-scale sine would produce,

$$
L = 20 \log_{10} \hat{a} + L_\text{offset}
$$

for a sine of peak amplitude $\hat{a}$ (full scale = 1). The default of 120 dB is only a rough guess. **Calibrate** in the tool's settings sets the offset so the meter agrees with a calibrator (94 dB at 1 kHz) or a class 1 or 2 meter next to the phone. The settings show the level while you calibrate; wait until it is steady.

The calibration belongs to the microphone and its processing: a USB microphone has its own, and after changing the microphone the meter says if that one is not calibrated yet. The [stepped measurement](stepped.md) uses the same calibrations. What the microphone has logged before is corrected too, since its sensitivity was the same. Phone microphones and their [processing](mic-processing.md) may compress above about 100 to 110 dB.

> A phone is no class 1 or class 2 instrument. The readings are a good guide at the mixing desk, not a certified measurement.

## See also

- [Frequency weighting A, C and Z](frequency-weighting.md)
- [DIN 15905-5](din-15905.md)
- [Decibels and levels](decibels.md)
