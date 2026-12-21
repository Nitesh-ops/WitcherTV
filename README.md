# WitcherTV (`विचर टीवी`)

Ad-free, zero-tracker, parent-friendly live Indian TV app built in native **Kotlin + Media3 ExoPlayer** for **Xiaomi Mi TV 4A** (1 GB RAM, Android TV) and **Android phones/tablets** (portrait & landscape, single universal APK).

- **Current Version**: `v1.2.0` (`versionCode = 5`)
- **Application ID / Package**: `com.ghartv.app` *(kept stable so all updates upgrade in place without losing Favorites/Settings)*
- **GitHub Repository**: https://github.com/Nitesh-ops/WitcherTV
- **Latest Release APK**: https://github.com/Nitesh-ops/WitcherTV/releases/latest
- **Live OTA Manifest**: https://raw.githubusercontent.com/Nitesh-ops/WitcherTV/main/update.json

---

## Features Built & Verified
- **Zero Ads / Zero Trackers / Zero Login** — Lightweight native Android Views + Media3 ExoPlayer (`8.27 MB` signed release APK).
- **822+ Free-to-Air Indian Channels** — Bundled offline seed (`app/src/main/res/raw/default_channels.m3u`, from `iptv-org` `countries/in.m3u`) with daily background refresh and custom legal M3U URL support in Settings.
- **Hindi Channels First** — Smart parser (`M3uParser.kt`) sorts Hindi & National channels first across every category, followed by North/West (Marathi, Gujarati, Punjabi, Bhojpuri), East (Bengali, Odia, Assamese), South (Tamil, Telugu, Kannada, Malayalam), and Urdu/English.
- **Video Quality Modes** — **Auto** (adaptive bitrate), **1080p Full HD**, **720p HD**, and **480p Data Saver**, with live detected resolution readout (`AUTO • 1080p`).
- **Automatic Stream Fallback** — Dead streams (404/403/timeout) automatically try working HD/SD sibling streams (e.g. `Aaj Tak` 404 → `Aaj Tak HD` 1080p), explicit HLS MIME hints (`MimeTypes.APPLICATION_M3U8`), `Accept: */*`, Chrome User-Agent retry fallback, and `15s/25s` timeouts.
- **Built-in Volume Boost** — `LoudnessEnhancer` attached to ExoPlayer's audio session (`+6 dB` default, cycleable `OFF / +3dB / +6dB / +9dB / +12dB` in the player OSD) for quiet streams and Mi TV 4A speakers.
- **Multi-Language UI (English & हिन्दी)** — Instant in-app switcher in **Settings → Language / भाषा** via `LocaleHelper.kt` (`res/values/strings.xml` + `res/values-hi/strings.xml`). Works across API 21–34 without requiring Android 13 per-app locale APIs.
- **Text & Bilingual Voice Search (English + Hindi)** — Mic button on Home and inside the Player's side channel drawer (also handles remote `KEYCODE_VOICE_ASSIST` / `KEYCODE_SEARCH`). Supports in-app `SpeechRecognizer` with live partial transcripts, `en-IN` / `hi-IN` toggle, automatic fallback to `RecognizerIntent.ACTION_RECOGNIZE_SPEECH`, and `VoiceQueryMatcher.kt` Hindi/Hinglish/English phrase & command parsing (`"आज तक चलाओ"`, `"Play DD Sports"`, `"समाचार"`, `"Channel 9"`).
- **Parent-Friendly TV Remote Navigation**:
  - **Home**: `Left/Right` on category strip switches immediately • `OK` plays • `Hold OK / Menu` favorites • `0–9` direct channel # • `Continue Watching` banner • optional *Auto-play last watched channel on launch*.
  - **Player**: `Up/Down` or `Ch+/Ch-` zaps immediately • `Left` channel drawer • `Right` quality picker • `OK` full OSD (with horizontally scrollable buttons for phones) • `0–9` channel # • `Back` closes overlay / exits cleanly.
- **Universal TV + Phone Layout** — `android:screenOrientation="unspecified"` with `layout/activity_main.xml` (4-col TV / 3-col landscape phone) and `layout-port/activity_main.xml` (2-col portrait phone, scrollable header controls). Responsive dialogs capped via `window.setLayout(...)` + `ScrollView`.
- **One-Click OTA In-App Updates** — Checks channel playlist diff (new/updated/removed counts + Clear Logo Cache) and fetches `update.json` with `?t=<timestamp>` cache-busting. Big full-width **`Download & Install Update`** button downloads the APK with progress % and launches Android's `FileProvider` installer (checks `canRequestPackageInstalls()` on Android 8+).
- **Chromecast / Google Cast (Phones & Tablets Only)** — Uses Google's built-in Default Media Receiver (`CastOptionsProvider` + `CastManager`) so phones/tablets with Google Play Services can cast live channels directly to Chromecast, Google TV, or Android TV on the same Wi-Fi. Strictly hidden and never initialized on Android TV / leanback-only devices (`CastManager.isTvDevice`), keeping zero overhead on Mi TV 4A. Includes an always-visible Cast icon on phones/tablets, an active Home Cast banner with **Stop Casting**, and a Player remote-control overlay (Play/Pause, Prev/Next, Channel drawer, Stop Casting) with seamless ExoPlayer handoff and background TV playback.

---

## Key Project Structure
```
C:\Nitesh- Data\MI TV App\
├── WitcherTV.apk                         # Latest signed release APK (git-ignored)
├── update.json                           # Live OTA manifest checked by the app
├── update_info_sample.json               # Template reference
├── launch_tv_emulator.bat                # Double-click to launch Android TV emulator
├── install_on_mitv.bat                   # One-click Wi-Fi ADB install to Mi TV 4A
├── keystore.properties                   # Signing config (git-ignored — KEEP SAFE!)
├── keystore/witchertv-release.jks        # RSA 2048 release keystore (git-ignored — BACK UP!)
└── app/src/main/
    ├── AndroidManifest.xml               # LAUNCHER + LEANBACK_LAUNCHER, permissions, FileProvider
    ├── java/com/ghartv/app/
    │   ├── GharTvApp.kt                  # Glide LOW memory mode for 1 GB RAM TV
    │   ├── cast/
    │   │   ├── CastOptionsProvider.kt    # Default Media Receiver config (phones/tablets only)
    │   │   └── CastManager.kt            # TV/Play Services guard, MediaRouteButton, RemoteMediaClient
    │   ├── data/
    │   │   ├── Channel.kt                # Channel, QualityMode, ChannelCategory (EN+HI)
    │   │   ├── M3uParser.kt              # EXTVLCOPT headers, Hindi-first sort, dedup, categories
    │   │   ├── ChannelRepository.kt      # Cache + bundled raw playlist + network refresh
    │   │   ├── PrefsManager.kt           # Quality, language, audio boost, favs, default URLs
    │   │   └── UpdateManager.kt          # Channel diff, cache-busted update.json, APK installer
    │   ├── ui/
    │   │   ├── MainActivity.kt           # Home browse, search, voice, continue watching, 0-9 tune
    │   │   ├── PlayerActivity.kt         # ExoPlayer, ABR/caps, LoudnessEnhancer, auto-fallback
    │   │   ├── CategoryAdapter.kt        # Focus-selects-immediately pills (post{} safe)
    │   │   ├── ChannelAdapter.kt         # Cards with single-item favorite notify
    │   │   ├── QuickChannelAdapter.kt    # Player side-drawer list
    │   │   ├── SettingsDialog.kt         # Language, quality, auto-play, playlist & update URLs
    │   │   ├── UpdateDialog.kt           # Full-width Update CTA, ScrollView, cancellable jobs
    │   │   └── VoiceSearchDialog.kt      # Pulsing mic, EN/HI toggle, lifecycle-safe listener
    │   └── util/
    │       ├── LocaleHelper.kt           # API 21–34 locale wrapper ("en" / "hi")
    │       ├── LogoLoader.kt             # RGB_565 Glide wrapper with recycled/destroyed guards
    │       ├── TimeFormat.kt             # Clock formatter
    │       └── VoiceQueryMatcher.kt      # Bilingual EN/HI/Hinglish parser (Unicode-safe regex)
    └── res/
        ├── layout/                       # TV / landscape layouts
        ├── layout-port/activity_main.xml # Dedicated Android phone portrait layout
        ├── values/strings.xml            # English strings
        ├── values-hi/strings.xml         # Hindi (हिन्दी) strings
        ├── raw/default_channels.m3u      # Offline 822-channel Indian FTA seed
        ├── drawable/                     # Amber focus selectors, TV banner, vector icons
        └── xml/file_paths.xml            # FileProvider cache path for APK updates
```

---

## Local Dev Environment (Already Installed on This PC)
- **JDK 17 (Eclipse Temurin)**: `C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot`
- **Android SDK**: `C:\Android\Sdk` (`platform-tools`, `platforms;android-34`, `build-tools;34.0.0`, `emulator`, `system-images;android-30;android-tv;x86`)
- **Gradle**: `8.7` (wrapper included: `.\gradlew.bat`)
- **AVD Name**: `GharTV_Emulator` (`tv_1080p`, WHPX + GPU accelerated, keyboard remote enabled, 2048 MB RAM)
- **Git & GitHub CLI**: Installed and authenticated as `Nitesh-ops` (`gh auth setup-git` configured)

---

## Release & OTA Update Checklist (For Every Future Version)
1. **Make changes** and bump `versionCode` (integer +1) and `versionName` in `app/build.gradle.kts`.
2. **Build & lint**:
   ```powershell
   $env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.21.10002-hotspot"
   $env:PATH = "$env:JAVA_HOME\bin;$env:PATH"
   $env:ANDROID_SDK_ROOT = "C:\Android\Sdk"
   .\gradlew.bat assembleRelease lintDebug --no-daemon
   ```
   *(Must use the **same** `keystore/witchertv-release.jks` + `keystore.properties` so users upgrade in place without losing Favorites/Settings.)*
3. **Copy APK to repo root**:
   ```powershell
   Copy-Item "app\build\outputs\apk\release\WitcherTV.apk" "WitcherTV.apk" -Force
   ```
4. **Update `update.json`** with matching `versionCode`, `versionName`, `apkUrl` (`.../releases/download/vX.Y.Z/WitcherTV.apk`), and `changelog`.
5. **Commit, push, and create GitHub Release**:
   ```powershell
   git add -A
   git commit -m "Release vX.Y.Z: <summary>"
   git push origin main
   gh release create vX.Y.Z "WitcherTV.apk" --title "WitcherTV vX.Y.Z" --notes "<changelog>"
   ```
6. Users on `v1.0.2+` tap **Update → Download & Install Update** inside the app to upgrade in one click.

---

## Installing on Devices
- **Mi TV 4A (USB)**: Copy `WitcherTV.apk` to USB → TV File Manager → install.
- **Mi TV 4A (Wi-Fi)**: Enable Developer Options + ADB Debugging → double-click `install_on_mitv.bat` → enter TV IP.
- **Android Phone / TV Downloader**: Open https://github.com/Nitesh-ops/WitcherTV/releases/latest → download & install `WitcherTV.apk`.
- **Play Protect note**: Normal for self-signed sideloaded APKs outside Play Store — tap **More details → Install anyway**. (Can be permanently removed via Google's free Play Protect appeal form or publishing on Google Play.)

---

## Known Limitations & Important History
- **Paid / DRM channels** (Star Sports 1/2/3/Select HD, Sony Ten, Sports18, Colors, Zee Cinema) are not freely available as legal streams. Free-to-air sports included: `DD Sports`, `DD Sports HD`, `Star Sports Khel`, `Kabaddi 24x7`, `Pickleball Now`. Users can add any authorized M3U URL in **Settings**.
- **Public IPTV links**: Some third-party `iptv-org` links occasionally go offline (404/timeout); `WitcherTV` auto-retries once, tries sibling HD/SD backups, and shows a calm error box with `Retry` / `Next Channel`.
- **Chromecast header limitation**: Google's Default Media Receiver does not forward custom `User-Agent`/`Referer` headers from M3U entries. Most public HTTPS `.m3u8` channels cast directly; any stream that requires custom headers shows a toast error so you can switch to the next channel.
- **Key fixes already applied**:
  - `v1.0.0`: Infinite 404 retry loop fixed (`resetRetry`), retry race condition on channel zap fixed, Devanagari regex `\b` bug fixed in `VoiceQueryMatcher`, coroutine leaks fixed in `UpdateDialog` & `UpdateManager`, `VoiceSearchDialog` lifecycle guards & `cancel()` before `destroy()`, RecyclerView `post{}` fix in `CategoryAdapter`, single-item favorite notify in `ChannelAdapter`, golden star tint bug, hardware mute icon sync, language-switch auto-play guard, shared `OkHttpClient`, `UseAppTint` lint fixes (0 errors).
  - `v1.0.1`: Hindi channels sorted first, full phone portrait mode (`layout-port/activity_main.xml`), automatic sibling backup stream fallback, HLS MIME hint + `Accept: */*` + Chrome UA retry.
  - `v1.0.2`: Fixed missing `Download & Install Update` button on phones/narrow screens (now full-width inside the App Version card + `ScrollView`), scrollable Settings action row, cache-busted `update.json` fetch (`?t=<timestamp>`).

---

## Release History
- `v1.0.0` (`versionCode: 1`) — Initial signed release (commit `5493bbf`).
- `v1.0.1` (`versionCode: 2`) — Hindi-first sorting, phone portrait mode, auto stream fallback (commit `f979a3a`).
- `v1.0.2` (`versionCode: 3`) — Full-width Update button fix, scrollable Settings row, cache-busting (commit `641c051`).
- `v1.1.0` (`versionCode: 4`) — Language filter, hide dead/geo-blocked + auto-skip, recall last channel, sleep timer, aspect toggle, pinned favorites (#1-#10), recently watched strip, audio/CC tracks, stats overlay, PiP & phone gestures, network auto-reconnect, parental lock PIN, multi-playlists, XMLTV EPG, JSON backup/restore, boot auto-launch, Android TV Home channels, daily playlist health check workflow.
- `v1.2.0` (`versionCode: 5`) — Chromecast (Google Cast) support on Android phones and tablets only (hidden/inactive on Android TV), with live TV remote overlay, Home status banner, and seamless handoff.

## Ideas for Next Sessions
- [ ] **Sleep Timer** (`15 / 30 / 60 / 90 min`) for parents
- [ ] **Hide Offline / Dead Channels** toggle (auto-track repeated failures)
- [ ] **Regional Language Filter pills** (`Hindi`, `Marathi`, `Punjabi`, `Gujarati`, `Bengali`, `Tamil`, `Telugu`, `Kannada`, `Malayalam`, `English`)
- [ ] **Custom Favorite Ordering** (`#1..#10` pinned order for parents)
- [ ] **Auto-Skip Offline Channel on Zap** option
- [ ] **Screen Fit / Aspect Ratio Toggle** (`Fit` / `Fill` / `Zoom`)
- [ ] **Auto-Launch at TV Boot** option
- [ ] **Lightweight Now & Next EPG** guide
