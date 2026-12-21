# Comparing measurements

Compare draws the fundamental (and THD, when shown) of saved measurements on top of the open one: before and after EQ, left against right speaker, two positions or two venues. The chips show each curve's level at the cursor and the difference to the open measurement.

## Align levels

Two measurements at different distances or volumes differ by a constant offset that hides the tonal differences. **Align levels** shifts each compared curve by

$$
\Delta L = \operatorname{median}_{200\,\text{Hz} \dots 2\,\text{kHz}} L_\text{open}(f) - \operatorname{median}_{200\,\text{Hz} \dots 2\,\text{kHz}} L_\text{compared}(f)
$$

The median ignores single peaks and dips, so a resonance in one of them doesn't shift the alignment.

## What a fair comparison needs

- The same phone (or the same calibrated microphone) and the same [microphone processing](mic-processing.md).
- The same position, or several positions averaged (see [averaging positions](position-average.md)).
- The same analysis settings, especially [smoothing](smoothing.md) and [IR window](ir-window.md).

## Reading the difference

A difference that follows the EQ you applied confirms the EQ. Differences that jump up and down over narrow ranges are usually position changes, not the system. Differences below about 1 dB are within the repeatability of a phone measurement in a room.

## Comparing other measurements

The database page compares measurements of every tool, also of different tools, with the same level alignment and a table of their results. See [measurement databases](database.md).

## See also

- [Measurement databases](database.md)
- [Averaging positions](position-average.md)
- [Frequency response](frequency-response.md)
