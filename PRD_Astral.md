# Product Requirements Document (PRD): Astral — Android Music Player

| Atribut | Detail |
| :--- | :--- |
| **Nama Produk** | **Astral** |
| **Platform Target** | Android Native (minSdk 26 / Android 8.0+, targetSdk 35 / Android 15) |
| **Status Dokumen** | v1.1 — Revised post-execution (M0-M5 + Phase 2 shipped, Liquid Glass adopted) |
| **AI Coding Agent** | Antigravity CLI (`agy`) — Model 4 Hydrogen |
| **Repository Utama (Source)** | `https://github.com/FahriAdison/Astral` |
| **Repository Builder (CI/CD)** | `https://github.com/codexgpt497-ai/astral-builder` |
| **Referensi Open-Source** | [Namida (`namidaco/namida`)](https://github.com/namidaco/namida) & [BitChord (`kushagrasinghx/BitChord`)](https://github.com/kushagrasinghx/BitChord) |

---

## 1. Ringkasan Eksekutif & Visi Produk

**Astral** adalah aplikasi pemutar musik Android yang dibangun dari nol mulai dari **base form (MVP) yang sederhana, ringan, cepat, dan fokus pada audio lokal**, namun dirancang dengan arsitektur modular agar mudah dikembangkan ke fitur kelas audiophile (Parametric EQ, Synced Lyrics, Bit-Perfect USB DAC, dan sumber streaming/self-hosted modular) pada fase berikutnya.

Astral menggabungkan **kekuatan arsitektur dan kedalaman fungsional** dari dua aplikasi open-source terkemuka di GitHub:
1. **[Namida (`namidaco/namida`)](https://github.com/namidaco/namida)**: Local-first music player dengan indexing library & folder super cepat, waveform seekbar interaktif, manajemen metadata/tag yang presisi, serta fondasi audio/DSP canggih.
2. **[BitChord (`kushagrasinghx/BitChord`)](https://github.com/kushagrasinghx/BitChord)**: Estetika modern yang bersih, foreground playback & gapless/crossfade yang mulus, preview lirik inline, dukungan lossless & *Stats for Nerds* (codec, bit depth, sample rate), serta arsitektur sumber musik yang pluggable.

**Aturan Desain Utama**: Meskipun Astral mempelajari arsitektur teknis dan keunggulan interaksi dari Namida dan BitChord, **antarmuka (UI) Astral WAJIB tampil orisinal dan berbeda** — bukan klon Apple Music (seperti BitChord) dan bukan tiruan layout kartu hangat membulat (seperti Namida), serta **100% bebas dari "AI Slop"**.

---

## 2. Protokol Eksekusi AI Agent (Antigravity 4 Hydrogen)

Bagian ini adalah aturan kerja wajib bagi **Antigravity Model 4 Hydrogen** saat mengeksekusi proyek ini di lingkungan **Termux Android (batasan RAM 4GB)**.

### 2.1 Aturan Lingkungan & Keamanan (Hard Constraints)
1. **DILARANG Build di Lokal**: Jangan pernah menjalankan `./gradlew assembleDebug`, `./gradlew build`, atau kompilasi Android SDK/Gradle di perangkat lokal. Semua kompilasi, lint, dan packaging APK wajib dilakukan melalui GitHub Actions di `codexgpt497-ai/astral-builder`.
2. **Manajemen Memori Termux (RAM 4GB)**:
   - Gunakan maksimal **2 subagent paralel** untuk tugas *read-only* (riset/baca file).
   - Lakukan semua operasi penulisan/edit kode secara **sekuensial** (satu per satu) untuk mencegah OOM (Out of Memory).
3. **Wajib Aktivasi Skill Anti-Slop**: Sebelum membuat atau memodifikasi komponen UI apa pun, agen wajib memuat dan menerapkan skill anti-slop yang terpasang di Antigravity (`antislop`, `antislop-ui`, `antislop-layoutmobile`, `antislop-code`).
4. **Wajib Diff Review Sebelum Push**: Jangan langsung `git push` ke `FahriAdison/Astral` tanpa persetujuan user. Selalu ekspor ringkasan perubahan/diff terlebih dahulu untuk direview user (atau oleh review subagent independen).
5. **Keamanan Token**: Jangan pernah menulis (hardcode) Personal Access Token (PAT) GitHub di dalam kode sumber, skrip yang di-commit, atau log. Token dibaca secara dinamis dari file environment lokal (misal `~/.astral.env`) yang tidak masuk ke Git. Secret CI (`ASTRAL_SOURCE_TOKEN`, `ASTRAL_KEYSTORE_B64`, `ASTRAL_KEYSTORE_PASSWORD`, `ASTRAL_KEY_ALIAS`, `ASTRAL_KEY_PASSWORD`) disimpan di GitHub Actions Secrets repo builder.
6. **Code Review Gate (v1.1)**: Setiap feature drop besar direview oleh subagent independen sebelum push. Temuan critical/major wajib diperbaiki sebelum build.

### 2.2 Strategi Thinking Budget (`xhigh` vs `high`)
Gunakan level thinking secara adaptif agar hasil arsitektur tajam tanpa memboroskan waktu dan konteks pada tugas rutin:

| Fase / Jenis Pekerjaan | Rekomendasi Thinking | Alasan Teknis |
| :--- | :--- | :--- |
| **Fase 0: Oprek & Analisis Repo** (`Namida` & `BitChord`) | **`xhigh`** | Membutuhkan penalaran lintas-file dan lintas-framework (Flutter/Dart di Namida vs Kotlin di BitChord) untuk mengekstrak arsitektur terbaik. |
| **Fase 1: Perancangan Arsitektur, Schema DB & Design System** | **`xhigh`** | Keputusan fondasi (Media3 service, `MusicSource` interface, state management, token warna anti-slop) menentukan kualitas seluruh aplikasi. |
| **Implementasi Audio Engine, Waveform & Foreground Service** | **`xhigh`** | Rawan race condition, bug audio focus, memory leak, dan masalah lifecycle Android 13–15. |
| **Implementasi Layar UI Rutin, List, Adapter, Settings** | **`high`** | Setelah Design System dan komponen dasar terkunci, `high` sudah sangat cepat, presisi, dan konsisten. |
| **Setup CI/CD GitHub Actions (`build.yml`), Refactoring Minor, Fix Lint** | **`high`** | Tugas deterministik dan terstruktur yang tidak memerlukan eksplorasi mendalam. |
| **Debugging Crash / Anomali Playback / Build Error Kompleks** | **`xhigh`** | Memerlukan analisis root-cause yang teliti sebelum menambal kode. |

---

## 3. Fase 0 — Riset & Reverse-Engineering Open-Source (Wajib Sebelum Coding)

Sebelum menulis kode aplikasi Astral, agen **WAJIB** melakukan fase investigasi *read-only* terhadap dua repositori open-source referensi (menggunakan GitHub API / shallow clone `--depth 1` ke direktori sementara di luar repo `Astral`, lalu menghapusnya setelah catatan riset selesai agar hemat penyimpanan).

### 3.1 Target Riset 1: [Namida (`namidaco/namida`)](https://github.com/namidaco/namida)
Catat bahwa Namida dibangun menggunakan **Flutter** (Dart + native Android bridge). Agen harus membongkar dan mempelajari:
- **Local Library Indexing & Folder View**: Cara Namida memindai folder lokal dengan cepat, menyaring ekstensi audio, dan menyimpan struktur hierarki folder tanpa membebani MediaStore.
- **Metadata & Tag Parsing**: Pendekatan pembacaan tag audio (judul, artis, album, track number, embedded cover art, bitrate/sample rate) yang akurat untuk format lossless (FLAC, WAV, ALAC, OPUS).
- **Waveform Seekbar**: Bagaimana data amplitudo/waveform diekstrak, di-cache, dan dirender secara ringan tanpa membuat UI jank.
- **Queue & Playback Continuity**: Mekanisme *resume where left off*, manajemen antrean dinamis (*Play Next*, *Add to Queue*), serta transisi gapless.
- **Fondasi Audio Path & DSP**: Struktur data untuk menampilkan jalur audio (*Audio Path*) dan pengaturan EQ agar siap diadopsi di fase lanjutan Astral.

### 3.2 Target Riset 2: [BitChord (`kushagrasinghx/BitChord`)](https://github.com/kushagrasinghx/BitChord)
Agen harus membongkar dan mempelajari:
- **Foreground Media Playback & MediaSession**: Implementasi foreground service Android, notifikasi media sistem, tombol headset/Bluetooth, dan kontrol lockscreen.
- **Audio Engine & Lossless Telemetry**: Cara membaca dan menampilkan *Stats for Nerds* (codec aktif, bit depth, sample rate, bitrate) secara real-time di layar Now Playing.
- **Dynamic Artwork Palette**: Ekstraksi warna dominan dari cover album untuk atmosfer UI tanpa mengorbankan keterbacaan teks.
- **Synced Lyrics Architecture**: Format parsing `.lrc` dan sinkronisasi highlight baris lirik terhadap posisi playback (untuk preview 1 baris di Now Playing dan layar penuh di Fase 2).
- **Pluggable Source Abstraction**: Pola abstraksi sumber audio (`Local` vs sumber eksternal/self-hosted) agar Astral bisa mulai dari lokal namun siap menerima modul sumber tambahan di masa depan.

### 3.3 Deliverable Wajib Fase 0
Agen wajib menghasilkan file **`docs/RESEARCH_NOTES.md`** di repo `Astral` yang berisi:
1. Ringkasan arsitektur inti yang dipelajari dari Namida dan BitChord.
2. Daftar pola teknis yang **diadopsi secara konseptual** ke dalam stack Kotlin/Compose Astral.
3. Daftar fitur/kompleksitas yang **sengaja tidak dimasukkan** di Base Form (v0.1.0) agar aplikasi tetap ringan.
4. Kepatuhan Lisensi: **Dilarang copy-paste kode sumber secara mentah** dari repo GPL/open-source tanpa kompatibilitas lisensi; seluruh kode Astral harus ditulis ulang secara bersih dan orisinal berdasarkan hasil pembelajaran arsitektur.

---

## 4. Identitas Visual & Anti AI-Slop Design System ("Obsidian Studio")

Berdasarkan analisis screenshot referensi dari user:
- **Dari Namida (Now Playing & Home)**: Kita menyukai fungsionalitas padat, waveform seekbar yang ekspresif, navigasi folder langsung, dan akses cepat ke utilitas audio.
- **Dari BitChord (Now Playing & Home)**: Kita menyukai kontras latar OLED pure black, tipografi yang tegas dan rapi, preview lirik 1 baris yang kontekstual, serta kejelasan informasi trek.

**Namun Astral TIDAK BOLEH meniru tampilan keduanya.** Astral mengusung identitas visual orisinal bernama **"Obsidian Studio"** — terinspirasi dari perangkat pemutar audio digital (DAP / Hi-Fi hardware) modern yang presisi, taktil, tenang, dan berkarakter teknis.

### 4.1 Perbedaan Visual Kunci Astral vs Referensi

| Elemen UI | BitChord (Referensi) | Namida (Referensi) | **Astral (Orisinal)** |
| :--- | :--- | :--- | :--- |
| **Now Playing Backdrop** | Full-bleed artwork memudar ke blur penuh | Artwork rounded duduk di atas card coklat hangat | **Deep Obsidian Canvas (`#070709`)** dengan *radial ambient wash* sangat tipis (opacity maks 14%) di balik artwork berbingkai presisi. |
| **Artwork Frame** | Edge-to-edge tanpa batas | Rounded besar (`24dp+`) menempel di sheet | **Framed Editorial Square** (`12dp` corner radius) dengan hairline border `1dp` (`#FFFFFF` 8% opacity) sehingga terasa seperti sampul piringan fisik. |
| **Scrubber / Progress** | Garis lurus minimalis tipis | Waveform tebal penuh warna hangat | **Precision Hairline Waveform** (bar vertikal tipis 2dp dengan jarak konsisten, active bar warna aksen, inactive bar `#2A2D35`, haptic tick halus saat digeser). |
| **Tipografi & Metadata** | Sans-serif bold ala Apple Music | Sans-serif bulat kasual | **Editorial Sans + Technical Monospace**: Judul & header pakai geometric sans bersih; durasi, nomor trek, dan badge codec (`FLAC · 24b/96kHz`) pakai **Monospace** (`tabular-nums`). |
| **Bottom Navigation & Mini Player** | Floating pill nav + floating glass mini-player terpisah | 6 ikon padat + floating warm mini-player | **Unified Docked Console**: 4 tab bersih (**Home**, **Library**, **Folders**, **Search**) dengan mini-player slim menyatu rapi di atasnya dipisahkan hairline `1dp` (tidak melayang menumpuk menutupi konten). |
| **Playback Controls** | Ikon solid klasik iOS-style | Tombol play bulat besar + ikon outline | **Tactile Squircle Primary Button** (`56dp`, radius `18dp`) untuk Play/Pause, diapit kontrol presisi berjarak lega + strip utilitas terstruktur di bawahnya. |

### 4.2 Design Tokens (Ketat & Konsisten)
- **Color Palette (OLED-First)**:
  - `AstralVoid`: `#070709` (Background utama — hemat baterai OLED, sedikit lebih lembut dari `#000000` murni untuk mengurangi *OLED black smearing* saat scrolling; opsi *Pure Black `#000000`* tersedia di Settings).
  - `AstralSurface1`: `#111216` (Container, bottom bar, mini-player).
  - `AstralSurface2`: `#191B22` (Card aktif, chip, bottom sheet).
  - `AstralBorder`: `#FFFFFF` pada 7–10% opacity (`1dp` stroke halus untuk definisi struktur tanpa shadow murahan).
  - `AstralTextPrimary`: `#F2F4F8` (Kontras tinggi >= 15:1).
  - `AstralTextSecondary`: `#9499A6` (Kontras >= 6.5:1 — memenuhi WCAG AA).
  - `AstralAccentDefault`: `#E2E8F0` (Lunar Silver) atau aksen dinamis dari cover album yang **dibatasi saturasinya (chroma clamped)** agar tidak pernah norak atau menyilaukan.
- **Spacing & Grid**:
  - Sistem grid ketat berbasis **4dp / 8dp** (`4, 8, 12, 16, 20, 24, 32dp`).
  - Horizontal screen margin standar: `16dp` (konsisten di semua layar).
  - Minimum touch target untuk semua tombol interaktif: **`48dp x 48dp`**.
- **Typography Scale**:
  - `DisplayTitle`: `26sp`, SemiBold, tracking `-0.5sp` (Header layar).
  - `TrackTitleLarge`: `20sp`, SemiBold, max 1–2 baris dengan ellipsis / marquee halus (Now Playing).
  - `TrackTitleList`: `15sp`, Medium (List item).
  - `SubtitleMeta`: `13sp`, Regular, `AstralTextSecondary`.
  - `TechBadgeMono`: `11sp`, Monospace, Medium, tracking `+0.4sp` (contoh: `FLAC · 24-BIT · 48KHZ`, `01:42 / 04:15`).

### 4.3 Daftar Larangan Keras Anti AI-Slop
Agen **DILARANG** menerapkan pola berikut:
- **NO Generic AI Gradients**: Tidak boleh ada gradien ungu-biru neon, cyan-magenta, atau mesh gradient mencolok.
- **NO Heavy Glassmorphism Stacking**: Hindari berlapis-lapis `Modifier.blur()` yang berat bagi GPU HP RAM 4GB dan membuat teks sulit dibaca. **Revisi v1.1 (Owner-adopted)**: estetika **Liquid Glass** resmi diadopsi sebagai tema default — blur/light-diffusion hanya pada surface KECIL (mini-player, bottom nav, sheet header) via `hazeEffect` (maksimal 1 instance aktif), wajib fallback solid/translucent ringan untuk perangkat tanpa akselerasi blur, dan tetap DILARANG blur berlapis atau full-screen. Tema "Obsidian Solid" tetap tersedia sebagai opsi.
- **NO Card-in-Card Clutter**: Jangan membungkus setiap baris lagu dalam `Card` terpisah dengan drop shadow tebal. Daftar lagu harus datar, bersih, dan dipisahkan spacing konsisten atau divider sangat tipis.
- **NO Emoji sebagai Ikon UI**: Semua ikon harus menggunakan vector icon konsisten (Material Symbols Rounded/Outlined dengan ketebalan stroke seragam `1.75dp`–`2dp`).
- **NO Placeholder / Dummy Data**: Jangan meninggalkan tombol mati atau data palsu; jika fitur masuk Fase 2 (misal Parametric EQ penuh), jangan tampilkan tombol kosong yang tidak berfungsi di Fase 1 — atau tampilkan secara rapi di menu *Audio Info / Coming Soon* sesuai cakupan.

---

## 5. Arsitektur Teknis & Tech Stack

### 5.1 Pemilihan Tech Stack (Android Native)
Astral dibangun menggunakan **Android Native (Kotlin + Jetpack Compose)** — bukan Flutter — dengan alasan teknis:
1. **Efisiensi RAM & Startup Cepat**: Jauh lebih ringan di perangkat RAM 4GB dibanding overhead engine Flutter.
2. **Akses Audio Low-Level Native**: Integrasi langsung dengan **AndroidX Media3 (ExoPlayer)**, `MediaSessionService`, `DynamicsProcessing`, `AudioTrack`, dan ke depannya **AAudio / USB DAC Direct** tanpa perlu menulis platform channel bridge.
3. **CI/CD Gradle Cepat**: Selaras dengan pipeline GitHub Actions Gradle standar di `astral-builder`.

| Komponen | Library / Teknologi | Keterangan |
| :--- | :--- | :--- |
| **Bahasa** | Kotlin 2.0+ | Coroutines & StateFlow untuk reactive state |
| **UI Framework** | Jetpack Compose + Material 3 | Edge-to-edge UI, animasi 60/120Hz mulus |
| **Audio Playback** | AndroidX Media3 (`media3-exoplayer`, `media3-session`, `media3-ui`) | Gapless playback, foreground service, notifikasi media, Bluetooth/headset controls |
| **Database Lokal** | Room (SQLite) + KSP | Cache metadata trek, playlist, riwayat putar, favorit, folder index |
| **Preferences** | Jetpack DataStore (Preferences) | Pengaturan aplikasi, posisi terakhir (*resume where left off*) |
| **Image Loading** | Coil 3 (`coil-compose`) | Loading cover album embedded & disk cache hemat memori |
| **Color Extraction** | AndroidX Palette (`palette-ktx`) | Ekstraksi warna aksen halus dari artwork |
| **Dependency Injection** | Hilt (atau Koin / Manual DI Container ringan) | *Rekomendasi MVP*: Manual DI / Koin agar waktu kompilasi CI/CD lebih cepat dan ringan |
| **Navigation** | Jetpack Navigation Compose (Type-Safe) | Transisi antar tab & detail album/artis/folder |

### 5.2 Struktur Paket (Single-Module Clean Architecture untuk Base Form)
Untuk menjaga kecepatan build di GitHub Actions pada fase MVP, gunakan **single-module (`:app`) dengan pemisahan paket ketat** (siap dipecah ke multi-module kapan saja):

```text
app/src/main/java/com/fahriadison/astral/
├── AstralApp.kt                 # Application class, DI graph & Coil config
├── MainActivity.kt              # Edge-to-edge Compose host & permission handler
├── core/
│   ├── model/                   # @Immutable data classes: Track, Album, Artist, Folder, AudioSpec
│   ├── source/                  # Interface MusicSource (LocalMusicSource di MVP; siap ekspansi)
│   ├── audio/                   # AstralPlaybackService (MediaSessionService), PlayerController,
│   │                            # AudioSpecExtractor (codec, bitrate, sampleRate, bitDepth),
│   │                            # WaveformExtractor (ringan + disk cache)
│   ├── database/                # Room DB, DAOs (TrackDao, PlaylistDao, HistoryDao)
│   ├── datastore/               # UserPreferencesRepository (OLED mode, last queue, excluded folders)
│   └── designsystem/            # Theme, ColorTokens, Typography, HairlineWaveform, AudioTelemetryPill
├── feature/
│   ├── home/                    # HomeScreen, HomeViewModel (Continue Listening, Recents, Added)
│   ├── library/                 # LibraryScreen (Tracks, Albums, Artists, Playlists) + Detail screens
│   ├── folders/                 # FolderBrowserScreen (hierarki folder langsung ala Namida)
│   ├── search/                  # SearchScreen (instant local fuzzy search)
│   ├── player/                  # MiniPlayerBar, NowPlayingSheet/Screen, QueueBottomSheet, AudioInfoSheet
│   └── settings/                # SettingsScreen (Scan folders, rescan, theme, playback prefs)
└── navigation/                  # AstralNavHost & BottomNavDestinations
```

---

## 6. Spesifikasi Fungsional & Roadmap Bertahap

### 6.1 Phase 1 — Base Form / MVP (`v0.1.0`) — Fokus Eksekusi Pertama
Tujuan v0.1.0 adalah menghasilkan aplikasi musik lokal yang **langsung enak dipakai harian**, zero crash, UI bersih anti-slop, dan fondasi audio solid.

#### A. Local Media Scanner & Indexing
- Meminta izin runtime sesuai versi Android (`READ_MEDIA_AUDIO` untuk Android 13+, `READ_EXTERNAL_STORAGE` untuk Android <= 12, serta `POST_NOTIFICATIONS` untuk kontrol media Android 13+).
- Memindai file audio lokal (`.mp3`, `.flac`, `.wav`, `.ogg`, `.opus`, `.m4a`, `.aac`, `.alac`) melalui `MediaStore` + ekstraksi spesifikasi teknis (`MediaMetadataRetriever` / ExoPlayer format info) untuk mendapatkan **durasi, bitrate, sample rate, dan format codec**.
- Filter otomatis file audio pendek (< 15 detik, opsional bisa diubah di Settings) agar rekaman suara/notifikasi WhatsApp tidak mengotori library.
- Fitur **Folder Whitelist / Blacklist** di Settings dan tombol **Rescan Library** secara incremental (tidak menghapus favorit/playlist saat rescan).

#### B. Core Playback Engine (Media3)
- Foreground `MediaSessionService` dengan notifikasi media standar Android (tampil di lockscreen, panel notifikasi, dan terintegrasi dengan tombol Bluetooth/headset).
- **Gapless Playback** aktif secara default.
- Manajemen **Audio Focus** (otomatis pause saat ada telepon/audio lain, ducking jika notifikasi, otomatis pause saat headset dicabut / `ACTION_AUDIO_BECOMING_NOISY`).
- **Queue Management**: Play, Play Next, Add to Queue, Reorder queue (drag-and-drop), Remove from queue, Clear queue.
- **Playback Modes**: Shuffle (independen), Repeat (Off / All / One).
- **Session Persistence**: Menyimpan antrean terakhir, indeks trek, dan posisi detik terakhir ke DataStore/Room agar saat aplikasi dibuka kembali user bisa langsung melanjutkan (*Continue Listening*).

#### C. Layar Utama (5 Core Screens)
1. **Home (`Beranda`)**:
   - Header bersih: Nama brand `ASTRAL` (atau sapaan minimalis) + tombol cepat Settings & Rescan.
   - **Continue Listening Card** (jika ada sesi terakhir tersimpan — 1 tap untuk lanjut).
   - **Recently Played**: Daftar horizontal/vertikal ringkas dari trek yang baru diputar.
   - **Recently Added**: Grid/carousel album atau trek yang baru masuk ke perangkat.
   - **Quick Access Chips**: Favorites, Most Played, Shuffle All.
2. **Library (`Pustaka`)**:
   - Segmented tab rapi di bagian atas: **Tracks**, **Albums**, **Artists**, **Playlists**.
   - Fitur **Sort** (Title A–Z, Artist, Date Added, Duration) di setiap tab.
   - Halaman detail untuk **Album** (header cover art + info jumlah trek/durasi + tombol Play/Shuffle) dan **Artist**.
   - **Playlists**: Buat playlist baru, rename, hapus, tambah/hapus lagu, serta playlist otomatis **Favorites**.
3. **Folders (`Folder`)**:
   - Navigasi direktori penyimpanan berbasis hierarki folder (terinspirasi keunggulan manajemen folder Namida), menampilkan jumlah file audio per folder dan tombol *Play Folder* langsung.
4. **Search (`Cari`)**:
   - Pencarian lokal instan (*real-time as you type*) tanpa delay jaringan, mengelompokkan hasil berdasarkan **Tracks**, **Albums**, dan **Artists**, dengan toleransi typo ringan / *case-insensitive substring match*.
5. **Now Playing Screen & Mini-Player**:
   - **Mini-Player**: Menyatu rapi tepat di atas bottom navigation bar, menampilkan thumbnail artwork, judul, artis, tombol Play/Pause, Next, dan garis progress tipis `2dp` di tepi atas mini-player. Mendukung swipe kanan/kiri untuk ganti lagu dan tap untuk membuka Now Playing.
   - **Now Playing Full Screen**:
     - Top bar: Tombol collapse (chevron bawah), teks sumber konteks (misal `PLAYING FROM ALBUM` / nama folder), tombol overflow menu (`More`).
     - Artwork Square berbingkai presisi (`12dp` radius, hairline border) dengan ambient glow halus.
     - **Audio Telemetry Pill** (Monospace): Menampilkan format real-time trek yang sedang diputar, misal `FLAC · 24-BIT · 48KHZ · 1411 KBPS` (tap untuk membuka **Audio Info Bottom Sheet** berisi path file, codec, channel count, ukuran file).
     - Info Trek: Judul (bold, marquee halus jika panjang), nama artis, dan tombol **Favorite** (ikon hati).
     - **Precision Waveform Scrubber**: Waveform dinamis (dengan fallback mulus ke bar presisi saat waveform sedang diproses di background) + label waktu monospace (`01:12` di kiri, `03:45` di kanan).
     - **Transport Controls**: Previous, Play/Pause (tactile squircle button), Next.
     - **Bottom Utility Strip**: Shuffle, Repeat, Audio Info / Queue, serta slot siap pakai untuk Lyrics (menampilkan preview lirik `.lrc` jika file `.lrc` lokal ditemukan di folder yang sama).

#### D. Settings (Base Form)
- **Appearance**: Pilihan background (`Obsidian Dark #070709` vs `Pure OLED Black #000000`), toggle aksen warna dinamis dari album art.
- **Library**: Kelola folder yang dipindai (Include/Exclude), filter durasi minimum trek, tombol Rescan Library.
- **Playback**: Pause on headset disconnect, Gapless playback toggle, Remember last queue toggle.
- **About**: Versi aplikasi, link ke repo `FahriAdison/Astral`, dan atribusi open-source.

---

### 6.2 Phase 2 — Audiophile & Lyrics Enhancement (`v0.2.0`)
*(Dirancang arsitekturnya sejak Phase 1, diimplementasikan setelah v0.1.0 stabil)*
- **Synced Lyrics Full View**: Pembacaan file `.lrc` / `.ttml` lokal & embedded tag, animasi scroll halus, tap-to-seek pada baris lirik, serta integrasi opsional API LrcLib.
- **Built-in DSP & Equalizer**: 10-band / Parametric Equalizer berbasis Android `DynamicsProcessing`, dukungan import preset AutoEQ, ReplayGain normalization, Skip Silence, dan Crossfade (0–12 detik).
- **Tag Editor & Sleep Timer**: Edit metadata dasar (Title, Artist, Album, Cover) dan Sleep Timer (durasi preset atau *Stop after current track*).

### 6.3 Phase 3 — Hi-Res Hardware & Modular Sources (`v0.3.0+`)
- **Bit-Perfect USB DAC / AAudio Exclusive**: Implementasi output audio resolusi tinggi tanpa resampling Android mixer (merujuk hasil riset BitChord & Namida untuk Android 14+ USB DAC mode / AAudio).
- **Pluggable `MusicSource` Modules**: Dukungan opsional server pribadi (Navidrome/Subsonic, Jellyfin, WebDAV) atau sumber online modular tanpa mengubah inti pemutar lokal.

---

## 7. Arsitektur Dual-Repo Remote Build Pipeline (GitHub Actions)

Karena perangkat pengembangan memiliki keterbatasan RAM (4GB di Termux), **seluruh proses kompilasi Android dijalankan secara remote di GitHub Actions** menggunakan skema dua repositori terpisah:

| Peran | Akun GitHub | Nama Repository | Visibilitas / Fungsi |
| :--- | :--- | :--- | :--- |
| **Source Repo** | `FahriAdison` | `Astral` | Menyimpan seluruh source code, PRD, dokumentasi riset, dan history commit. |
| **Builder Repo** | `codexgpt497-ai` | `astral-builder` | Hanya berisi workflow CI/CD (`.github/workflows/build.yml`) yang men-checkout `FahriAdison/Astral`, menjalankan Gradle build, dan menyimpan APK artifact. |

### 7.1 Konfigurasi Environment & Secrets
1. **Di Perangkat Lokal (Termux)**:
   Buat file `~/.astral.env` (hak akses `chmod 600 ~/.astral.env`):
   ```bash
   export GH_TOKEN_MAIN="<token_repo_FahriAdison_Astral>"
   export GH_TOKEN_BUILDER="<token_repo_codexgpt497-ai_astral-builder>"
   ```
   *(User akan menyediakan kedua token setelah repo selesai dibuat. Agen wajib selalu melakukan `source ~/.astral.env` sebelum operasi remote Git/API).*
2. **Di Repository `codexgpt497-ai/astral-builder`**:
   Simpan GitHub Actions Secret bernama **`ASTRAL_SOURCE_TOKEN`** (berisi PAT dengan izin *Contents: Read-only* ke `FahriAdison/Astral` jika repo utama bersifat private; jika public, checkout tetap bisa dilakukan namun secret tetap disarankan untuk menghindari rate limit).

### 7.2 Spesifikasi Workflow `.github/workflows/build.yml` (di `astral-builder`)
Workflow di `codexgpt497-ai/astral-builder` harus mendukung:
- Trigger: `workflow_dispatch` dengan input:
  - `ref` (string, default `main` — bisa diisi nama branch atau commit SHA dari `FahriAdison/Astral`).
  - `build_variant` (choice: `debug`, `release`, default `debug`).
- Steps inti:
  1. `actions/checkout@v4` menunjuk ke `FahriAdison/Astral` pada `ref: ${{ inputs.ref }}` dengan `token: ${{ secrets.ASTRAL_SOURCE_TOKEN }}`.
  2. `actions/setup-java@v4` (Temurin JDK 17).
  3. `gradle/actions/setup-gradle@v4` (otomatis mengaktifkan Gradle build cache agar build berikutnya jauh lebih cepat).
  4. Beri izin eksekusi `chmod +x gradlew`.
  5. Jalankan `./gradlew assembleDebug` (atau `assembleRelease` jika dipilih) — tambahkan opsi `--no-daemon --stacktrace`.
  6. `actions/upload-artifact@v4` untuk mengunggah `app/build/outputs/apk/debug/app-debug.apk` sebagai artifact bernama `Astral-debug-${{ github.run_number }}` (retensi 7 hari).

### 7.3 SOP Alur Kerja Pengembangan & Build (Agent Loop)
Setiap siklus pengerjaan fitur oleh Antigravity 4 Hydrogen wajib mengikuti urutan ini:
1. **Implementasi Lokal**: Tulis/edit kode di workspace lokal `Astral` secara sekuensial. Lakukan inspeksi statis mandiri (cek import, tipe Kotlin, XML manifest, Compose stability) karena tidak ada kompilasi lokal.
2. **Ekspor Diff untuk Review**: Jalankan `git diff > /sdcard/Download/astral_diff_<milestone>.patch` dan beri ringkasan perubahan ke user.
3. **Konfirmasi User -> Push**: Setelah user menyetujui diff, lakukan `source ~/.astral.env`, commit dengan pesan konvensional (`feat:`, `fix:`, `chore:`), dan push ke `FahriAdison/Astral`.
4. **Trigger Remote Build**: Panggil GitHub REST API (`workflow_dispatch`) ke `codexgpt497-ai/astral-builder` menggunakan `$GH_TOKEN_BUILDER` dengan parameter `ref` sesuai commit/branch terbaru.
5. **Monitor & Ambil Hasil**:
   - Poll status workflow run hingga selesai.
   - Jika **GAGAL**: Ambil log error dari GitHub Actions API, analisis root cause (gunakan thinking `xhigh` jika error kompleks), perbaiki di lokal, lalu ulangi siklus.
   - Jika **SUKSES**: Unduh artifact APK dan simpan langsung ke `/sdcard/Download/Astral-debug-<run_id>.apk` agar user bisa langsung menginstalnya di HP untuk pengujian.

---

## 8. Rencana Milestone & Acceptance Criteria (Base Form v0.1.0)

| Milestone | Ruang Lingkup Pekerjaan | Kriteria Selesai (Acceptance Criteria) |
| :--- | :--- | :--- |
| **M0: Setup & Upstream Research** | Riset `namidaco/namida` & `kushagrasinghx/BitChord`, tulis `docs/RESEARCH_NOTES.md`, inisialisasi scaffold proyek Kotlin/Compose + Gradle wrapper di `FahriAdison/Astral`, dan setup `build.yml` di `codexgpt497-ai/astral-builder`. | `docs/RESEARCH_NOTES.md` lengkap; build kosong pertama (`Hello Astral`) sukses menghasilkan APK via `astral-builder` dan terunduh ke `/sdcard/Download/`. |
| **M1: Design System & Core Data** | Implementasi `core:designsystem` ("Obsidian Studio" tokens, tipografi Sans+Mono, komponen kartu/tombol/nav), Room DB, DataStore, serta Local Media Scanner + Folder Indexer. | Aplikasi berhasil meminta izin audio, memindai seluruh lagu lokal (termasuk FLAC/MP3), dan menampilkannya dengan cepat di daftar tanpa lag. |
| **M2: Audio Engine & Playback Service** | Implementasi `AstralPlaybackService` (Media3 `MediaSessionService`), gapless playback, audio focus, queue manager, `AudioSpecExtractor` (telemetry codec/bitrate/sample-rate), dan `WaveformExtractor` dengan cache lokal. | Audio terus berjalan mulus saat layar mati/pindah aplikasi, kontrol notifikasi & headset berfungsi penuh, sesi terakhir tersimpan saat app ditutup. |
| **M3: Core Screens & Now Playing** | Implementasi penuh Home, Library (Tracks/Albums/Artists/Playlists), Folders, Search, Unified Docked Mini-Player, dan Now Playing Screen dengan Hairline Waveform Scrubber & Audio Telemetry Pill. | Seluruh navigasi lancar 60/120Hz, zero AI-slop, kontras teks WCAG AA, semua tombol berfungsi nyata tanpa stub kosong, APK final v0.1.0 sukses di-build via `astral-builder`. |

---

## 9. Prompt Starter Siap Pakai untuk Antigravity 4 Hydrogen

Setelah kedua repo dibuat dan `PRD_Astral.md` ditaruh di root repo `Astral`, kamu bisa memulai sesi pertama dengan instruksi berikut (disarankan menggunakan thinking **`xhigh`** untuk M0 & M1):

```text
Baca file PRD_Astral.md secara menyeluruh. Kita akan membangun aplikasi musik Android "Astral" mulai dari Milestone M0.

Aturan keras:
1. Aktifkan skill anti-slop yang terpasang (antislop-code, antislop-layoutmobile) untuk seluruh proyek ini.
2. DILARANG menjalankan Gradle build di lokal (RAM 4GB). Semua build hanya lewat GitHub Actions di codexgpt497-ai/astral-builder.
3. Maksimal 2 subagent read-only paralel, semua edit file dilakukan sekuensial.
4. Jangan git push sebelum saya review diff di /sdcard/Download/.

Tugas sekarang (Milestone M0):
- Lakukan riset read-only terhadap repo GitHub https://github.com/namidaco/namida dan https://github.com/kushagrasinghx/BitChord sesuai Bagian 3 PRD.
- Tulis hasil analisis arsitektur ke docs/RESEARCH_NOTES.md.
- Siapkan struktur scaffold proyek Android Native (Kotlin + Jetpack Compose + Media3) di repo ini dan siapkan draft file .github/workflows/build.yml untuk repo codexgpt497-ai/astral-builder.
```

---

## 10. Revision Log (v1.1 — Execution Status)

### 10.1 Shipped
| Milestone | Versi | Isi | Status |
| :--- | :--- | :--- | :--- |
| M0: Research & scaffold | v0.1.0 | Riset Namida/BitChord, `docs/RESEARCH_NOTES.md`, scaffold, CI draft | Selesai |
| M1: Design system & data | v0.1.0 | Obsidian Studio tokens, Room, DataStore, Media Scanner | Selesai |
| M2: Audio engine | v0.1.0 | Media3 service, gapless, queue, waveform cache | Selesai |
| M3: Core screens | v0.1.0 | Home/Library/Folders/Search/Now Playing | Selesai |
| M4: Liquid Glass + README | v0.1.1 | Liquid Glass theme (opsional, default on), anti AI-look pass, README | Selesai |
| M5: Feel research + bug hunt | v0.2.0 | Riset pola feel lintas app OSS, `docs/FEEL_RESEARCH.md`, bug hunt akar `docs/BUG_HUNT.md` | Selesai |
| Phase 2 | v0.3.0 | Synced Lyrics full view, 10-band EQ (DynamicsProcessing), Tag Editor, Sleep Timer, listening stats | Selesai |

### 10.2 Deviasi dari v1.0 (diadopsi owner)
1. **Liquid Glass theme** menggantikan larangan absolut glassmorphism (lihat 4.3 revisi).
2. **Release build signed** dengan keystore permanen via CI secrets (`ASTRAL_KEYSTORE_B64` dll) agar update APK bisa overwrite; default build variant = `release`.
3. **Dual review gate**: diff review owner + subagent reviewer independen sebelum push.
4. `PRD_Astral.md` ikut di-commit ke repo source (dokumen hidup, direvisi per fase).
5. Referensi UI dikelola sebagai file di `docs/ui-references/` (16 referensi: Namida, BitChord, YTM, Apple Music) — dipelajari, tidak ditiru.

### 10.3 Roadmap berikutnya (v0.4.0+, belum dieksekusi)
- Synced lyrics: sumber online opsional (LrcLib API), embedded SYLT normalization.
- EQ: genre/year di DB (butuh Room migration 1→2), curve editor lanjutan, AutoEQ import, ReplayGain.
- Phase 3: Bit-Perfect USB DAC / AAudio exclusive, pluggable MusicSource (Navidrome/Subsonic, Jellyfin, WebDAV).
