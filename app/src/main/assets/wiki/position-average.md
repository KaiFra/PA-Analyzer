# Averaging positions

The response at one spot in a room is full of reflections and [room modes](room-modes.md) that are different a metre away. Averaging several positions keeps what they have in common, the speaker, and fills in what is local, the room. That is the curve to base an [EQ](eq-suggestion.md) on.

## How to measure

Measure 3 to 5 spots spread over the listening area, at ear height, save each, then tick them in the list of saved measurements and choose **Average**. The result is saved as a new measurement.

## How it is computed

1. **Common range**: only frequencies all positions cover.
2. **Level alignment**: positions further away are simply quieter. Each one is shifted to the first one's median level between 200 Hz and 2 kHz.
3. **Power average** (RMS average, as in REW) of the aligned magnitudes, point by point:

$$
L_\text{avg}(f) = 10 \log_{10}\left( \frac{1}{M} \sum_{m=1}^{M} 10^{L_m(f)/10} \right)
$$

A dip at one position (a cancellation) is filled by the others, because power averaging is dominated by the larger values. A resonance of the speaker shows at every position and stays.

4. **Distortion** is averaged as absolute level (fundamental plus relative level), then made relative to the averaged fundamental again. Rub and buzz, already relative at each position, is averaged directly.

## Why not average dB

The arithmetic mean of dB values gives a deep dip at one position too much weight: one position with -20 dB at a frequency would pull the average down by 5 dB with four positions. The power average only drops by 1.2 dB, matching that the energy is still there in the room.

> Averaging doesn't remove what all positions share, such as a mode in the middle of the room that is loud everywhere. That is real and an EQ cut helps there.

## See also

- [Comparing measurements](compare.md)
- [EQ suggestion](eq-suggestion.md)
- [Room modes](room-modes.md)
