# Tempo detection (BPM)

The BPM counter listens to the music and finds its tempo in beats per minute. It looks for sudden rises in loudness, such as drum hits, and then for the time interval at which they repeat best.

## Step 1: filter

The signal passes a 4th-order Butterworth high-pass and low-pass (24 dB per octave each), set by the preset: *Kick and bass* keeps the low end where most pop and dance music has its beat, *Hi-hats* the top, *Full range* everything.

## Step 2: onset envelope

Every 5 ms the mean power of the filtered signal is measured over the last 20 ms (long enough for whole periods of bass notes, short enough to keep a drum attack sharp) and converted to dB. The **onset** is the rise since the previous frame:

$$
o[n] = \max\!\big(0,\; L[n] - L[n-1]\big) \qquad L[n] = \max\!\big(10 \log_{10} E[n],\; L_\text{gate}\big)
$$

Working in dB makes the detection independent of the volume; below the **noise gate** $L_\text{gate}$ everything counts as silence. A beat flash is shown when an onset exceeds 1.5 dB and three times its recent average.

## Step 3: autocorrelation

The last 8 seconds of the envelope $o$ (lightly smoothed, mean removed) are compared with shifted copies of themselves:

$$
r[\ell] = \frac{1}{N - \ell} \sum_{n=0}^{N-\ell-1} o[n]\, o[n+\ell]
$$

If the beat repeats every $\ell$ frames, $r[\ell]$ has a peak there. Each peak in the allowed tempo range gets a score

$$
s(\ell) = \big(r[\ell] + 0.5\, r[2\ell]\big) \cdot \exp\!\left(-\frac{1}{2}\left(\frac{\log_2(\text{BPM}_\ell / 120)}{1.5}\right)^2\right)
$$

The $r[2\ell]$ term favours periods whose double also repeats (a real beat). The second factor is a mild preference for tempos around 120 BPM, which settles whether a song is at 70 or 140 BPM when both fit. The best peak is refined between frames with a parabola, and $\text{BPM} = 60\, f_\text{env} / \ell$ with the envelope rate $f_\text{env} = 200$ Hz.

## Step 4: steady display

The confidence of an estimate is $r[\ell] / r[0]$, from 0 (noise) to 1 (perfectly periodic). The display shows the median of the last five estimates with confidence of at least 0.1, updated twice a second, so a single outlier doesn't make the number jump.

## When it gets it wrong

- **Half or double tempo**: both are periodic. Narrow the tempo range, for example 120 to 240 for drum and bass.
- **No stable number**: music without a clear beat, or the filter removes it. Try another preset.
- **Noise**: raise the noise gate so that room noise between beats counts as silence.

## See also

- [Tap tempo](tap-tempo.md)
- [Live spectrum](live-spectrum.md)
