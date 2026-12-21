# Colours

A curve has **one colour in the whole app**: the measured response is blue on the Results tab, the
EQ tab, in the live spectrum, the transfer function and the RTA bars; THD is always red, a target
always grey and dashed. Every colour has a step for the light and one for the dark theme: the same
hue, with the lightness chosen so the line keeps at least 3:1 contrast to the background
(checked by `ChartColorsTest`). Curves drawn together in one chart differ clearly in hue, also
for red-green colour blindness where possible, and every chart names its curves next to the
line key.

<p>
  <img src="screenshots/appearance.png" width="400" alt="Theme setting and curve colour key, light">
  <img src="screenshots/appearance-dark.png" width="400" alt="Theme setting and curve colour key, dark">
</p>

The colours live in [`ChartColors.kt`](../app/src/main/java/de/flkaiser/paanalyzer/ui/ChartColors.kt).
Screens never define chart colours themselves: they ask the palette for a role
(`ChartTheme.palette.style(CurveRole.MEASURED)`), a harmonic (`palette.harmonic(3)`), a compared
measurement (`palette.comparison(0)`) or a state (`palette.status(Status.WARNING)`). A new kind of
curve gets a new role there. The PDF report is printed on white and uses the light steps
(`ChartPalette.Light`).

## Curves

| Role | Light | Dark | Line | Used for |
| --- | --- | --- | --- | --- |
| Measured | `#1F6FD6` | `#4B9CF5` | solid | Frequency response (fundamental), EQ "measured", live spectrum, RTA bars, transfer function magnitude and phase, level trend, compression, multitone fundamental |
| THD | `#E03A3C` | `#F06466` | solid | Total harmonic distortion (Results, max level test, report), multitone distortion |
| Rub & buzz RMS | `#7A52D8` | `#A88EF0` | solid | Rub & buzz |
| Rub & buzz peak | `#9B7DE4` | `#C9B8F7` | solid, thin | Lighter step of the same hue |
| Noise floor | `#8C8C8C` | `#8A8A8A` | dotted | Rub & buzz noise floor, multitone noise floor |
| Target | `#5F5F5F` | `#B4B4B4` | dashed | EQ target |
| Before | `#5F5F5F` | `#B4B4B4` | dashed | State before a correction (sum of sub and top now) |
| EQ | `#C4308A` | `#E863B0` | solid | Suggested EQ, filters |
| With EQ | `#2E8B2E` | `#6CC04A` | solid, thick | Predicted result of a correction (with EQ, sum after alignment) |
| Peak hold | `#E87010` | `#FF9040` | solid, thin | Peak hold in the spectrum and the RTA bars |
| Peak | `#B07C00` | `#FFCC40` | marker | Strongest peak in the live spectrum |
| Beat | `#2E8B2E` | `#6CC04A` | | BPM counter: beat flash, onset graph, level |
| Sub | `#E87010` | `#FF9040` | solid | Sub in the alignment |
| Top | `#1F6FD6` | `#4B9CF5` | solid | Top in the alignment (a measured response, so blue) |
| Coherence | `#8C8C8C` | `#8A8A8A` | area | Transfer function coherence |

Harmonics keep their colour by order, whatever else is shown:

| H2 | H3 | H4 | H5 | H6 | H7 | H8 | H9 | H10 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| gold | aqua | orange | cyan | green | brown | indigo | olive | pink |

H2 and H3 are the most distinct from the blue fundamental and the red THD. Compared
measurements (Results → Compare) take olive, aqua, orange, gold, brown and pink in that order;
each keeps its colour when another one is removed. Their fundamental is solid, their THD dashed.

## States

| State | Light | Dark | Used for |
| --- | --- | --- | --- |
| Good | `#1E7B34` | `#6CCB7A` | Within limits (SPL), clean level, mixer sent |
| Warning | `#9A5200` | `#FFB74D` | Close to a limit, uncertain delay, notes |
| Critical | `#C62828` | `#FF6B6B` | Limit exceeded, ringing frequencies, warnings in the report |

State colours are for text, markers and limit lines, never for a curve, so red on a chart line
always means THD and a red label always means "over the limit". They reach 4.5:1 contrast for
text in both themes.

## Colour scales

- **Levels** (live waterfall): *inferno*, dark = quiet, pale yellow = loud.
- **Times** (reverberation time) and other non-level values on a map: *viridis*.

Both are in `ColorScales`; a map of levels uses the same scale as the waterfall. On the room map
the level uses *inferno*, reverberation time, EDT, C80, C50 and D50 use *viridis*. Measured spots
are filled with their value's colour, the phone's position is drawn in the text colour; both have a
ring in the background colour, so they stay visible on every colour of the map.

## Theme

Settings → Appearance: *System* follows the phone, *Light* and *Dark* override it (the status and
navigation bar follow). *Colours from the wallpaper* (Material You, Android 12+, on by default)
takes buttons and backgrounds from the wallpaper; chart colours stay as listed here. The cursor
is neutral grey, so it is never mistaken for a curve.
