# Open Music Guessr

Open-source, spoiler-free Android music guessing game companion compatible with physical Hitster QR cards — powered by your own music library instead of Spotify or Apple Music.

## Planned Features

- **Official Hitster QR Code Scanning & Hybrid Resolution**: Scans Hitster card QR codes (`hitstergame.com` URLs with or without SKU, legacy numeric codes, and custom codes) using CameraX + ZXing (100% FOSS, no Google Play Services / ML Kit required). Resolves cards via a bundled offline mapping dataset (MIT-licensed, including *Hitster Deutschland Rock*) with a login-free live fallback (`gameset_database.json` + public embed metadata lookup) and local caching.
- **Modular Audio Sources**: Pluggable `MusicSource` architecture so additional backends can be added cleanly. Initial backends:
  - **Local Android Music Library** (MediaStore / Music folder)
  - **Jellyfin** media server streaming
  - **Navidrome / Subsonic** media server streaming
- **Spoiler-Free DJ Flow**: Mirrors the Hitster companion experience:
  - Playback trigger modes: **Gyrosensor flip-to-play**, **Countdown**, and **Instant**
  - Duration modes: **Full track**, **30s / 45s / 60s clips** with smooth fade-out
  - Strict anti-spoiler protection: track title, artist, year, and cover art remain hidden until explicitly revealed — including anonymized lockscreen, Bluetooth, and smartwatch `MediaSession` metadata
  - Manual reveal sheet with match info and one-tap alternate track override
- **Edition Library Verifier**: Pre-flight check for any edition (e.g., *Hitster Deutschland Rock*, 308 tracks) against your active source, reporting exact, fuzzy, and missing matches with manual binding.
- **Optional Embedded WireGuard Tunnel**: In-process userspace WireGuard tunnel (`wireguard-go` + `netstack` + authenticated loopback HTTP proxy) so remote Jellyfin/Navidrome servers stay reachable without requiring Android's `VpnService` or a separate VPN app.
- **Localized UI**: German and English support with Material 3 dark/light themes.

## Tech Stack

- **Platform**: Android 8.0+ (`minSdk = 26`, `targetSdk = 35`)
- **UI**: Kotlin, Jetpack Compose, Material 3, Navigation Compose
- **DI & Persistence**: Hilt, Room, DataStore Preferences, Android Keystore AES-GCM
- **Playback**: AndroidX Media3 (ExoPlayer + OkHttpDataSource + MediaSession)
- **QR Scanning**: CameraX + ZXing Core (100% FOSS)
- **Networking & VPN**: OkHttp, Jellyfin REST API, Subsonic v1.16.1 API, embedded Go `wireguard-go` (`netstack`)

## Releases

Builds and releases are automated via GitHub Actions:
- **CI (`Test & Build Debug APK`)**: Runs release helper unit tests, WireGuard Go tests/native build (when present), and Android unit tests + debug APK build (when present) on pushes and pull requests to `main`.
- **Release (`Build & Publish Release APK`)**: Manual `workflow_dispatch` supporting `pre-release` / `release` channels and strict SemVer `PATCH` / `MINOR` / `MAJOR` version bumps, APK SHA-256 checksums, F-Droid Fastlane changelogs, and grouped GitHub release notes.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
