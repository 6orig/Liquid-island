# Liquid Island

An iOS-style Dynamic Island for Android — rebuilt as a **Material You** app in v3.

It floats on your screen, shows what is playing (Spotify, YouTube Music, Lark Player, VLC and more), turns into a colorful music card, and expands step by step:
**pill → compact → player → wide info panel**. On rooted Xiaomi / Redmi / POCO devices it also turns off Xiaomi's own Hyper Island (Super Island) so the two never fight.

> **v3.1 — what's new**
> - **Fixed the crash on launch.** The Material palette was being built in a field initializer before the Activity was attached (null `applicationContext`), so the app died the instant it opened. All context work now happens in `onCreate`, and `Prefs` is null-safe.
> - **The island is classic black.** Pure black body, white controls, no gradients, no glow, no colour wash. The Settings app still uses Material You colours.
> - **The island can no longer be dragged on screen.** It stays exactly where the settings put it — position only changes from the sliders, presets, or by dragging the island in the live preview inside the Island tab. A "Restart the island" button re-applies everything.
> - **Beat lines.** The equalizer inside the island follows the beat: real audio spectrum via the microphone (optional, RECORD_AUDIO) or a synced synthetic beat for the built-in demo radio. Lines jump high on strong beats and are clipped inside the island — they never leave it. New sensitivity slider (1–10×) and 4 styles.
> - **More features:** pill progress hairline, auto-collapse timer, quiet hours at night, microphone toggle, and the return of the compact-pill title.
> - **Optimized:** zero per-frame allocations in the island loop, LRU album-art cache, downsampled hero images, dead gradient code removed.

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
| **Look** | Classic-black info card, Motion switches (confetti, vinyl, ripple, marquee, jelly, haptics, calm), Beat lines (on/off, bounce, sensitivity, style, microphone), Pill (progress hairline, auto-collapse), Theme mode (System/Light/Dark) |
| **Island** | Live preview you can drag to set position, X/Y sliders + Left/Center/Right snap, W/H/expanded/info-panel sliders, corner radius, scale, size presets, peek, hide-when-idle, reset buttons, Restart the island |
| **More** | Access & root, boot, Xiaomi Hyper Island (root), Cards (notifications/timers), Apps checklist + custom package, Diagnostics, About |

Changes apply live while the island is visible.

## Build

The repo builds with the standard Android Gradle plugin (Kotlin, no dependencies):

```bash
./gradlew assembleDebug
```

Push to `main` (or open a PR) and the **Build APK** workflow builds and publishes `LiquidIsland.apk` to the rolling `latest-apk` release.

## Demo radio

The **Liquid Radio** demo library ships 32 songs with bundled cover art (480 px art + 1080 px covers) so you can try every animation without any music app. Next/previous cycles the library; the demo position advances like a real player and the beat lines follow a synthetic ~115 BPM groove. For real players, allow the microphone (Look → Beat lines) so the lines follow the actual bass of the song.

## Credits & notes

- Root is the primary mode (su via Magisk / KernelSU / APatch); Manual mode works without root (grant permissions by hand).
- Xiaomi property technique follows the community [`Disable-HyperIsland`](https://github.com/myh456/Disable-HyperIsland) module (MIT).
- All artwork is procedurally generated for this project. No external libraries, no analytics, no ads, no network access is used.
