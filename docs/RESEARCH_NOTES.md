# Astral Upstream Architectural Research Notes (Phase 0)

**Target Product:** Astral (Android Native: Kotlin + Jetpack Compose + AndroidX Media3, `minSdk 26`, `targetSdk 35`)  
**Upstream References:** `namidaco/namida` & `kushagrasinghx/BitChord`  
**Status:** Phase 0 Deliverable (Base Form `v0.1.0` Blueprint)

---

## 1. Core Architecture Summary of Upstream References

### 1.1 Namida (`namidaco/namida`)
- **Stack & Toolchain (`pubspec.yaml`, `android/app/build.gradle.kts`, `AndroidManifest.xml`):**
  - Built with Flutter (`3.47.8`, Dart `>=3.13.7`), targeting Android `minSdk = 26` and `compileSdk/targetSdk = 36` (`com.msob7y.namida`).
  - Android layer registers native platform channels in `NamidaApplication.kt` and `NamidaAppChannels.kt` (`FAudioTagger`, `namida`, `namida/storage`), backed by `SafUtils.kt`, `StorageUtils.kt`, `FileUtils.kt`, `ArtworkProvider.kt`, and `NamidaMainActivity.kt`.
  - Audio playback on Android uses custom-forked `just_audio`, `audio_service`, `basic_audio_handler`, and `audio_session`, paired with C++ FFI packages (`flutter_taglib`, `namida_waveform`, `ffmpeg_kit_extended_flutter`, `sqlite3` with `sqlite3mc`).
- **Local Library Indexing & Folder View:**
  - Avoids Android `MediaStore` bottlenecks by keeping `settings.useMediaStore` (`'useMediaStore_v2'`) disabled by default.
  - `DirsFileFilter.filter()` (`lib/core/dirs_file_filter.dart`) runs iterative DFS (`_DartDirsWalker`) inside a Dart `Isolate.run`, tracking visited directories and symlinks (`_LinksChain`) to prevent loops, respecting `.nomedia` (`strictNoMedia`), skipping dotfiles, filtering against 47 audio extensions (`NamidaFileExtensionsWrapper`), matching folder cover artwork (`_coversNames`), and calling `FileStat.statSync` only on accepted media files.
  - File stats (`size`, `modifiedMS`, `creationMS`) are packed into a flat `Int64List` (`FilesStats`, 3 slots per file) to minimize object allocation and cross-isolate copy overhead.
  - `Indexer.getPathsDifference` (`lib/controller/indexer_controller.dart`) diffs scanned paths against `allTracksMappedByPath` (`dateModified` seconds + `size`) to classify only new, modified, and deleted paths, persisting metadata into three SQLite databases via `namico_db_wrapper` (`tracks`, `tracks_stats`, `tracks_external`).
  - `FoldersController` (`lib/controller/folders_controller.dart`) builds an in-memory `_FolderNode` hierarchy (`Folder.performInbetweenFoldersBuild()`), caches recursive track counts (`_recursiveTracksCache`), and supports collapsing single-child folders (`skipSingleSubfolder`).
- **Metadata & Tag Parsing:**
  - `TagsExtractor.platform()` (`lib/controller/platform/tags_extractor/tags_extractor_base.dart`) routes all platforms through TagLib C++ FFI (`TagLibRes.readBatch(paths, threads: 32)`), capturing `duration`, `sampleRate`, `bitrate`, `channels`, `bitsPerSample`, `isLossless`, multi-valued tags, ReplayGain (`REPLAYGAIN_*` / `R128_*` via `ReplayGainData`), and embedded cover bytes, with `NamidaFFMPEG` / FFprobe (`MIStream`) as fallback.
  - Legacy `FAudioTagger.kt` (`jaudiotagger`) remains wired on the Android channel for fallback/legacy operations, and `SafUtils.copyFileToDocument` enables writing edits back to Android SAF document trees.
  - `LosslessCheckController` (`lib/controller/lossless_check_controller.dart`) runs `NamidaLossless.check` in batches of 16 to detect zero-padded bit depth (e.g., 16-bit content inside a 24-bit container) and lossy frequency cutoffs.
- **Waveform Seekbar:**
  - `WaveformController` + `WaveformExtractor` (`lib/controller/waveform_controller.dart`, `lib/controller/waveform_extractor.dart`) run extraction in a persistent background isolate using adaptive sample rates (`NamidaWaveform.sampleRateForDuration(maxSampleRate: 400, scaleFactor: 0.4)`).
  - Extracted amplitudes are cached at `AppDirs.WAVEFORMS_CACHE/<filename>_<fastHash>.wavef` as **raw headerless little-endian `Float32List` bytes** (`toFastHashKey()` Jenkins hash), then downsampled to `2000` samples for UI bars and `durationMs / 50` for playback-synced pulse effects, transferred zero-copy via `TransferableTypedData`.
  - `lib/ui/widgets/waveform.dart` (`_NamidaWaveBarsPainter`) splits rendering into a static unplayed layer (`onSurface` 16% alpha) and a position-reactive played layer clipped via `canvas.clipRect` with early loop exit. `WaveformBarsLayout` snaps bar geometry to physical pixels (`pixelRatio`), batches bars into a single `Path` on Impeller vs `drawRRect` on Skia, and drives interactive jelly wobble (`_WaveformJelly`) on a `Ticker` without rebuilding Flutter widgets.
- **Queue & Playback Continuity:**
  - `Player` -> `NamidaAudioVideoHandler` -> `just_audio` (`AudioPlayer` on Android) coordinates queue mutations behind `invokeQueueModifyLock()` so drag-reordering (`QueueSliverList`) never fights `QueueScrollFollower`.
  - `_QueueSerializer` (`lib/controller/queue_controller.dart`) saves active queues (capped at `2000` items, debounced 2s) in a compact binary layout (`0x01` magic + `originalIndices` for shuffle restoration) inside `latest_queue.json`, while `onIndexChanged()` immediately persists `lastPlayedIndex` and `onItemLastPositionReport` updates `lastPositionInMs` (cleared when `<= 30s` remains; restored on startup if duration `>= 20m` and position `>= 5s`).
  - `disposeForExit()` synchronously flushes the current playback position before closing SQLite handles. Gapless playback and crossfade are treated as mutually exclusive.
- **Audio Path & DSP Foundation:**
  - `AudioSignalPath` (`lib/controller/audio_output_controller.dart`) models source, decoder, DSP bypass state, output type (`androidMixer`, `bitPerfectMixer`, `usbDirect`), driver, device name, and sample rates.
  - `getForcedOffOptionsOf` enforces an interlock matrix (for example, `bitPerfect` forces off EQ, loudness enhancer, speed, pitch, silence skip, mono audio, sound effects, crossfade, and software volume unless the USB DAC exposes hardware volume).
  - Supports `ParametricEqualizer` (`EqualizerBand` with filter types, Q, preamp, limiter, AutoEQ import), per-device preset mapping keyed by `type:name:address`, per-track overrides (`audio_configs` DB), Android `AudioPipeline` effect hooks, and system EQ launching via `AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL`.

### 1.2 BitChord (`kushagrasinghx/BitChord`)
- **Stack & Build Configuration (`build.gradle.kts`, `settings.gradle.kts`, `app/build.gradle.kts`, `shared/build.gradle.kts`):**
  - Kotlin Multiplatform + Jetpack Compose project (`bitchordVersionName = "1.10"`, `code = 42`) split across `:shared` (pure domain/networking), `:sharedUi` (Compose Multiplatform UI + `androidx.palette:palette-ktx`), `:app` (Android phone host + Media3 + C++/JNI), `:tv`, and `:wearos`.
  - Uses Gradle `8.11.1`, AGP `8.10.1`, Kotlin `2.3.20`, Compose BOM `2024.12.01` (`foundation:1.10.0`), Media3 `1.11.0`, Coil `3.0.4`, Ktor `3.5.2`, `kotlinx-serialization-json:1.11.0`, `smbj:0.15.0`, and CMake `3.22.1` (`bitchord_dsd`, `bitchord_dst`, `bitchord_exclusive` with Oboe `1.11.0`, `bitchord_usb` with `libusb 1.0.27`, Signalsmith Stretch).
  - Conditional Android module inclusion in `settings.gradle.kts` checks `local.properties` (`sdk.dir`) or `ANDROID_HOME`.
- **Foreground Playback & `MediaSession` (`app/.../playback/PlaybackService.kt`):**
  - `PlaybackService : MediaLibraryService` declares `foregroundServiceType="mediaPlayback"` and `MediaButtonReceiver` in `AndroidManifest.xml`, exposing a `MediaLibrarySession` backed by `SessionPlayer` (`ForwardingPlayer`).
  - `SessionPlayer` centralizes external/BT/notification behavior: enforces `BACK_RESTARTS_AFTER_MS = 10_000L` when pressing Previous, cancels active crossfades on skip, respects party locks, and maps custom notification buttons (`Favorite`, `Shuffle`).
  - `buildPlayer(..., ownsSession: Boolean)` wires `AudioAttributes(USAGE_MEDIA, AUDIO_CONTENT_TYPE_MUSIC)` with audio focus + `setHandleAudioBecomingNoisy(ownsSession)` + `WAKE_MODE_LOCAL`.
  - `CrossfadeController` coordinates two `ExoPlayer` instances (`player` and `spare`) using an equal-power `sin`/`cos` curve, transferring `MediaSession`, audio focus, and becoming-noisy ownership cleanly at `HANDOFF_AT = 0.5f` (`adoptPlayer()` revokes `owns` from outgoing before granting to incoming). When crossfade is off or Bit-Perfect is active, native ExoPlayer gapless playback runs with `SilenceSkippingAudioProcessor`.
- **Audio Engine & Lossless Telemetry (`NerdStats.kt`, `PlaybackService.kt`, `app/.../playback/audio/`):**
  - `NerdStats.Snapshot` tracks `mimeType`, `bitrateKbps`, `sampleRateHz`, `channels`, `bitDepth`, `claimed` vs measured format, `TelemetryProvenance` (`AUTHORITATIVE`, `MEASURED`, `DERIVED`, `UNKNOWN`), `pcmDataRateKbps`, and `mediaId`, protected against stale crossfade-standby updates by an `AtomicLong` generation counter and `activeMediaId` check.
  - `AnalyticsListener` (`onAudioInputFormatChanged`, `onAudioDecoderInitialized`, `onAudioTrackInitialized`) inspects ExoPlayer `Format`, parses 34-byte FLAC `STREAMINFO` from `initializationData` if MP4/fragmented headers omit rate, and explicitly ignores `C.ENCODING_PCM_FLOAT` as a bit-depth source so 16-bit tracks decoded to float PCM are not misreported as 32-bit.
  - `FfmpegFallbackRenderersFactory` delegates to `MediaCodecAudioRenderer` first while bypassing unreliable platform ALAC/AC-4 decoders and unsafe Samsung float FLAC decoders (`c2.sec.flac.decoder`).
  - Sink pipeline wraps `BitPerfectRoutingSink`, choosing between `PrecisionAudioSink` (Float32 `DspChain` -> `DefaultAudioSink`) and `BitPerfectAudioSink` (3 modes: Android 14+ `AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT`, JNI Oboe `ExclusiveTransport`, and JNI `libusb` `UsbDirectTransport`).
  - `DirectAudioProbe` (API 33+ `getDirectProfilesForAttributes`) and `BluetoothAudioTracker` (`CODEC_CONFIG_CHANGED` via `BluetoothA2dp.getCodecStatus`) populate the 5-stage `AudioPipelineDialog` without fabricating live Bluetooth bitrates.
- **Dynamic Artwork Palette (`ArtworkPalette.kt`, `ArtworkMeshBackdrop.kt`):**
  - Samples artwork at `128px` via Coil (128-entry LRU `seedCache`) and quantizes with `androidx.palette:palette-ktx` (Android) to extract `dominant`, `vibrant`, bottom `edge`, and `topBandLuminance`.
  - `adaptedArtworkSaturation()` checks `CHROMATIC_SATURATION_THRESHOLD = 0.12f` so greyscale covers stay neutral instead of picking up phantom red/brown tints.
  - `Seed.toPalette(dark)` clamps HSL saturation (`[0.20, 0.62]` dark background, `[0.55, 1.0]` accent) and forces lightness ranges (`background L=0.13f`, `elevated L=0.22f`, `accent L in [0.62f, 0.78f]`) to guarantee white/light text contrast (`WCAG AA`).
  - `topBandLuminance` dynamically drives status bar scrim alpha (`0.16f..0.65f`).
- **Synced Lyrics Architecture (`LyricLine.kt`, `LrcLib.kt`, `EnhancedLrc.kt`, `EmbeddedLyrics.kt`, `LyricClock.kt`):**
  - Hierarchical model (`LyricSyllable` -> `LyricWord` -> `LyricLine` with alignment, backing vocal line, and instrumental gap markers).
  - Supports multi-timestamp `.lrc` expansion (`[00:12.00][00:45.00]`), A2 enhanced word tags `<mm:ss.xx>`, Apple TTML DOM parsing, and `EmbeddedLyrics` scanning local sidecar `lyrics.lrc` before container tags (`©lyr`, Vorbis `LYRICS`, ID3v2 `USLT`).
  - `PlaybackPosition` decouples 60fps clock extrapolation (`withFrameNanos` `LyricClock` with rate learning, outlier rejection, and discontinuity tracking) from `PlayerState`, powering both a 1-line inline strip (`CurrentLyricStrip`) above the seekbar and a full tap-to-seek `LazyColumn` view.
- **Pluggable Source Abstraction (`shared/.../Models.kt`, `app/.../data/sources/`):**
  - `:shared` isolates pure models (`Song`, `BrowseItem`, `SearchResult`) from Android UI (`PlayerHost`, `AppUiHost` in `:sharedUi`) and platform concrete code (`:app`).
  - `MusicSource` exposes a minimal 3-method contract (`health()`, `search(...)`, `stream(trackId, StreamRequest)`), sorted in `SourceRegistry` and addressed via unified `Song` keys (`src:<configId>::<trackId>`, `webdav:<url>`, `smb:...`, or `MediaStore`).
  - ExoPlayer `ResolvingDataSource.Factory` resolves custom URIs (`bitchord://source`, `smb://`, HTTP/WebDAV) transparently below disk `AudioCache`.

---

## 2. Technical Patterns Conceptually Adopted into Astral (Kotlin + Jetpack Compose + Media3)

Astral will implement all components cleanly in a **single-module (`:app`) Clean Architecture** layout (`core/*`, `feature/*`, `navigation`) with strict package boundaries, making future multi-module extraction straightforward without slowing MVP CI builds.

1. **Unified `MusicSource` & `Track` Addressing (`core/source`, `core/model`):**
   - Adopt BitChord's lean `MusicSource` abstraction (`LocalMusicSource` in MVP `v0.1.0`) with deterministic track/source IDs (`local:ms:<id>` / `local:file:<hash>`) and `@Immutable` domain models (`Track`, `Album`, `Artist`, `FolderNode`, `AudioSpec`, `LyricLine`).
   - Allows seamless Phase 3 addition of Subsonic/Navidrome, Jellyfin, or WebDAV sources without touching `PlayerController` or Compose screens.
2. **Fast Hybrid Local Indexing & Folder Tree (`core/database`, `feature/folders`):**
   - Adopt Namida's incremental diff strategy and folder-first thinking using official Android APIs:
     - Query `MediaStore.Audio.Media` + optional directory whitelist/blacklist rules in `UserPreferencesRepository` (DataStore), applying automatic `< 15s` (configurable) duration filtering and `.nomedia` respect so voice notes do not pollute the library.
     - Persist tracks, playlists, favorites, and play history in **Room (SQLite)** using differential upsert/delete transactions so rescans never erase playlists or favorites.
     - Build an in-memory `FolderNode` hierarchy with synthetic intermediate ancestors, cached recursive track counts, and optional single-subfolder collapsing (`skipSingleSubfolder`) for rapid directory browsing.
3. **Resilient Media3 `MediaSessionService` & Playback Continuity (`core/audio`):**
   - Adopt BitChord's `PlaybackService : MediaSessionService` + `ForwardingPlayer` pattern (`AstralPlaybackService`) with `MediaButtonReceiver`, `AudioAttributes(USAGE_MEDIA, CONTENT_TYPE_MUSIC)`, `setHandleAudioBecomingNoisy(true)`, and `WAKE_MODE_LOCAL`.
   - Enforce a `10_000ms` restart-on-previous threshold inside the `ForwardingPlayer` so Bluetooth, lockscreen, and in-app Previous buttons behave consistently.
   - Enable ExoPlayer gapless playback by default.
   - Persist queue track IDs, shuffle original indices, active index, and playback position (`DataStore` + `Room`) with periodic/lifecycle flushes (inspired by Namida's `QueueController` and `disposeForExit` safety) for instant 1-tap *Continue Listening*.
4. **Accurate Lossless Telemetry (`AudioSpecExtractor`):**
   - Adopt BitChord's `AnalyticsListener` + `NerdStats` guardrails: track `activeMediaId` + generation counter to avoid stale metadata, extract container codec/sampleRate/bitrate/channels/bitDepth via Media3 `Format` + `MediaExtractor` / `MediaMetadataRetriever`, and explicitly avoid treating `C.ENCODING_PCM_FLOAT` as a 32-bit source bit depth.
   - Expose real-time `AudioSpec` (`FLAC · 24-BIT · 48KHZ · 1411 KBPS`) to the monospace `AudioTelemetryPill` and `AudioInfoSheet`.
5. **Lightweight Cached Waveform Scrubber (`WaveformExtractor` + `HairlineWaveform`):**
   - Adopt Namida's raw binary `Float32` disk caching (`cacheDir/waveforms/<hash>.wavef`) and dual-layer Canvas drawing strategy:
     - Extract normalized RMS/peak buckets asynchronously on `Dispatchers.IO` using Android's `MediaExtractor` + `MediaCodec` (decoding small sample windows into PCM shorts and downsampling to ~128–160 bars) without JNI/FFmpeg overhead.
     - Render in Jetpack Compose `Canvas` (`core/designsystem`) using device-pixel alignment, a static inactive layer (`#2A2D35`), and an active accent overlay clipped to playback fraction, paired with `HapticFeedback` ticks during user scrub.
     - Show a clean fallback precision line while background extraction is still in progress.
6. **Chroma-Clamped Artwork Accent & Sidecar `.lrc` Preview:**
   - Adopt BitChord's `androidx.palette:palette-ktx` sampling with achromatic protection (`saturation < 0.12f` defaults back to `AstralAccentDefault #E2E8F0`) and clamped HSL bounds so dynamic accents remain readable on `#070709` (`Obsidian Studio`).
   - Adopt a clean Kotlin `.lrc` sidecar parser (`[mm:ss.xx]` / `[mm:ss.xxx]`, multi-timestamp expansion) stored alongside `Track` paths for the optional 1-line synced lyric preview in Now Playing (`v0.1.0`), decoupled from high-frequency `PlaybackPosition` ticks to avoid unnecessary Compose recompositions.

---

## 3. Features & Complexity Intentionally Excluded from Base Form (`v0.1.0`)

To keep `v0.1.0` fast on 4GB RAM devices, reliable in GitHub Actions builds, and strictly focused on local playback:

| Feature / Complexity in Upstream | Phase / Disposition in Astral | Technical Rationale |
| :--- | :--- | :--- |
| **C++/JNI Native Audio Stack** (FFmpeg/librempeg, TagLib C++, `libusb` USB Direct, Oboe AAudio Exclusive, DSD/DST C decimator, ONNX Automix ML) | Deferred (`v0.3.0+` or Phase 2 where applicable) | Eliminates NDK/CMake build complexity, large APK bloat, and cross-device JNI stability risks during MVP; Media3 platform codecs handle FLAC/WAV/ALAC/OPUS/MP3 cleanly on Android 8–15. |
| **Dual-Player Crossfade & Automix** | Deferred to Phase 2 (`v0.2.0`) | Running two concurrent `ExoPlayer` decoders doubles memory/buffer footprint; `v0.1.0` prioritizes native single-player gapless playback. |
| **Parametric / 10-Band EQ, `DynamicsProcessing`, Sound Effects, ReplayGain, Skip Silence** | Deferred to Phase 2 (`v0.2.0`) | DSP UI and per-device/per-track preset matrices require dedicated testing across Android OEMs; `AudioSpec` and `AudioInfoSheet` lay the telemetry groundwork first. |
| **Multi-Platform Targets (`:tv`, `:wearos`, Desktop JVM, Web), Cast SDK, Listen Together, QuickJS Plugins** | Excluded / Phase 3 (`MusicSource` only) | Astral is Android-phone native first; removing non-phone targets keeps CI build times short and codebase lean. |
| **External Streaming Scrapers & Network Mounts** (YouTube/InnerTube/NewPipe, JioSaavn, SMB/WebDAV) | Deferred to Phase 3 (`v0.3.0+`) | `v0.1.0` focuses 100% on local audio via `LocalMusicSource`; `MusicSource` interface keeps Phase 3 self-hosted extensions clean. |
| **Online Lyrics Providers, TTML Karaoke, Word-Level Glow Particles, Translation/Romanization** | Deferred to Phase 2 (`v0.2.0`) | `v0.1.0` only parses local sidecar `.lrc` files for a clean 1-line preview strip without network dependencies or GPU-heavy per-glyph shaders. |
| **Embedded Tag Editor & Spectral Lossless Integrity Checker** | Deferred to Phase 2 (`v0.2.0`) | Writing audio tags reliably across Android Scoped Storage / SAF requires complex temporary-file atomic commits; MVP keeps storage access read-only. |
| **Heavy Blur Mesh Backdrops & Jelly Physics Waveforms** | Excluded (`Obsidian Studio` uses subtle <=14% radial wash + hairline waveform) | Multi-pass blur/shader stacks cause thermal throttling and frame drops on 4GB RAM hardware and violate Astral's anti-slop visual guidelines. |
| **Encrypted SQLite (`sqlite3mc`) & Custom Binary Queue Formats** | Simplified to standard Room SQLite + DataStore | Room + DataStore provide type-safe schema migrations and coroutine `Flow` integration natively with minimal boilerplate. |

---

## 4. License Compliance & Clean-Room Engineering Policy

1. **Namida (`namidaco/namida`): Proprietary Source-Available EULA**
   - The `LICENSE` file in `namidaco/namida` explicitly prohibits commercial use, redistribution, rebranding, or copying/repurposing any part of its codebase outside personal learning or contributing back to Namida.
2. **BitChord (`kushagrasinghx/BitChord`): GNU GPL v3 (+ mixed LGPL-3.0 / LGPL-2.1 / Apache-2.0 / MIT modules)**
   - GPL-3.0 is a strong copyleft license; copying GPL-3.0 source code directly would force derivative license obligations and violate clean-room authorship requirements.
3. **Astral Clean-Room Rules (Mandatory Across All Milestones):**
   - **Zero code copy-paste:** No Kotlin, Java, Dart, C/C++, XML, Gradle script, shader, or visual asset may be copied from `namida` or `BitChord`.
   - **Conceptual inspiration only:** Only high-level architectural ideas (e.g., differential indexing, raw float waveform disk caching, `ForwardingPlayer` 10s restart logic, `NerdStats` telemetry accuracy guards, `MusicSource` abstraction, chroma clamping) are adapted into Astral's original Kotlin + Jetpack Compose + Media3 implementation.
   - **Permissive official stack:** Astral builds exclusively on standard Android SDK, Jetpack, AndroidX Media3, Room, DataStore, Coil 3, and Kotlin standard libraries.
   - **Cleanup:** Temporary shallow clones stored in `/tmp/astral-research/` are deleted immediately after Phase 0 research notes are finalized.
