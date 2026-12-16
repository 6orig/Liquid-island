# Liquid Island 3.0 — Feature List (160+)

A complete inventory of everything in the app. Grouped by area.

## 1. The island itself — shape, states & physics
1. Idle pill state (sleeping dots)
2. Compact state — album art + title + equalizer
3. Expanded player state — full art, title, artist, album, progress
4. Wide info panel state — everything at once (music + timer + notices + apps)
5. Notification card state — app icon, title, text, expand-to-open
6. Timer card state — stopwatch / countdown ring, elapsed and remaining time
7. Four-state tap cycle: idle → compact → player → wide panel
8. Spring physics engine written from scratch (no libraries)
9. Three spring presets: Soft / Normal / Snappy
10. Overshoot pop-out when a track changes
11. Jelly squish animation on touch
12. Drag the awake island freely anywhere on screen (position saved)
13. Double-tap compact pill = play / pause
14. Swipe left/right on the player = previous / next track
15. Swipe left/right on the wide panel = cycle cards
16. Swipe up to collapse, swipe down to expand
17. Tap outside the controls on the wide panel to collapse
18. Long-press to open the current player app
19. Long-press on compact = expand straight to the wide panel
20. Screen-off pause: animation stops and resumes when the screen turns on
21. Clamping keeps the island on-screen even with extreme X/Y values
22. Edge margin so it can never hide under a notch or off-screen
23. `hideIdle` mode: island sleeps away when nothing is playing/active

## 2. Animations & visual effects
24. Confetti particle burst on track change (real particle system)
25. Shake/wobble animation on track change
26. Album-art crossfade when the song changes
27. Spinning vinyl disc (expanded state, togglable)
28. Marquee title for long track names (togglable)
29. Flowing wave ribbon behind the player header (togglable)
30. Four equalizer styles: bars / wave line / dots / pulse
31. Animated rotating colour wash (palette rotation, togglable)
32. Glowing gradient border around the island (togglable)
33. Four background modes: black / palette gradient / auto gradient / liquid glass
34. Tap ripple effect (circular touch feedback, togglable)
35. Haptics on every interaction (togglable)
36. Calm motion mode — reduces all animation for accessibility/battery
37. Idle hint dots on the sleeping pill (togglable)
38. Smooth animated state transitions (spring-driven width/height)
39. Timer ring animation (progress arc)
40. Equalizer stops when paused (calm, honest state)
41. Particle physics with gravity and drag
42. Progress bar tap/drag to seek with smooth thumb
43. Animated play/pause glyph morph (play ↔ pause)
44. Heart pop animation when favouriting

## 3. Music & media
45. Reads the current media session (title, artist, album, art, progress)
46. Play / pause, next / previous, seek from the island
47. Works with any media app (Spotify, YouTube Music, Lark, VLC, MIUI Music…)
48. Live progress timer while playing
49. Position-aware previous (restarts track if > 3 s in)
50. Media session artwork extraction at full resolution
51. Album-art colour extraction (vibrant multi-colour palette)
52. Built-in **Liquid Radio** demo player with 32 bundled songs
53. Demo songs use real bundled cover art (480px art + 1080px cover per song)
54. Demo tracks cycle through next/previous
55. Demo play/pause toggle
56. Demo position advances so the progress bar moves
57. Demo runs 60/120 s from the Home tab, or via notifications/shortcuts
58. Auto-pause/resume safe-catch on every media command (no crashes on odd players)
59. App filter: any-player mode
60. Per-app enable checklist

## 4. Cards & notifications
61. Stopwatch card — elapsed time from any running clock timer
62. Countdown timer card — remaining time + ring
63. Timer card surfaces automatically when a timer starts
64. Timer scanning every second; finished timers disappear
65. Notification card — app icon, title, text
66. Notification card surfaces on new notification + brief peek
67. Ongoing-notification filter toggle
68. Notification access toggle
69. Per-notification tap opens the source app
70. Notification cards colour-adapted per app

## 5. Island personalisation (Island tab)
71. X position slider (−600…600 dp)
72. Y position slider (0…1200 dp)
73. Left / Center / Right snap buttons
74. Width (W) slider
75. Height (H) slider
76. Expanded width slider
77. Expanded height slider
78. Wide info-panel width slider
79. Wide info-panel height slider
80. Corner radius slider
81. Scale slider (50–150 %)
82. Size presets: Small / Normal / Big / Huge
83. Reset position button
84. Reset size button
85. Peek-on-track-change toggle
86. Peek duration slider (1–15 s)
87. Hide-when-idle toggle
88. Drag-to-move toggle
89. Tint-from-album-art toggle
90. Live island preview inside the app (cycles idle → compact → expanded, mirrors your size settings)

## 6. Look & Feel (Material You / Monet)
91. **Material You dynamic colour** from the wallpaper on Android 12+ (`@android:color/system_*`)
92. Light + dark dynamic palettes (system light/dark variants)
93. Material 3 baseline palette fallback on older Android
94. Night theme support
95. Theme mode: System / Light / Dark
96. Palette: Album Art
97. Palette: Aurora
98. Palette: Neon
99. Palette: Sunset
100. Palette: Custom — three colours picked from 12 swatches each
101. Palette preview strip
102. Animated colour wash toggle
103. Glowing border toggle
104. Background mode chips (Black / Gradient / Auto / Glass)
105. Spring style chips (Soft / Normal / Snappy)
106. Equalizer style chips
107. Motion switches group (confetti, vinyl, waves, ripple, marquee, jelly, haptics, calm)
108. Material 3 cards, buttons (filled/tonal/outlined), chips, sliders, switches, sheets
109. Bottom navigation with 4 tabs (Home / Look / Island / More)
110. Bottom sheets for Restart SystemUI, Diagnostics and About
111. Hero artwork cards on every screen
112. Custom app icon: adaptive foreground + monochrome (themed icons) + legacy round
113. Quick Settings tile icon + notification icon
114. Ripple feedback on every tappable row

## 7. App shell & ease of use
115. Friendly Home tab: live "Island is running" status card
116. One big "Island enabled" switch on Home
117. Demo 60 s button + Demo song button right on Home
118. "Still needed" permission card with a one-tap root fix
119. Quick actions card (Restart SystemUI, Test the island, Fix permissions)
120. What's-outside feature list on Home
121. Look & Feel shortcut card
122. Permission checklist in More (overlay, notification access, battery)
123. One-tap root "Grant permissions with root"
124. One-tap "Disable battery optimisation"
125. Root mode toggle (with live root status)
126. Start-on-boot toggle
127. Diagnostics sheet: overlay, notification access, service, pref, error, root, device, layout
128. About sheet
129. Launcher shortcuts: "Demo" and "Toggle island" shortcuts
130. Quick Settings tile toggles the island from the shade
131. Back button closes sheets and returns to Home
132. Toast confirmations for every action
133. Automatic re-check of permissions on resume
134. Android 13+ POST_NOTIFICATIONS request flow

## 8. Xiaomi Hyper Island killer (root)
135. Detects Xiaomi / Redmi / POCO devices
136. Writes `persist.sys.feature.island=false`
137. Writes `feature.island.debug=false`
138. resetprop support (Magisk/KernelSU/APatch)
139. Tiny Magisk/KernelSU/APatch module (`liquid-island-curtain`) with `system.prop` — survives reboots
140. Disables per-app "Notification spotlight" via the MIUI provider
141. Restore Xiaomi island (properties + removes the module)
142. Property status readout
143. Module installed/absent readout
144. **MANUAL SystemUI restart** — a dedicated "Restart SystemUI" button (Home + More), never automatic
145. Soft restart (pkill) fallback for ROMs where killall is blocked
146. The Xiaomi section is hidden on non-Xiaomi devices (no clutter)

## 9. Automation & power features
147. Broadcast control API (`com.liquidisland.CONTROL`): toggle/enable/disable/demo/peek/song/song:N/restartui/hidexiaomi/showxiaomi
148. Tasker / MacroDroid compatible with plain `am broadcast`
149. Launcher shortcut actions `DEMO15` and `TOGGLE`
150. Foreground service with special-use type (never silently killed)
151. Sticky service (START_STICKY) — restarts itself
152. Boot receiver + package-replaced receiver to restore after updates
153. Shared-preference live reload: every setting applies to the island instantly
154. Favourite tracks stored and shown with a heart
155. Copy track info to clipboard from the wide panel
156. Battery level + charging bolt in the wide panel header
157. Clock in the wide panel header
158. App icon grid in the wide panel (tap to open the app)
159. App icon cache for smooth wide-panel drawing
160. Memory-safe bitmap cache for art/icons

## 10. Bundled content (what makes the APK ≥ 10 MB)
161. 32 album-art images (480 px, `res/raw/art_01…32.jpg`)
162. 32 full covers (1080 px, `res/raw/cover_01…32.jpg`)
163. 16 hi-res photos (1440 px, `res/raw/hires_01…16.jpg`)
164. 27 gradient backdrops (9 albums × 3 sizes, 320/640/1280 px)
165. 15 ambient backgrounds (5 themes × 3 sizes, 720/1080/1920 px)
166. 6 hero images for the app UI (1600×1000 WebP)
167. 6 ultra-wallpapers (WebP)
168. 12 full HD wallpapers (2560×1440 WebP)
169. 8 UHD wallpapers (3840×2160 WebP)
170. 10 tutorial illustrations (1000×600 WebP)
171. 6 icon-pack preview tiles
172. Dotted card accent
173. All artwork generated procedurally (no stock photos, no licences)

## 11. Build & engineering
174. Zero external dependencies — pure Android framework + Kotlin stdlib
175. No AIDL, no AndroidX, no Google Play Services
176. Offline-reproducible Gradle build
177. Single-activity app with a hand-rolled Material 3 UI kit (`M3.kt`)
178. Custom graphics helpers (`IslandFx.kt`) — particles, waves, cached paints
179. Custom spring engine (`Spring.kt`)
180. Palette extraction (`Palette.kt`)
181. App matcher with 26 app presets + custom packages (`AppMatcher.kt`)
182. Notification/timer reader (`Notifier.kt`)
183. Media session tracker (`MediaTracker.kt`)
184. Root privilege helper (`Privileged.kt`)
185. Manifest hardened: overlay, FGS special-use, notification listener, QS tile, boot receiver
186. Adaptive icon + monochrome themed icon
187. Night resources + v31 dynamic-colour resources
188. Version 3.0 (versionCode 3)


## 12. v3.1 — beat lines, classic black, stability
189. **Crash fix:** palette no longer built before the Activity is attached; app opens reliably
190. **Classic black island:** pure black body, white glyphs/bars/controls everywhere
191. **No on-screen dragging:** the island stays exactly where the settings put it
192. **Preview in the Island tab** — shows idle / compact / expanded live; not draggable (position is sliders-only)
193. **Restart the island** button — re-applies every setting instantly
194. **Song-colour bottom glow** — the only colour: a small gradient at the island's bottom edge, coloured by the cover art
195. **Glow source** — follow the song colour or your Material You primary colour
196. **Glow style** — bottom gradient / soft tint / off
197. **Glow size + strength sliders** — tune the gradient height and intensity
198. **Gentle tap bounce** with a deeper press when you hold (release springs back)
199. **Cover art pop** — the art springs up with the island when expanding
200. **Content scale slider** (70–130%) — make the content inside the island smaller or bigger
201. **Compact-pill title + artist** in the middle of the pill
202. **Pill progress hairline** along the bottom edge (toggle)
203. **Auto-collapse** with a 2–30 s timer (toggle + slider)
204. **Quiet hours** — hide the island at night (from/to hour, wraps past midnight)
205. **Camera-safe expansion** — the island slides under the camera cutout; content never hidden (toggle)
206. **Zero per-frame allocations** in the island loop (reused paints and shapes)
207. **LRU album-art cache** (8 bitmaps) so channel hopping cannot pile up memory
208. **Downsampled hero images** (inSampleSize) in the settings app
209. **Dead gradient/glow code removed** — leaner, faster drawing path
210. **Back button** works on Android 13+ (predictive-back flag removed)
211. **Locked position** — dragging removed everywhere; position only via sliders and presets
212. **Media card in the notification shade** — play / pause / previous / next buttons for the active song
213. **Renamed to M Island** — new launcher label and notification title
214. **Version 4.0** (versionCode 5)
