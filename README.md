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

**Open Music Guessr** (`io.github.marcscodebase.openmusicguessr`) is a native, 100% FOSS Android companion for physical Hitster QR cards that plays tracks from your own music library instead of Spotify or Apple Music.

## Highlights

- **FOSS QR Scanning & 4-Layer Resolver:** CameraX + ZXing Core (no Play Services / ML Kit) supporting Hitster URLs, card numbers, Spotify links, and custom codes via direct payloads, Room cache, 19 bundled MIT-licensed CSV editions, and a login-free live fallback.
- **Modular Music Sources & Offline Downloads:** Local Android music (MediaStore), **Jellyfin** (password or Quick Connect, direct or MP3 320/192/128 kbps), **Navidrome / Subsonic** (raw, MP3, or Opus 128 kbps), ordered source fallback, and per-edition Jellyfin offline downloads to `/Music`.
- **Spoiler-Free DJ Flow:** Flip-to-play, 3 s / 5 s countdown, or instant start with full tracks or 30 / 45 / 60 s clips. Title, artist, year, and cover art stay hidden across UI, lockscreen, Bluetooth/AVRCP, Android Auto, and smartwatches until explicit reveal.
- **Edition Library Verifier:** Check bundled editions against your library with exact/fuzzy/missing counts, inline previews, permanent per-card overrides, and CSV export.
- **Built-In App-Only WireGuard:** Embedded `wireguard-go` + `gVisor netstack` (`arm64-v8a`, `armeabi-v7a`, `x86_64`) with `.conf`/paste/QR import and split-tunnel routing so LAN-only configs never break public QR resolution.
- **Private & Bilingual:** Android Keystore AES-256-GCM credential encryption, fail-closed WireGuard `Always` mode, zero telemetry, and full English & German UI.

> Full code-verified feature reference: [doc/features.md](doc/features.md)

## Installation

- **Obtainium (Recommended):** Tap the **Get it on Obtainium** badge above or add `https://github.com/marcscodebase/open-music-guessr` to track signed SemVer releases automatically.
- **GitHub Releases:** Download the signed APK from [GitHub Releases](https://github.com/marcscodebase/open-music-guessr/releases).
- **F-Droid:** Prepared for F-Droid (100% FOSS, reproducible builds, Fastlane metadata included).

## Building from Source

**Prerequisites:** JDK 21 (`JAVA_HOME`), Android SDK (API 35) + NDK `27.2.12479018`, Go `1.24+` (`GOTOOLCHAIN=local`).

```bash
# 1. Build reproducible WireGuard native libraries (arm64-v8a, armeabi-v7a, x86_64)
./wireguard-core/build-android.sh

# 2. Run Go, release-script, and Android unit tests
(cd wireguard-core && GOTOOLCHAIN=local go test ./...)
python3 -m unittest discover -s .github/scripts -p "test_*.py" -v
./gradlew testDebugUnitTest --no-daemon

# 3. Build release APK (add -PuseDebugSigning=true for a local debug-signed build)
./gradlew assembleRelease --no-daemon
```

`app/src/main/jniLibs/` is generated and not committed; run `./wireguard-core/build-android.sh` before `assembleRelease` to bundle `libwguserspace.so`. For local release signing, use a gitignored `keystore.properties` or `OMG_KEYSTORE_PATH`, `OMG_KEYSTORE_PASSWORD`, `OMG_KEY_ALIAS`, and `OMG_KEY_PASSWORD`.

## Feedback & Contributing

Bug reports, improvements, and feature suggestions are very welcome — please open an issue on [GitHub Issues](https://github.com/marcscodebase/open-music-guessr/issues).

## Disclaimer

Open Music Guessr is an independent, unofficial open-source project and is **not affiliated with, endorsed by, or sponsored by Jumbo, Hitster, Spotify, or Apple Music**. All product names and trademarks are the property of their respective owners.

## Attribution & License

Hitster card mappings are based on [songseeker-hitster-playlists](https://github.com/andygruber/songseeker-hitster-playlists) by Andreas Gruber (MIT — see [LICENSE_songseeker_MIT.txt](app/src/main/assets/hitster_mappings/LICENSE_songseeker_MIT.txt)). Built with `wireguard-go`, ZXing, AndroidX Media3, CameraX, and OkHttp.

Licensed under the **GNU General Public License v3.0** — see [LICENSE](LICENSE).
