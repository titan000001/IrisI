<p align="center">
  <img src="docs/screenshots/launcher_icon.png" alt="IrisI App Icon" width="112" />
</p>

<h1 align="center">IrisI</h1>

<p align="center">
  <strong>Deliberate Manual Cinema &amp; RAW Camera for Android</strong>
</p>

<p align="center">
  <a href="app/build.gradle.kts"><img alt="Platform" src="https://img.shields.io/badge/Android-9%2B%20(API%2028--37)-0E1013?style=flat-square&logo=android&logoColor=3EB8C8" /></a>
  <a href="app/build.gradle.kts"><img alt="Release" src="https://img.shields.io/badge/Release-1.1.2%20(5)-3EB8C8?style=flat-square" /></a>
  <a href="AGENTS.md"><img alt="Architecture" src="https://img.shields.io/badge/Architecture-3--Layer%20Camera2%20%2B%20GLES%203.0-D9A441?style=flat-square" /></a>
  <a href="#verification--telemetry"><img alt="JVM Tests" src="https://img.shields.io/badge/JVM%20Tests-230%20Passing-4AD098?style=flat-square" /></a>
</p>

<p align="center">
  <em>Zero vendor HDR+ tricks. Zero fake toggles. Every setting backed by real hardware telemetry.</em>
</p>

---

## Philosophy

**IrisI** is built for photographers and filmmakers who want direct, predictable control over capture, image development, framing, monitoring, and sound — without sacrificing a calm, responsive viewfinder.

- **Minimal Processing by Default:** No vendor `CameraExtensions` or stock HDR+ processing unless explicitly requested.
- **Honest Pipelines:** Sensor RAW stills (`.dng`), developed RAW ISP video (`10-bit Log`), Clean GPU video (`10-bit HLG` / `Rec.709`), Open Gate sensor capture, and monitoring vs. baked LUTs are strictly separated and clearly labeled.
- **Zero Hardcoding:** Cameras, physical sub-cameras, optical focal ratios, frame rates, dynamic range profiles, encoders, stabilization modes, and microphones are discovered dynamically at runtime across both standalone and logical multi-camera OEM layouts.
- **No Telemetry, No Merge:** Features are validated against real `TotalCaptureResult`, `MediaFormat`, and `DngCreator` metadata logged via `TAG = "CAM_VERIFY"`.

Read [PROJECT_PHILOSOPHY.md](PROJECT_PHILOSOPHY.md) and [AGENTS.md](AGENTS.md) for the full design contract.

---

## Design Language — The Human Iris

IrisI draws directly from the geometry and tones of the human eye: a true OLED obsidian pupil base (`#000000`), layered dark graphite capsules, a luminous cerulean-teal stroma accent for active controls, and a warm golden-hazel collarette ring for RAW, Log, Open Gate, and manual emphasis.

| Token | Hex | Role |
| --- | --- | --- |
| `BgCanvas` | `#000000` | True OLED black viewfinder pupil base |
| `Surface1` / `Surface2` / `Surface3` | `#0E1013` / `#171B20` / `#222830` | Layered frosted sheets, docks, and capsule tracks |
| `TextPrimary` | `#F4F6F8` | High-contrast sclera text and icons |
| `AccentPrimary` | `#3EB8C8` | Cerulean-teal iris stroma — active and HDR states |
| `AccentManual` | `#D9A441` | Golden-hazel collarette — `RAW`, `Log`, `Open Gate`, favorite LUTs, manual focus |
| `AccentRecord` | `#FF453A` | Cinema red — active recording ring and timer |

Every interactive target maintains `≥ 48 dp` usable touch space with full TalkBack semantics, a concentric iris-ring shutter button, circular `48 dp` monitoring discs, spring-sliding mode capsule transitions, capsule switches, stacked manual control icons, and **automatically muted haptics during active video recording** so actuator clicks never leak into the audio track.

---

## Key Capabilities

### Pro Video & Audio
- **Dual 10-bit Video Pipelines:**
  - **Standard (`CLEAN_GPU`)** — Advertised camera stream passed through IrisI's OpenGL ES 3.0 pipeline (`Rec.709`, `HDR HLG 10-bit`, `Flat Log S-Log3 10-bit`).
  - **RAW Sensor (`RAW_ISP`)** — Develops sensor RAW frames directly on the GPU into 10-bit Log HEVC with `P010` double-buffered async PBO readback.
- **Multi-Codec Hardware Discovery:** Exposes only hardware-accelerated encoders per device (`HEVC`, `H.264`, and hardware `AV1` where supported; software-only encoders are automatically excluded).
- **Intuitive Aspect Ratio, Multi-Resolution Open Gate & Resolution Picker:** Live dashed sensor-to-frame diagram (`AspectFramePreview`), visual aspect ratio tabs (`Open Gate`, `16:9`, `Other`), real-time crop percentage, plain-English explanations, and **all** full-sensor-aspect Open Gate sizes (`1920p`, `1536p`, `1440p`, `1200p`, `1080p`, `1008p`, `960p`, etc., per camera).
- **Video Stabilization Right in Video Controls:** Quick `Stab · Off / OIS / EIS` pill inside the video pipeline bar (with OIS automatically disabled when EIS is active) plus live session reapply.
- **Smooth Bitrate Slider:** Continuous 1 Mbps-snapped slider with live Mbps readout, real-time decimal storage estimate (`Video only · about X / min`), quick-preset chips, synced custom Mbps input, and clean `< 1 Mbps` lower-bound formatting.
- **Pro Audio Engine:** Dedicated `THREAD_PRIORITY_AUDIO` `AudioRecord` reader thread (`Iris-PCM`), `PcmBuffer` (`256`-block / ~5.5 s runway), interleaved AAC output draining with `yield()` catch-up, live stereo L/R dBFS meters, mic source selection (`Camcorder`, `Standard mic`, `Raw mic`), input device routing, sample rate (`48 kHz` / `44.1 kHz`), and AAC bitrate (`128–320 kbps`).
- **Encoder Integrity & Diagnostics:** Pure-Kotlin monotonic PTS gate (`TrackTiming`), requested-vs-actual `MediaFormat` negotiation audit (`EncoderFormatAudit`), per-take `Encoder summary`, and live thermal status warnings (`THERMAL MOD` / `THERMAL HIGH` / `THERMAL CRIT`).

### Smooth Multi-Lens Optics & Live Manual Controls
- **Single-Session Continuous Zoom:** On compatible logical multi-camera `CLEAN_GPU` routes (API 30+), IrisI drives hardware `CONTROL_ZOOM_RATIO` continuously inside one open session with exponential `followZoom()` pacing — zero camera close/reopen across `0.6× ↔ 1× ↔ 4.8×` and digital range beyond. On `RAW_ISP` or standalone sensors, FOV-preserving `SwitchLens` handoff keeps your framing matched across lenses.
- **Live Manual Controls While Recording:** `ISO`, `SS` (shutter speed), `MF` (manual focus), `WB` (white balance), `EV`, and `LOCK` (`AE`/`AF`/`AWB`) remain interactive across `IDLE → RECORDING` with stacked icons and instant dial access.
- **Optional Record Automation:** `Lock AE/AF/AWB on record` (with mid-take user override release), `Auto peaking while focusing`, and `Auto zebras on exposure`.

### Real-Time GPU Monitoring, Favorite LUTs & Creative Modes
- **Scopes & Assists (Display-Only, Never Baked):** Tap-to-cycle `Histogram`, `Luma Waveform`, and `RGB Parade` (`32×16` GPU-binned), `False Color` (6-zone IRE map), display-referred `HLG → Rec.709` zebra stripes, customizable focus peaking (color + sensitivity), electronic leveler, and frame guides (`3×3`, `Diagonal`, `2.35:1`, `1.85:1`, `9:16`).
- **3D `.cube` LUTs with Favorites:** Separate *Preview Only* monitoring vs. explicit *Bake In* export (profile-guarded so masters are never accidentally altered). Star any bundled or imported LUT to pin it to the front of the carousel persistently.
- **Stills & Creative Modes:** `DNG` RAW stills & RAW burst, `Clean JPEG`, `Timelapse`, `Light Painting` accumulation, and reusable `Presets`.
- **Smooth Mode Transitions:** Spring-sliding mode capsule indicator, animated concentric shutter morph, animated tools/meter/zoom reveals, and a subtle dissolve veil during Camera2 mode handoffs.
- **Hardware Diagnostics & Shortcuts:** Built-in read-only **Check cameras & video speeds** screen (opens no saved files) and configurable pinned HUD shortcut.

---

## Architecture

IrisI enforces a strict 3-layer separation verified at build time by `:ui-viewfinder:verifyViewfinderBoundary`:

```mermaid
flowchart LR
    UI["ui-viewfinder<br/>Jetpack Compose OLED<br/>Tokens, Dials, Scopes, Sheets"]
    CORE["camera-core<br/>Camera2, VideoRecorder, Audio<br/>EncoderAudit, SettingsStore"]
    RENDER["render-core<br/>OpenGL ES 3.0, monitor.frag<br/>P010Output, 3D LUTs, Scopes"]
    STAB["stab-core<br/>Motion and Stabilization"]
    APP["app<br/>Entry Point, Permissions, Signing"]

    APP --> UI
    APP --> CORE
    APP --> RENDER
    APP --> STAB
    UI -- "CameraIntent" --> CORE
    CORE -- "StateFlow CameraState" --> UI
    CORE <--> RENDER
```

| Module | Responsibility |
| --- | --- |
| `camera-core` | `CameraManager`, `CameraDevice`, `CameraCaptureSession`, `CaptureRequest`, multi-codec `MediaCodec`/`MediaMuxer`, `ProAudioEngine`, `TrackTiming`, `EncoderFormatAudit`, `SettingsStore`, immutable `StateFlow<CameraState>`. |
| `render-core` | OpenGL ES 3.0 `SurfaceTexture` pipeline, `monitor.frag` (peaking, false color, HLG display-referred zebras), `MonitoringMath` (`Histogram`/`Waveform`/`Parade`), 3D `.cube` LUTs, `P010Output` async PBO pipeline, Light Painting accumulation. |
| `ui-viewfinder` | Jetpack Compose (`#000000`), circular Iris token system (`IrisTokens.kt`), continuous multi-lens zoom (`VideoZoom.kt`), visual aspect/Open Gate selector (`VideoControls.kt`), favorite LUTs (`LutSheet.kt`), capability-filtered HUD, TalkBack semantics. |
| `stab-core` | Motion, calibration, and stabilization support contracts. |
| `app` | Android application wiring, runtime permissions, lifecycle, and env-driven release signing. |

---

## Verification & Telemetry

Host build gate and real Pixel 7 Pro `CAM_VERIFY` results (detailed logs and caveats live in [docs/checkpoints/2027-01-01-iris-circular-handoff.md](docs/checkpoints/2027-01-01-iris-circular-handoff.md)):

| Suite / Check | Result |
| --- | --- |
| Host Build & Boundary Gate | `./gradlew assembleDebug :app:assembleQa testDebugUnitTest` → **`BUILD SUCCESSFUL`** (includes `:ui-viewfinder:verifyViewfinderBoundary`) |
| JVM Unit Tests | **`230 total, 0 failures, 0 errors, 0 skipped`** across **44 suites** |
| Pixel 7 Pro · 4K30 `CLEAN_GPU` HEVC (31.11 s) | **`Inspection passed`** — `922` frames, `29.63 fps`, `10-bit`, `50.88 Mbps`, `ptsMonotonic=true`, `audioEndDeltaUs=54 ms`, steady `backlogBlocks=0` |
| Pixel 7 Pro · 4K30 `H.264` HW (`c2.exynos.h264.encoder`) | **`Inspection passed`** — `259` frames, `29.99 fps`, `0` dropped, `8-bit`, `49.09 Mbps`, `audioEndDeltaUs=52 ms` |
| Pixel 7 Pro · 120 s `RAW Sensor` 4K30 (`S-Log3`, `Thermal 0→1`, `25.7→29.8°C`) | **`Inspection passed`** — `3727` frames, **`29.99 fps`**, **`2` dropped**, `0` pairingDrops, `maxGapMs=43.35 ms`, `0` gaps >100 ms, **`max_backlogBlocks=4`**, **`Audio tail deltaUs=475 µs`**, **`audioEndDeltaUs=+44 ms`**, `50.08 Mbps` |
| Pixel 7 Pro · Stabilization (`OFF` / `OIS` / `EIS`) | **`CAM_VERIFY` confirmed** — `requestedStab=OFF ois=0 eis=0`, `OIS ois=1 eis=0`, `EIS ois=0 eis=1` |
| Pixel 7 Pro · Smooth Zoom (`CONTROL_ZOOM_RATIO`) | **`0` zoom-time camera reopens** — single-session ramp across `phys=3` (`1.95 mm`), `phys=2` (`6.81 mm`), `phys=5` (2× crop), and `phys=4` (`19.0 mm`), `0.71× → 1.00× → 4.80× → 6.12× → 1.00×`, zero lens-mismatch banners |
| Pixel 7 Pro · Optical Discovery, Open Gate & Scopes | Discovered all 7 lenses (`0.6×`, `1×`, `4.8×`, `Front`), multi-res Open Gate (`1920p`–`960p`+), HW `HEVC` + `H.264` (hid SW-only `AV1`), `Waveform` (`scopeCols=32`), Favorite LUT sorting, and live `THERMAL MOD`/`HIGH` warnings |

> **Honest qualification note:** The 120 s `RAW Sensor` 4K30 retest above ran cool (`25.7°C → 29.8°C`, max `Thermal Status 1`). Under an earlier warm-start run that reached `Thermal Status 4`, Exynos throttled `P010` sink/upload times (`meanSinkMs=14.33 ms`) and caused heavy frame drops and audio backlog. Warm-weather endurance remains tracked in [docs/CHECKPOINT.md](docs/CHECKPOINT.md).

---

## Building & Release Signing

### Debug & Isolated Side-by-Side QA Build

```bash
./gradlew assembleDebug testDebugUnitTest --console=plain
./gradlew :app:assembleQa --console=plain   # installs as dev.iris.one.qa alongside dev.iris.one
```

### Signed Release Build (Env-Driven, Zero Hardcoded Secrets)

Signing credentials are read strictly from environment variables in [app/build.gradle.kts](app/build.gradle.kts) (v1/v2/v3 signing enabled). Keystores and passwords are never stored in the repository.

```powershell
$env:IRIS_KEYSTORE_PATH     = "C:\path\to\irisi-release.jks"
$env:IRIS_KEYSTORE_PASSWORD = "<store-password>"
$env:IRIS_KEY_ALIAS         = "<key-alias>"
$env:IRIS_KEY_PASSWORD      = "<key-password>"

.\gradlew :app:assembleRelease
```

---

## Documentation Index

- [AGENTS.md](AGENTS.md) — Engineering rules, 3-layer boundaries, and build/telemetry gates
- [PROJECT_PHILOSOPHY.md](PROJECT_PHILOSOPHY.md) — Product intent, image integrity, recording UX, and visual principles
- [GOAL.md](GOAL.md) — Master roadmap
- [docs/CHECKPOINT.md](docs/CHECKPOINT.md) — Current implementation status & open qualification items
- [docs/checkpoints/2027-01-01-iris-circular-handoff.md](docs/checkpoints/2027-01-01-iris-circular-handoff.md) — Detailed Circular Iris handoff & Pixel 7 Pro evidence
- [docs/FULL_TEST_SUITE.md](docs/FULL_TEST_SUITE.md) — Repeatable device qualification test cases
- [docs/inspiration/2027-01-01-apk-video-ui-analysis.md](docs/inspiration/2027-01-01-apk-video-ui-analysis.md) — Comparative video pipeline & UI analysis
