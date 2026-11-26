# Astral

An offline-first local music player for Android built with Kotlin, Jetpack Compose, and AndroidX Media3.

Astral targets Android 8.0+ (`minSdk 26`, `targetSdk 35`) with a low-memory footprint and hardware-aware UI rendering.

## Features

- **Local library indexing**: Scans `MediaStore` audio files (`FLAC`, `MP3`, `WAV`, `OPUS`, `M4A`, `OGG`, `ALAC`), persists tracks in Room SQLite with differential updates, filters short clips below a configurable duration threshold (default 15s), and supports folder whitelist/blacklist rules.
- **Home, Library, Folders, and Search**:
  - Home screen with Continue Listening resume card, quick actions, listening minutes stat strip, recently played tracks, most played tracks, and recent albums.
  - Library views for Tracks, Albums, Artists, Favorites, and custom Playlists with sorting options.
  - Hierarchical Folder browser supporting recursive playback and collapsible single-child directories.
  - Instant local fuzzy search matching tracks, albums, and artists.
- **Media3 playback engine**:
  - Foreground `MediaSessionService` (`AstralPlaybackService`) for notification controls, lockscreen metadata, and Bluetooth/headset media keys.
  - Default gapless playback, audio focus handling, and automatic pause on headset disconnect (`ACTION_AUDIO_BECOMING_NOISY`).
  - Independent Shuffle, Repeat (`Off`, `All`, `One`), persistent playback session restore, and drag-to-reorder queue management.
  - Sleep Timer supporting preset durations with smooth fade-out pause and End of Track mode.
- **Audio telemetry, lyrics, and waveform scrubber**:
  - Real-time codec, sample rate, bit depth, and bitrate pill (`AudioTelemetryPill`) plus a detailed Audio Info sheet.
  - Background-extracted hairline waveform seekbar cached on disk as raw binary `Float32` samples.
  - Synced and unsynced lyrics loaded with `.lrc` sidecar priority and pure-Kotlin embedded tag fallback (`ID3v2 USLT/SYLT/TXXX`, FLAC `VORBIS_COMMENT`, OGG/Opus `VorbisComment`, MP4 `moov/udta/meta/ilst ©lyr`), presented as an inline preview and a centered full-screen tap-to-seek lyrics view.
- **10-band Equalizer and Tag Editor**:
  - 10-band graphic EQ (`31 Hz` to `16 kHz`) with preamp gain, safety limiter, response curve preview, presets (`Flat`, `Bass Boost`, `Treble Boost`, `Rock`, `Pop`, `Vocal`, `Jazz`, `Custom`), and one-tap Reset via `DynamicsProcessing` on API 28+ (and system `Equalizer` fallback on API 26 to 27).
  - Pure-Kotlin metadata Tag Editor for `Title`, `Artist`, `Album`, `Genre`, and `Year` across MP3 (ID3v2.3/2.4), FLAC, MP4/M4A, and OGG Vorbis/Opus with Android Scoped Storage write-consent handling.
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
- **Audio**: AndroidX Media3 (`ExoPlayer`, `MediaSession`, `Media3 UI`) `1.5.1`
- **Storage**: Room `2.7.2` (KSP), DataStore Preferences `1.1.1`, Kotlinx Serialization JSON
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
