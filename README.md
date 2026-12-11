# Stronghold Calculator (Android, Java)

Finds a Bedrock stronghold from eye of ender throws, with a floating window that reads the
coordinates you copy in Minecraft. One throw already gives a guess; more throws sharpen it.

## Build and run in Code on the Go

1. Copy this folder onto the phone and open it in Code on the Go.
2. Run it. The first build may take a while.
3. Code on the Go runs its own Gradle (9.6.1 at the time of writing), so the project uses Android Gradle
   plugin 9.3.1 (`build.gradle`) and has no Gradle wrapper. If it complains about a version, create a fresh
   project from the app's template and copy its plugin version and compileSdk into `build.gradle` and
   `app/build.gradle`.

## Use

1. In Minecraft: Settings, Creator tab, turn on copy coordinates and choose **precise**.
2. Open the app once and allow "Display over other apps" (tap **Start bubble** if it asks). From then on, opening the
   app starts the floating window and goes straight back to the game screen. Open the app again while the window is
   running, or hold the logo in the window, to see the app screen.
3. The app logo appears over the game. Drag it anywhere. Tap it to open the window.
4. Switch to Minecraft. For each point: copy the coordinate, then tap **Paste** in the window.
   Order: A where you threw, B under the hovering eye. That alone gives a guess.
   For a sharper answer throw again from a spot at least 100 blocks to the side (C and D), then optionally E and F.
5. The window lists the top 5 guesses: staircase, chance, distance and Nether coordinates. The six small boxes show
   which throws are filled in.

Window (the logo in its top-left corner manages everything):

- **Tap the logo once**: minimize to the plain logo, instantly.
- **Tap three times quickly** (the minimized icon counts the same taps): close the floating window.
- **Hold it**: open the app screen.
- **Drag the logo** (or empty header space): move the window.
- **Header chips** (tap to toggle): **1.18+ / 1.16**, **Normal / Ranked**, **Random / Village**. Ranked always uses the
  village grid, so that chip is dimmed and locked while Ranked is on.
- **Eye button** (top right): focus. Tap it, then tap the coordinates of the guess you are walking to. Tap it twice
  quickly to focus the top guess at once. The window
  shrinks to a bar: [exit] [starter coordinates] [nether coordinates]. It follows that guess as you add throws.
  Only the exit button drags the bar; tapping it brings the full window back.
- Undo removes the last coordinate, Reset clears all six. Paste turns green with one buzz when captured, red with two
  buzzes when it was not a coordinate, a repeat of the last one, empty, or blocked.

## Settings (in the app)

- **1.18+ / 1.16**: which village grid is used (34 chunks from 1.18.30, 27 chunks before).
- **Ranked**: the stronghold is kept within 1200 blocks of spawn (optional spawn field; blank means near 0, 0 with
  300 blocks of slack). Turns the village grid on.
- **Village grid**: on by default. Off (Random) means a stronghold can be anywhere, which is plain triangulation like
  the first version of this app: with two or more throws the crossing is snapped to the nearest chunk. One throw
  then only gives a rough, wide guess.
- **Floating window**: window opacity and text opacity (0 to 100, text only changes the table), window size and
  minimized icon size (10 to 300), minimized icon opacity (0 to 100), background and accent colour (swatches, the
  rainbow circle for a colour picker, or a hex code), and **Show tips** (hints in the window; warnings always show).
  Changes apply to the open window. The accent colour is also used across the app.
- The app and the floating window ask for the display's highest refresh rate.
- The map under the result shows the chunk grid, and with the village grid on, the village cells and scattered squares.

## Phone settings that matter (HiOS and similar)

- Lock the app in the recent apps screen and set its battery use to unrestricted, or the system may kill the floating window.
- If Paste never captures, the system is probably not giving it focus; see Notes.

## Notes

- Android only lets the app with input focus read the clipboard. The window briefly becomes focusable when you tap Paste,
  reads, then gives focus back to Minecraft. This may pause the game for a moment; if it opens the pause
  menu, tell me and I will change the approach.
- No library dependencies, so it builds offline.

## How the estimate works

Every chunk gets a score: how likely a stronghold is there, times how likely nothing nearer to you is a stronghold
(the eye always points at the nearest one), times how well it lines up with your throws. Chunks are grouped by the
village cell or scattered square they belong to, and the groups are ranked.

- Scattered strongholds: the world is cut into 200 x 200 chunk squares. Each has a 25 percent chance of one stronghold,
  placed in chunks 50 to 149 of the square.
- Village strongholds: three near spawn, each placed on a village start. Villages sit on a grid, and how likely each
  cell is comes from simulating the placement rule (the tables in `VillageGrid.java` and `index.html`).
- One throw gives a ranked list of possible places along the line. Two or more throws cross, and the most likely
  chunk wins. In simulated worlds a shown chance of 20 to 40 percent is right about that often.

Three independent options, picked at the top of the page (the window uses the same choices):

- **1.18+ or 1.16**: 1.18+ is the grid from 1.18.30 (34 chunks apart, villages only in the first 25 chunks of a cell,
  so no villages in the other 144 blocks). 1.16 is the older grid (27 chunks apart, first 17 chunks).
- **Normal or Ranked**: Ranked keeps the stronghold within 1200 blocks of spawn. Spawn is optional. Left blank it is
  assumed to be near 0, 0 and the limit gets 300 blocks of slack. If nothing lines up inside the limit, the limit is
  ignored and a note says so. Ranked always uses the village grid.
- **Random or Village**: Village uses the village grid and scattered squares; Random allows a stronghold anywhere.

The math lives twice, in `Calculator.java` / `VillageGrid.java` (bubble) and in `assets/index.html` (page).
Keep them in step.

## Layout

- `Calculator.java` the estimate: throws, scoring, ranking (plain Java)
- `VillageGrid.java` where strongholds can be: scattered squares and the village grid (plain Java)
- `BubbleService.java` the floating window (icon, panel, focus bar) and clipboard capture
- `Slots.java` the six shared slots A to F, plus the options and look settings
- `MainActivity.java` WebView host and the Start/Stop switch
- `assets/index.html` the calculator page
