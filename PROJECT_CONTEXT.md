# Sound of Sport — Project Context

> **Ako použiť tento súbor v novom chate:** Na začiatku nového chatu stačí napísať:  
> *„Prečítaj si `PROJECT_CONTEXT.md` a pokračujeme na Sound of Sport.“*

## 1. Čo je Sound of Sport
Interaktívny Android hudobný prehrávač (`Kotlin`, `Jetpack Compose + Material 3`, `minSdk = 26`, `compileSdk/targetSdk = 37`, balík `com.example.soundofsport`), ktorý v reálnom čase upravuje 4-stopovú hudbu (`drums`, `bass`, `vocals`, `other`) na základe senzorov mobilu počas jazdy.

- **Hlavný use-case:** Horský bicykel — **downhill / traily** (testované na reálnom Android mobile).
- **Všetky 3 enginy bežia súčasne paralelne** (nie ako oddelené režimy):
  1. `GravityEngine` — skoky / Airtime (`< 2.0 m/s²` min. `250 ms`), dopad (`>= 15.0 m/s²` do `450 ms`), barometrické klesanie s bezpečným `null` fallbackom.
  2. `GForceEngine` — klopky nezávislé od polohy mobilu vo vrecku (projekcia gyroskopu na pomaly filtrovaný vektor gravitácie `gyro.dot(gravityUp)` → stereo panning max. `75:25` + `bermPressure`), brzdenie / technické nárazy.
  3. `RhythmEngine` — kĺzavé RMS vibrácií (`~0.5 s` okno z `linearAcceleration`) fúzované 75/25 s barometrom → normalizovaná rýchlosť/energia `0..1`.

## 2. Kľúčové pravidlá architektúry a zvuku (DÔLEŽITÉ!)
1. **Prísne oddelenie pre budúci iOS/Swift port:** Celý balík `engine/` (`com.example.soundofsport.engine.*`) je **čistý Kotlin** bez akejkoľvek závislosti na Android SDK, UI alebo audio API. Toto pravidlo vždy zachovať.
2. **Nulový desync (0 ms drift):** Nepoužívať 4 samostatné `ExoPlayer` inštancie (rozchádzali sa). Používame jeden `AudioTrack` + memory-mapped 16-bit Stereo PCM mixér (`SyncedStemAudioEngine`).
3. **Preferencie zvuku používateľa:**
   - **ŽIADNY biely šum / syčanie** (žiadny umelý vietor v skoku, aero šum v klopke, šumivé risery/shimmery).
   - **ŽIADNE rušivé umelé bicie mimo rytmu** (hi-haty, clapy).
   - **ÁNO:** čistý „beztiažový“ Airtime (HPF `360 Hz` + čistý Hall Reverb + spomalenie `0.91x`), priestorový Hall Reverb + Haas tlak + panning `75:25` v klopke, progresívny punch priamo na reálnych `drums`/`bass` stopách pri vysokej rýchlosti, a voliteľný čistý sínusový `808 Drop Boom` pri dopade (`Drop Boom: ZAP/VYP`).
4. **Knižnica skladieb a cache:**
   - Zabudovaná skladba `"stock"` (`app/src/main/res/raw/{drums,bass,vocals,other}.mp3`) je natrvalo a nedá sa zmazať.
   - Používateľ môže cez `OpenDocument` importovať vlastné MP3, ktoré sa lokálne rozdelia (`StemSeparator`) a uložia ako 4 kompaktné `.m4a` stopy do `filesDir/tracks/<id>/` (s možnosťou mazania; pri odinštalovaní apky sa všetko vymaže samo).
   - Rozbalený PCM cache (`cacheDir/stems_pcm_v1/<trackId>/`) drží max. **3 posledné skladby (LRU)** + uloženú štruktúru skladby `structure.txt` (~2 KB). Naposledy vybraná skladba sa pamätá v `SharedPreferences`.
5. **Komunikácia:** Používateľ komunikuje po **slovensky** a preferuje postupný vývoj po krokoch (keď sa len pýta alebo diskutuje, najprv navrhnúť, nie rovno prepisovať kód).

## 3. Mapa projektu (`app/src/main/java/com/example/soundofsport/`)
- **Koreňové dokumenty:** `README.md` (verejný popis projektu), `AGENTS.md` (pravidlá pre agenta), `PROJECT_CONTEXT.md` (živý kontext).
- **`engine/` (Pure Kotlin — bez Android závislostí):**
  - `model/SensorModels.kt` — `Vec3`, `SensorAvailability`, `SensorSnapshot`
  - `model/EngineModels.kt` — `GravityState`, `GForceState`, `RhythmState`, `TrailRidePhase`, `AudioMixState`, `TrailEngineOutput`
  - `model/SongStructureModels.kt` — `SongZoneType` (`CALM`/`FLOW`/`DROP`), `PlaybackStructureMode` (`LINEAR`/`DYNAMIC_REMIX`), `SongSection`, `SongStructureMap` (+ `serialize`/`deserialize` pre `structure.txt`)
  - `GravityEngine.kt`, `GForceEngine.kt`, `RhythmEngine.kt`, `TrailEngineCoordinator.kt`
  - `TrailAudioMapper.kt` — priorita fáz + exponenciálne vyhladzovanie + klopkový overlay
  - `ManualTrailSimulator.kt` — manuálny simulátor na testovanie so slúchadlami doma
  - `SongStructureAnalyzer.kt` — lokálna MIR analýza (sub-0.1 BPM parabolická interpolácia, 4/4 downbeat, novelty hranice na pauzách vokálov, `CALM`/`FLOW`/`DROP`)
  - `DynamicSectionScheduler.kt` — DJ plánovač (4-dobé prechody na hranici taktu, debounce, hysteréza, okamžitý skok na `DROP` pri dopade, podpora `allowLooping` pre Loop vs Normálny režim)
  - `TrailSoundFxSynth.kt` — čistý bezšumový sínusový `808 Sub-Bass Impact Boom` na dopade
- **`audio/`:**
  - `SyncedStemAudioEngine.kt` — 1-`AudioTrack` PCM mixér (0 ms drift), real-time DSP (LPF, HPF, bezšumový `StereoHallReverb`, Mid/Side šírka, klopkový Haas/shadow/pan, progresívny real-drum tension, 4-stopový DJ crossfade, pitch-preserving tempo cez `playbackParams`), **Loop (`∞`) vs Normálny režim** (auto-prechod na ďalšiu skladbu / čistý koniec), plynulé pretáčanie klikom/ťahaním na farebnú líniu (`seekToPositionFraction`) a `Next`/`Previous`
  - `StemPcmDecoder.kt` — 4-vláknový dekodér do 3-track LRU cache + `structure.txt`
  - `TrackLibrary.kt` — správa `"stock"` a používateľských skladieb v `filesDir/tracks/`
  - `StemSeparator.kt` — rozhranie `StemSeparator` + `DspFourBandStemSeparator` (pripravené na neskoršiu výmenu za ONNX AI separáciu)
  - `PcmToM4aEncoder.kt`, `TrackImportPipeline.kt` — rýchly paralelný import MP3 → 4× AAC `.m4a`
- **`sensors/`, `service/`, `ui/`:**
  - `sensors/AndroidSensorSource.kt` — `ACCELEROMETER`, `LINEAR_ACCELERATION` (s HPF fallbackom), `GYROSCOPE`, `PRESSURE` (~50 Hz)
  - `service/TrailSessionManager.kt` — singleton držiaci senzory, audio engine a simulátor naprieč životným cyklom Activity
  - `service/TrailPlaybackService.kt` — `mediaPlayback` Foreground Service s aktívnym `MediaSession` (Play/Pause/Next/Prev/Stop), `Notification.MediaStyle`, `PARTIAL_WAKE_LOCK` (len počas prehrávania), `AudioFocusRequest` a `ACTION_AUDIO_BECOMING_NOISY`
  - `MainActivity.kt` — tmavý edge-to-edge vstupný bod, `OpenDocument` import MP3, oprávnenia
  - `ui/SoundOfSportScreen.kt` — 3-tabové Spotify-style tmavé UI (**Knižnica** s artworkom/+ Pridať MP3/mazaním, **Prehrávač** s farebnou klikateľnou/ťahateľnou líniou zelená·oranžová·červená + Loop/Normál + Next/Prev/Play, **Ovládanie** s prepínačom Živé senzory / Manuálny simulátor a kompletnou DSP/3-enginy/senzory telemetriou)
  - `ui/SpotifyComponents.kt`, `ui/SpotifyIcons.kt`, `ui/theme/{Color,Theme,Type}.kt` — tmavá Spotify téma (`#121212` / `#1DB954`), vektorové Canvas ikony, `InteractiveSongTimeline`, plávajúci `SpotifyMiniPlayerBar` a horné menu `ModeAndSettingsSheet`

## 4. Build a testy
```powershell
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest
```
Testy (`app/src/test/java/com/example/soundofsport/`):
- `engine/TrailEnginesTest.kt`
- `engine/SongStructureTest.kt`
- `engine/TrailSoundFxSynthTest.kt`
- `audio/ReverbStabilityTest.kt`
- `audio/DspFourBandStemSeparatorTest.kt`
- `ExampleUnitTest.kt`

## 5. Plánované ďalšie kroky (Roadmap)
1. **Overiť Spotify UI, Loop/Normálny režim a Foreground Service + `MediaSession`** na reálnom mobile (zhasnutý displej vo vrecku + Bluetooth tlačidlá).
2. **CSV záznamník jazdy + offline replay:** Nahrať surové 50 Hz dáta z reálneho trailu do CSV a doma si ich prehrávať cez `TrailEngineCoordinator` na doladenie prahov pre konkrétny bicykel/odpruženie.
3. **On-Device AI separácia (BYOM v2):** Pod existujúce rozhranie `StemSeparator` pridať ONNX Runtime Mobile (`Spleeter` / `Demucs`) + `WorkManager` na pozadí.
4. **Upratanie pred prípadným vydaním:**
   - Odstrániť nepoužívanú závislosť `androidx-media3-exoplayer` z `gradle/libs.versions.toml` a `app/build.gradle.kts`.
   - Premenovať `applicationId` / package z `com.example.soundofsport` na vlastný unikátny názov.
   - Doplniť sekciu **Credits** pre CC BY 4.0 skladby.
   - Neskôr rozšíriť `RhythmEngine` (beh/kadencia) a `GForceEngine` (auto/cesta).
