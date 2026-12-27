# EyeCam → Iris1 / IrisI Consolidation Notes

**Date:** 2026-12-27

This project (`Iris1`, targeting the public repository `https://github.com/titan000001/IrisI`) is the unified surviving camera app combining the strongest foundation from `Iris1` with the best features harvested from `eyeCam`.

## Merged Into This Codebase
- **`:stab-core` (`dev.iris.stab`)** — Generalized (zero hardcoded camera IDs):
  - `StabMath.kt` (`Quat`, `Mat3`, UV homography builder, safe-edge projection)
  - `GyroTracker.kt` (high-rate uncalibrated/calibrated gyro SLERP ring buffer + accelerometer horizon roll)
  - `IntrinsicsModel.kt` (discovers optical zoom baseline per lens instead of hardcoded IDs)
  - `MotionSmoother.kt` (pan-aware real-time smoother, 4-frame Gaussian look-ahead, Horizon Lock, soft-spring clamp)
  - `OisCoordinator.kt` (hardware OIS cooperation, vendor EIS disabled during gyro stab)
  - `GyroSyncCalibrator.kt` (per-lens IMU-to-exposure timestamp offset calibration)
- **Mid-recording zoom & continuity helpers**:
  - `camera-core/FrameMetaQueue.kt` (generic lock-free 32-slot timestamp → metadata ring buffer)
  - `camera-core/SmoothZoomController.kt` (log-space cubic ease-in-out + exponential pinch/dial follow + configurable handoff deadbands)
  - `render-core/CrossLensColorBridge.kt` (optional per-lens static trims + 10-frame dynamic cut-match decay filter)
- **Built-in cinema LUTs & batch `.cube` import**:
  - `render-core/BuiltInCinemaLuts.kt` (`Apple Log → 709`, `Film Warm`, `Cinema Subtle` 33³ procedural LUTs)
  - Single + **batch `.cube` LUT import** (`OpenMultipleDocuments`) in both LUT sheet and Settings LUT manager
- **System & UX features**:
  - `app/CameraQsTileService.kt` (Quick Settings tile labeled `IrisI`) + `HIGH_SAMPLING_RATE_SENSORS`
  - `FrameGuide.GRID_GOLDEN` (Golden Ratio φ grid) & `FrameGuide.CROSSHAIR` (center crosshair)
  - `AppSettings`: `selfTimerSec` (`0/2/5/10s` with live countdown overlay), `jpegQuality` (`90/95/98/100%` wired to `CaptureRequest.JPEG_QUALITY`), `VolumeKeyMode` (`SYSTEM/SHUTTER/EV/FOCUS`) + `KEYCODE_CAMERA` / `KEYCODE_FOCUS` / headset shutter support
- **QA scripts reference**:
  - `scripts/eyecam-qa-reference/` (`auto_qa.py`, `stab_qa.py`, `swiss_qa.py`, `zoom_qa.py`)

## Remaining Hardware-Gated Integrations (Next Pass on Device)
- Bind `:stab-core` (`MotionSmoother` + 16-row strip mesh + look-ahead buffer) and `CrossLensColorBridge` into `GpuSession` / `iris.frag` with live `CAM_VERIFY` verification on hardware.
- Bind `SmoothZoomController` + `FrameMetaQueue` into live mid-recording zoom UI (`Lock Lens`, pinch-to-zoom, precision Zoom Dial).
- Port EyeCam's FP16 linear Rec. 2020 shader passes (variance-clipped TNR, 1/8-res Joint Bilateral LTM, AgX roll-off, Oklab color/skin stabilization, anti-banding grain, Waveform & False Color scopes) behind hardware capability probes and `CAM_VERIFY` benchmarks.
- Optional: port `camEra`'s photo editor (`RawDevelopmentEngine`, `EditorHistory`) or `IrisI`'s searchable media library favorites as separate milestones.
