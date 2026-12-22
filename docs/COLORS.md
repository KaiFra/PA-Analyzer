# Colours

The app has **one accent colour, the blue of the measured curve**. Buttons, links, selected
chips and tabs, the tool icons on the welcome page and the "Continue" card all use it; every
card, tile, readout and list has the same background. Any other colour on a screen means
something: a curve (below) or a state (fine, close to a limit, over it). Errors are the same
red as "over the limit".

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

The colours live in [`ChartColors.kt`](../app/src/main/java/de/flkaiser/audioanalyzer/ui/ChartColors.kt).
Screens never define chart colours themselves: they ask the palette for a role
(`ChartTheme.palette.style(CurveRole.MEASURED)`), a harmonic (`palette.harmonic(3)`), a compared
measurement (`palette.comparison(0)`) or a state (`palette.status(Status.WARNING)`). A new kind of
curve gets a new role there. The PDF report is printed on white and uses the light steps
(`ChartPalette.Light`).

## Curves

| Role | Light | Dark | Line | Used for |
| --- | --- | --- | --- | --- |
| Measured | `#1F6FD6` | `#4B9CF5` | solid | Frequency response (fundamental), EQ "measured", live spectrum, RTA bars, transfer function magnitude and phase, level trend, compression, multitone fundamental |
| THD | `#E03A3C` | `#F06466` | solid | Total harmonic distortion (Results, stepped measurement, report), multitone distortion |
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

| State | Light | Dark | Banner light | Banner dark | Used for |
| --- | --- | --- | --- | --- | --- |
| Good | `#1E7B34` | `#6CCB7A` | `#B9F0B8` / `#1F5027` | `#1D5128` / `#B8F1B9` | Within limits (SPL), clean level, mixer sent |
| Warning | `#9A5200` | `#FFB74D` | `#FFDCC3` / `#6C3A07` | `#633F00` / `#FFDDB4` | Close to a limit, uncertain delay, notes |
| Critical | `#C62828` | `#FF6B6B` | `#FFDAD6` / `#73332E` | `#733332` / `#FFDAD8` | Limit exceeded, ringing frequencies, warnings, errors |

State colours are for text, markers and limit lines, never for a curve, so red on a chart line
always means THD and a red label always means "over the limit" (or an error: the theme's error
colour is the critical red). They reach 4.5:1 contrast for text on the page and 3:1 for the large
values on cards, in both themes. A banner or a highlighted row in a state (the SPL status, the
newest feedback frequency, an error card) has the banner background with its text colour
(`palette.statusContainer(...)`, `palette.onStatusContainer(...)`), never a see-through tint.

## Colour scales

- **Levels** (live waterfall): *inferno*, dark = quiet, pale yellow = loud.
- **Times** (reverberation time) and other non-level values on a map: *viridis*.

Both are in `ColorScales`; a map of levels uses the same scale as the waterfall. On the room map
the level uses *inferno*, reverberation time, EDT, C80, C50 and D50 use *viridis*. Measured spots
are filled with their value's colour, the phone's position is drawn in the text colour; both have a
ring in the background colour, so they stay visible on every colour of the map.

## App colours

The theme ([`AppColors`](../app/src/main/java/de/flkaiser/audioanalyzer/ui/Theme.kt)) uses Material's
tonal steps of the measured blue (`#1F6FD6`) and neutral backgrounds with a hint of it. There is no
second accent: Material's *tertiary* is the same as the *secondary*.

| Role | Light | Dark | Used for |
| --- | --- | --- | --- |
| Primary | `#005CBB` | `#ABC7FF` | Buttons, links, selected tab, headings in settings, "Continue" card, tool icons on the welcome page |
| Secondary container | `#DAE2F9` | `#3E4759` | Selected chips and segmented buttons |
| Background | `#F9F9FF` | `#111318` | Page; every chart is drawn straight on it |
| Card | `#E2E2E9` | `#33353A` | Cards, tool tiles, readouts, wiki lists, tool tabs, the BPM circle |
| Text / muted text | `#1A1C20` / `#44474E` | `#E2E2E9` / `#C4C6D0` | |
| Error | `#C62828` | `#FF6B6B` | Same as *Critical* |

Rules for screens: a box of content is a `Card` (or `ReadoutCard`) with its default colour;
a chart has no box of its own; emphasis uses `primary`, not a colour of its own; a state uses
`Status`. `ChartColorsTest` checks that the accents keep the measured blue's hue and that text
reads on page and cards. The window background before the first frame has the page colour too
(`res/values*/colors.xml`).

## Theme

Settings → Appearance: *System* follows the phone, *Light* and *Dark* override it (the status and
navigation bar follow). *Colours from the wallpaper* (Material You, Android 12+, off by default)
takes buttons and backgrounds from the wallpaper instead of the blue above; chart and state
colours stay as listed here. The cursor is neutral grey, so it is never mistaken for a curve.
