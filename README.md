# Liquid Island

An iOS-style Dynamic Island for Android — rebuilt as a **Material You** app in v3.

It floats on your screen, shows what is playing (Spotify, YouTube Music, Lark Player, VLC and more), turns into a colorful music card, and expands step by step:
**pill → compact → player → wide info panel**. On rooted Xiaomi / Redmi / POCO devices it also turns off Xiaomi's own Hyper Island (Super Island) so the two never fight.

> **v3.0 — what's new**
> - **Fixed: the island now actually appears.** The overlay was measured at 1×1 px because its sizes were computed only after a settings change. The view now reloads its geometry before it is added to the window (and the service calls `reload()` again after adding it).
> - **Full Material You redesign** — a 4-tab app (Home · Look · Island · More) with a hand-built Material 3 kit: dynamic Monet colours on Android 12+, baseline fallback, light/dark/system theme.
> - **Restart SystemUI is manual** — a dedicated "Restart SystemUI" button in the Home and More tabs. Nothing restarts SystemUI automatically.
> - **Look & Feel tab** — palettes, backgrounds, equalizer styles, spring style, theme mode and a dozen motion switches.
> - **Island tab** — live preview, position/size sliders with −/+ steps, snap buttons and size presets.
> - **50+ new animations & features** — confetti, vinyl spin, art crossfade, marquee, wave ribbon, ripples, haptics, 4 equalizer styles, 4 background modes, favourites, clipboard copy, battery + clock, app grid, built-in 32-song demo radio with real cover art.
> - **160+ features** in total — see [FEATURES.md](FEATURES.md).
> - **Bundled artwork** (procedurally generated, no third-party licences) so the APK is ≥ 10 MB.

## Install

Download the latest APK from the [releases page](https://github.com/6orig/Liquid-island/releases/latest) (`LiquidIsland.apk`) and install it.

## First run

1. Open the app → **Home** tab.
2. Tap **Island enabled**. Grant **Display over other apps** when asked.
3. (Recommended) **More → Grant permissions with root** — one `su` prompt grants overlay, notification access, battery exemption and enables the notification listener.
4. Tap **▶ Demo 60s** or **♪ Demo song** on Home — the island expands briefly, then tap it to cycle compact → player → wide panel.

## Xiaomi HyperOS / MIUI

The Xiaomi switch lives in **More → Xiaomi Hyper Island** (only shown on Xiaomi/Redmi/POCO):

- **Hide Xiaomi's dynamic island** writes `persist.sys.feature.island=false` and `feature.island.debug=false`, installs a tiny Magisk/KernelSU/APatch module (`liquid-island-curtain`) so it survives reboots, and disables per-app *Notification spotlight*.
- **Restart SystemUI** is a **manual** button on the side. Tap it after toggling the Xiaomi island (the screen flashes once and comes back). You can also use the soft restart if `killall` is blocked.
- **Check state** reads the two properties and the module status back.

## Automation API

Control the island with a plain broadcast (Tasker, MacroDroid, adb):

```bash
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd toggle
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd demo
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd song
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd song:7
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd peek
adb shell am broadcast -a com.liquidisland.CONTROL --es cmd restartui
```

Commands: `toggle`, `enable`, `disable`, `demo`, `peek`, `song`, `song:N` (1–32), `restartui`, `hidexiaomi`, `showxiaomi`.

## Settings at a glance

| Tab | What you find |
| --- | --- |
| **Home** | Status card, the big enable switch, Demo 60s / Demo song, permission fix, quick actions, feature list |
| **Look** | Theme mode (System/Light/Dark), palette (Album/Aurora/Neon/Sunset/Custom with swatches), surface (Black/Gradient/Auto/Glass, colour wash, glow border), Motion switches, equalizer style, spring style |
| **Island** | Live preview, X/Y sliders + Left/Center/Right snap, W/H/expanded/info-panel sliders, corner radius, scale, size presets, peek, hide-when-idle, drag, tint, reset buttons |
| **More** | Access & root, boot, Xiaomi Hyper Island (root), Cards (notifications/timers), Apps checklist + custom package, Diagnostics, About |

Changes apply live while the island is visible.

## Build

The repo builds with the standard Android Gradle plugin (Kotlin, no dependencies):

```bash
./gradlew assembleDebug
```

Push to `main` (or open a PR) and the **Build APK** workflow builds and publishes `LiquidIsland.apk` to the rolling `latest-apk` release.

## Demo radio

The **Liquid Radio** demo library ships 32 songs with bundled cover art (480 px art + 1080 px covers) so you can try every animation without any music app. Next/previous cycles the library; the demo position advances like a real player.

## Credits & notes

- Root is the primary mode (su via Magisk / KernelSU / APatch); Manual mode works without root (grant permissions by hand).
- Xiaomi property technique follows the community [`Disable-HyperIsland`](https://github.com/myh456/Disable-HyperIsland) module (MIT).
- All artwork is procedurally generated for this project. No external libraries, no analytics, no ads, no network access is used.
