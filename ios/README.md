# WitcherTV for iOS (SwiftUI)

Native **SwiftUI + AVPlayer + SFSpeechRecognizer** port of WitcherTV for iPhone & iPad (iOS 16+), keeping the existing Android / Mi TV 4A app completely untouched.

## What's Included
- **822+ Free-to-Air Indian Channels** — Reuses `../app/src/main/res/raw/default_channels.m3u` directly as the single offline seed, with background/manual refresh and custom M3U URL support.
- **Hindi-First Sorting** — Full port of `M3uParser.kt` (Hindi & National channels first, `#EXTVLCOPT` headers, dedup, categories).
- **Bilingual UI (English & हिन्दी)** — Instant in-app switcher (`en.lproj` / `hi.lproj`) inside **Settings → Language / भाषा**.
- **Bilingual Voice Search (English + Hindi)** — Uses `SFSpeechRecognizer` (`en-IN` / `hi-IN`) + full `VoiceQueryMatcher.swift` port (`"आज तक चलाओ"`, `"Play DD Sports"`, `"समाचार"`, `"Channel 9"`).
- **AVPlayer Live Streaming** — Custom `Accept` / `User-Agent` / `Referer` headers, Chrome UA retry fallback, automatic sibling HD/SD backup switching, quality caps (`Auto / 1080p / 720p / 480p`), live resolution readout, ATS enabled for `http://` streams.
- **Gestures & Channel Drawer** — Tap to toggle OSD, swipe up/down to zap Prev/Next, swipe right (or tap Channels) for the searchable channel drawer with voice mic.
- **Favorites & Continue Watching** — Persisted via `UserDefaults`; tap the star button or long-press any channel card to favorite.

## Building `WitcherTV.ipa` From Windows (No Mac Needed)
1. Push this repo to GitHub (`main` branch).
2. Open **GitHub → Actions → Build iOS IPA** (runs automatically on pushes touching `ios/` or trigger manually via **Run workflow**).
3. Download the **`WitcherTV-iOS-IPA`** artifact and extract `WitcherTV.ipa`.

## Installing on iPhone / iPad
- **Free (Windows + free Apple ID):** Open **Sideloadly** (or **AltStore**), connect your iPhone, drop `WitcherTV.ipa`, sign in with your Apple ID, and install. *(Re-sign every 7 days.)*
- **No 7-day expiry / best for family & parents:** Use an **Apple Developer Program ($99/yr)** account to sign & distribute via **TestFlight**.
- **On a Mac with Xcode:**
  ```bash
  brew install xcodegen
  cd ios
  xcodegen generate
  open WitcherTV.xcodeproj
  ```
  Pick your Team under **Signing & Capabilities** and run on your iPhone.

## Known iOS Differences vs Android
- **Volume Boost (`LoudnessEnhancer`):** Not built into `AVPlayer`; omitted in v1 to keep playback pure hardware-accelerated HLS.
- **In-app APK Updater (`UpdateManager`):** Apple forbids apps from downloading and installing app binaries. The **Update** sheet still refreshes channels with added/updated/removed counts, clears the logo cache, and links to GitHub Releases.
- **Non-HLS / exotic codecs:** `AVPlayer` plays `.m3u8` HLS and MP4 smoothly. If any specific public streams fail to decode on iOS, you can optionally add **KSPlayer** or **MobileVLCKit** later.
