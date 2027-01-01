# January 1, 2027 · Inspiration options, multi-codec, scopes & Pixel 7 Pro verification

[Current checkpoint](../CHECKPOINT.md) · [APK analysis](../inspiration/2027-01-01-apk-video-ui-analysis.md) · [PERF-01B](2027-01-01-perf01b.md)

## Status: PARTIAL DEVICE VERIFIED · Variant C cooled sustained RAW pending

Branch: `testing/1.1.1-apk-inspiration` on `0107c1e` plus uncommitted edits.
Final (Variant C) Debug APK SHA-256: `4EC3C028BC6106C3C4C2EC0019B6518767D42CF03508CC70267616F4957F9937`
Final (Variant C) QA APK SHA-256: `27EBAE49DE254DEBC7BE5B50780A81246692608076662DA33A0FFA595F04299E` (frozen at `build/device-qa/candidate-27EBAE49DE25.apk`)
Build gate: `./gradlew assembleDebug :app:assembleQa testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL in 43s` (`216 actionable tasks: 13 executed, 203 up-to-date`).
JVM tests: **226 total, 0 failures, 0 errors, 0 skipped** (includes `EncoderFormatAuditTest`, `Av1DepthTest`, `MonitoringMathTest.waveformAndParadeBinByColumnAndRowWhenRequested`, `ViewfinderStatusTest.thermalLabelReportsOnlyModerateOrHigher`, extended `SessionEngineTest`, `SettingsStoreTest`, and `CreativeControlsTest`).

## Features implemented in this pass

1. **Focus peaking color & sensitivity** (*MereFrame*) — `PeakingColor` (`CYAN`/`GREEN`/`RED`/`YELLOW`), `PeakingSensitivity` (`LOW`/`MEDIUM`/`HIGH`), `monitor.frag` + `PreviewPass` uniforms, long-press `Peak` sheet, `SettingsSheet` defaults.
2. **Additional frame guides** (*MereFrame + MotionCam*) — `GRID_DIAGONAL`, `RATIO_2_35`, `RATIO_1_85`, `RATIO_9_16`.
3. **Lock AE / AF / AWB on record** (*MotionCam*) — `lockAeOnRecord`, `lockAfOnRecord`, `lockAwbOnRecord` (default `false`), `supportsAwbLock` discovery, `previousRaw` tracking + mid-take user override release, `CAM_VERIFY` logging (`Record locks applied ...`, `awbLock=...`).
4. **Video stabilization mode (`OFF`/`OIS`/`EIS`)** (*MereFrame `en1.c`*) — discovered per lens, defaults to `OFF`, disables OIS when EIS is active, logs `requestedStab`/`ois`/`eis` in `CAM_VERIFY`.
5. **Encoder format negotiation audit & thermal status monitoring** (*MereFrame `p60.a` + `204823` finding*) — pure-Kotlin `EncoderFormatAudit`, `PowerManager.getCurrentThermalStatus()` polled ≤1 Hz during recording, `VideoStatus.thermalStatus` honest warning at status ≥2.
6. **Auto peaking while focusing & auto zebras on exposure** (*MotionCam*) — `autoPeakingOnFocus`, `autoZebrasOnExposure` (default `false`) in `Viewfinder.kt`.
7. **Display-referred HLG zebra conversion** (*NativeCamera*) — ARIB STD-B67 HLG inverse OETF → BT.2020→BT.709 → Rec.709 OETF inside `monitor.frag` when `isHlg` is true (display-only, never alters encoder).
8. **Waveform, RGB Parade & False Color scopes** (*MereFrame*) — `ScopeMode` (`HISTOGRAM`/`WAVEFORM`/`PARADE`), `showFalseColor`, reuses the existing non-blocking `160×120` PBO fence readback in `PreviewPass.kt` (`scopeCols=32`), tap-to-cycle `LiveScope`, and `False` tile in `MonitoringToolbar`.
9. **Hardware multi-codec (`HEVC` / `H.264` / `AV1`)** (*MotionCam + MereFrame*) — `VideoCodec` enum, `EncodedVideoProbe.find(size, fps, codec)` requiring `isHardwareAccelerated` for non-HEVC (so SW-only AV1 is cleanly hidden on Pixel 7 Pro), `EncodedVideoInspection.av1Depth()` ISO BMFF `av1C` parser, `Codec` pill in `VideoSourcePills` (shown only when >1 HW codec exists).
10. **“Check cameras & video speeds” read-only diagnostic** (*MereFrame*) — live per-lens capability sheet in `SettingsSheet` section `06 Hardware diagnostics` (saves nothing).
11. **Pinned HUD shortcut** (*MereFrame*) — `PinnedShortcut` (`NONE`/`GRID`/`PEAKING`/`ZEBRAS`/`FALSE_COLOR`/`LEVEL`) in `AppSettings` and `ViewfinderTools`.
12. **Sustained RAW audio backlog fix** — `P010Writer.setMaxImages(2 → 3)` and `VideoRecorder.captureAudio()` catch-up batch cap `8 → 24` when `mic.backlogged` (while retaining `async=true` PBO double-buffering).

## Pixel 7 Pro `CAM_VERIFY` evidence (isolated `dev.iris.one.qa`, beta untouched)

Signed beta `dev.iris.one` (`versionName=1.1.1-beta.1`, `versionCode=3`, `lastUpdateTime=2026-12-30 22:18:38`) remained unchanged across every run. All generated QA clips were verified by owner `dev.iris.one.qa`, deleted, and `dev.iris.one.qa` uninstalled.

### Feature verification (`verify-new-213658`, QA `065379411789`)
- Scope mode switched to `WAVEFORM` (`Luma waveform scope · tap to switch scope`); `Histogram size=Dimensions(width=160, height=120) ... scopeCols=32`.
- `False` color and `Peak` toggled cleanly; `GPU preview` logged `scopeMode=WAVEFORM, showFalseColor=false, peakingColor=CYAN, peakingSensitivity=MEDIUM`.
- `Codec` pill exposed `HEVC` and `H.264` only (correctly hid SW-only `c2.android.av1.encoder`).
- Camera diagnostic reported all 7 lenses accurately (e.g., `BACK ID 2: 3840×2160 60p · HEVC/H.264 · RAW 4080×3072 · OFF/OIS/EIS · AE/AF/AWB`; `BACK ID 3: OFF/EIS`; `FRONT ID 7: OFF/EIS · AE/AWB`).
- `Encoder negotiation latency(requested=2 actual=omitted), bitrate-mode(requested=2 actual=1)`.
- `Thermal status=1` logged cleanly; `requestedStab=OFF ois=0 eis=0 awbLock=false`.
- Short `RAW_ISP` S-Log3 take passed inspection (`383 frames, 29.989 fps, 0 dropped, maxVideoDeltaUs=36355`).
- Cleaned MediaStore IDs `26961`, `26962`.

### Hardware H.264 4K30 verification (`verify-h264-215439`, QA `27EBAE49DE25`)
- `Video configure codec=c2.exynos.h264.encoder mime=video/avc profile=8 3840x2160 30fps REC_709`.
- `Encoder negotiation latency(requested=2 actual=omitted), bitrate-mode(requested=2 actual=1)`.
- `Inspection passed`: **259 frames, 29.994 fps, 0 dropped, 8-bit, 49.09 Mbps, `ptsMonotonic=true`, `maxVideoDeltaUs=33723`, `audioEndDeltaUs=52295`**.
- Cleaned MediaStore ID `26965`.

### Sustained RAW 4K30 & audio backlog A/B (120 s each, continuous logcat)

| Run | Config | Thermal start → end | MP4 fps / dropped / rejects | `meanIssueMs` / `meanSinkMs` / `meanEncodeMs` | `maxGapMs` | `max backlogBlocks` / `max lagUs` |
| --- | --- | --- | --- | --- | --- | --- |
| `raw-ab-baseline-214134` (`065379411789`) | `async=true` PBO + worker, `maxImages=2`, 8-batch audio | 0 / `32.0°C` → 2 / `34.7°C` | `29.36` / `80` / `57` | `0.71` / `6.74` / `5.34` ms | `449.49` ms | **`16`** / **`534,953` µs** |
| `raw-ab-variant-b-214925` (`9F10C98F3022`) | `async=false` direct readPixels, `maxImages=3`, 24-batch audio | 1 / `34.5°C` → 2 / `35.5°C` | `23.52` / `806` / `806` | **`27.88`** / **`4.81`** / **`32.76`** ms | `133.39` ms | **`1`** / **`198,001` µs** |

Cleaned MediaStore IDs `26963`, `26964`.

**Key A/B conclusions:**
1. **`async=false` is NOT viable for RAW 4K30** — synchronous `glReadPixels` stalled the GL thread for `27.88 ms/frame` (39× slower than PBO `0.71 ms`), collapsing throughput to `23.52 fps`. Variant C therefore restores `async=true` PBO double-buffering.
2. **`maxImages=3` + 24-batch audio catch-up eliminated audio starvation** — peak `backlogBlocks` dropped from `16` (`535 ms` lag; `96` blocks / `3.04 s` in earlier 193 s `204823`) down to **`1`** (`198 ms` startup lag) even while running warmer at Thermal Status `2` (`35.5°C`).

## Remaining open verification (deferred while device cooled from `36.1°C`)

- Run a cooled-start 120–180 s sustained `RAW_ISP` 4K30 take on final Variant C (`candidate-27EBAE49DE25.apk`) to confirm both `~29+ fps` (with `async=true` PBO) **and** `backlogBlocks ≤ 2` (with `maxImages=3` + 24-batch audio catch-up).
- Device `CAM_VERIFY` toggle check for live `OIS`/`EIS` (`ois=1/eis=0` vs `ois=0/eis=1`), `lockAeOnRecord`/`lockAfOnRecord`/`lockAwbOnRecord` (`awbLock=true`), and `HLG_10BIT` display-referred zebra.
