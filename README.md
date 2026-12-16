# Liquid Island

An iOS-style Dynamic Island for Android, also replaces the Xiaomi Hyper Island.

It floats on your screen, shows what is playing (Spotify, Lark Player and many more), turns into a colorful music card, and expands step by step:
**pill → compact → player → full info panel**.

## Features

- Pill-shaped island with custom spring physics (idle pill, compact with album art + equalizer, expanded player, wide info panel)
- Tap to cycle: compact → player → info panel → compact. Swipe up/down to collapse/expand, long-press to open the player app, drag the awake island to move it
- Player: album art, title, artist, album, seekable progress bar, previous / play-pause / next
- **Colors**: multi-color palette extracted from album art, or Aurora / Neon / Sunset / Custom palettes. Animated rotating color wash and glowing border while music plays
- Jelly press animation on tap, color pulse on track change, pops out briefly when the track changes
- **Xiaomi Hyper Island killer** (root): turns off Xiaomi's own dynamic island for good. Writes `persist.sys.feature.island=false` / `feature.island.debug=false`, persists them in a tiny Magisk / KernelSU / APatch module so they survive reboots, disables per-app Notification spotlight via the MIUI provider, and restarts SystemUI
- **Cards besides music**: running stopwatch / countdown from any clock app (read from notifications' chronometer), latest notifications, each with its own color and glyph
- **Info panel** (second tap, bigger): now playing with progress, active timer, latest notifications, apps in the island
- **Apps optimization**: checklist of 26 apps by kind (music, video, messaging, maps, clock) plus add-your-own package, or "any media player"
- Settings app: Root / Manual access, X/Y position, W/H size, expanded size, info panel size, corner radius, scale, spring style, peek time, hide when idle, drag, tint, equalizer, palette, notifications, timers

## Settings

| Control | What it does |
| --- | --- |
| Access mode | Root (default) or Manual |
| Grant permissions | Runs the permission commands through `su` |
| Hide Xiaomi's dynamic island | Root: turns off Hyper Island / Super Island, persists after reboot, restarts SystemUI |
| Island enabled | Turns the overlay on or off |
| Demo 15s / 60s | Preview the island without music (a fake track with color cycling) |
| X position / Y position | Where the island sits (offset from center, distance from top) |
| Left / Center / Right | Snap presets |
| Width / Height (W/H) | Size of the sleeping pill |
| Expanded width / height | Size of the player |
| Info panel width / height | Size of the full info view (second tap) |
| Palette | Album art colors, Aurora, Neon, Sunset, or Custom (tap swatches to cycle) |
| Apps | Which apps the island shows; add custom packages; "any media player" |

Changes apply live while the island is visible.

## Build

Push to any branch and download the APK from **Actions > Build APK > Artifacts > LiquidIsland-apk**, or from the rolling release:
`https://github.com/6orig/Liquid-island/releases/latest/download/LiquidIsland.apk`

The app has **no external dependencies** (pure Android framework), so the APK builds in about a minute.

## Setup

1. Install the APK and open **Liquid Island**.
2. Tap *Grant permissions with root* and allow the su prompt (also grants notification access).
3. Turn on *Hide Xiaomi's dynamic island* if you are on a Xiaomi / Redmi / POCO device.
4. Turn on **Island enabled**. Use *Demo* to preview.
5. Adjust X/Y/W/H and the palette.

## Notes

- Media info comes from Android media sessions; notifications and stopwatches/timers come from notification access.
- Root is only used for granting permissions and for the Xiaomi Hyper Island switch. The island itself is a normal overlay window.
- SystemUI restarts briefly (about a second) when you toggle the Xiaomi setting — that is how HyperOS reloads the property.
