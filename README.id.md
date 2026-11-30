<p align="center">
  <img src="astral-icon.png" width="140" alt="Astral icon">
</p>

<h1 align="center">Astral</h1>

<p align="center">
  <strong>Pemutar musik offline-first untuk Android, dengan YouTube Music terintegrasi tanpa setup.</strong><br>
  Library lokal, streaming YouTube Music, output USB DAC bit-perfect, dan antarmuka Liquid Glass. Tanpa akun, tanpa API key, tanpa konfigurasi.
</p>

<p align="center">
  <a href="README.md">English</a> · <a href="README.id.md"><strong>Bahasa Indonesia</strong></a>
</p>

<p align="center">
  <a href="https://github.com/FahriAdison/Astral/releases">
    <img src="https://img.shields.io/github/v/release/FahriAdison/Astral?style=for-the-badge&label=Unduh&color=C97C8D" alt="Unduh rilis terbaru">
  </a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android%208.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Player-Media3%20%2B%20AAudio-4285F4?style=flat-square" alt="Media3">
  <img src="https://img.shields.io/badge/Status-Pre--release-orange?style=flat-square" alt="Pre-release">
</p>

---

Astral adalah pemutar musik offline-first untuk Android yang dibangun dengan Kotlin, Jetpack Compose, dan AndroidX Media3. Library lokal-mu tetap jadi pusat; kalau butuh lagu lain, YouTube Music sudah siap di sana — streaming langsung dari endpoint publik tanpa perlu mengatur apa pun.

> [!IMPORTANT]
> Astral adalah klien **streaming-only**. Tidak ada fitur download atau rip media, memang disengaja.

---

## Kenapa Astral

| | Astral | Aplikasi pemutar biasa |
|---|---|---|
| Setup | Nol. Install dan langsung main | Akun, server, API key |
| Sumber online | YouTube Music terintegrasi | Biasanya tidak ada atau penuh iklan |
| Output audio | USB DAC bit-perfect, Bluetooth Hi-Res (LDAC, aptX HD) | Output standar |
| Info audio | Telemetri pipeline lengkap (decoder, rute, codec, buffer) | Disembunyikan |
| Antarmuka | Liquid Glass, backdrop artwork, ukuran teks adaptif | Tema statis |
| Pembaruan | Updater in-app via GitHub Releases | Tergantung store |

## Fitur

- **Library lokal** — scan MediaStore (FLAC, MP3, WAV, OPUS, M4A, OGG, ALAC), persistensi Room dengan update diferensial, whitelist/blacklist folder, Home dengan Lanjutkan Mendengarkan dan statistik dengar.
- **Library & Folder** — Lagu, Album, Artis, Favorit, Playlist dengan sorting dan pencarian di dalam playlist; folder browser hierarkis; pencarian gabungan lokal + YouTube Music dengan badge sumber.
- **YouTube Music, nol setup** — endpoint publik InnerTube, resolusi stream multi-profil dengan pemulihan 403/410 otomatis, Charts, album, artis, radio, antrean gabungan dengan lagu lokal, kualitas per-jaringan.
- **Antrean, tiga tingkat** — Antrean Kamu / Konteks / Autoplay-Radio. Shuffle tetap menjaga lagu yang kamu antrekan manual; antrean bertahan setelah restart.
- **Output audio** — USB DAC bit-perfect via native AAudio (mixer bit-perfect Android 14+), deteksi dan routing codec Bluetooth Hi-Res, jeda otomatis saat headset dilepas.
- **ReplayGain** — normalisasi loudness EBU R128, mode Track/Album, diterapkan lewat DynamicsProcessing, otomatis bypass di mode bit-perfect.
- **Gain Boost** — sampai 200% (+6 dB) dengan soft limiter anti-clipping; otomatis bypass di mode bit-perfect.
- **Equalizer & Tag Editor** — EQ 10-band dengan preset dan limiter; setiap band dan preamp bisa diisi angka langsung, nilai presis hanya satu ketukan tanpa geser slider; editor metadata untuk MP3, FLAC, M4A, OGG.
- **Lirik** — `.lrc` sinkron, fallback tag embedded, LrcLib opsional, ditampilkan di panel liquid-glass transparan.
- **Pipeline Audio** — decoder langsung, rute output, bit depth, buffer, negosiasi codec Bluetooth. Buat yang suka angka.
- **Ekstra playback** — kecepatan 0,5×–2,0× dengan pitch preserve, skip silence, ekspor playlist ke `.m3u8`, backup & restore playlist/favorit/pengaturan/preset EQ sebagai JSON.
- **Personalisasi** — Liquid Glass atau Obsidian Solid, Pure OLED Black, backdrop artwork full-bleed, backdrop player dan wallpaper aplikasi dari foto sendiri, ukuran teks Kecil/Sedang/Besar.
- **Updater in-app** — cek GitHub Releases saat dibuka dan berkala; changelog lengkap tampil di dialog pembaruan dan di Settings, bisa di-scroll; unduh dan install tanpa keluar aplikasi.

## Unduh

Ambil APK dari [halaman Releases](https://github.com/FahriAdison/Astral/releases). Setiap rilis disertai file `.sha256` untuk verifikasi sebelum install. Updater in-app akan memberi tahu saat ada build baru.

## FAQ

<details>
<summary><strong>Apa itu Astral?</strong></summary>
<br>

Aplikasi pemutar musik untuk Android. Library offline-mu jadi fokus utama, dan kalau butuh lagu lain, YouTube Music sudah terintegrasi — tanpa login, tanpa API key, tanpa setup.

</details>

<details>
<summary><strong>Apakah perlu akun untuk YouTube Music?</strong></summary>
<br>

Tidak. Astral mengakses endpoint publik YouTube Music secara langsung. Tidak perlu daftar, tidak perlu konfigurasi apa pun.

</details>

<details>
<summary><strong>Bisa download lagu dari YouTube Music?</strong></summary>
<br>

Tidak bisa. Astral murni streaming-only. Fitur download atau rip sengaja tidak ada.

</details>

<details>
<summary><strong>Android berapa yang dibutuhkan?</strong></summary>
<br>

Android 8.0 (API 26) ke atas. Efek blur real-time (Liquid Glass) butuh Android 12+; versi lebih lama otomatis mendapat tampilan frosted tanpa blur GPU.

</details>

<details>
<summary><strong>Kenapa efek blur-nya lemah di HP saya?</strong></summary>
<br>

Android baru menyediakan blur backdrop asli sejak Android 12 (API 31). Di versi lama atau HP low-RAM, Astral memakai lapisan frosted sebagai pengganti, jadi tampilannya sedikit beda.

</details>

<details>
<summary><strong>Apakah output USB DAC bit-perfect jalan di HP saya?</strong></summary>
<br>

Mixer atribut bit-perfect butuh Android 14+ dan DAC yang mendukung. Kalau tidak, Astral otomatis fallback ke output USB shared.

</details>

<details>
<summary><strong>Apakah data library saya dikirim ke mana pun?</strong></summary>
<br>

Tidak. Semua tersimpan di perangkat. Satu-satunya trafik internet: streaming YouTube Music, pencarian lirik (opsional, nonaktif secara default), dan cek pembaruan.

</details>

<details>
<summary><strong>Bagaimana cara update aplikasi?</strong></summary>
<br>

Buka Settings → About & Updates, atau biarkan saja: aplikasi cek GitHub Releases saat dibuka dan secara berkala, lalu menawarkan unduh langsung di dalam aplikasi.

</details>

<details>
<summary><strong>Bagaimana cara melapor bug?</strong></summary>
<br>

Buka [Issue](https://github.com/FahriAdison/Astral/issues) dengan versi build, tipe HP, dan langkah reproduksi.

</details>

<details>
<summary><strong>Apakah Astral ada di Play Store?</strong></summary>
<br>

Tidak. APK resmi hanya dari [halaman Releases](https://github.com/FahriAdison/Astral/releases).

</details>

## Build dari Sumber

Kebutuhan: JDK 17, Android SDK Platform 35.

```bash
git clone https://github.com/FahriAdison/Astral.git
cd Astral
./gradlew assembleDebug
```

Build release bertanda tangan dijalankan di CI lewat repo builder pendamping `codexgpt497-ai/astral-builder`.

## Kredit

Implementasi clean-room independen. Pola arsitektur dipelajari secara konseptual dari:

- [Namida](https://github.com/namidaco/namida) - konsep indexing folder-tree, scan diffing, caching waveform, persistensi antrean
- [BitChord](https://github.com/kushagrasinghx/BitChord) - konvensi service Media3, konsep backdrop artwork dan panel lirik
- [Haze](https://github.com/chrisbanes/haze) - blur backdrop Compose single-pass

## Disclaimer

Astral adalah klien open-source tidak resmi, bukan berafiliasi dengan, didukung oleh, atau merupakan produk Google LLC atau YouTube. Data browse, pencarian, radio, dan streaming publik diakses tanpa API key atau login akun, semata untuk streaming audio pribadi. Semua audio, artwork, dan metadata tetap milik artis, label, dan pemilik hak cipta masing-masing. Astral menerapkan streaming-only tanpa fitur download atau rip media dan tidak membuat klaim pemblokiran iklan.
