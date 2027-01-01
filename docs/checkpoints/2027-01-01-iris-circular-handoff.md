# January 1, 2027 · Circular Iris redesign, UX fixes & full handoff checkpoint

[Current checkpoint](../CHECKPOINT.md) · [MereFrame-inspired UI redesign](2027-01-01-ui-redesign.md) · [Inspiration options, multi-codec, scopes & Pixel verification](2027-01-01-inspiration-options.md) · [APK analysis](../inspiration/2027-01-01-apk-video-ui-analysis.md)

## Status and ownership

- **Status:** **BUILD + UNIT TESTS PASSED · QA APK FROZEN & INSTALLED SIDE-BY-SIDE (`dev.iris.one.qa`) · HUMAN DEVICE CHECK PENDING**
- **Branch / base commit:** `testing/1.1.1-apk-inspiration` @ `0107c1e89a7264749a60b843e7015cb13c50c6cd` (`Prepare isolated 1.1.1 QA candidate with encoder and UI polish`) plus uncommitted working tree (**37 modified tracked files, 5 untracked files** prior to this checkpoint; **no commit or push performed**).
- **Git ownership note:** `.git` and older workspace files are owned by `Titan\CodexSandboxOffline`. Run read-only git commands with `-c "safe.directory=C:/Users/tawhi/Projects/Android & Camera/Iris1"`. Do not alter global git config without asking.
- **Install safety boundary:** Signed beta `dev.iris.one` (`versionCode=3`, `versionName=1.1.1-beta.1`, `lastUpdateTime=2026-12-30 22:18:38`, `firstInstallTime=2026-12-28 12:52:27`) is **untouched** on the Pixel 7 Pro (`adb-2B081FDH300H1F-sZkTye._adb-tls-connect._tcp`). All new work is installed side-by-side as isolated `dev.iris.one.qa` and left installed for user testing.
- **Prior checkpoints superseded for latest build:** [2027-01-01-ui-redesign.md](2027-01-01-ui-redesign.md) and [2027-01-01-inspiration-options.md](2027-01-01-inspiration-options.md) remain intact for historical Pixel telemetry and screenshots, but this document covers the complete working tree and latest APK hashes.

## Candidate builds and verification gates

| Artifact | Result / SHA-256 |
| --- | --- |
| Debug build + JVM unit tests | `./gradlew assembleDebug testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL in 28s` (`180 actionable tasks: 4 executed, 176 up-to-date`), includes `:ui-viewfinder:verifyViewfinderBoundary` |
| JVM unit tests | **228 total, 0 failures, 0 errors, 0 skipped** across **44 test suites** (verified from `*/build/test-results/testDebugUnitTest/TEST-*.xml`) |
| Debug APK (`app/build/outputs/apk/debug/app-debug.apk`) | `485BF91690906C212C31D29BC6BC776B654492164304BC0CAE06DBE371B4BE0B` |
| QA build | `./gradlew :app:assembleQa --console=plain` → `BUILD SUCCESSFUL in 26s` (`113 actionable tasks: 4 executed, 109 up-to-date`), includes `:ui-viewfinder:verifyViewfinderBoundary` |
| QA APK (`app/build/outputs/apk/qa/app-qa.apk`, 60,492,117 bytes) | `BCE6EB35A859F7AD271E540E9DA2D31C7242309899348A47579ADAA62A83D21A` |
| Frozen QA copy | `build/device-qa/candidate-BCE6EB35A859.apk` (exact copy of `app-qa.apk`) |
| Pixel 7 Pro thermal state before install | `Thermal Status: 0`, battery `25.4°C` (`quiet_therm=26.7°C`) |

## Complete summary of uncommitted changes (`37` tracked + `5` untracked)

### 1. `camera-core` (13 modified, 3 new)
- **`CameraState.kt`:** Added `PeakingColor` (`CYAN`/`GREEN`/`RED`/`YELLOW`), `PeakingSensitivity` (`LOW`/`MEDIUM`/`HIGH`), `VideoStabilizationMode` (`OFF`/`OIS`/`EIS`), `ScopeMode` (`HISTOGRAM`/`WAVEFORM`/`PARADE`), `VideoCodec` (`HEVC`/`H264`/`AV1`), `PinnedShortcut` (`NONE`/`GRID`/`PEAKING`/`ZEBRAS`/`FALSE_COLOR`/`LEVEL`), expanded `FrameGuide` (`GRID_DIAGONAL`, `RATIO_2_35`, `RATIO_1_85`, `RATIO_9_16`), extended `HistogramData` (waveform/parade grids), `MonitoringSettings` (`peakingColor`, `peakingSensitivity`, `scopeMode`, `showFalseColor`), `VideoStatus.thermalStatus`, `VideoOption.codec`, and intents `SetPeakingColor`, `SetPeakingSensitivity`, `SetScopeMode`, `SetFalseColor`, `SetCodec`.
- **`LensCapabilityMap.kt`, `CameraDiscovery.kt`:** Added `supportsAwbLock` and per-lens `discoverStabilizationModes()` (`stabilizationModes`).
- **`SettingsStore.kt`:** Backward-compatible nullable enum fields with `effective*` getters (`peakingColor`, `peakingSensitivity`, `videoStabilization`, `scopeMode`, `pinnedShortcut`) and booleans (`autoPeakingOnFocus`, `autoZebrasOnExposure`, `lockAeOnRecord`, `lockAfOnRecord`, `lockAwbOnRecord`), safe for legacy `settings.json`.
- **`EncoderFormatAudit.kt` (new) + `EncoderFormatAuditTest.kt` (new):** Pure-Kotlin requested-vs-actual `MediaFormat` audit logger (`priority`, `latency`, `bitrate-mode`, `bitrate`, `color-standard`, `color-transfer`, `color-range`).
- **`EncodedVideoProbe.kt`:** Multi-codec probe `find(size, fps, codec = VideoCodec.HEVC)`; requires `isHardwareAccelerated` (API 29+) for non-HEVC so software-only `c2.android.av1.encoder` is cleanly hidden while hardware `c2.exynos.h264.encoder` is exposed.
- **`EncodedVideoInspection.kt` + `Av1DepthTest.kt` (new):** Added `av1Depth()` ISO BMFF `av1C` parser (8/10/12-bit, rejects malformed boxes); uses `VideoCodec.AV1.mime`.
- **`VideoDiscovery.kt`, `VideoSelection.kt`:** Discovers `VideoCodec.entries`, caches by `Triple(size, fps, codec)`, switches/preserves codec via `CameraIntent.SetCodec`.
- **`SessionEngine.kt`, `CameraSessionController.kt`, `PresetResolver.kt`:** Wired new monitoring settings, `CaptureBridge` lock/stabilization flags, and `showFalseColor && state.gpuAvailable` preset guard.
- **`VideoRecorder.kt`:** Logs `Encoder negotiation`, polls `PowerManager.currentThermalStatus()` ≤1 Hz (API 29+) into `VideoStatus.thermalStatus`, applies `VideoStabilizationMode` (explicitly disables OIS when EIS is active; logs `requestedStab`/`ois`/`eis`), applies `lockAe/Af/AwbOnRecord` on start transition with `previousRaw` tracking and mid-take user override release (`awbLock`), and raises `captureAudio()` batch cap from `8` → `24` when `mic.backlogged`.
- **`P010Writer.kt`:** Raised `ImageWriter.setMaxImages(2 → 3)` to prevent back-pressure starving audio during sustained RAW 4K30.
- **Tests:** Updated `SessionEngineTest.kt` and `SettingsStoreTest.kt`.

### 2. `render-core` (3 modified, 1 test modified)
- **`monitor.frag`:** Display-only shader additions (never modifies encoder output): `peakColor`, `peakThreshold`, `falseColor` (6-zone IRE map), and `isHlg` (ARIB STD-B67 HLG inverse OETF → BT.2020→BT.709 → Rec.709 OETF before zebra evaluation).
- **`MonitoringMath.kt` + `MonitoringMathTest.kt`:** Optional `32×16` Waveform and RGB Parade binning reusing the existing histogram loop when `includeScopes = true`.
- **`PreviewPass.kt`:** Passes `peakColor`, `peakThreshold`, `falseColor`, `isHlg`, and `includeScopes`; logs `scopeCols=...`.
- **`P010Output.kt`:** **Clean relative to `0107c1e`.** `async=true` PBO double-buffering was restored after A/B proved `async=false` stalls GL by `27.88 ms/frame`.

### 3. `ui-viewfinder` (15 modified, 2 test files modified)
- **Circular Iris design language & ocean-hazel palette (`IrisTokens.kt`, `ControlSurface.kt`, `IrisComponents.kt`, `StatusBar.kt`, `MonitoringOverlays.kt`, `SettingsSheet.kt`):**
  - OLED `#000000` pupil base, obsidian-graphite surfaces (`#0E1013` / `#171B20` / `#222830`), translucent white hairlines (`#1EFFFFFF` / `#38FFFFFF`), sclera text `#F4F6F8` / `#9EA6B0` / `#535A63`.
  - Cerulean-teal iris stroma `AccentPrimary = #3EB8C8` (`#0F272B`), warm golden-hazel collarette `AccentManual = #D9A441` (`#2A2110`), cinema red `AccentRecord = #FF453A` (`#331513`).
  - Aperture radii: `RadiusPill = 999.dp`, `RadiusControl = 22.dp`, `RadiusSheet = 30.dp`.
  - Concentric iris-ring `CaptureButton` in `Viewfinder.kt` (`80.dp` outer `1.5.dp` ring, `5.dp` gap, `0.75.dp` inner ring, `54.dp` circular pupil / `24.dp` `7.dp`-rounded stop square).
  - Borderless circular `48.dp` `ToolTile` discs with micro-labels below; capsule `BenchSwitch`, filled `Surface3` capsule `IrisSegmentedTrack`, full-capsule `IrisActionButton` / `IrisRadioRow` with concentric iris-ring dot, subtle `0.5.dp` resting `StatusBar`, `24.dp` Settings cards, `28.dp` frosted floating drawer, `36×4.dp` handle, circular `Surface2` close button.
- **Plain-language Video & Audio selectors (`VideoControls.kt`, `LutSheet.kt`, `PreferredInput.kt`, `CreativeControls.kt`, `SettingsSheet.kt`, `ViewfinderTools.kt`):**
  - Replaced jargon with plain labels + explanations: `Standard (Rec.709)`, `HDR (HLG 10-bit)`, `Flat Log (S-Log3 10-bit)`, `30 fps`, `Full ·` (open gate), `Standard 10-bit` / `RAW Sensor`, `HEVC` / `H.264` / `AV1`, `Audio · 48kHz`, `Microphone mode`, `Which mic` (`Automatic (recommended)`), `Sample rate`, `Audio quality`.
- **Smooth bitrate slider (`CreativeControls.kt`):**
  - Added `sliderToBitrate(mbps, range)` snapped to 1 Mbps steps, live Mbps + `Video only · about X / min` estimate, tactile ticks, min/max bounds, compact quick-preset chips, and synced `Custom Mbps` text input + `APPLY`.
- **Manual control icons & top-bar mode branding (`IrisIcons.kt`, `ManualStrip.kt`, `ViewfinderTools.kt`, `LutSheet.kt`, `IrisComponents.kt`):**
  - Added `IsoBadge`, `RawSensor` (Bayer chip), and `LutGrade` (triad color rings) vector icons.
  - Stacked icon + label in `IrisSegmentItem` for `ISO`, `SS`, `MF`, `WB`, `EV` tabs (`minWidthDp = 48`), renamed `LCK` → `LOCK`.
  - Top-bar identity: `TOOLS` histogram icon; color-coded format pill (`AccentManual` for `Log`, `AccentPrimary` for `HDR`); `RAW` golden-hazel pill (`RawSensor` + `10b` badge) vs calm `10-bit`/`8-bit` (`Aperture` icon); `LUT` with `LutGrade` icon and active highlight; pinned HUD shortcut pill; `Codec` picker in `VideoSourcePills` (only when >1 HW codec exists).
- **Wider-lens zoom-out handoff (`VideoZoom.kt`, `Viewfinder.kt`):**
  - Added `CameraState.widerLensPill()` (zero hardcoded IDs; respects `lensSelectionLocked` and `switchingTo`).
  - At `1.00×`, `VideoZoomControls` shows a one-tap wider-lens pill (e.g. `0.6×`). Deliberate pinch-out (`target <= 1.001f && accumulated < 0.85f`) calls `CameraIntent.SwitchLens(nextWider)` (brief HAL sensor handoff, not a zero-seam HAL ramp).
- **Manual controls live during recording & silent recording haptics (`Viewfinder.kt`):**
  - `active` panel state keys on `state.busy && !recordingVideo` so `ManualStrip` and `FinderPanel.Manual` remain interactive across `IDLE → RECORDING` (the older signed Dec 30 `dev.iris.one` beta predates this fix).
  - `DialFeedback provides state.preferences.haptics && state.video.phase != RecordingPhase.RECORDING` mutes actuator clicks while recording so vibrations do not leak into the microphone track.
- **Scopes, diagnostics & auto aids (`MonitoringOverlays.kt`, `SettingsSheet.kt`, `Viewfinder.kt`):**
  - Added `False` tile, long-press `Histo/Wave/Parade` scope picker, long-press `Peak` color/sensitivity picker, tap-to-cycle `LiveScope`, `GRID_DIAGONAL` + `RATIO_2_35`/`1_85`/`9_16` guides, `DisposableEffect` for `autoPeakingOnFocus` / `autoZebrasOnExposure`, thermal warning banner at status ≥2, and read-only **"Check cameras & video speeds"** diagnostic under `06 Hardware diagnostics`.
- **Tests:** Updated `CreativeControlsTest.kt` (`sliderToBitrateSnapsAndClampsToEncoderRange`, new `FrameGuide` tests) and `ViewfinderStatusTest.kt` (`Log…`/`Log!`/`Log`, `thermalLabelReportsOnlyModerateOrHigher`, `widerLensPillFindsNextWiderUnlockedLens`).

## Prior Pixel 7 Pro `CAM_VERIFY` evidence (from earlier builds in this branch)

> These runs tested earlier APKs before the latest circular Iris + bitrate slider + icons/zoom/haptics pass. Re-check UI & new behaviors on `candidate-BCE6EB35A859.apk` (`dev.iris.one.qa`).

| Run / APK | Result | Status |
| --- | --- | --- |
| `verify-new-213658` (`065379411789`) | Waveform (`scopeCols=32`), False color, Peak, Codec hid SW AV1 (showed `HEVC` + `H.264`), 7-lens diagnostic accurate, `Encoder negotiation latency(requested=2 actual=omitted), bitrate-mode(requested=2 actual=1)`, `Thermal status=1`, short `RAW_ISP` S-Log3 passed (`383 frames, 29.989 fps, 0 dropped`). MediaStore `26961`, `26962` deleted. | PASS (prior build) |
| `verify-h264-215439` (`27EBAE49DE25`) | `c2.exynos.h264.encoder` 4K30 `REC_709` passed (`259 frames, 29.994 fps, 0 dropped, 8-bit, 49.09 Mbps, ptsMonotonic=true, maxVideoDeltaUs=33723, audioEndDeltaUs=52295`). MediaStore `26965` deleted. | PASS (prior build) |
| `raw-ab-baseline-214134` (`065379411789`, 120 s) | `async=true` PBO, `maxImages=2`, 8-batch audio: `29.36 fps`, `80` dropped, `57` rejects, `meanIssueMs=0.71 ms`, `maxGapMs=449.49 ms`, `max backlogBlocks=16` / `max lagUs=534,953 µs` (thermal `0/32.0°C → 2/34.7°C`). ID `26963` deleted. | PASS (A/B baseline) |
| `raw-ab-variant-b-214925` (`9F10C98F3022`, 120 s) | `async=false` direct readPixels, `maxImages=3`, 24-batch audio: `23.52 fps`, `806` dropped/rejects, **`meanIssueMs=27.88 ms`** (39× GL stall → **reverted** `async=false`), **`max backlogBlocks=1` / `max lagUs=198,001 µs`** (thermal `1/34.5°C → 2/35.5°C`). ID `26964` deleted. | PARTIAL (audio fixed; GL stall reverted) |
| `ui-redesign` + `plain-labels` screenshots | Visual checks of MereFrame graphite redesign and plain-language labels (`build/device-qa/ui-redesign/*.png`, `build/device-qa/plain-labels/*.png`), prior to circular Iris pass. | PASS (prior visual pass) |

## Quick Pixel 7 Pro QA run on `candidate-BCE6EB35A859.apk` (Jan 1, 22:52–22:57)

Isolated `dev.iris.one.qa` remained installed; signed beta `dev.iris.one` (`versionCode=3`, `versionName=1.1.1-beta.1`, `lastUpdateTime=2026-12-30 22:18:38`) unchanged. MediaStore test clip `26967` (`IRIS_1798822564401_ef8abe61-0958-437d-a74e-6331e20cd6da.mp4`, owner `dev.iris.one.qa`) deleted. Screenshots saved in `build/device-qa/quick-circular/` (`01_video_idle.png`, `02_after_wider_tap.png`, `03_tools_drawer.png`, `04_format_sheet.png`, `05_source_audio_sheet.png`, `07_rec_manual_iso.png`, `07b_rec_manual_ss.png`); accidental overlay/shade captures were deleted.

| Check | Observed result | Status |
| --- | --- | --- |
| Circular Iris UI, palette & top-bar branding | Clean capsule docks, cerulean-teal accents, concentric red iris-ring shutter button, circular `48 dp` tool discs (`Histo`/`Zebra`/`False`/`Peak`/`Level`/`Guide`), stacked icons on `ISO`/`SS`/`MF`/`WB`/`EV`/`LOCK`, `TOOLS`, `Standard · 50 Mbps`, `10-bit` (aperture icon), `LUT` (triad rings). | **PASS** |
| Plain-language Video & Audio selectors | Format pill opens `3840×2160` / `30 fps` / `50 Mbps` / `Standard`. Pipeline pill opens `Standard 10-bit` / `HEVC` / `Audio · 48kHz`. | **PASS** |
| Below-`1×` zoom-out handoff | `[0.6× \| ⊕ 1.00×]` visible at `1×`; tapping `Switch to wider lens` switched cleanly to physical `0.6×` ultrawide (`1.00×` reset, no wider pill left). | **PASS** |
| Manual controls live during recording | Started 4K30 `CLEAN_GPU` HEVC recording with `ISO` dial open (`00:02`), tapped `Shutter speed` mid-take (`00:15`) and switched cleanly to `SS` dial (`AUTO 1/60`) while recording continued. | **PASS** |
| `CAM_VERIFY` 4K30 HEVC take (31.11 s) | `Inspection passed`: `922` frames, `29.63 fps`, `11` dropped, `pairingDrops=0`, `ptsMonotonic=true`, `measuredBps=50.88 Mbps`, `10-bit`, `audioEndDeltaUs=53591` (~54 ms), `audio(samples=1460 regressions=0 droppedNegative=17 maxGapMs=21.334)`. `Encoder negotiation latency(requested=2 actual=omitted), bitrate-mode(requested=2 actual=1)`. `requestedStab=OFF ois=0 eis=0 awbLock=false`. `PCM meter` startup burst `backlogBlocks=6` → steady `0` (`lagUs ~163–183 ms`). | **PASS** |
| Thermal warning banner | `Thermal status=2` logged cleanly and rendered `THERMAL MOD · Device warming up` live during recording. | **PASS** |
| Bitrate slider visual & drag | Missed in quick run (phone notification shade pulled down during final tap). Unit-tested on host (`sliderToBitrateSnapsAndClampsToEncoderRange`). | **UNVERIFIED (manual)** |
| Silent haptics audio check | Code disables `DialFeedback` while `RecordingPhase.RECORDING`; requires human playback ear-check on saved video. | **UNVERIFIED (manual)** |
| `RAW Sensor` 4K30 take, `OIS`/`EIS`, `lockAe/Af/AwbOnRecord`, `HLG_10BIT` zebra | Skipped in quick pass (`RAW Sensor` lives inside the `Standard 10-bit` sub-picker; phone reached `Thermal Status: 2`, `33.2°C`). | **UNVERIFIED (manual)** |

## Variant C sustained `RAW Sensor` 4K30 (`S-Log3`, 120 s) on `candidate-BCE6EB35A859.apk` (Jan 1, 23:10–23:14)

Started cool (`Thermal Status: 0`, `32.3°C`; `1 / 32.4°C` right at record start after S-Log3/RAW switch). Clip `IRIS_1798823479872_3989dbe6-bb16-4fed-b2fb-7ae182f4da14.mp4` (MediaStore `26968`, owner `dev.iris.one.qa`) deleted after inspection; `dev.iris.one` beta untouched. Screenshots: `build/device-qa/full-qa-231022/01_raw_slog3_idle.png`, `02_raw_slog3_end.png`.

- **Visual identity PASS:** `01_raw_slog3_idle.png` confirms golden-hazel `Log · 50 Mbps`, golden-hazel `RAW 10b` (Bayer chip icon), `TOOLS`, and `LUT` (triad rings) with zero clipping. `02_raw_slog3_end.png` confirms live `THERMAL HIGH · Device warming up`, `↓437` drop counter, and `● 02:02` timer.
- **Sustained RAW 4K30 thermal & audio FAIL (reproduces `204823` root cause):**
  - Thermal progression: `1 / 32.4°C` (start) → `2 / 32.8°C` (40 s) → `3 / 33.6°C` (80 s) → **`4 / 34.6°C`** (stop, `140.9 s` clip duration due to heavy stop/finalize stall).
  - Video: `3606` frames, **`25.59 fps`**, **`621` dropped**, **`609` rejected**, `pairingDrops=3`, `meanUploadMs=18.38 ms` (up from `5.5 ms` idle), `meanEncodeMs=9.89 ms`, `meanFrameMs=31.20 ms`, `maxGapMs=233.40 ms` (`gapsOver100ms=45`), `ptsMonotonic=true`, `measuredBps=52.71 Mbps`, `logAccepted=true`, `Inspection passed`.
  - P010 timing: `async=true`, `meanIssueMs=1.44 ms` (vs `0.71 ms` baseline), `meanMapMs=6.90 ms`, **`meanSinkMs=14.33 ms`** (2.1× slower than `6.74 ms` baseline), `meanCopyWaitMs=1.19 ms`.
  - **Audio starvation reproduced once Thermal Status ≥2:** `backlogBlocks=0` (`lagUs=162–180 ms`) for the entire first 30 s (`Thermal Status 1`), jumped immediately after `Thermal Status 2` (`23:11:52`) to `backlogBlocks=19` (`582 ms`) at `23:12:00`, `25` (`709 ms`) at `23:12:01`, and saturated at **`backlogBlocks=96`**, **`lagUs=7,417,856 µs` (7.42 s)**, **`audioEndDeltaUs=-2,232,005` (-2.23 s short)**.
  - **Conclusion:** `maxImages=3` + 24-batch audio catch-up **alone does not solve** sustained RAW 4K30 thermal runaway or audio backlog. Earlier Variant B (`async=false`) only avoided `backlogBlocks` because GL stalled to `23.5 fps` and stayed at Thermal Status 2. Next fix must decouple/prioritize the audio capture & AAC encoding thread from throttled CPU/GL load (and/or reduce `24.88 MB/frame` P010 upload/sink pressure).
- **Not reached after RAW stop:** Bitrate slider, `HLG_10BIT` zebra, Settings sheet, and `OIS`/`EIS`/record-lock toggles returned `MISS` while the device finalized the 928 MB clip at `Thermal Status: 4`.

## Verified vs unverified on `candidate-BCE6EB35A859.apk`

- **Host-verified:** `./gradlew assembleDebug testDebugUnitTest` (`228/228` JVM tests across 44 suites), `:app:assembleQa`, `:ui-viewfinder:verifyViewfinderBoundary`.
- **Verified on `dev.iris.one.qa` (`candidate-BCE6EB35A859.apk`):** Circular Iris UI & ocean-hazel palette, top-bar branding (`TOOLS`, hazel `Log · 50 Mbps`, hazel `RAW 10b`, `LUT`), manual strip icons, plain-language Video/Audio capsules, below-`1×` (`0.6×`) lens handoff, live manual controls (`ISO` → `SS`) during active 4K30 HEVC recording, 4K30 HEVC `Inspection passed` (`29.63 fps`, `10-bit`, `50.88 Mbps`, `backlogBlocks=0` steady), live `THERMAL MOD` / `THERMAL HIGH` warnings, and sustained `RAW Sensor` 4K30 thermal/audio failure characterization above.
- **Still pending manual QA:**
  1. Bitrate slider drag smoothness, live Mbps + MB/min estimate, quick-preset chips, custom decimal + `APPLY`.
  2. Silent haptics during active recording (confirm zero actuator buzz in recorded audio, and haptics return after Stop).
  3. Live `OIS`/`EIS` stabilization toggle (`CAM_VERIFY`: `ois=1/eis=0` vs `ois=0/eis=1`), `lockAe/Af/AwbOnRecord` (`awbLock=true`), and `HLG_10BIT` display-referred zebra accuracy.
  4. Settings sheet visual inspection (unblocked by chat bubble).
  5. **Engineering P1 follow-up:** Fix sustained `RAW Sensor` 4K30 audio backlog (`backlogBlocks=96`, `-2.23 s` audio cutoff) + `Thermal Status 3→4` sink/upload bottleneck.

## Latest QA update: `candidate-B304262B4734.apk` (unified multi-lens zoom & Aspect/Open Gate sheet)

- **Debug APK SHA-256:** `A4E3A54EF798EACDE436EA72B458FAA770075184439301C2DD4BC2DE516F595A` (`230/230` JVM tests, 44 suites)
- **QA APK SHA-256:** `B304262B473404CF6FC2D2CCDC6A850A8BD26D657245C67A12A18949A1B74CCB` (`build/device-qa/candidate-B304262B4734.apk`), installed side-by-side as `dev.iris.one.qa` (`dev.iris.one` untouched).
- **Verified screenshots (`build/device-qa/zoom-aspect-qa/`):**
  - `02_zoom_dial_unified.png`: Unified log-spaced ruler (`0.6×`, `1×`, `1.63×`+) with quick optical stop pills (`0.6×`, `1×`, `4.8×`) above the dial.
  - `02b_zoom_tele_4_8x.png`: Tapping `4.8×` switched to telephoto (`[1× | ⊕ 4.80×]`).
  - `03_resolution_16_9.png` & `03b_resolution_open_gate.png`: `AspectFramePreview` dashed sensor diagram, `Open Gate` / `16:9` / `4:3` icon tabs, golden-hazel Open Gate row (`2560×1920`). Minor polish noted: `.take(5)` badge text clips custom widths like `3264×` / `640×3`.
  - `04_bitrate_slider.png`: Live `50 Mbps`, `Video only · about 375.0 MB / min`, slider, preset chips (`20M`–`120M`), custom input + `APPLY`. Minor polish noted: Exynos lower bound prints `0.000001 Mbps`.
  - `05_settings.png`: Clean circular OLED-black Settings cards and matte teal capsule switches.
- **Release status:** **ON HOLD** (did **not** bump `versionName`/`versionCode` or build a release APK):
  1. Release signing env vars (`IRIS_KEYSTORE_PATH`, `IRIS_KEYSTORE_PASSWORD`, `IRIS_KEY_ALIAS`, `IRIS_KEY_PASSWORD`) are not set in this shell.
  2. P1 sustained `RAW Sensor` 4K30 thermal/audio starvation (`Thermal Status 1→4`, `backlogBlocks=96`, `lagUs=7.42 s`, `audioEndDeltaUs=-2.23 s`) remains open.
  3. Final device check of silent haptics audio, `OIS`/`EIS`, `lockAe/Af/AwbOnRecord`, `HLG_10BIT` zebra, and the two tiny label polishes (`3264×`/`640×3`, `0.000001 Mbps`) pending.

## Final fix & retest: `candidate-E0186BA76361.apk` (Jan 2, 00:10–00:14)

- **Debug APK SHA-256:** `492BE37A5DB7F955A416210289C2F9B6B8D14C44544F3417C9324FBBC7C1B4C2`
- **QA APK SHA-256:** `E0186BA76361217A39D4AA46738927C53E03EEF033AD9D358FE24E706895222F` (`build/device-qa/candidate-E0186BA76361.apk`), installed side-by-side as `dev.iris.one.qa` (`dev.iris.one` untouched).
- **Build & JVM tests:** `./gradlew assembleDebug :app:assembleQa testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL in 3m 41s` (`216 actionable tasks: 29 executed, 187 up-to-date`), **`230/230` JVM tests, 0 failures/errors/skipped**.
- **Fixes verified:**
  1. `VideoControls.kt` `resolutionBadge()` + `widthIn(min = 54.dp)`: clean `4K`, `1836p`, `1512p`, `1080p`, `1008p`, `720p`, `576p`, `360p` (`build/device-qa/raw-audio-fix-001045/01_res_badges_fixed.png`).
  2. `CreativeControls.kt` `bitrateBoundLabel()`: clean `< 1 Mbps` to `120 Mbps` (`build/device-qa/raw-audio-fix-001045/02_bitrate_bound_fixed.png`).
  3. `PcmBuffer.kt` (`capacity = 256`, ~5.5 s runway) + `VideoRecorder.kt` (`captureAudio()` runs first in `pump()`, interleaves `tracks.drainAudioOnly()` when AAC input fills while backlogged, uses `yield()` instead of sleeping when backlogged, `5000 ms` tail drain timeout).
- **120 s `RAW Sensor` 4K30 (`S-Log3`) retest (`raw-audio-fix-001045`, MediaStore `26969` deleted):**
  - Thermal: `0 / 25.7°C` (start) → `0 / 26.4°C` (rec start) → `1 / 29.8°C` (121 s / stop).
  - Video: **`3727` frames**, **`29.99 fps`** (`swapFps=29.999`), **`2` dropped**, **`1` rejected**, **`0` pairingDrops**, `maxGapMs=43.35 ms` (`gapsOver100ms=0`), `meanUploadMs=6.18 ms`, `meanSinkMs=4.55 ms`, `meanEncodeMs=2.32 ms`, `measuredBps=50.08 Mbps`, `logAccepted=true`, `Inspection passed`.
  - Audio: **`max_backlogBlocks=4`**, **`max_lagUs=255,983 µs`**, **`Audio tail deltaUs=475 µs`**, **`audioEndDeltaUs=+43,995 µs` (+44 ms)**.
  - *Caveat:* Because ambient/starting temp was cooler (`25.7→29.8°C`, max Thermal Status `1`), this run did **not** reproduce `Thermal Status 3–4` throttling; warm-start endurance under `Thermal Status 3–4` remains worth rechecking if sustained hot-weather RAW recording is a ship gate.
- **Release `1.1.1` (`versionCode=4`) built & signed:**
  - `app/build/outputs/apk/release/app-release.apk` (42,569,933 bytes) SHA-256: `268979D3AF9D0913A89399D01084C3A25D442BC64C16BC92733DC728A0A13B45`
  - Verified with `apksigner verify --print-certs` (DN `CN=IrisI Camera, OU=Mobile, O=Tawhidul Islam, L=Dhaka, C=BD`, cert SHA-256 `cbb4e7e4654010930a0ef3ef70d27cff0fa479abaf6ba3c74a8d209563ee17df`) and `:app:lintVitalRelease`.
  - Root `README.md` created with circular Iris brand identity, architecture diagram, capabilities, verified telemetry, and env-driven signing instructions.

## Next exact action for resuming agents

1. Wait for user testing notes on `dev.iris.one.qa` (`candidate-BCE6EB35A859.apk`) and collect `CAM_VERIFY` logs from any device test (`adb logcat -s CAM_VERIFY`).
2. Keep `dev.iris.one` (`versionCode=3`, `versionName=1.1.1-beta.1`) untouched until user explicitly promotes a signed release.
3. If the user asks to commit, review the 37 tracked + 5 untracked files listed above (and this checkpoint + `docs/CHECKPOINT.md`) and commit cleanly on `testing/1.1.1-apk-inspiration`. Do not leave `build/device-qa/` or `build/inspiration/` committed.
