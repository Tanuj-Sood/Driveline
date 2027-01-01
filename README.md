# Driveline

**Your car, greeting you by name.** Driveline is a lightweight home-screen
launcher for Android car head units: your car front and centre, a personalised
welcome every time you start, and the things you actually use — maps, music,
weather, your apps — one tap away.

Built for older, low-memory head units first: native Kotlin, classic Android
Views, no heavy UI runtime, tiny APK, fast cold start. Android 6.0+ (API 23).

> Status: early community testing. Driveline is developed without a test car
> on hand, so reports from real head units are gold — see
> [Reporting issues](#reporting-issues).

## Features

- **Home-screen replacement** — set Driveline as your unit's home screen
  (in-app button: Settings → *Set as home screen*).
- **Personalised welcome** — greeting with your name on the home screen,
  spoken aloud by text-to-speech, fully customisable text
  (`Welcome back, {name}` by default).
- **Animated startup** — brand badge, your logo text, your car driving in
  with a light sweep, model name and greeting, with an optional chime.
  The voice greeting is pre-warmed during the splash so it speaks without
  delay.
- **Your car, centre stage** — per-model car library (31 models, searchable,
  grouped by brand) with original photorealistic studio renders and paint
  colours applied in-app, or use a
  photo of your own car. Models: Changan Alsvin; Honda BR-V, City (2009,
  2021), Civic (1992, 1999, Reborn 2006–2011, 2012, 2016, 2022), HR-V 2022,
  N-WGN; Hyundai Elantra 2021, Sonata (2021, 2024); Kia Sportage 2019;
  MG HS; Suzuki Alto 2019, Cultus (2000, 2017), Swift (2010, 2022),
  Wagon R 2014; Toyota Corolla (2008, 2014, 2017), Fortuner 2021,
  Hilux Rocco, Land Cruiser 300, Premio, Yaris 2020.
- **Clock & date**, large and glanceable; 12-hour AM/PM by default,
  24-hour optional in Settings.
- **Weather widget** — keyless, set your city once; works offline-gracefully.
- **Embedded navigation** — live OpenStreetMap in the home widget itself
  (split-screen style: your position, route line, next instruction, ETA),
  no API key. Tap for the full navigation screen: destination search,
  turn-by-turn instructions, live follow and re-routing, all in-app.
  Needs internet for tiles/search/routing; cached tiles keep working
  offline around places you have viewed.
- **Inbuilt music player** — plays songs stored on the unit: library with
  search, queue, shuffle/repeat, seek, background playback with
  notification controls. Home card and full-screen wave visualiser are
  driven by it; other apps' playback is still controlled as a fallback.
- **Apple CarPlay / Android Auto buttons** — Driveline detects and launches
  your head unit's existing receiver app (the projection itself is provided
  by that receiver app/dongle, as on any launcher). If several are found, or
  none, you pick the app once and Driveline remembers it. Change anytime in
  Settings.
- **App drawer** — every launchable app on the unit, themed rounded icon
  tiles, big touch targets, smooth open/close animation.
- **Paint colours** — black, white, silver, grey, red, blue, green and
  orange paint applied to your car's render with glossy highlights kept.
- **Colour themes** — accent colour drives highlights, badge and splash.
- **Setup wizard** — first run walks you through name, car, sound and home
  screen; everything is changeable later in Settings.

## Changelog

### v0.5.2
- Bluetooth music: explicit vendor-stack detection (Jancar/8227L and other
  head-unit Bluetooth packages) with direct music-screen launch, auto-open
  + play when a phone connects (Settings toggle, default on), no more
  "no Bluetooth music app found" dead end — falls back to Bluetooth
  settings with an explanation.
- Update check: TLS 1.2 forced on old Android, four fallback endpoints
  (GitHub API, repo `version.json`, releases redirect, atom feed), exact
  failure shown with manual-update route. Current version read from the
  installed package, not hardcoded.
- Welcome animation: sequential fades no longer cancel each other,
  animator duration scale forced on, welcome text guaranteed visible.
- Settings button on the home rail; bigger, crisper rail icons.
- Send diagnosis to developer: one tap opens a prefilled GitHub issue;
  manual fallback saves the report file. Report includes recent in-app
  log (no location/contacts).
- Map tile downloads use the same TLS fix and log failures.
- Driveline is now fully open source under GPL-3.0, free for the
  community. Apple CarPlay / Android Auto run through companion
  receiver apps (detected and launched from the Phone page, with an
  in-app setup guide and download links); embedding a receiver is a
  next phase with proper licence notices.

### v0.5.1
- Bluetooth music deep fix: vendor Bluetooth apps are now found across
  firmwares (including labels like "Bluetooth_Music" and apps hidden from
  the launcher), phone connect/disconnect is tracked live, and play/pause/
  next/prev go through media sessions, media keys, and broadcasts addressed
  to the unit's Bluetooth app.
- Music screen gains a Bluetooth section (state, controls, open unit app);
  home card and Phone page offer one-tap "Enable song names" (notification
  access) and clear Bluetooth states.
- Settings → Bluetooth diagnostics expanded (AVRCP, notification access,
  last media key) with Copy / Send / Save car report for tester debugging.

### v0.5.0
- Designer UI round: glass cards with depth, staggered entrances, press
  feedback, and Driveline's own drawn icon pack (rail + dock), same layout.
- Themes: Classic dark stays the default; Neon, Glow, Calm, Dots, Pro and
  Purple are opt-in in Settings / Display.
- In-app Display screen (brightness, theme, text size) instead of the
  white system page; Music/Nav no longer auto-open the keyboard.
- Date fixes: GPS, then network time, then a remembered manual correction;
  welcome name cleaned up so greetings never garble.
- Over-speed + speed-camera alerts (OpenStreetMap data when online, your
  own limit offline — no invented cameras), headlight reminder, door beep
  when the unit reports doors, ground logo light under the car.
- Offline country maps (Pakistan, India, Saudi Arabia, UAE; one at a
  time, size shown before download), GPS diagnostics screen, vehicle
  status (OBD fuel, gear estimate, doors when reported — unknown stays
  unknown), and in-app update check via GitHub Releases.

### v0.4.3
- Bigger emblem: large centred startup emblem that stays visible, larger home
  emblem, small emblem over the car grille
- Offline map packs: download tiles around the car once on Wi-Fi (Settings,
  120 MB cap, progress); widget/navigation show cached map + GPS offline,
  saved Home/Work/favourites search offline, auto-retry when internet returns
- Deeper Bluetooth music detection (profile proxies, audio devices, AVRCP
  sessions, vendor BT-music app launch) + Bluetooth diagnostics in Settings
- Wrong unit date corrected on screen from GPS time, with Settings prompt

### v0.4.2
- Per-brand chrome emblems hand-drawn in code for every make in the library
  (Honda, Toyota, Suzuki, Hyundai, Kia, MG, Changan) — recognisable shapes
  with metallic finish on startup, home, car picker and setup

### v0.4.1
- Glossy black paint that stays visible: charcoal-black base, rim highlights, studio backdrop glow and feathered car edges
- Proper chrome emblem with tapered H, shine sweep and blinking glow on startup; headlights blink during reveal
- Decluttered home: no speedometer, no duplicate links (Engine/Sport/Equalizer/Settings in Apps; CarPlay/Android Auto in Phone)
- Phone page: Bluetooth status/device, dialer pad, contacts, CarPlay/Android Auto
- Bluetooth music detection and controls; equalizer with presets, bass boost and virtualizer
- Dark map style, map status chip (GPS/internet) with tap-to-retry

### v0.4.0
- Embedded navigation: custom OpenStreetMap tile map in the home widget
  (live position + route + instruction + ETA) and a full in-app
  navigation screen with destination search (Nominatim), routing (OSRM),
  turn-by-turn steps, follow mode and re-routing. No external maps app.
- Inbuilt music player: on-device library (MediaStore), search, queue,
  shuffle/repeat, seek, foreground service + notification. Home card and
  full-screen visualiser use it first; external apps remain a fallback.
- Brand emblem now prominent: large chrome badge + wordmark on startup,
  home centre above the model title, and in the car picker.
- Paint colours corrected: default is silver again (older builds could
  default to bright blue), deeper true-hue palette, tighter body mask so
  glass/floor/wheels are not tinted.
- Theme: blue cards gone — pure black background, dark charcoal cards,
  white text; blue only for gauges/route, red play button.

### v0.3.1
- Crash-proof startup on Android Go / older head units: the maps WebView is
  now created lazily after the home screen is visible (units without a
  WebView provider no longer crash on launch; tap-to-open maps fallback
  shows instead), app-drawer package scan moved off the UI thread and out
  of startup, and voice/weather/media/paint subsystems can no longer kill
  launch. A last-resort fallback home guarantees clock/Apps/Settings.
- Speed gauge with GPS km/h on the home screen (tap gauge to allow
  location; shows 0 without a fix), Navigation dock label, big red play
  button and "Nothing playing / Tap to allow music access" empty state.
- Signing key is now persistent across builds so updates install over the
  previous version. Note: if updating from v0.2.0 fails to install,
  uninstall Driveline once, then install v0.3.1 (settings will reset).

### v0.3.0
- New home layout: greeting/clock/weather + animated car hero with brand
  badge; right side has a prominent Apps button top-right, maps panel at
  the top and a large music player in the bottom corner; bottom dock
  (Apps, Maps, Music, CarPlay, Android Auto, Settings). Portrait fallback
  included. One consistent text palette (primary/secondary/accent) app-wide.
- 12-hour clock with AM/PM by default (24-hour toggle in Settings).
- Full-screen now-playing player on music tap: artwork or animated
  visualiser, seek/progress, transport controls.
- Music player card with artwork and working transport controls; optional
  notification access for now-playing info.
- Live OpenStreetMap panel with offline fallback and locate button.
- Car drive-in animation with light sweep; animated startup splash
  (brand badge → logo → car → model → greeting); voice greeting pre-warmed
  so it speaks without delay.
- Black paint added (full palette: black/white/silver/grey/red/blue/green/
  orange) with glossy highlight-preserving tint.
- Themed rounded icon tiles in the app drawer; smooth transitions.
- Apple CarPlay / Android Auto dock buttons that detect and launch the
  head unit's receiver app, with a remembered manual choice.
- Car picker search now matches model years (e.g. "2007" finds the
  Civic Reborn 2006–2011).

### Roadmap

- OBD-II live engine data (RPM, speed, coolant temperature) via Bluetooth
  dongle.
- More car models and paint finishes.
- Voice greeting sound packs and recorded welcome clips.
- A Rust core module for performance-critical parsing, if/when it earns its
  place — the UI stays native Kotlin.

## Screenshots

<!-- Add screenshots here: docs/screenshots/home.png, setup.png, settings.png -->

_Coming from community testers — yours could be here._

## Install on your head unit

1. Download `app-debug.apk` from the latest
   [GitHub Release](../../releases) (or build it yourself, below).
2. Copy it to a USB stick, plug it into the head unit, and open it with the
   unit's file manager — or open the release link in the unit's browser.
3. Allow "install from this source" if Android asks, then install.
4. Open Driveline and complete the setup wizard.
5. Tap **Set as home screen** (in setup or Settings) and choose Driveline,
   so the Home button always brings you back here.
6. Optional: set your weather city, car photo and greeting in Settings.

To uninstall or switch back: Android Settings → Apps → Default apps → Home
app, pick your previous launcher, then uninstall Driveline.

## Build from source

Requirements: JDK 17, Android SDK platform 34 + build-tools 34.

```sh
git clone https://github.com/Tanuj-Sood/Driveline.git
cd Driveline
./gradlew assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

No Gradle plugin access? A manual fallback build (aapt2 + kotlinc + d8) is
included:

```sh
./build-apk.sh   # expects tools under ~/workspace/tools/android, see script
```

## Architecture

- **Kotlin + classic Views**, single module, framework APIs only — no Compose,
  no AndroidX, no analytics, no accounts.
- **minSdk 23 / targetSdk 34** — old head units are the target, not an
  afterthought.
- **Design system**: 4dp spacing ramp, one type scale (14/20/28/56sp),
  semantic colour roles (surface / on-surface / accent), 64dp+ touch targets
  for in-car use, state shown by colour *and* text, never colour alone.
- **Lean by default**: no background services, no polling; the clock ticks
  every 10s only while the home screen is visible. Weather is fetched once
  per launch from a keyless source.
- Settings live in `SharedPreferences`; your car photo is referenced by URI,
  never copied or uploaded. Nothing leaves the unit except the weather
  lookup for the city you typed and the OpenStreetMap map preview.

```
app/src/main/java/com/beru/driveline/
  MainActivity.kt      home screen: greeting, clock, car hero, maps/music panels, dock, drawer
  PhoneLink.kt         CarPlay / Android Auto receiver-app detection + launch
  BrandBadgeView.kt    original typographic brand badge (text roundel)
  MediaAccessService.kt notification-access stub for now-playing info
  SettingsActivity.kt  settings + setup wizard (SetupActivity)
  CarLibrary.kt        per-model car library (31 models, original renders)
  CarPickerActivity.kt searchable car picker with preview
  CarHeroView.kt       drawn per-model car render / your photo
  Weather.kt           keyless weather lookup
  Prefs.kt             settings storage
```

## Reporting issues

Real head units vary wildly — your report is how Driveline gets better.
Please include:

- Head unit / car model and Android version (Settings → About).
- Driveline version and how you installed it (USB / browser).
- What you did, what you expected, what happened. A photo of the screen helps.
- If it crashed and you can use ADB: `adb logcat -d > driveline-log.txt`
  right after the crash, and attach the file.

Use the issue templates — they ask for exactly this.

## Contributing

Issues and pull requests welcome. Keep it lean: framework APIs first, no new
dependency without a memory/APK-size justification, and test on the oldest
Android you can. Design changes should follow the tokens above.

## Licence

Driveline is free and open-source software, released under the
**GNU General Public License v3.0** (GPL-3.0). Copyright (c) 2026
Tanuj Sood and contributors.

You may use, study, share and modify Driveline under the GPL-3.0 terms;
derivative works must remain under the same licence. See
[LICENSE](LICENSE) for the full terms. Free for the community — no
payment, no subscription.
