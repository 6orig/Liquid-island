# Liquid Island

An iOS-style Dynamic Island for Android. It floats at the top of the screen, shows what is playing in **Spotify** and **Lark Player** (any player optional), and expands with spring animations when you tap it.

## Features

- Pill-shaped island with spring animations (idle pill, compact with album art + equalizer, expanded player)
- Tap to expand or collapse, swipe up or down, long-press to open the player app
- Expanded view: album art, title, artist, seekable progress bar, previous / play-pause / next
- Jelly press animation on tap, accent colour taken from the album art
- Pops out briefly when the track changes
- Settings app: scale, idle size, expanded size, X and Y position, corner radius, spring style, peek time, hide when idle, tint, equalizer
- **Access modes**: Manual, **Shizuku** or **Root**. In Shizuku or Root mode one button grants the overlay permission, notification access and background permission for you (no manual toggling and no "restricted setting" prompts)

## Build

Push to `main` and download the APK from **Actions > Build APK > Artifacts**, or open the project in Android Studio and run `app`.

## Setup

1. Install the APK and open **Liquid Island**.
2. Pick a mode:
   - **Shizuku**: start Shizuku, choose Shizuku mode, tap *Grant permissions*, allow the Shizuku prompt.
   - **Root**: choose Root mode, tap *Grant permissions*, allow the su prompt.
   - **Manual**: use the two settings buttons to enable overlay permission and notification access.
3. Turn on **Island enabled**. Use **Demo** to preview without playing music.

## Notes

- Media info comes from Android media sessions, so any player that publishes one works. Spotify (`com.spotify.music`) and Lark Player (`com.dywx.larkplayer`) are filtered by the player switches.
- Shizuku/root is only used for granting permissions. The island itself is a normal overlay window.
