# Feedback

Feedback is the howl or ring when a microphone picks up its own sound from the speakers and amplifies it again. It always starts at single frequencies. The feedback finder spots them in the live spectrum and suggests narrow notch filters.

## Why it happens

The microphone signal goes through the mixer and amplifier to the speaker, through the room back to the microphone: a loop with the open-loop gain $G(f)$. The loop runs away (Barkhausen, or the Nyquist stability criterion) at frequencies where

$$
|G(f)| \ge 1 \qquad \text{and} \qquad \arg G(f) = n \cdot 360^\circ
$$

The loop gain varies strongly with frequency (speaker response, room reflections, microphone pattern), so it reaches 1 first at a few frequencies. Just below the limit the system already **rings**: a tone decays slowly after the source stops, which sounds coloured. The gain before feedback is the margin to that point.

## How the finder detects it

On every live spectrum:

1. **Prominence**: local maxima are compared with the median of their ±1/3-octave surroundings (leaving out ±1/24 octave around the peak). Peaks at least 15 dB above (adjustable) are candidates.
2. **Tracking**: candidates at the same frequency (within 1/24 octave) are followed from spectrum to spectrum.
3. **Persistence**: a candidate that stays for 0.3 s and doesn't decay counts as ringing. A struck note decays; feedback stays or grows. Short blips, decaying notes, glides and broad bumps are ignored.

## Notch suggestions

Each ringing frequency gets a narrow peak filter (Q 10, -6 dB) that gets 3 dB deeper each time the same frequency rings again, down to -12 dB. A Q of 10 is about 1/7 octave wide: it takes out the loop gain at the critical frequency while hardly changing the sound (see [parametric filters](eq-filters.md)).

## Avoiding feedback

- Keep microphones behind the main speakers and out of the monitors' main lobe; use cardioid or supercardioid microphones aimed away from the speakers.
- Every halving of the distance between talker and microphone gives 6 dB more signal at the same gain.
- Fewer open microphones: each open one adds to the loop gain.
- Notch only after placing things well, and use as few, as narrow notches as possible.

## See also

- [Live spectrum](live-spectrum.md)
- [Parametric filters](eq-filters.md)
