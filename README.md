<div align="center">
  <img src="doc/assets/open-music-guessr-logo.svg" alt="Open Music Guessr Logo" width="112" height="112" />

  <h1>Open Music Guessr</h1>

  <p>
    <strong>Spoiler-free Android music guessing game companion for physical Hitster QR cards</strong><br/>
    Your Own Music Library · Offline Hybrid Resolver · Built-In WireGuard · 100% FOSS
  </p>

  <p>
    <a href="LICENSE"><img src="https://img.shields.io/badge/License-GPL--3.0-6366f1?style=flat-square" alt="License: GPL-3.0" /></a>
    <a href="https://github.com/marcscodebase/open-music-guessr/releases"><img src="https://img.shields.io/github/v/release/marcscodebase/open-music-guessr?style=flat-square&color=8b5cf6&label=Release" alt="Latest Release" /></a>
    <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+" />
    <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin & Jetpack Compose" />
    <img src="https://img.shields.io/badge/Theme-Material%203%20Neon-ff2e93?style=flat-square" alt="Material 3 Neon" />
    <img src="https://img.shields.io/badge/FOSS-100%25%20Tracker--Free-10b981?style=flat-square" alt="100% FOSS & Tracker-Free" />
  </p>

  <p>
    <a href="https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/marcscodebase/open-music-guessr">
      <img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60" />
    </a>
  </p>

  <p>
    <a href="https://github.com/marcscodebase/open-music-guessr/releases"><img src="https://img.shields.io/badge/Download-GitHub%20Releases-181717?style=for-the-badge&logo=github&logoColor=white" alt="GitHub Releases" /></a>
    <img src="https://img.shields.io/badge/F--Droid-Coming%20Soon-1976D2?style=for-the-badge&logo=f-droid&logoColor=white" alt="F-Droid Coming Soon" />
  </p>
</div>

---

## About Open Music Guessr

**Open Music Guessr** (`io.github.marcscodebase.openmusicguessr`) is a native, spoiler-free Android music guessing game companion compatible with physical Hitster QR cards — powered by your own music library instead of Spotify or Apple Music. Built with Kotlin, Jetpack Compose, Material 3, CameraX + ZXing, and AndroidX Media3.

## Highlights

- **Official Hitster QR Scanning & 4-Layer Hybrid Resolution:** Scans modern and legacy `hitstergame.com` URLs, bare card numbers, Spotify links, and custom Open Music Guessr codes using 100% FOSS CameraX + ZXing Core (no Play Services / ML Kit). Resolves via direct payloads, Room cache, 19 bundled MIT-licensed CSV datasets (including *Hitster Deutschland Rock*, 308 cards), and a login-free live fallback (`gameset_database.json` + public HTTPS Spotify embed metadata).
- **Modular Audio Sources:** Pluggable `MusicSource` architecture (Hilt `@IntoSet`) with ordered fallback support. Includes **Local Android Music** (MediaStore with folder and minimum-duration filters), **Jellyfin** (password or Quick Connect login, library/playlist scopes, direct or MP3 320 / 192 / 128 kbps audio), and **Navidrome / Subsonic** (salted-MD5 auth, playlist filter, raw, MP3 320 / 192 / 128 kbps, or Opus 128 kbps audio).
- **Offline Edition Downloads:** Save any edition's matched Jellyfin tracks into the public Android `Music/` folder using the Jellyfin artist/album layout, choose the saved quality (original or MP3 320 / 192 / 128 kbps), re-download existing files at a new quality later, and keep playing scanned cards from the exact downloaded copy when Jellyfin is unreachable.
- **Spoiler-Free DJ Flow & Anti-Spoiler MediaSession:** Playback triggers via **gyrosensor flip-to-play**, **3 s / 5 s countdown**, or **instant** start with full-track or 30 s / 45 s / 60 s clip modes. Title, artist, year, and cover art stay hidden — including lockscreen, Bluetooth/AVRCP, Android Auto, and smartwatch `MediaSession` metadata — until an explicit confirm-protected reveal.
- **Edition Library Verifier & Manual Overrides:** Check any bundled edition (e.g. *Hitster Deutschland Rock*, 308 tracks) against your active source with exact/fuzzy/missing counts, inline track previews, permanent per-card overrides, and a shareable missing-tracks CSV export.
- **Built-In App-Only WireGuard Tunnel:** Embedded `wireguard-go` + `gVisor netstack` userspace tunnel (`arm64-v8a`, `armeabi-v7a`, `x86_64`) with authenticated loopback proxy, `.conf`/paste/QR import, and split-tunnel networking so LAN-only configs never break public QR resolution.
- **Privacy, Encryption & Bilingual UI:** Credentials and WireGuard keys encrypted at rest with Android Keystore AES-256-GCM, fail-closed WireGuard `Always` tunnel mode, `android:allowBackup="false"`, zero telemetry, and complete English & German localization.

> See [doc/features.md](doc/features.md) for the complete code-verified feature reference.

## Installation

### Obtainium (Recommended)
1. Install [Obtainium](https://github.com/ImranR98/Obtainium).
2. Tap the **Get it on Obtainium** badge above — or manually add `https://github.com/marcscodebase/open-music-guessr`.
3. Obtainium automatically tracks new Semantic Versioning releases (`vX.Y.Z`) and verifies signed APK assets.

### F-Droid
Open Music Guessr is 100 % free and open-source software — zero Google Play Services, zero proprietary SDKs, reproducible native builds, and complete Fastlane metadata included — prepared for F-Droid distribution.

## Building from Source

### Prerequisites
- JDK 21 (`JAVA_HOME`)
- Android SDK (API 35) & Android NDK `27.2.12479018`
- Go `1.24+` with `GOTOOLCHAIN=local` (for building the embedded userspace WireGuard JNI library)

### Build Steps
```bash
# 1. Build reproducible userspace WireGuard native libraries (arm64-v8a, armeabi-v7a & x86_64)
./wireguard-core/build-android.sh

# 2. Run Go, Python release helper, and Android unit tests
(cd wireguard-core && GOTOOLCHAIN=local go test ./...)
python3 -m unittest discover -s .github/scripts -p "test_*.py" -v
./gradlew testDebugUnitTest --no-daemon

# 3. Build release APK (add -PuseDebugSigning=true for an unsigned/debug-signed local check)
./gradlew assembleRelease --no-daemon
```

`app/src/main/jniLibs/` is generated and intentionally not committed. Any release builder, including F-Droid, must run `wireguard-core/build-android.sh` before `assembleRelease` so all three `libwguserspace.so` ABI variants are packaged. Without the library the app still runs; the WireGuard screen reports that the embedded engine is unavailable on that ABI.

To sign release builds locally, create a gitignored `keystore.properties` (or set `OMG_KEYSTORE_PATH`, `OMG_KEYSTORE_PASSWORD`, `OMG_KEY_ALIAS`, `OMG_KEY_PASSWORD` environment variables).

## Attribution

Hitster card mappings are based on [songseeker-hitster-playlists](https://github.com/andygruber/songseeker-hitster-playlists) by Andreas Gruber, licensed under the MIT License. The bundled notice is stored in `app/src/main/assets/hitster_mappings/LICENSE_songseeker_MIT.txt`.

WireGuard is provided by `wireguard-go`; QR decoding by ZXing; playback by AndroidX Media3; camera by CameraX; networking by OkHttp.

## License

Open Music Guessr is free software licensed under the **GNU General Public License v3.0**. See [LICENSE](LICENSE) for the full text.
