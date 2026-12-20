# Room modes

At low frequencies a room acts like a resonator. Between parallel walls, sound waves whose half wavelength fits the distance a whole number of times reinforce themselves: **standing waves**. At their frequencies the bass booms at some places and nearly vanishes at others, a few metres apart.

## Frequencies

For a rectangular room with length $L_x$, width $L_y$ and height $L_z$:

$$
f_{n_x n_y n_z} = \frac{c}{2} \sqrt{\left(\frac{n_x}{L_x}\right)^2 + \left(\frac{n_y}{L_y}\right)^2 + \left(\frac{n_z}{L_z}\right)^2}
$$

with $c \approx 343$ m/s and whole numbers $n_x, n_y, n_z \ge 0$.

- **Axial** modes (one $n \ne 0$): between two opposite walls, the strongest. The first one is $f = c / (2L)$: 17 Hz for a 10 m long room, 43 Hz for 4 m.
- **Tangential** modes (two $n \ne 0$): around four walls, weaker.
- **Oblique** modes (all three): weakest.

## Where they are loud

The pressure of an axial mode varies with position like

$$
p(x) \propto \cos\left(\frac{n \pi x}{L}\right)
$$

Every mode is loud at the walls and in the corners. The first mode has a pressure zero in the middle of the room; the second has zeros at a quarter and three quarters. That is why the bass changes so much as you walk through a room, and why the mixing desk should not sit at the centre of a small room.

## The Schroeder frequency

Above a certain frequency the modes overlap so densely that the room behaves statistically (diffuse field) instead of modally:

$$
f_S \approx 2000 \sqrt{\frac{T_{60}}{V}}
$$

with $T_{60}$ in seconds and $V$ in cubic metres. For a club of 1000 m³ with 1 s it is 63 Hz, for a small room of 60 m³ with 0.5 s about 180 Hz. Below $f_S$ single modes dominate.

## How the app finds them

Every point of a [room map](room-map.md) keeps its response from 20 to 300 Hz (500 ms window, 1/24 octave). The power average over all points is the room's typical response; its peaks that stand out by at least 6 dB within half an octave are listed as modes. Choosing a mode shows the level at that single frequency on the map: loud and quiet zones appear.

## What helps

- **EQ cuts** reduce a mode that is loud everywhere; they can't fill a zero (see [EQ suggestion](eq-suggestion.md)).
- **Sub placement**: a sub at a pressure zero of a mode doesn't excite it. Two subs placed symmetrically can cancel odd modes.
- **Absorption** for the bass needs thick or resonant absorbers; ordinary foam doesn't work below 200 Hz.

## See also

- [Room map](room-map.md)
- [Frequency and octaves](frequency-and-octaves.md)
