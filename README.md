# Stronghold Calculator

Finds a Minecraft **Bedrock** stronghold from eye of ender throws. A floating window reads the coordinates you
copy in game, so you never leave Minecraft. One throw already gives a ranked guess, and more throws sharpen it.

<!-- Showcase video link goes here --> https://youtu.be/loZmo5FT3Pc

## Screenshots

<img src="docs/screenshots/in-app-graph.jpg" alt="In-app measurement graph" width="360">

*In-app measurement graph*

<img src="docs/screenshots/floating-window.png" alt="Floating window support" width="560">

*Floating window support*

<img src="docs/screenshots/focus-bar.png" alt="Focus bar in game" width="640">

*Note: in realistic cases, you will likely get coordinates of a random spot near the stronghold village instead of the actual starter staircase*

## How to use

1. In Minecraft settings, open the "Creator" tab and turn on "Enable Copy Coordinate". Always copy with
   "My Position" (the one with decimals), as it gives much better results than "Block Position".
2. Open the app once and allow "Display over other apps". From then on, opening the app starts the floating window
   and returns to the game. Open the app again while the window is running, or hold the logo in the window, to see
   the app screen.
3. The app logo appears over the game. Drag it anywhere, tap it to open the window.
4. Switch to Minecraft. For each point, copy the coordinate, then tap **Paste** in the window.
   A is where you threw, B is under the hovering eye. That alone gives a guess.
   For a sharper answer, throw again from a spot at least 100 blocks to the side (C and D), then optionally E and F.
5. The window lists the top 5 guesses with stairs, chance, distance and Nether coordinates. The six small boxes show
   which throws are filled in.

### Floating window

The logo in the top-left corner manages the window:

- **Tap once**: minimize to the plain logo.
- **Tap three times quickly** (the minimized icon counts the same taps): close the floating window.
- **Hold**: open the app screen.
- **Drag** the logo, or empty header space: move the window.

Header chips (tap to toggle): **1.21 / 1.16**, **Normal / Ranked**, **Random / Village**. Ranked always uses the
village grid, so that chip is locked while Ranked is on.

**Eye button** (top right): focus. Tap it, then tap the coordinates of the guess you are walking to. Tap it twice
quickly to focus the top guess at once. The window shrinks to a bar: [exit] [starter coordinates] [nether
coordinates]. It follows that guess as you add throws. Only the exit button drags the bar, and tapping it brings the
full window back.

Undo removes the last coordinate, Reset clears all six. Paste turns green with one buzz when captured, and red with
two buzzes when it was not a coordinate, a repeat of the last one, empty, or blocked.

## Settings (in the app)

- **1.21 / 1.16**: which village grid is used.
- **Ranked**: the stronghold is kept within 1200 blocks of spawn (optional spawn field; blank means near 0, 0 with
  300 blocks of slack). Turns the village grid on.
- **Village grid**: on by default. Off (Random) means a stronghold can be anywhere, which is plain triangulation like
  the first version of this app.
- **Floating window**: window opacity, text opacity, window size, minimized icon size and opacity (sliders), background
  and accent colour (swatches, a colour picker, or a hex code), and **Show tips** (hints in the window; warnings
  always show). Changes apply to the open window.
- Window opacity fades every fill (background, buttons, bars). Outlines fade with it but stay at 10 percent at least,
  so the window can still be found at 0 percent. Text opacity only changes the table text.
- The app and the floating window ask for the display's highest refresh rate.

## How the calculation works

1. **Throw to line.** Each throw is two points: where you threw (A) and where you stood under the hovering eye (B).
   They give a direction. The eye aims at a chunk corner, and the starter staircase sits at `chunk x 16 + 4`.
   Coordinates with decimals give much better lines than whole numbers.
2. **Where a stronghold can be.** The app scores every chunk near the line, using two kinds of strongholds:
   - *Village strongholds*: near spawn, each stronghold is placed on a village start. Villages sit on a grid of
     cells, and a cell holds one village with about a 27% chance, starting somewhere in the first part of the cell.
     How likely each cell is comes from simulating the placement rule (tables in `VillageGrid.java` and `index.html`).
   - *Scattered strongholds*: the world is cut into 200 x 200 chunk squares. Each has a 25% chance of one stronghold,
     placed in chunks 50 to 149 of the square.
3. **Score and rank.** A chunk's score is how likely a stronghold is there, times how likely it is that no nearer
   stronghold would have attracted the eye (it always points at the nearest one), times how well it lines up with
   your throws. Chunks are grouped by village cell or scattered square, and the top five groups are shown with their
   chance.
4. **More throws.** Two or more crossing throws pick the most likely chunk in each group instead of its average, which
   tightens the guess. With one throw you get a direction and a ranked list of places along it.
5. **Options.** *Ranked* keeps the stronghold within 1200 blocks of spawn. If nothing lines up inside the limit, the
   limit is ignored and a note says so. *Random* turns the village grid off: a stronghold can be anywhere, so the
   app snaps the crossing of two or more throws to the nearest chunk border.

### Village grid numbers

| Version | Cell size | Villages can start in | No-village gap | Credit |
|---|---|---|---|---|
| 1.16 | 27 chunks (432 blocks) | first 17 chunks (272 blocks) | 160 blocks | Ma Ehy's MCPE Stronghold Calculator, matches Bedrock Ranked's village grid tutorial |
| 1.21 | 34 chunks (544 blocks) | first 26 chunks (416 blocks) | 128 blocks | Bedrock Ranked's village grid tutorial |

Bedrock's generation is not officially documented, so these numbers and the placement rule come from the community
and may be refined.

## Build and run in Code on the Go

1. Copy this folder onto the phone and open it in Code on the Go.
2. Run it. The first build may take a while.
3. Code on the Go runs its own Gradle (9.6.1 at the time of writing), so the project uses Android Gradle
   plugin 9.3.1 (`build.gradle`) and has no Gradle wrapper. If it complains about a version, create a fresh
   project from the app's template and copy its plugin version and compileSdk into `build.gradle` and
   `app/build.gradle`.

## Phone settings that matter

- Lock the app in the recent apps screen and set its battery use to unrestricted, or the system may kill the floating window.
- If Paste never captures, the system is probably not giving it focus; see Notes.

## Notes

- Android only lets the app with input focus read the clipboard. The window briefly becomes focusable when you tap Paste,
  reads, then gives focus back to Minecraft. This may pause the game for a moment.
- No library dependencies, so it builds offline.
- The math lives twice, in `Calculator.java` / `VillageGrid.java` (floating window) and in `assets/index.html` (app
  page). Keep them in step.

## Credits

Made by echrvna with the help of Claude. Built using Code on the Go.

- **Bedrock Ranked**: the 1.21 and 1.16 village grid sizes (village grid tutorial) https://bedrockranked.com
- **Ma Ehy**: the 1.16 village grid mechanics (MCPE Stronghold Calculator) https://github.com/ma-ehy/MCPE-Stronghold-Calculator
- **BowlerGuy**: village grid explanation, used as a cross-check https://youtu.be/_jmNzzJLEdY
- **pf1219**: StroCate, used as a cross-check https://github.com/pf1219/StroCate-MCBE_Stronghold_Calculator
- **Ninjabrain**: Ninjabrain Bot, the original inspiration for this project https://github.com/Ninjabrain1/Ninjabrain-Bot

## Layout

- `Calculator.java` the estimate: throws, scoring, ranking (plain Java)
- `VillageGrid.java` where strongholds can be: scattered squares and the village grid (plain Java)
- `BubbleService.java` the floating window (icon, panel, focus bar) and clipboard capture
- `Slots.java` the six shared slots A to F, plus the options and look settings
- `Refresh.java` asks for the display's highest refresh rate
- `MainActivity.java` WebView host; starts the floating window on launch
- `assets/index.html` the calculator page
- `docs/screenshots/` the pictures used in this file
