# Sound of Sport

**Sound of Sport** is an interactive, real-time 4-stem Android music player built with **Kotlin** and **Jetpack Compose** that dynamically reshapes music based on live motion sensor data during mountain bike downhill and trail rides — without relying on GPS.

> **Status:** Active prototype (tested on real Android hardware).

---

## Key Features

### 1. Three Parallel Pure-Kotlin Motion Engines
All three physics engines run simultaneously on ~50 Hz phone sensor data (with safe fallback when a barometer is unavailable) and are **strictly decoupled from Android UI/audio APIs** for future iOS/Swift (`CMMotionManager` + `AVAudioEngine`) portability:

- **`GravityEngine`** — Detects free-fall jumps / **Airtime** (`< 2.0 m/s²` for `≥ 250 ms`), high-G **Landing Drops** (`≥ 15.0 m/s²`), and optional barometric descent rate.
- **`GForceEngine`** — Orientation-independent **Berm / Cornering** detection by projecting gyroscope rotation onto a slowly tracked gravity vector (`gyro · gravityUp`), driving directional stereo panning (capped at `75:25`), lateral pressure, and technical braking shock detection — regardless of phone angle in a pocket or backpack.
- **`RhythmEngine`** — Estimates trail speed & ride energy from rolling 0.5 s RMS linear vibrations fused with barometric descent.

### 2. Zero-Drift 4-Stem PCM Audio & Real-Time DSP Engine
Instead of multiple drifting media players, **`SyncedStemAudioEngine`** mixes 4 synchronized stems (`drums`, `bass`, `vocals`, `other`) into a **single `AudioTrack`** with **0 ms drift forever** and a zero-allocation real-time DSP chain:

- **Airtime (Jump):** Cuts drums & bass, sweeps a 2-pole High-Pass Filter (`360 Hz`), opens an unconditionally stable Stereo Hall Reverb, widens stereo image, and subtly slows tempo (`0.91×`, pitch-preserved) for a weightless floating feel.
- **Landing Drop:** Instant full-stem drop impact with transient punch and optional zero-noise sine **808 Sub-Bass Drop Boom**.
- **Berms (Corners):** Psychoacoustic lateral pressure combining Haas micro-delay, opposite-ear head-shadow LPF, warm low-end push, spatial reverb, and `75:25` directional pan.
- **Full Gas (High Speed):** Opens filters, boosts tempo (`+4%` to `+10%`, pitch-preserved), and progressively tightens real `drums` & `bass` transients.
- **Tech / Braking & Idle:** Sweeps a 2-pole Low-Pass Filter over melody & vocals for intimate focus.

### 3. On-Device Song Analysis & Pro DJ Dynamic Remix
- **`SongStructureAnalyzer`** — Local MIR analyzer estimating sub-0.1 BPM tempo via parabolic autocorrelation, aligning 4/4 bars, detecting structural boundaries weighted toward vocal pauses, and classifying sections into **Calm (Green)**, **Flow (Orange)**, and **Drop (Red)** (cached in `structure.txt`).
- **`DynamicSectionScheduler`** — Performs bar-quantized, 4-beat stem-staggered DJ crossfades between matching song energy zones (and immediate Drop-Wash snaps on jump landings), alongside a standard **Linear** mode and **Loop (`∞`) vs Normal** playback.

### 4. Bring Your Own Music (Local MP3 Import) & Cache
- Pick any local MP3/audio file from the device (`OpenDocument`) and split it offline via a pluggable **`StemSeparator`** interface (currently a fast 4-band DSP separator; architected for an ONNX Runtime AI drop-in such as Spleeter / Demucs) into 4 compact `.m4a` stems stored privately in app storage.
- 4-thread parallel PCM decoding with a **3-track LRU cache** for instant track switching.

### 5. Spotify-Inspired Dark UI & Background Playback
- **3-Tab Dark Interface (`#121212` / `#1DB954`):**
  - **Library (`Knižnica`):** Track list with generated artwork tiles, `+ Pridať MP3` importer with progress bar, and safe deletion of user tracks.
  - **Now Playing (`Prehrávač`):** Live 4-stem meters, dynamic ride-phase backdrop, **interactive tappable/draggable Green · Orange · Red timeline**, Loop/Normal toggle, transport controls, and quick FX switches.
  - **Controls & Telemetry (`Ovládanie`):** Switch between **Live Sensors (Final Mode)** and the built-in **Manual Trail Simulator** (G-Force slider, Brake/Accelerate hold pads, 3-stage Takeoff/Airtime/Landing Jump pad) plus full DSP & sensor telemetry.
- **Foreground Service (`TrailPlaybackService`):** Keeps sensors and audio running reliably with the screen off in a pocket/backpack, with active `MediaSession` (Bluetooth & lockscreen controls), `AudioFocus`, `PARTIAL_WAKE_LOCK`, and headphone-disconnect (`ACTION_AUDIO_BECOMING_NOISY`) handling.

---

## Architecture Overview

```text
app/src/main/java/com/example/soundofsport/
├── engine/          # Pure Kotlin (zero Android dependencies — iOS-port ready)
│   ├── model/       # SensorModels, EngineModels, SongStructureModels
│   ├── GravityEngine.kt
│   ├── GForceEngine.kt
│   ├── RhythmEngine.kt
│   ├── TrailEngineCoordinator.kt
│   ├── TrailAudioMapper.kt
│   ├── SongStructureAnalyzer.kt
│   ├── DynamicSectionScheduler.kt
│   ├── ManualTrailSimulator.kt
│   └── TrailSoundFxSynth.kt
├── audio/           # 0 ms single-AudioTrack PCM mixer, DSP, decoder, library & import
├── sensors/         # Android SensorManager wrapper (~50 Hz)
├── service/         # TrailSessionManager & Foreground TrailPlaybackService (MediaSession)
└── ui/              # Jetpack Compose Material 3 Spotify-inspired UI & theme
```

---

## Tech Stack
- **Language:** Kotlin
- **UI:** Jetpack Compose + Material 3 (Edge-to-Edge Dark Theme)
- **Audio & DSP:** Android `AudioTrack`, `MediaExtractor`, `MediaCodec`, `MediaMuxer`, custom real-time Kotlin DSP
- **Background & Media:** Foreground Service (`mediaPlayback`), `MediaSession`, `AudioFocus`, `PowerManager.WakeLock`
- **Min / Target SDK:** Android 8.0 (API 26) / API 37

---

## Building & Testing

1. Open the repository in **Android Studio**.
2. Ensure 4 synchronized stem files (`drums.mp3`, `bass.mp3`, `vocals.mp3`, `other.mp3`) are present in `app/src/main/res/raw/` (or import your own MP3 directly inside the app).
3. Build and run unit tests from the terminal:

```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```

Unit tests (`app/src/test/`) cover all three motion engines, reverb stability (zero self-oscillation), 4-band stem separation & residual reconstruction, BPM/section analysis, DJ scheduling (including non-looping Normal mode), and the zero-noise 808 Drop Boom synth.

---

## Roadmap
- [ ] **CSV Ride Recorder & Offline Replay** — Record 50 Hz sensor sessions on real trails and replay them offline to fine-tune thresholds.
- [ ] **On-Device AI Stem Separation** — Plug quantized ONNX Runtime Mobile models (Spleeter / Demucs) into `StemSeparator` with `WorkManager`.
- [ ] **Additional Sport Profiles** — Running/cadence tuning for `RhythmEngine` and road/car cornering for `GForceEngine`.
- [ ] **iOS Port** — Port the pure-Kotlin `engine/` layer to Swift (`CMMotionManager` + `AVAudioEngine`).

---

## License & Music Credits
- If distributing audio stems publicly in `res/raw/`, make sure only Creative Commons / royalty-free tracks with proper attribution are included.
