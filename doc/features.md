# Open Music Guessr (`io.github.marcscodebase.openmusicguessr`) — Features

A complete, code-verified overview of all features currently implemented in **Open Music Guessr** (`io.github.marcscodebase.openmusicguessr`), a native Android 8.0+ (`minSdk 26`, `targetSdk 35`) spoiler-free music guessing game companion for physical Hitster QR cards built with Kotlin, Jetpack Compose, Material 3, CameraX + ZXing, and AndroidX Media3.

---

## 1. Hitster QR Code Scanning & 4-Layer Hybrid Resolution
- **100 % FOSS Camera Scanning:** Uses **CameraX** (1280×720-targeted analysis pipeline) and **ZXing Core** with torch toggle, tap-to-focus visual feedback ring, rotation-aware decoding, and pause/dedupe handling — zero Google Play Services or ML Kit dependencies.
- **Broad QR Format Support:** `HitsterQrParser` parses:
  - Modern Hitster URLs (`hitstergame.com/<lang>/<sku>/<cardNumber>`)
  - Legacy Hitster language URLs (`hitstergame.com/<lang>/<cardNumber>`) and numeric URLs (`hitstergame.com/<cardNumber>`)
  - Bare card numbers (using the configured default region SKU)
  - Direct Spotify links and URIs (`open.spotify.com/track/...`, `open.spotify.com/intl-xx/track/...`, `spotify:track:...`)
  - Custom DIY Open Music Guessr deep links (`openmusicguessr://track?title=...&artist=...&year=...`) and JSON payloads (`{"title": ..., "artist": ..., "year": ...}`)
- **4-Layer Hybrid Card Resolver:**
  1. **Direct Payloads:** Custom deep links and JSON QR codes resolve immediately without lookups.
  2. **Room Cache:** Previously resolved cards and bundled mappings are served straight from the local Room database.
  3. **Bundled Offline Editions:** Pre-loads **19 MIT-licensed Hitster CSV datasets** (including *Hitster Deutschland Rock* with 308 cards, *Hitster Deutschland*, *Hitster Deutschland Platinum Edition*, *Hitster Netherlands*, *Hitster France*, *Hitster Canada*, *Hitster Central Europe*, *Hitster Nordics Suomi*, and more) on first run, based on `songseeker-hitster-playlists`.
  4. **Login-Free Live Fallback:** Queries the persisted `gameset_database.json` (also usable offline once downloaded) and public HTTPS Spotify embed metadata when a card is not present locally.
- **Manual Card Entry & Custom Imports:** Enter an edition and card number (or paste a card URL) right from the scanner, sync the database on demand, clear the resolution cache while keeping manual track overrides, or import custom songseeker-format CSV / JSON arrays.

---

## 2. Modular Music Sources
- **Pluggable `MusicSource` Architecture:** Registered via Hilt `@IntoSet` multibinding (`SourcesModule`), so additional backends can be added without modifying UI, matching, or resolver code.
- **Active Source & Fallback Ordering:** Configure an active primary source and ordered fallback sources that are queried automatically when the primary source cannot fulfill a card.
- **Local Android Music Library (`LocalMediaStoreMusicSource`):** Plays audio files directly via `MediaStore` with optional folder filtering and minimum track-length filter.
- **Jellyfin Media Server (`JellyfinMusicSource`):** Supports both **Username / Password** and server-enabled **Jellyfin Quick Connect** sign-in, scheme-optional server URL normalization (`http://` / `https://`), library or playlist scope filtering with optional whole-server fallback, and Direct Stream (original) or MP3 transcoding (`320 / 192 / 128 kbps`).
- **Navidrome / Subsonic (`NavidromeMusicSource`):** Connects via Subsonic API v1.16.1 salted-MD5 authentication with optional playlist filtering and original (raw), MP3 (`320 / 192 / 128 kbps`), or Opus `128 kbps` streaming.
- **Offline Edition Downloads (`OfflineDownloadManager` / `OfflineLibraryMusicSource`):** Saves every matched card of a Hitster edition from Jellyfin to the device. Files follow Jellyfin's artist/album layout inside the public `/Music` folder (`Music/<Artist>/<Album>/<Artist> - <Title>.<ext>`), are indexed in Room and MediaStore, and are played from the exact per-card offline binding even when the server is unreachable. Download quality is configurable (original stream or MP3 `320 / 192 / 128 kbps`) and can be changed later, which re-downloads and replaces the existing files. Android 10+ writes via MediaStore without storage permission; Android 8/9 requests `WRITE_EXTERNAL_STORAGE`.

---

## 3. Intelligent Track Matching & Manual Overrides
- **Two-Stage Weighted Fuzzy Matcher (`TrackMatchingEngine`):**
  - Checks saved permanent per-card overrides first (always taking precedence during gameplay).
  - Stage 1 searches by normalized artist + title (with ISRC and year metadata passed to the source); if the best score falls below `0.72`, Stage 2 broadens to a normalized title search (with a raw-title fallback when no candidates are returned).
  - Scores candidates with weighted **Jaro-Winkler + Jaccard** similarity: **Title 55 %**, **Artist 35 %**, **Year 10 %**.
  - Applies version penalties to avoid wrong versions: `-0.25` for unrequested live/unplugged/acoustic recordings and `-0.35` for karaoke/tribute/instrumental/cover/8-bit/remix variants.
  - Classifies results as **Exact** (`≥ 0.85`), **Fuzzy** (`≥ 0.62`), **Manual Override**, or **Missing**.
- **Permanent Per-Card Override Sheet:** Inspect ranked candidates, play inline previews, and bind the right track permanently per `(sku, cardNumber, sourceId)` — even replacing an earlier override.

---

## 4. Spoiler-Free DJ Playback Flow & Strict Anti-Spoiler Protection
- **Three Playback Triggers:**
  - **Flip-to-Play (`FlipToPlayDetector`):** Uses `TYPE_GRAVITY` (falling back to low-pass filtered `TYPE_ACCELEROMETER`) to detect a sustained face-down flip (`z < -8`, `|x|, |y| < 4.5` for `350 ms`) to start playback, and optionally pauses when flipped face-up (`z > 8` for `600 ms`). Automatically falls back to countdown mode if no motion sensor is present.
  - **Countdown:** Configurable 3 s or 5 s countdown (default 3 s) before playback starts.
  - **Instant:** Starts playing as soon as the card is resolved.
- **Clip Modes & Intro Skip:** Play the full track or **30 s / 45 s / 60 s** clips with configurable intro skip and a smooth clip fade-out, plus restart and 10-second rewind controls.
- **Strict Anti-Spoiler `MediaSession` (`HitsterAudioPlayer`):**
  - Built on **AndroidX Media3** (ExoPlayer + `OkHttpDataSource` + in-app `MediaSession`, no foreground service required).
  - The underlying `ExoPlayer` media item stays anonymized permanently with generic placeholder metadata (`Open Music Guessr` / `Mystery track`).
  - Only after an explicit confirmation-protected **Reveal** does the `ForwardingPlayer` overlay expose real title, artist, and artwork to lockscreen, Bluetooth A2DP/AVRCP, Android Auto, and smartwatch listeners — without reloading or interrupting the audio stream.
- **Round History:** Keeps a session log of played cards with tap-to-reveal protection and a clear-history confirmation dialog.

---

## 5. Edition Library Verifier & CSV Export
- **Pre-Flight Edition Check:** Test any bundled edition (defaulting to *Hitster Deutschland Rock*, 308 cards) against the active music source with live progress reporting and stop/cancel support.
- **Actionable Summary & Filters:** Displays **Exact**, **Fuzzy**, **Manual Override**, and **Missing** counts with filter chips, match percentages, inline track previews, and direct manual match reassignment.
- **Missing-Tracks Export:** Share a localized semicolon-separated CSV report (`Card;Title;Artist;Year`) of missing songs directly via Android's share sheet.

---

## 6. Built-In App-Only Userspace WireGuard Tunnel & Split-Tunnel Networking
- **Zero System VPN Required:** Embeds **`wireguard-go` + `gVisor netstack`** (`libwguserspace.so`, 16 KB page-aligned, built reproducibly for `arm64-v8a`, `armeabi-v7a`, and `x86_64`) directly inside the app process without Android's `VpnService`.
- **Authenticated Loopback Bridge:** Routes media-server HTTP/HTTPS traffic through a loopback HTTP/`CONNECT` proxy authenticated with a per-start random token, evicting pooled OkHttp connections on tunnel transitions.
- **Strict Split-Tunnel Networking:**
  - `@MediaServerClient OkHttpClient` routes through the embedded WireGuard proxy (Jellyfin, Navidrome, Media3 streaming, no call timeout for long audio streams).
  - `@PublicMetadataClient OkHttpClient` uses `Proxy.NO_PROXY`, disables redirects, and enforces `HttpsOnlyInterceptor` so LAN-only `AllowedIPs` WireGuard configs never break live card resolution (`gameset_database.json` and public Spotify embed lookups).
- **Three Modes:**
  - **Off:** Direct connections only.
  - **Auto:** Probes the active media server directly (`System/Info/Public` for Jellyfin or Subsonic ping for Navidrome); connects directly on the home LAN and brings up WireGuard automatically when remote or on mobile data.
  - **Always:** Always routes media-server requests through WireGuard and **fails closed** if the tunnel is unavailable.
- **Import & Live Diagnostics:** Import WireGuard profiles via `.conf` file picker, paste dialog, or camera QR scan; monitor connection state, active endpoint, last handshake age, and RX/TX bytes; run an end-to-end **Test connection** probe with latency readout. Gracefully reports unavailability if native libraries are absent on a device ABI.

---

## 7. Security, Privacy, Localization & Material 3 UI
- **Encrypted Keystore Storage (`AndroidKeystoreCryptoCipher`):** Jellyfin access tokens, Navidrome passwords, and WireGuard configurations (private key, preshared key, peer config) are encrypted at rest with a non-exportable **Android Keystore AES-256-GCM** key (`[12-byte IV][ciphertext + 16-byte tag]`).
- **Hardened Defaults:** `android:allowBackup="false"`, `dependenciesInfo { includeInApk = false; includeInBundle = false }` for F-Droid reproducible builds, error/token redaction (`ErrorSanitizer`, redacted `toString()` on session/pairing objects), zero analytics, zero telemetry, and zero ad SDKs.
- **Bilingual UI:** Complete **English** (`values`) and **German** (`values-de`) string resources (429/429 keys in parity) with Android per-app locale support (`locales_config.xml`) and an in-app language picker during onboarding and settings.
- **Neon Material 3 Theme:** Custom dark and light Material 3 neon theme with haptic feedback support, keep-screen-on gameplay toggle, optional direct-to-scanner launch, and built-in Hitster game mode rules reference (*Original*, *Pro*, *Expert*, *Cooperative*).
