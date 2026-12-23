# Open Music Guessr

Open-source, spoiler-free Android music guessing game companion compatible with physical Hitster QR cards — powered by your own music library instead of Spotify or Apple Music.

## Features

- **Official Hitster QR Code Scanning & Hybrid Resolution**: Scans Hitster card QR codes (`hitstergame.com` URLs with or without SKU, legacy numeric codes, Spotify URLs, and custom Open Music Guessr codes) using CameraX + ZXing (100% FOSS, no Google Play Services / ML Kit required). Cards resolve through four layers: direct codes, the encrypted Room cache, bundled offline mapping datasets (MIT-licensed, including *Hitster Deutschland Rock* with 308 cards), and a login-free live fallback (`gameset_database.json` plus public Spotify embed metadata).
- **Modular Audio Sources**: Pluggable `MusicSource` architecture (Hilt `@IntoSet`) so backends can be added without touching UI or game logic. Included backends:
  - **Local Android Music Library** (MediaStore, folder and minimum-duration filters)
  - **Jellyfin** media server streaming (password or API-key login, library/playlist scopes, direct or transcoded audio)
  - **Navidrome / Subsonic** media server streaming (salted-MD5 auth, playlist filter, raw or transcoded audio)
- **Spoiler-Free DJ Flow**:
  - Playback triggers: **gyrosensor flip-to-play**, **3-second countdown**, and **instant**
  - Duration modes: full track and 30 s / 45 s / 60 s clips with a smooth 1.5 s fade-out
  - Strict anti-spoiler protection: title, artist, year, album and cover art stay hidden until an explicit confirm-protected reveal — including the in-app **MediaSession** metadata used by the lockscreen, Bluetooth/AVRCP, Android Auto and smartwatches
  - Manual reveal card with match quality, plus a candidate sheet for permanent per-card track overrides
- **Edition Library Verifier**: Pre-flight check for any bundled edition (for example *Hitster Deutschland Rock*, 308 tracks) against the active source, with exact/fuzzy/missing counts, 15-second previews, manual match binding and a shareable missing-tracks CSV report.
- **Optional Embedded WireGuard Tunnel**: In-process userspace WireGuard (`wireguard-go` + `netstack` + authenticated loopback HTTP proxy) so a remote Jellyfin/Navidrome server stays reachable without Android's `VpnService` or a separate VPN app. Profiles can be imported from `.conf` files, pasted, or scanned as QR codes. Only media-server traffic is tunnelled; public metadata lookups always stay direct.
- **Localized UI**: Complete English and German resources, Material 3 neon theme with dark and light variants.

## Tech Stack

- **Platform**: Android 8.0+ (`minSdk = 26`, `targetSdk = 35`)
- **UI**: Kotlin, Jetpack Compose, Material 3, Navigation Compose
- **DI & Persistence**: Hilt, Room, DataStore Preferences, Android Keystore AES-GCM
- **Playback**: AndroidX Media3 (ExoPlayer + OkHttpDataSource + in-app MediaSession)
- **QR Scanning**: CameraX + ZXing Core (100% FOSS)
- **Networking & VPN**: OkHttp, Jellyfin REST API, Subsonic v1.16.1 API, embedded Go `wireguard-go` (`netstack`)

## Security & Privacy

- No analytics, no telemetry, no third-party ad SDKs.
- Server credentials (Jellyfin token/API key, Navidrome password) and WireGuard private/preshared keys are encrypted with a non-exportable Android Keystore AES-256-GCM key.
- `android:allowBackup="false"` prevents stale Keystore bindings after a device restore.
- Public metadata requests are restricted to HTTPS and never routed through WireGuard.
- WireGuard `ALWAYS` mode fails closed when the tunnel is unavailable.

## Building

Requirements:

- JDK 21 (`JAVA_HOME`)
- Android SDK Platform 35 and NDK `27.2.12479018`
- Go 1.24+ with `GOTOOLCHAIN=local` for the embedded tunnel

```bash
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME="$HOME/Library/Android/sdk"
export ANDROID_NDK_HOME="$ANDROID_HOME/ndk/27.2.12479018"

./gradlew testDebugUnitTest assembleDebug --no-daemon
./gradlew assembleRelease --no-daemon -PuseDebugSigning=true   # local minified release check
```

The embedded WireGuard library is rebuilt with:

```bash
ANDROID_HOME="$ANDROID_HOME" ANDROID_NDK_HOME="$ANDROID_NDK_HOME" ./wireguard-core/build-android.sh
(cd wireguard-core && GOTOOLCHAIN=local go test ./...)
python3 -m unittest discover -s .github/scripts -p "test_*.py" -v
```

`app/src/main/jniLibs/` is generated and intentionally not committed. Any release builder,
including F-Droid, must run `wireguard-core/build-android.sh` before `assembleRelease` so the
three `libwguserspace.so` ABI variants are packaged. Without the library the app still runs; the
WireGuard screen reports that the embedded engine is unavailable on that ABI.

## Releases

Builds and releases are automated via GitHub Actions:
- **CI (`Test & Build Debug APK`)**: Runs release helper unit tests, WireGuard Go tests/native build, and Android unit tests + debug APK build on pushes and pull requests to `main`.
- **Release (`Build & Publish Release APK`)**: Manual `workflow_dispatch` supporting `pre-release` / `release` channels and strict SemVer `PATCH` / `MINOR` / `MAJOR` version bumps, APK SHA-256 checksums, F-Droid Fastlane changelogs, and grouped GitHub release notes.

## Attribution

Hitster card mappings are based on [songseeker-hitster-playlists](https://github.com/andygruber/songseeker-hitster-playlists) by Andreas Gruber, licensed under the MIT License. The bundled notice is stored in `app/src/main/assets/hitster_mappings/LICENSE_songseeker_MIT.txt`.

WireGuard is provided by `wireguard-go`; QR decoding by ZXing; playback by AndroidX Media3; camera by CameraX; networking by OkHttp; image loading by Coil.

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
