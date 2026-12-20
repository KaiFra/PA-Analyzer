# Tap tempo

Tap the circle along with the music and the app counts the tempo from the time between your taps. The longer you tap, the more precise the average gets.

## The numbers

With taps at times $t_1, t_2, \dots, t_n$ (in seconds):

- **Average** (the big number): all intervals since the first tap,

$$
\text{BPM} = \frac{60\,(n - 1)}{t_n - t_1}
$$

- **Recent**: the same over the last five taps, so it follows tempo changes quickly.
- **Peak**: the highest average reached in this session.
- **Previous**: the result of the last session.

## Why the average gets better

Each tap has a timing error of perhaps 20 to 50 ms. In the formula above only the first and the last tap matter for the span, so the error of the span stays about the same while the span grows. After 4 taps at 120 BPM (1.5 s) an error of 30 ms is 2 %, after 33 taps (16 s) only 0.2 %, below 0.3 BPM.

## Sessions

A pause longer than 3 seconds ends the session; the next tap starts a new one and the old values move to *Previous*. Taps closer than 100 ms are counted once (a double touch). Taps count when the finger touches the screen, not when it lifts, which is the moment you feel the beat.

## See also

- [Tempo detection (BPM)](bpm.md)
