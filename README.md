# Liquid Island

An iOS-style Dynamic Island for Android. It floats on your screen, shows what is playing in **Spotify** and **Lark Player** (any player optional), and expands with spring animations when you tap it.

## Features

- Pill-shaped island with spring animations (idle pill, compact with album art + equalizer, expanded player)
- Tap to expand or collapse, swipe up or down, long-press to open the player app
- Expanded view: album art, title, artist, seekable progress bar, previous / play-pause / next
- Jelly press animation on tap, accent colour taken from the album art
- Pops out briefly when the track changes
- Settings app: **Root** / Shizuku / Manual access, **position X and Y**, **size W and H**, expanded size, corner radius, scale, spring style, peek time, hide when idle, tint, equalizer, players
- **Access modes**: Root, Shizuku or Manual. In Root or Shizuku mode one button grants the overlay permission, notification access and background permission for you (no manual toggling and no "restricted setting" prompts)

## Settings

| Control | What it does |
| --- | --- |
| Access mode | Root (default), Shizuku or Manual |
| Grant permissions | Runs the permission commands through `su` (root) or Shizuku |
| Island enabled | Turns the overlay on or off |
| X position | Horizontal offset from the centre of the screen (negative = left, positive = right) |
| Y position | Distance from the top edge of the screen |
| Left / Center / Right | Presets that snap the sleeping pill to an edge or the centre |
| Width (W) / Height (H) | Size of the idle pill |
| Expanded width / height | Size of the player when it opens |
| Corner radius, Scale | Shape of the pill and global scaling |

Changes apply live: the island moves and resizes as you drag the sliders.

## Build

Push to `main` (or any branch) and download the APK from **Actions > Build APK > Artifacts > LiquidIsland-apk**, or run locally with `./gradlew :app:assembleDebug` and open the project in Android Studio.

## Setup

1. Install the APK and open **Liquid Island**.
2. Pick a mode:
   - **Root**: choose Root mode, tap *Grant permissions with root*, allow the su prompt.
   - **Shizuku**: start Shizuku, choose Shizuku mode, tap *Grant permissions with Shizuku*, allow the Shizuku prompt.
   - **Manual**: use the settings buttons to enable overlay permission and notification access.
3. Turn on **Island enabled**. Use **Demo** to preview without playing music.
4. Adjust X, Y, W and H in the app; the island updates immediately.

## Notes

- Media info comes from Android media sessions, so any player that publishes one works. Spotify (`com.spotify.music`) and Lark Player (`com.dywx.larkplayer`) are filtered by the player switches.
- Shizuku/root is only used for granting permissions. The island itself is a normal overlay window.
