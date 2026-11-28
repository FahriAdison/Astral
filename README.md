<p align="center">
  <img src="astral-icon.png" width="120" alt="Astral icon">
</p>

<h1 align="center">Astral</h1>

<p align="center">
  <strong>An offline-first music player for Android, with zero-setup YouTube Music built in.</strong><br>
  Local library, YouTube Music streaming, USB DAC bit-perfect output, and a Liquid Glass interface. No account, no API key, no setup.
</p>

<p align="center">
  <a href="https://github.com/FahriAdison/Astral/releases">
    <img src="https://img.shields.io/github/v/release/FahriAdison/Astral?style=for-the-badge&label=Download&color=C97C8D" alt="Download latest release">
  </a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Player-Media3%20%2B%20AAudio-4285F4?style=flat-square" alt="Media3">
  <img src="https://img.shields.io/badge/Status-Pre--release-orange?style=flat-square" alt="Pre-release">
</p>

---

## Contents

- [Why Astral](#why-astral)
- [Features](#features)
- [Download](#download)
- [FAQ](#faq)
- [Building](#building)
- [Credits](#credits)
- [Disclaimer](#disclaimer)

---

Astral is an offline-first music player for Android built with Kotlin, Jetpack Compose, and AndroidX Media3. Your local library stays at the center; when you want more, YouTube Music is already there, streaming straight from public endpoints with nothing to configure.

> [!IMPORTANT]
> Astral is a **streaming-only client**. There is no download or media-ripping feature, by design.

---

## Why Astral

| | Astral | Typical player apps |
|---|---|---|
| Setup | Zero. Install and play | Accounts, servers, API keys |
| Online source | YouTube Music integrated | Usually none or ad-supported |
| Audio output | USB DAC bit-perfect, Bluetooth Hi-Res (LDAC, aptX HD) | Standard output |
| Audio info | Full pipeline telemetry (decoder, route, codec, buffer) | Hidden |
| Interface | Liquid Glass, artwork backdrops, adaptive text size | Fixed themes |
| Updates | In-app updater via GitHub Releases | Store-dependent |

## Features

- **Local library** — MediaStore scan (FLAC, MP3, WAV, OPUS, M4A, OGG, ALAC), Room persistence with differential updates, folder whitelist/blacklist, Home with Continue Listening and listening stats.
- **Library & Folders** — Tracks, Albums, Artists, Favorites, Playlists with sorting; hierarchical folder browser; unified local + YouTube Music search with source badges.
- **YouTube Music, zero setup** — public InnerTube endpoints, multi-profile stream resolution with automatic 403/410 recovery, charts, albums, artists, radio, unified queue with local tracks, per-network quality settings.
- **Queue, three tiers** — Your Queue / Context / Autoplay-Radio. Shuffle preserves hand-queued tracks; the queue survives restarts.
- **Audio output** — USB DAC bit-perfect via native AAudio (Android 14+ bit-perfect mixer), Bluetooth Hi-Res codec detection and routing, automatic pause on headset disconnect.
- **ReplayGain** — EBU R128 loudness normalization, Track/Album mode, applied through DynamicsProcessing, automatically bypassed in bit-perfect mode.
- **Equalizer & Tag Editor** — 10-band EQ with presets and limiter; metadata editor for MP3, FLAC, M4A, OGG.
- **Lyrics** — synced `.lrc` sidecars, embedded tag fallback, optional LrcLib.
- **Audio Pipeline sheet** — live decoder, output route, bit depth, buffer size, Bluetooth codec negotiation. For people who like numbers.
- **Personalization** — Liquid Glass or solid Obsidian surface, Pure OLED Black, artwork backdrops, custom player backdrop and app wallpaper from your own photos, text size Small/Medium/Large.
- **In-app updater** — checks GitHub Releases on launch and periodically; download and install without leaving the app.

## Download

Grab the APK from the [Releases page](https://github.com/FahriAdison/Astral/releases). Every release ships with a `.sha256` sidecar you can verify before installing. The in-app updater notifies you when a new build is out.

## FAQ

**What is Astral?**
A music player for Android. It plays your offline library first, and it can stream from YouTube Music without any login, key, or server setup.

**Do I need an account for YouTube Music?**
No. Astral talks to public YouTube Music endpoints directly. Nothing to sign up for, nothing to configure.

**Can I download songs from YouTube Music?**
No. Astral is streaming-only. Downloading or ripping is not included, on purpose.

**What Android version do I need?**
Android 8.0 (API 26) or newer. Real-time blur (Liquid Glass) needs Android 12+; older devices get a layered frost look instead.

**Why does the blur effect look weaker on my phone?**
Android only exposes real backdrop blur from Android 12 (API 31). On older versions or low-RAM devices, Astral falls back to a frosted gradient that mimics the look without the GPU blur.

**Does bit-perfect USB DAC output work on my device?**
The bit-perfect mixer attribute requires Android 14+ and a DAC that reports bit-perfect support. On older combinations Astral falls back to shared USB output automatically.

**Is my library data sent anywhere?**
No. Everything is stored on-device. The only network traffic is YouTube Music streaming, lyrics lookup (optional, off by default), and update checks.

**How do I update the app?**
Settings → About & Updates, or just wait: the app checks GitHub Releases on launch and every few hours, then offers to download and install.

**How do I report a bug?**
Open an [Issue](https://github.com/FahriAdison/Astral/issues) with your build version, device, and steps to reproduce.

**Is Astral on the Play Store?**
No. APKs come from the [Releases page](https://github.com/FahriAdison/Astral/releases).

## Building

Requirements: JDK 17, Android SDK Platform 35.

```bash
git clone https://github.com/FahriAdison/Astral.git
cd Astral
./gradlew assembleDebug
```

Signed release builds run in CI via the companion builder repository `codexgpt497-ai/astral-builder`.

## Credits

Independent clean-room implementation. Architectural patterns were studied conceptually from:

- [Namida](https://github.com/namidaco/namida) - folder-tree indexing, scan diffing, waveform caching, queue persistence concepts
- [BitChord](https://github.com/kushagrasinghx/BitChord) - Media3 service conventions, `.lrc` parsing layout concepts
- [Haze](https://github.com/chrisbanes/haze) - single-pass Compose backdrop blur

## Disclaimer

Astral is an unofficial open-source client, not affiliated with, endorsed by, or a product of Google LLC or YouTube. Public browse, search, radio, and stream metadata are accessed without API keys or account login, solely for personal audio streaming. All streamed audio, artwork, and metadata remain the property of their respective artists, labels, and copyright holders. Astral enforces streaming-only playback with no download or media-ripping features and makes no ad-blocking claims.

---

## FAQ (Bahasa Indonesia)

**Apa itu Astral?**
Aplikasi pemutar musik untuk Android. Library offline-mu jadi fokus utama, dan kalau butuh lagu lain, YouTube Music sudah terintegrasi — tanpa login, tanpa API key, tanpa setup.

**Apakah perlu akun untuk YouTube Music?**
Tidak. Astral mengakses endpoint publik YouTube Music secara langsung. Tidak perlu daftar, tidak perlu konfigurasi apa pun.

**Bisa download lagu dari YouTube Music?**
Tidak bisa. Astral murni streaming-only. Fitur download atau rip sengaja tidak ada.

**Android berapa yang dibutuhkan?**
Android 8.0 (API 26) ke atas. Efek blur real-time (Liquid Glass) butuh Android 12+; versi lebih lama otomatis dapat tampilan frosted tanpa blur GPU.

**Kenapa efek blur-nya lemah di HP saya?**
Android baru menyediakan blur backdrop asli sejak Android 12 (API 31). Di versi lama atau HP low-RAM, Astral memakai lapisan frosted sebagai pengganti, jadi tampilannya sedikit beda.

**Apakah output USB DAC bit-perfect jalan di HP saya?**
Mixer atribut bit-perfect butuh Android 14+ dan DAC yang mendukung. Kalau tidak, Astral otomatis fallback ke output USB shared.

**Apakah data library saya dikirim ke mana pun?**
Tidak. Semua tersimpan di perangkat. Satu-satunya trafik internet: streaming YouTube Music, pencarian lirik (opsional, nonaktif secara default), dan cek pembaruan.

**Bagaimana cara update aplikasi?**
Buka Settings → About & Updates, atau biarkan saja: aplikasi cek GitHub Releases saat dibuka dan secara berkala, lalu menawarkan unduh langsung di dalam aplikasi.

**Bagaimana cara melapor bug?**
Buka [Issue](https://github.com/FahriAdison/Astral/issues) dengan versi build, tipe HP, dan langkah reproduksi.

**Apakah Astral ada di Play Store?**
Tidak. APK resmi hanya dari [halaman Releases](https://github.com/FahriAdison/Astral/releases).
