# WitcherTV — Ad-Free Indian TV App for Xiaomi Mi TV 4A & Android Phones

**WitcherTV** is a lightweight, zero-ad, parent-friendly Android TV app designed for the **Xiaomi Mi TV 4A** (and also works in landscape mode on Android phones & tablets using the exact same APK).

## Features
- **Zero Ads & Zero Trackers** — No ad SDKs, no popups, no sign-in required.
- **Voice Search (English & हिन्दी)** — Tap the **Mic** icon (or press the Mic button on your Mi TV remote) on Home or inside the Player channel drawer! Speak naturally in English or Hindi (e.g. *"Aaj Tak"*, *"आज तक चलाओ"*, *"Play DD Sports"*, *"समाचार"*, *"फ़िल्में"*, *"Channel 9"*). Includes an in-app English/Hindi voice toggle and automatic fallback to Android TV's system speech recognizer.
- **800+ Free-to-Air Indian Channels** — Automatically loads publicly available Indian channels across **News, Sports, Movies, Entertainment, Music, Devotional, Kids, Education, General**, and more (bundled offline list + live daily refresh from `iptv-org` India playlist `in.m3u`).
- **Video Quality Control** — Switch anytime between **Auto (best for internet speed)**, **1080p Full HD**, **720p HD**, and **480p Data Saver**. Remembers your choice and shows the actual live stream resolution.
- **Parent-Friendly Remote Navigation**
  - **On Home Screen**:
    - `D-Pad Left/Right` on top strip: instantly switches category (no extra OK needed!)
    - `D-Pad + OK`: plays the channel fullscreen
    - `Hold OK` or `Menu`: adds/removes channel from **Favorites**
    - `0–9`: type a channel number directly to tune
    - `Continue Watching` banner right at the top
    - Optional setting: *Auto-play last watched channel on app launch*
  - **While Watching**:
    - `Up / Down` or `Ch+ / Ch-`: zap to next/previous channel instantly
    - `Left`: open quick slide-out channel switcher drawer
    - `Right`: open video quality picker (`Auto`, `1080p`, `720p`, `480p`)
    - `OK` / `Menu`: show/hide full controls (Prev, Next, Channels, Quality, Favorite, Mute, Reload)
    - `0–9`: direct channel number entry
    - `Back`: close overlay or return to Home grid
- **Multi-Language (English & हिन्दी)** — Switch between **English** and **हिन्दी (Hindi)** anytime under **Settings → Language / भाषा**. Every screen, category, quality label, button, error message, and update dialog updates immediately; search works in both English and Hindi!
- **Built-in Search (Home & In-Player)** — Tap **Search** on the Home screen or inside the Player's side channel drawer to instantly filter channels by name, category (`sports`/`खेल`, `news`/`समाचार`, `movies`/`फ़िल्में`), or channel number.
- **One-Click Update Button** — Tap **Update** right on the Home screen to check for:
  1. **Newly added Indian channels & refreshed stream links/logos** (shows exact diff like `+12 new channel(s) added!`)
  2. **App APK & resource updates** via an optional `update.json` manifest URL (see [update_info_sample.json](update_info_sample.json)), with live download progress and in-app installer on Mi TV 4A.
- **Built for Mi TV 4A (1 GB RAM)** — Native Kotlin + Media3 ExoPlayer with hardware decoding, low-memory Glide image cache, and calm auto-retry error handling when a free stream is offline.
- **Custom Legal M3U Playlist Support** — Open **Settings** on the Home screen to enter any legal IPTV M3U playlist URL you subscribe to.

## Note on Channel Availability
By default, Witcher TV includes **only publicly available, free-to-air / legal broadcast streams** (such as Doordarshan channels — DD National, DD News, DD Sports, DD India, regional news, devotional, music, movies, and entertainment streams from `iptv-org`). Paid/DRM-protected channels (like Star Sports, Sony Ten, JioCinema, Colors, Zee Cinema) are not freely available and are not included; you can add any authorized M3U playlist URL in **Settings**.

## Testing on Your PC (Android TV Emulator)
Double-click **[launch_tv_emulator.bat](launch_tv_emulator.bat)** to start the Android TV emulator:
- Arrow Keys = Remote D-Pad
- Enter = OK / Select
- Escape = Back
- 0–9 = Direct channel number

## Installing on Your Real Mi TV 4A
Two easy ways:

### Option A: Over Wi-Fi (one click)
Double-click **[install_on_mitv.bat](install_on_mitv.bat)** and enter your Mi TV 4A's IP address (found under *Settings → Network & Internet → your Wi-Fi*).

### Option B: USB Pendrive
1. Copy `WitcherTV.apk` (in the project root folder, also at `app\build\outputs\apk\release\WitcherTV.apk`) to a USB drive.
2. Plug it into your Mi TV 4A.
3. Open a file manager app on the TV (like *File Commander* or *TV File Manager*), select `WitcherTV.apk`, allow *Install from unknown sources* when prompted, and install.
4. **WitcherTV** will appear in your Apps row with its TV banner!

## Publishing Future One-Click OTA Updates
`WitcherTV` checks `https://raw.githubusercontent.com/Nitesh-ops/WitcherTV/main/update.json` automatically whenever a user taps **Update** on the Home screen.

To release a new version (e.g. `v1.1.0`):
1. Bump `versionCode` (e.g. `1` → `2`) and `versionName` (`"1.0.0"` → `"1.1.0"`) in `app/build.gradle.kts`.
2. Rebuild with the **same release keystore** (`keystore/witchertv-release.jks` + `keystore.properties`):
   ```bat
   .\gradlew.bat assembleRelease
   ```
3. Copy `app\build\outputs\apk\release\WitcherTV.apk` to the repo root, then publish a GitHub Release tagged `v1.1.0` attaching `WitcherTV.apk`:
   ```bat
   gh release create v1.1.0 WitcherTV.apk --title "WitcherTV v1.1.0" --notes "What's new"
   ```
4. Update `update.json` with the new `versionCode`, `versionName`, `apkUrl`, and `changelog`, then push to `main`. Everyone who taps **Update** in the app will automatically see the new version and download/install it in place!
