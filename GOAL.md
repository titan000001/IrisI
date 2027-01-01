# GOAL.md — Master Project Roadmap

Feature design follows [the project philosophy](PROJECT_PHILOSOPHY.md) and [engineering rules](AGENTS.md). Current qualification results and unfinished checks live in [the checkpoint index](docs/CHECKPOINT.md).

## Phase 0: Audit & Salvage
- [x] Scan previous repository and produce `SALVAGE_REPORT.md` mapping working code for DNG capture, Open Gate / binning modes, Log/Rec.709/HLG video profiles, and Pro Audio.
- [x] Initialize clean 3-module/package structure (`camera-core`, `render-core`, `ui-viewfinder`) on a fresh branch.

## Phase 1: Universal Multi-Lens Engine
- [x] Runtime hardware discovery (`LensCapabilityMap`) supporting both standalone physical IDs and logical multi-camera setups across any Android OEM.
- [x] Seamless lens switching (Ultrawide / Wide / Tele / Front) with zero freezes or `CameraAccessException` on 20 rapid consecutive switches.
- [x] Barebones viewfinder + live `CAM_VERIFY` overlay showing active Camera ID, physical ID, focal length, and sensor array size.

## Phase 2: Full Manual 3A & Sensor Controls
- [x] Manual ISO, Shutter Speed, Focus Distance, White Balance (Kelvin + Tint), Exposure Compensation, and AE/AF Lock.
- [x] Tap-to-focus / tap-to-meter with `MeteringRectangle`.
- [x] Live hardware telemetry HUD displaying actual `TotalCaptureResult` ISO, shutter, and focus values (proving the sensor obeys manual requests).

## Phase 3: Stills & Burst Capture
- [x] Clean single-frame `RAW_SENSOR` DNG capture (`DngCreator`) + optional clean non-HDR+ JPEG/HEIF.
- [x] **Burst RAW Capture:** High-speed ring-buffered DNG capture with bounded background disk writer so the viewfinder never drops frames or OOMs.

## Phase 4: Pro Video, Open Gate & Pro Audio
- [x] Independent video pipeline (bypassing stock camera profiles) with selectable **resolution, frame rate, and custom video bitrate** (e.g., 20 Mbps to 200+ Mbps).
- [x] **Open Gate & Binning Modes:** Full-sensor readout / aspect ratio selection where supported by the active sensor.
- [x] **Color Profiles:** Rec.709, HLG (10-bit `DynamicRangeProfiles`), and Log profile support (salvaged & hardened from previous work).
- [x] **Pro Audio:** Selectable mic source, sample rate, audio bitrate, and live VU meter.

## Phase 5: GPU Viewfinder, LUTs & Creative Modes

### Milestone 5A - RAW video and LUTs
- [x] RAW ISP and Clean GPU to HEVC Main10 with S-Log3, HLG and Rec.709, live stereo metering and MP4 inspection.
- [x] OpenGL ES 3.0 preview pipeline (`render-core`) with `.cube` 3D LUT loader (Preview-Only vs. Bake-In toggle).

### Milestone 5B - Monitoring and creative modes
- [x] Live RGB/luma histogram, highlight zebras, focus peaking, leveler, and frame guides.
- [x] **Log Timelapse** captures at fixed intervals into 10-bit Log or Rec. 709 with verified AE and AWB locks.
- [x] **Light Painting** accumulates frames on the GPU using Lighten or Additive blending, with live preview, pause, resume, reset, and full-resolution JPEG export.
- [ ] Deferred extension for light painting — export an accumulated sensor-raw DNG. The current blend operates on rendered pixels.

## Phase 6: Intentional UI Polish & Presets
- [ ] Tactile `#000000` dark viewfinder UI with haptic dials and zero clutter.
- [ ] Custom user presets (e.g., *"Open Gate Log 24fps"*, *"RAW Burst"*, *"Light Painting"*) and fast gallery bridge.
