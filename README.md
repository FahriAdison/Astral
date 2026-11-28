# Astral

An offline-first and integrated-online music player for Android built with Kotlin, Jetpack Compose, and AndroidX Media3, with zero-setup YouTube Music streaming, optional private server streaming, and USB DAC bit-perfect output.

Astral targets Android 8.0+ (`minSdk 26`, `targetSdk 35`) with a low-memory footprint and hardware-aware UI rendering.

## Features

- **Local library indexing**: Scans `MediaStore` audio files (`FLAC`, `MP3`, `WAV`, `OPUS`, `M4A`, `OGG`, `ALAC`), persists tracks in Room SQLite with differential updates, filters short clips below a configurable duration threshold (default 15s), and supports folder whitelist/blacklist rules.
- **Home, Library, Folders, and Unified Search**:
  - Home screen with Continue Listening resume card, quick actions, listening minutes stat strip, recently played tracks, most played tracks, recent albums, and direct YouTube Music access when local library permission is not yet granted.
  - Library views for Tracks, Albums, Artists, Favorites, and custom Playlists with sorting options, plus an in-screen `Local | Online` source switch preserving the 4-tab navigation layout.
  - Hierarchical Folder browser supporting recursive playback and collapsible single-child directories.
  - Unified Search (`SearchScreen`) presenting local fuzzy matches (`Artis Lokal`, `Album Lokal`, `Lagu Lokal & Server`) alongside live YouTube Music results (`Artis`, `Album & Playlist`, `Lagu`) with YouTube Music category filter chips (`Semua`, `Lagu`, `Album`, `Artis`, `Playlist`).
  - Functional source badges (`LOCAL`, `YT`, `SRV`) rendered inline across track lists, track detail sheets, and the reorderable playback queue.
- **Integrated YouTube Music (Public InnerTube, zero setup)**:
  - Default source in **Library > Online** (`YouTube Music` first, `Server Pribadi` second), powered by a pure-Kotlin InnerTube client against public `music.youtube.com` / `youtubei.googleapis.com` `/youtubei/v1/` endpoints (`/browse`, `/search`, `/next`, `/player`, `/visitor_id`) without any official API key or user login.
  - Sequential multi-profile stream resolution (`VISIONOS`, `ANDROID_VR`, `ANDROID_MUSIC`, `IOS`, `TVHTML5_EMBED`, `WEB_REMIX`) with pure-Kotlin JS `signatureCipher` deobfuscation, per-session tokens/`cpn`, byte-0 range probing, URL `&expire=` TTL caching, and automatic alternate-profile HTTP 403/410 recovery in `AstralPlaybackService`.
  - Browse Home quick picks, Charts, New Releases, and drill-down Album, Artist, and Playlist pages (`YtBrowseDetailScreen`) with pagination continuation, direct `/next` Radio queue launching, unified `LOCAL` + `ONLINE` queue mixing, `MediaSession` artwork notifications, and online favorites saved in `astral_online_cache.db`.
  - Configurable streaming audio quality independently for Wi-Fi (default `High`) and Cellular Data (default `Medium`) in **Settings > Sumber Online** (`High`, `Medium`, `Low`, preferring Opus with M4A fallback), resolved lazily with matched progressive stream headers.
- **Media3 playback engine, USB DAC Bit-Perfect, and Bluetooth Hi-Res**:
  - Foreground `MediaSessionService` (`AstralPlaybackService`) for gapless queue playback, notification controls, lockscreen metadata, audio focus, automatic pause on headset disconnect (`ACTION_AUDIO_BECOMING_NOISY`), Shuffle/Repeat, persistent session restore, and Sleep Timer (`NowPlayingSheet`).
  - Optional **USB DAC Bit-Perfect** output (`BitPerfectRoutingSink` + `UsbAudioDeviceMonitor`) using Android 14+ `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`, a JNI C++ AAudio exclusive-mode bridge (`libastral_aaudio.so`, API 26+), shared/legacy USB fallback, safe hotplug disconnect recovery back to the Media3 audio sink, USB host permission prompting, and automatic EQ bypass when bit-perfect output is active.
  - **Bluetooth Hi-Res** telemetry and routing (`BluetoothAudioMonitor`): detects active Bluetooth codecs (`LDAC`, `aptX HD`, `aptX Adaptive`, `LHDC`, `aptX`, `AAC`, `SBC`, `LC3`), negotiated sample rate/bit depth, quality bitrate hint, supported headset codecs, Android 14+ preferred Bluetooth Hi-Res mixer routing, and graceful fallback notes without crashing when codec telemetry is restricted or `BLUETOOTH_CONNECT` is not yet granted.
- **Pluggable Online Sources (`Navidrome / Subsonic` and `Jellyfin`)**:
  - Configure, test, toggle, edit, and sync remote servers from **Settings > Sumber Online** (HTTPS for internet/raw IP hosts, and cleartext HTTP for loopback or `.local` / `.lan` / `.home.arpa` / `.internal` hostnames per `network_security_config.xml`).
  - Server secrets are encrypted with `AndroidKeyStore` `AES/GCM/NoPadding` (`CredentialCipher`) and stored in DataStore, while remote catalog metadata is cached in a separate Room database (`astral_online_cache.db`) for offline browsing.
  - ExoPlayer resolves virtual `astral://remote/...` streams lazily with server auth headers, and Coil 3 loads remote artwork through `AstralRemoteArtFetcher`.
- **Audio Pipeline telemetry, lyrics, and waveform scrubber**:
  - Real-time codec, sample rate, bit depth, bitrate, and `Bit-Perfect` telemetry pill (`AudioTelemetryPill`) opening the full **Audio Pipeline** sheet (`AudioInfoSheet`): `Output Device`, `Output Route`, `Resampler / Mixer`, `MediaCodec` decoder name, `AudioTrack` encoding/rate/channels/offload/tunneling, buffer size in bytes and milliseconds, active DSP/Equalizer status, Bluetooth Hi-Res negotiation telemetry, and source metadata (marked `Unknown` when unavailable from Android APIs).
  - Background-extracted hairline waveform seekbar cached on disk as raw binary `Float32` samples for local tracks.
  - Synced and unsynced lyrics loaded with `.lrc` sidecar priority -> pure-Kotlin embedded tag fallback (`ID3v2 USLT/SYLT/TXXX`, FLAC `VORBIS_COMMENT`, OGG/Opus `VorbisComment`, MP4 `moov/udta/meta/ilst ©lyr`) -> optional **LrcLib** toggle in **Settings > Sumber Online** (`https://lrclib.net/api`, cached under `cacheDir/lyrics_cache/`).
- **In-App GitHub Release Updater**:
  - Privacy-friendly manual update check from **Settings > Tentang Aplikasi & Pembaruan** against GitHub Releases API (`FahriAdison/Astral/releases/latest`) using `HttpURLConnection`, with SemVer comparison, scrollable markdown-lite `CHANGELOG` viewer, explicit manual APK download to `cacheDir/updates/` (no background auto-download), ignored version persistence, and `REQUEST_INSTALL_PACKAGES` / `FileProvider` install handoff.
- **10-band Equalizer and Tag Editor**:
  - 10-band graphic EQ (`31 Hz` to `16 kHz`) with preamp gain, safety limiter, response curve preview, one-tap Reset, and a horizontal scrolling strip of 13 built-in presets (`Flat`, `Bass Boost`, `Bass Booster`, `Treble Boost`, `Vocal`, `Rock`, `Pop`, `Dance`, `Electronic`, `Hip-Hop`, `Jazz`, `Classical`, `Acoustic`) plus `Custom` via `DynamicsProcessing` (API 28+) or `Equalizer` (API 26 to 27).
  - Pure-Kotlin metadata Tag Editor for local MP3 (ID3v2.3/2.4), FLAC, MP4/M4A, and OGG Vorbis/Opus files with Android Scoped Storage write-consent handling.
- **Obsidian Studio with Liquid Glass**:
  - Switchable appearance in Settings between **Liquid Glass** (default) and **Obsidian Solid**, plus a **Pure OLED Black** (`#000000`) canvas option and contrast-guarded dynamic artwork accents.
  - On API 31+ non-low-RAM hardware, single-pass backdrop blur (`Haze`, half-resolution input scale) renders behind the unified docked mini-player and bottom navigation bar; API 26 to 30 and `isLowRamDevice` devices fall back automatically to translucent frosted surfaces with specular rim borders.

## Screenshots

> Current captures reflect the pre-Liquid Glass Obsidian baseline. Updated captures will replace them after the next remote APK build.

| Home (Baseline) | Now Playing (Baseline) | Liquid Glass Preview |
| :---: | :---: | :---: |
| ![Astral Home Baseline](docs/ui-references/astral-home-current.png) | ![Astral Now Playing Baseline](docs/ui-references/astral-nowplaying-current.png) | *Pending post-M4 device capture* |

## Tech Stack

- **Language & UI**: Kotlin `2.1.0`, Jetpack Compose (BOM `2025.01.01`), Material 3, Navigation Compose
- **Audio & Native**: AndroidX Media3 (`ExoPlayer`, `MediaSession`, `Media3 UI`) `1.5.1`, NDK CMake C++17 + AAudio (`libastral_aaudio.so`)
- **Storage**: Room `2.7.2` (KSP), DataStore Preferences `1.1.1`, `AndroidKeyStore` AES-GCM, Kotlinx Serialization JSON
- **Graphics & Imaging**: Coil 3 (`3.0.4`), AndroidX Palette, Haze (`1.5.2`)

## Install & Build

### Install prebuilt APK

Check `/apk/` (or GitHub Actions artifacts from the builder repository) for debug APKs (`Astral-debug-*.apk`), transfer to an Android 8.0+ device, and allow installation from unknown sources when prompted.

### Build from source

Requirements:
- JDK 17 (Eclipse Temurin)
- Android SDK Platform 35 (`compileSdk = 35`)

```bash
git clone https://github.com/FahriAdison/Astral.git
cd Astral
./gradlew assembleDebug
```

Note on low-RAM hosts: on 4 GB RAM development environments (such as Termux on Android), remote CI builds run cleanly via GitHub Actions in the companion builder repository `codexgpt497-ai/astral-builder` (`workflow_dispatch` targeting `FahriAdison/Astral`) instead of invoking local Gradle daemons.

## Attribution & Architecture References

Astral is an independent clean-room implementation. High-level architectural patterns documented in [docs/RESEARCH_NOTES.md](docs/RESEARCH_NOTES.md) were studied conceptually without copying source code:

- [Namida (`namidaco/namida`)](https://github.com/namidaco/namida): folder-tree indexing, incremental scan diffing concepts, binary float waveform disk caching, and queue state persistence.
- [BitChord (`kushagrasinghx/BitChord`)](https://github.com/kushagrasinghx/BitChord): Media3 `ForwardingPlayer` service conventions, lossless telemetry guards, `.lrc` parsing/preview layout, and contrast-clamped artwork palette extraction.
- [Haze (`chrisbanes/haze`)](https://github.com/chrisbanes/haze): single-pass Compose backdrop blur used in Liquid Glass mode.

## Online Streaming Legal & Ethics Notice

Astral is an unofficial open-source client and is not affiliated with, endorsed by, or a product of Google LLC or YouTube. Public browse, search, radio, and progressive stream metadata are accessed without API keys or account login solely for personal audio streaming playback. All streamed audio, artwork, and track metadata remain the property of their respective artists, labels, and copyright holders. Astral enforces streaming-only playback with no download or media-ripping features and makes no ad-blocking claims.

## License

No root `LICENSE` file has been published in this repository yet. All Astral application code in `app/src` was written originally for this project, and bundled libraries (`AndroidX`, `Media3`, `Coil 3`, `Haze`, `Kotlin`) remain governed by their respective licenses. Upstream studied projects (`Namida` proprietary source-available EULA, `BitChord` GPL-3.0 and mixed module licenses) retain their own terms.
