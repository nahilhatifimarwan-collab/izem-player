<div align="center">

<img src="app/src/main/ic_launcher-playstore.png" alt="IZEM Logo" width="136" />

# IZEM

### Hi-Fi Analog Music Player for Android

Warm, tactile, and offline-first — combining **lossless Media3 playback**, a **photorealistic 2.5D vinyl turntable**, **word-by-word synced lyrics**, and **Liquid Glass UI** crafted in Jetpack Compose.

<p>
  <a href="https://github.com/nahilhatifimarwan-collab/izem-player/releases/latest">
    <img src="https://img.shields.io/badge/Download-Latest%20APK-D9872E?style=for-the-badge&logo=android&logoColor=white" alt="Download Latest APK" />
  </a>
  <img src="https://img.shields.io/badge/Kotlin-2.0.20-7F52FF?style=for-the-badge&logo=kotlin&logoColor=white" alt="Kotlin" />
  <img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=for-the-badge&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" />
  <img src="https://img.shields.io/badge/Media3-1.4.1-0F9D58?style=for-the-badge&logo=googleplaymusic&logoColor=white" alt="Media3" />
  <a href="https://github.com/nahilhatifimarwan-collab/izem-player/actions/workflows/android-ci.yml">
    <img src="https://github.com/nahilhatifimarwan-collab/izem-player/actions/workflows/android-ci.yml/badge.svg" alt="Android CI" />
  </a>
  <img src="https://img.shields.io/badge/Tests-75%2F75%20Passing-10B981?style=for-the-badge" alt="Tests" />
  <img src="https://img.shields.io/badge/Languages-15%20Supported-F59E0B?style=for-the-badge" alt="15 Languages" />
  <img src="https://img.shields.io/badge/Android-API%2024%2B-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="API 24+" />
</p>

**[Download APK](https://github.com/nahilhatifimarwan-collab/izem-player/releases/latest)** ·
**[Screenshots](#-screenshots)** ·
**[Features](#-key-features)** ·
**[Architecture](#-architecture)** ·
**[Build from Source](#-building-from-source)** ·
**[Roadmap](#-roadmap)**

</div>

---

## 📸 Screenshots

<div align="center">
  <table>
    <tr>
      <td align="center" width="50%">
        <img src="docs/screenshots/turntable-analog-room.jpg" alt="IZEM Analog Room 2.5D Turntable Player" width="280" />
        <br />
        <sub><b>Analog Room 2.5D Turntable</b><br />Warm candle lighting, album easel, spinning vinyl & Liquid Glass controls</sub>
      </td>
      <td align="center" width="50%">
        <img src="docs/screenshots/analog-room-backdrop.jpg" alt="IZEM Cozy Analog Room Backdrop" width="280" />
        <br />
        <sub><b>Warm Night Atmosphere</b><br />Hand-crafted room stage with dynamic tinting & rain/vinyl ambience</sub>
      </td>
    </tr>
  </table>
</div>

---

## 📦 Download & Install

1. Go to the **[Latest Release](https://github.com/nahilhatifimarwan-collab/izem-player/releases/latest)**.
2. Download **`IZEM-v1.0.0-beta-debug.apk`** (~38.5 MB).
3. Install it on Android 7.0+ (`API 24+`). You may need to allow *"Install from unknown sources"* for your browser or file manager.

> **Win.apk / Windows compatibility safe:** Artwork is served strictly via URIs (never raw Parcel bitmaps), and Cast/System intents are safely guarded so the app launches and plays cleanly on compatibility runtimes.

---

## ✨ Key Features

<table>
  <tr>
    <td width="50%" valign="top">

### 🎧 Hi-Fi Audio Engine
- **Lossless & Hi-Res:** `FLAC`, `ALAC`, `WAV`, `OPUS`, `AAC`, `MP3` with technical format badges (sample rate, bit depth, bitrate).
- **Gapless Playback:** Seamless transitions for live and concept albums.
- **ReplayGain / EBU R128:** Automatic loudness normalization (`Auto`, `Track`, `Album`).
- **Single-Toggle DJ AutoMix:** Clean `ON / OFF` crossfade engine powered by Media3 dual-deck transitions.
- **5-Band EQ & Auto-EQ Profiles:** Per-route audio profiles (Bluetooth, USB DAC, wired headphones, speaker) plus speed & pitch controls.
- **Analog Sleep Timer:** Gradual volume fade-out for bedtime listening.

  </td>
    <td width="50%" valign="top">

### 📀 2.5D Turntable & Liquid Glass UI
- **Analog Room Stage:** Spinning vinyl disc, album-art center label, articulated tonearm synced to playback progress, warm lamp glow, candle flicker, and optional rain / vinyl crackle ambience.
- **High-Quality Anti-Aliasing:** Supersampled turntable layers, mipmapped cover art, and `FilterQuality.High` rendering.
- **Dynamic Nuvio Palette + `#RRGGBB` / HSV Picker:** Tints the entire UI from the active cover or any custom hex color (including `#FFFFFF`).
- **15 Languages (Live Switcher):** English (default), Español, Français, Deutsch, Português, Italiano, Nederlands, Polski, 日本語, 한국어, 简体中文, العربية (RTL), Русский, Türkçe & Bahasa Indonesia — switchable instantly from Settings without restarting.
- **Essential | Advanced Mode:** Keep the app minimal or unlock full DSP, library diagnostics, JSON vault, and widget settings.
- **Interactive 3D Sleeve Booklet:** Flip the album sleeve for Hi-Fi specs, Side A/B tracklist, and embedded-first liner notes.
- **5 Home Screen Widgets:** Compact, medium, clock turntable, 3D turntable, and Apple-glass style widgets.

  </td>
  </tr>
  <tr>
    <td width="50%" valign="top">

### 📝 Lyrics, Metadata & Local AI
- **Full-Screen Word-by-Word Lyrics:** Comfortable blurred-backdrop reading overlay in both portrait and landscape.
- **Embedded-First Priority:** Always reads embedded tags/lyrics (`USLT`/`SYLT`/`©lyr`/TTML/LRC) and album notes **before** checking online sources.
- **Direct Audio Tag Scanner:** Robust Vorbis, ID3, MP4/ALAC, and EBML/Opus metadata parsing with accurate album grouping.
- **Online Metadata & Cover Lookup:** Zero-key iTunes Search API enricher (per-track editor & batch missing-metadata fixer) + Wikipedia/iTunes booklet fallback.
- **AI Playlist Director:** Works out of the box with a **free zero-key public AI endpoint** (Pollinations.ai), your optional **Groq API key**, or a 100% offline local curator.

  </td>
    <td width="50%" valign="top">

### 📊 Experience, Sharing & Control
- **Screenshot Studio:** Export crisp, shareable PNG quote cards featuring selected lyric lines, cover art, and your handle.
- **Izem Wrapped:** Local listening statistics, top artists/tracks/albums, streaks, and shareable summary posters.
- **Cast to TV & Output Switcher:** Lists live `AudioManager` routes (HDMI/TV, Bluetooth, USB DAC), launches system Cast/Miracast settings, and shares to DLNA/TV apps.
- **Local User Profile & JSON Vault:** Export/import playlists, preferences, and metadata in JSON (secrets like API keys are excluded automatically).

  </td>
  </tr>
</table>

---

## 🏗️ Architecture

```mermaid
flowchart LR
    UI["Jetpack Compose UI\n(Portrait & Landscape 2.5D)"] --> VM["PlayerViewModel\n(State & Progress Isolation)"]
    VM --> M3["Media3 / ExoPlayer\n(Gapless, ReplayGain, AutoMix)"]
    VM --> DB["Room Database\n(Tracks & Wrapped History)"]
    VM --> DATA["Local-First Data Layer\n(Tag Reader, Lyrics, Enricher)"]
    DATA --> EMB["Embedded Tags\n(FLAC / MP3 / ALAC / OPUS)"]
    DATA -. optional .-> WEB["Public APIs\n(iTunes, Wikipedia, LRCLIB, AI)"]
    VM --> WID["5 Home Widgets\n& Cast/TV Sheet"]
```

---

## 🛠️ Tech Stack

| Layer | Technology |
| --- | --- |
| Language | Kotlin `2.0.20` |
| UI Framework | Jetpack Compose (`BOM 2024.12.01`), Material 3, Custom Liquid Glass |
| Audio Engine | AndroidX Media3 `1.4.1` (ExoPlayer + MediaSession) |
| Storage | Room `2.6.1`, SharedPreferences JSON Vault |
| Image Loading | Coil Compose |
| SDK Support | `minSdk 24` · `compileSdk / targetSdk 35` |
| Unit Tests | JUnit 4 (**75/75** pure JVM tests passing) |

---

## 📂 Project Structure

```text
app/src/main/java/com/example/miplayerv13/
├── audio/       # AutoMix DJ engine, ReplayGain/EBU R128, Audio Profiles, Cozy Ambience
├── components/  # 2.5D Turntable, Full-Screen Lyrics, Sleeve Booklet, Cast Sheet, Studio UI
├── data/        # Direct Tag Reader, Deduplicator, Lyrics, Online Enricher, Liner Notes, AI Playlists
├── database/    # Room entities & DAOs (tracks + playback history for Wrapped)
├── screens/     # Home, Albums, Tracks, Artists, Years, Playlists, Settings, Player
├── service/     # MediaPlaybackService (Media3 session & foreground playback)
├── ui/          # Theme, typography, Liquid Glass backdrop effects
├── viewmodel/   # PlayerViewModel & queue mutator
└── widgets/     # 5 Android home-screen widget providers
```

---

## 🚀 Building from Source

```bash
git clone https://github.com/nahilhatifimarwan-collab/izem-player.git
cd izem-player
./gradlew testDebugUnitTest assembleDebug
```

On Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug --console=plain
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`

---

## 🗺️ Roadmap

| Status | Feature |
| :---: | :--- |
| ✅ | Lossless playback, Gapless, ReplayGain / EBU R128, DJ AutoMix |
| ✅ | 2.5D Analog Room turntable with anti-aliasing, warm lamp & ambience |
| ✅ | Full-screen word-by-word lyrics, Liquid Glass bar & 3D Sleeve Booklet |
| ✅ | Free `#RRGGBB` / HSV color picker & Essential / Advanced mode |
| ✅ | Online metadata enricher, zero-key AI playlists & Cast to TV sheet |
| ✅ | Izem Wrapped, Screenshot Studio, JSON Vault & 5 widgets |
| 🔜 | **Drive Mode:** Minimal distraction-free UI with oversized controls |
| 🔜 | **Visual History & Rediscover:** Forgotten gems & listening timeline |
| 🔜 | **Cover & Turntable Gestures:** Swipe to skip, double-tap favorite, long-press booklet |

---

## 🔒 Privacy

IZEM is **offline-first**: no ads, no analytics, and no mandatory accounts. Online features (synced lyrics, metadata enrichment, Wikipedia album notes, and AI playlist generation) are optional and **always check embedded local data first**.

---

<div align="center">
  <sub>Crafted for listeners who care about sound quality and tactile design.</sub>
</div>
