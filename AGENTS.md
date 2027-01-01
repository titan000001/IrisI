# AGENTS.md — Engineering Rules & Architecture

Read [PROJECT_PHILOSOPHY.md](PROJECT_PHILOSOPHY.md) before designing or implementing features. It explains IrisI's product intent, image integrity, recording interactions, UI principles, and evidence standards. Use [docs/CHECKPOINT.md](docs/CHECKPOINT.md) for current implementation and verification status.

## 1. Strict 3-Layer Architecture
Never mix Camera2, GPU rendering, and UI code in the same class or module.
- `camera-core`: Pure Kotlin. Owns `CameraManager`, `CameraDevice`, `CameraCaptureSession`, `CaptureRequest`, `MediaCodec`/`MediaMuxer`, and `AudioRecord`. Exposes immutable `StateFlow<CameraState>` and accepts typed `CameraIntent` commands.
- `render-core`: OpenGL ES 3.0 `SurfaceTexture` pipeline. Handles real-time 3D `.cube` LUTs, histograms, zebras, focus peaking, and Light Painting frame accumulation.
- `ui-viewfinder`: Jetpack Compose (`#000000` true black base). Renders *only* controls that the active lens's `LensCapabilities` reports as supported.

## 2. Multi-Device Compatibility (Zero Hardcoding)
- NEVER hardcode camera IDs (`"0"`, `"1"`, `"2"`), focal lengths, or Pixel-specific assumptions.
- Support BOTH multi-lens OEM models:
  1. Standalone physical IDs returned directly by `cameraManager.cameraIdList`.
  2. Logical multi-cameras (`REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA`) with physical sub-cameras via `getPhysicalCameraIds()`, `OutputConfiguration.setPhysicalCameraId()`, or `CONTROL_ZOOM_RATIO` optical breakpoints.
- Gracefully disable unsupported features per lens (e.g., if a lens lacks `RAW_SENSOR` or `HLG10`, hide/disable that option cleanly).

## 3. Anti-Hallucination & Verification Rules
- **No Telemetry, No Merge:** A feature is NOT complete until real `TotalCaptureResult`, `MediaFormat`, or `DngCreator` metadata is logged via Logcat (`TAG = "CAM_VERIFY"`) proving the hardware obeyed the request.
- **No Fake UI:** Never create placeholder settings screens, mock toggles, or "Coming Soon" buttons. Only build UI for the active phase.
- **Minimal Processing:** Do not enable vendor extensions (`CameraExtensions`) or stock HDR+ processing unless explicitly requested.
- **Build Gate:** Run `./gradlew assembleDebug` after every change and report the exact result.
