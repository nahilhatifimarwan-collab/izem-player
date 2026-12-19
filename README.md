# IZEM — Hi-Fi Analog Music Player

> A warm, tactile Android Hi-Fi music player built with Jetpack Compose and Media3 — combining lossless playback, a photorealistic 2.5D vinyl turntable, word-by-word synced lyrics, and true offline-first control.

---

## ✨ Highlights

### 🎧 Hi-Fi Audio Engine
- **Lossless & High-Res playback** via **Media3 / ExoPlayer** (`FLAC`, `ALAC`, `WAV`, `OPUS`, `AAC`, `MP3`, Atmos metadata).
- **Gapless playback** for live and concept albums with zero silence between tracks.
- **ReplayGain / EBU R128** loudness normalization (`Auto`, `Track`, `Album`).
- **DJ AutoMix** with a single clean ON/OFF toggle and smooth crossfades.
- **5-band Equalizer, Speed/Pitch & Audio Profiles** with automatic switching by output route (Bluetooth, USB DAC, headphones, speaker).
- **Sleep Timer** with gradual analog fade-out.

### 📀 Analog Room 2.5D Turntable & Liquid Glass UI
- Photorealistic 2.5D turntable scene with spinning vinyl, album art label, dynamic tonearm tracking, warm lamp mode, candle flicker, and optional rain/vinyl crackle ambience.
- **Adaptive layouts** for both portrait (compact Liquid Glass utility bar & bottom navigation) and immersive landscape.
- **Dynamic Nuvio theming** extracted from the active album cover, plus a **free `#RRGGBB` / HSV color picker**.
- **Essential & Advanced modes** so the interface stays minimal or unlocks full DSP/library controls.
- **Interactive 3D Sleeve Booklet** with embedded-first liner notes (falls back to Wikipedia / iTunes only when missing).
- **5 Home Screen Widgets** synced with playback state and artwork.

### 📝 Lyrics, Metadata & Local AI
- **Full-screen word-by-word lyrics** with blurred cover backdrop: prioritizes embedded tags (`USLT`/`SYLT`/`©lyr`/TTML/LRC) before online providers.
- **Screenshot Studio** to export shareable song & lyric quote cards as PNG.
- **Direct audio tag scanner** (Vorbis, ID3, MP4/ALAC, EBML/Opus) + **online metadata & artwork lookup** (iTunes Search API, no key required).
- **Mood & AI Playlist Director** supporting your optional **Groq API key**, a **free zero-key public AI endpoint**, or a 100% offline local engine.
- **Izem Wrapped** local listening statistics, streaks, and shareable summary posters.
- **Cast to TV & Output Switcher** for wireless display, HDMI, Bluetooth, and DLNA sharing.
- **Local User Profile & JSON Vault** to export/import your playlists, preferences, and metadata without accounts or telemetry.

---

## 🛠️ Tech Stack

| Layer | Technology |
| --- | --- |
| Language | Kotlin `2.0.20` |
| UI | Jetpack Compose (`BOM 2024.12.01`), Material 3, Custom Liquid Glass |
| Audio | AndroidX Media3 `1.4.1` (ExoPlayer + MediaSession) |
| Persistence | Room `2.6.1` + SharedPreferences JSON Vault |
| Image Loading | Coil Compose |
| Min / Target SDK | API `24` / API `35` |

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

The debug APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

---

## ✅ Testing

The project includes **75 JVM unit tests** covering metadata parsing, deduplication, replay gain, DJ transitions, cozy ambience synthesis, backup/JSON vault safety, online metadata/liner-notes priority, and hex/HSV color utilities:

```bash
./gradlew testDebugUnitTest
```

---

## 🔒 Privacy

IZEM is **offline-first**: no ads, no analytics, and no mandatory accounts. Online features (synced lyrics, metadata enrichment, Wikipedia album notes, and AI playlist drafting) are optional and always prioritize embedded local data first.

---

## License

All rights reserved unless otherwise specified by the repository owner.
