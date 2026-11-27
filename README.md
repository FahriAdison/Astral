# Astral

An offline-first music player for Android built with Kotlin, Jetpack Compose, and AndroidX Media3, with optional remote server streaming and USB DAC bit-perfect output.

Astral targets Android 8.0+ (`minSdk 26`, `targetSdk 35`) with a low-memory footprint and hardware-aware UI rendering.

## Features

- **Local library indexing**: Scans `MediaStore` audio files (`FLAC`, `MP3`, `WAV`, `OPUS`, `M4A`, `OGG`, `ALAC`), persists tracks in Room SQLite with differential updates, filters short clips below a configurable duration threshold (default 15s), and supports folder whitelist/blacklist rules.
- **Home, Library, Folders, and Search**:
  - Home screen with Continue Listening resume card, quick actions, listening minutes stat strip, recently played tracks, most played tracks, and recent albums.
  - Library views for Tracks, Albums, Artists, Favorites, and custom Playlists with sorting options, plus an in-screen `Local | Online` source switch preserving the 4-tab navigation layout.
  - Hierarchical Folder browser supporting recursive playback and collapsible single-child directories.
  - Instant fuzzy search matching both local tracks and cached online tracks, albums, and artists.
- **Media3 playback engine and USB DAC Bit-Perfect output**:
  - Foreground `MediaSessionService` (`AstralPlaybackService`) for notification controls, lockscreen metadata, and Bluetooth/headset media keys.
  - Default gapless playback, audio focus handling, automatic pause on headset disconnect (`ACTION_AUDIO_BECOMING_NOISY`), independent Shuffle, Repeat (`Off`, `All`, `One`), persistent session restore, and drag-to-reorder queue management.
  - Sleep Timer supporting preset durations with fade-out pause and End of Track mode.
  - Optional **USB DAC Bit-Perfect** output (`BitPerfectRoutingSink` + `UsbAudioDeviceMonitor`) using Android 14+ `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`, a JNI C++ AAudio exclusive-mode bridge (`libastral_aaudio.so`, API 26+), shared/legacy USB fallback, safe hotplug disconnect recovery back to the Media3 audio sink, USB host permission prompting, and automatic EQ bypass when bit-perfect output is active.
- **Pluggable Online Sources (`Navidrome / Subsonic` and `Jellyfin`)**:
  - Configure, test, toggle, edit, and sync remote servers from **Settings > Sumber Online** (cleartext HTTP LAN and HTTPS supported).
  - Server secrets are encrypted with `AndroidKeyStore` `AES/GCM/NoPadding` (`CredentialCipher`) and stored in DataStore, while remote catalog metadata is cached in a separate Room database (`astral_online_cache.db`) for offline browsing.
  - ExoPlayer resolves virtual `astral://remote/...` streams lazily with server auth headers via `ResolvingDataSource`, and Coil 3 loads remote artwork through `AstralRemoteArtFetcher`.
- **Audio telemetry, lyrics, and waveform scrubber**:
  - Real-time codec, sample rate, bit depth, bitrate, and `Bit-Perfect` telemetry pill (`AudioTelemetryPill`) plus an Audio Info sheet showing the active `Output Path`.
  - Background-extracted hairline waveform seekbar cached on disk as raw binary `Float32` samples for local tracks.
  - Synced and unsynced lyrics loaded with `.lrc` sidecar priority -> pure-Kotlin embedded tag fallback (`ID3v2 USLT/SYLT/TXXX`, FLAC `VORBIS_COMMENT`, OGG/Opus `VorbisComment`, MP4 `moov/udta/meta/ilst ©lyr`) -> optional **LrcLib** lookup (`https://lrclib.net/api`, cached under `cacheDir/lyrics_cache/` with `"Lyrics via LrcLib"` attribution).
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

## License

No root `LICENSE` file has been published in this repository yet. All Astral application code in `app/src` was written originally for this project, and bundled libraries (`AndroidX`, `Media3`, `Coil 3`, `Haze`, `Kotlin`) remain governed by their respective licenses. Upstream studied projects (`Namida` proprietary source-available EULA, `BitChord` GPL-3.0 and mixed module licenses) retain their own terms.
