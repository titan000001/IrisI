# Inspiration APK analysis — video pipelines and UI design language

Date: January 1, 2027
Sources: `InspirationSources/MereFrame.xapk`, `InspirationSources/motioncam.apkm`, `InspirationSources/NativeCamera.xapk`
Method: REA (`rea-agents@7.2.0`) with pinned headless JADX `0.8.0` bridge, plus `dexdump`, ELF symbol/string extraction, and `aapt2` resource dumps. Extracted evidence lives under `build/inspiration/analysis/` (class inventories, decompiled methods, API traces, native symbols, resource JSON, strings). Findings describe behavior and design intent; no proprietary code or assets were copied into Iris1.

## 1. Scope and app shape

| App | Package / version | Implementation shape |
| --- | --- | --- |
| MereFrame | `MereFrame.xapk` | Obfuscated Java Camera2 + EGL/GLES + MediaCodec/MediaMuxer pipeline. Camera control, encoder threads, muxer wrapper, and most UI logic are in readable but obfuscated `defpackage.*` classes. |
| MotionCam | `motioncam.apkm` | Thin Java/Kotlin UI and JNI bridge over a native NDK camera pipeline (`libnative-camera-host`). Java models expose codec, RAW, post-process, and camera startup settings; pipeline, Vulkan/GPU buffers, and FFmpeg/ProRes encoding are native. |
| NativeCamera | `com.rawcam.app` `1.4.4` (`versionCode=56`), `minSdk=26`, `targetSdk=36` | PairIP-protected application. Capture is standard CameraX `VideoCapture`/`Recorder`; app-specific code is mostly `MainActivity` (hidden members), a custom `GridView` overlay, and an app-level GL preview overlay shader. |

## 2. Video pipeline logic

### 2.1 MereFrame

Evidence: `build/inspiration/analysis/mereframe-methods/` (`x40`, `gl`, `qf0`, `pf0`, `z50`, `en1`, `t60`, `r60`, `xd1`, `p60`), `traces/mereframe/`.

- **Camera control**: `z50` owns a HandlerThread, `CameraDevice`, `CameraCaptureSession`, surfaces and request builder. `en1.c` applies capture request settings (`NOISE_REDUCTION`, `EDGE`, `HOT_PIXEL`, `SHADING`, `COLOR_CORRECTION_ABERRATION`, `TONEMAP`, `VIDEO_STABILIZATION`; OIS is disabled when video stabilization is enabled). `en1.j` selects the first supported value from a preference list rather than assuming constants. `OutputConfiguration.setPhysicalCameraId` traces show physical sub-camera routing for multi-camera devices.
- **Encoder architecture**: `x40` is a threaded MediaCodec manager with a `MediaCodec.Callback` (`r60`) and an `ExecutorService` wrapper (`xd1`). It tracks queue depth and frame counters, pools direct `ByteBuffer`s for encoded output (`x40.l`), and writes muxer packets from callback buffers. `t60` wires a `SurfaceTexture` to the encoder input; `gl` packages file creation, `MediaCodec`, audio `MediaRecorder`, and muxer lifecycle.
- **Encoder surface pre-flight**: `x40.n` creates a throwaway 256×144 encoder, configures it, creates an input surface, binds an EGL window surface, clears and swaps twice, checks `glGetError()`, and releases. This qualifies that the device can actually render into the encoder surface before a real take depends on it.
- **Muxer finalize safety**: `qf0`/`pf0` own a `MediaMuxer` and `ParcelFileDescriptor`/`Uri`. Startup packets are buffered up to `33,554,432` bytes before tracks start (`qf0.e`). `qf0.f` adds tracks, starts, and flushes the prebuffer; `qf0.j` writes samples. `qf0.c` stops/releases the muxer, syncs the file descriptor, validates track count via `ds0.x`, and deletes the temporary file on failure. `qf0.h` joins the writer thread with a 5000 ms timeout before resetting state, so teardown cannot hang forever.
- **Encoder telemetry**: `x40.l` checks encoded presentation timestamps for backward jumps and logs regressions with millisecond values. It tracks the wall-clock interval between outputs, logs rate-limited `>=100 ms` stalls, and reports queue size and backlog counters. Log strings are encrypted with `B5fbf05c9d22795720adc9b6e.a`, so exact messages are not quoted.
- **Thermal operating-rate governor**: `p60.a` polls encoder timestamps at most once per second and, when thermal status (`ds0.g`) is high (≥3, or ≥2 once already throttled), calls `MediaCodec.setParameters` with an operating-rate value scaled down by a factor, restoring it when cooler. This keeps an encoder from being killed by sustained-load thermal pressure.

### 2.2 MotionCam

Evidence: `build/inspiration/analysis/motioncam-classes/`, `motioncam-methods/`, `strings/libnative-camera-host.strings.txt`, `strings/libnative-camera-host.demangled.txt`.

- **Java ↔ native boundary**: `NativeCameraManager` owns native manager creation, camera enumeration/rescan, metadata, RAW/preview output configuration lists, cache directory, and camera characteristics JSON. `NativeCamera`, `CameraController`, `JavaCameraCaptureSessionBridge` are native/hidden in JADX. `NativeCameraMetadata` surfaces aperture, focal length, hyperfocal distance, ISO range, AE/AF region limits, OIS, sensor orientation, and zoom range. `NativeCameraStartupSettings` exposes granular request toggles (AWB lock, vignette correction disable, focus-for-video, OIS, vendor opmode/request tags, Java backend switch, shutter/ISO priority, EV compensation, WB temperature/tint, viewfinder noise/sharpness/tonemapping/vignette toggles, default frame rate 30, vendor priority fallback).
- **Native render pipeline**: demangled symbols show `motioncam::render::Pipeline` with `createSession`, `createEncoderSurfaceSession`, `createPreviewSession`, `createOutputBufferLease`, and `createResolveTargetIntent` (transient resolve targets). `GpuRawBufferManager` polls tensors with a bounded budget (`initBuffers(rawFrameBytes, alignedFrameBytes, framesPerTensor, targetInputFrameBuffers, targetInputTensors, allocatedInputTensors, maxTensorBudget)`, `growInputBuffersToBudget`, `setTargetInputFrameBuffers`, `setBurstModeHistoryEnabled(zslCapacity)`, reject-buffer toggle). `RawImageConsumer` consumes RAW planes; `McRawEncoder` supports zero-copy CPU direct mode and GPU processing.
- **Failure policy**: native strings include `Frame slot fence timeout after 100ms - GPU may be hung, dropping frame`, `doRender(GPU): frame submission failed/dropped, returning buffers`, `doRender() drain: frame submission failed/dropped, returning buffers`, and `doCopyImage() out of usable buffers! dropping frame`. A stalled GPU or exhausted buffer pool returns buffers and drops the frame instead of deadlocking the session. A `SetThrottleBuffering` JNI entry and `No active camera session, cannot set throttle buffering` string show an explicit throttling path.
- **Encoder configuration**: async HEVC encoder with `Video encoder latency request: frames=4`; logs `Encoder Context: id/profile/frame rate/b-frames/gop size/bit rate/qmin/qmax`; `EncoderSurfaceHandler` uses a GPU timing query pool and gracefully disables timing when unavailable. Native strings reference `AMEDIAFORMAT_KEY_BIT_RATE/FRAME_RATE/LATENCY/COLOR_FORMAT/OPERATING_RATE/PRIORITY`. Java `VideoCodec` includes H264, H265, AV1 (software/hardware), VP9 (software/hardware), VP8 hardware, APV (software/hardware), ProRes, CineForm, MCRAW, DNG, JPEG, TIFF; `VideoCodecConfig.getBestPreferredConfig()` prefers the highest bit-depth configuration and `getBitrateMbps()` clamps requested bitrate to at least 10 Mbps. `VideoCodecFrameRate` spans 1–120 and original; `VideoCodecResolution` spans HD–UHD and original; `ProResProfile` spans Proxy through 4444 XQ.
- **Muxing and software paths**: `FfmpegMuxer` with explicit errors (`Failed to open output file`, `Failed to write video packet`, `Failed to create GPMF stream`), `Muxer header write failed, stopping recording`, `Failed to flush video encoder`, and `Video encoder failed while encoding`. ProRes/FFmpeg software encode paths coexist with the hardware encoder path. Metadata includes `SensorTemperature`.
- **Post-processing and quality**: `NativePostProcessSettings` exposes temporal/spatial denoise, tonemap contrast/saturation, LUT strength, sharpen, blacks/contrast/gain/midtones/shadows/highlights/whites/saturation, plus DNG/JPEG/Ultra HDR flags. `NativeRenderQuality` levels PREVIEW/STANDARD/HIGH/VERY_HIGH.

### 2.3 NativeCamera

Evidence: `nativecam-package.json`, `nativecam-classes/`, `strings/nativecam-dex.strings.txt`, `nativecam-manifest.xml.txt`.

- **Capture**: standard CameraX `VideoCapture`/`Recorder` pipeline (`androidx.camera.video.*`), no custom encoder orchestration visible in app code.
- **Monitoring shader**: embedded GLSL preview shader samples `samplerExternalOES` and drives overlays with uniforms `uLutEnabled`, `uIs10BitMode`, `uIsFrontFacing`, `uColourProfile`, `uZebraEnabled`, `uZebraThreshold`, `uFrameIndex`. HLG input is converted with inverse OETF, a BT.2020→BT.709 matrix, and Rec.709 OETF before zebra evaluation, so zebra is computed in display-referred Rec.709 rather than raw code values. Zebra is a 6-in-18 stripe pattern at 55% opacity in amber `vec3(1.0, 0.835, 0.31)`, animated with `uFrameIndex/2`.
- **App surface**: minimal app code — `MainActivity` (PairIP-hidden members), custom `GridView` (`onDraw`, grid types, opacity, active/clip rect providers), `activity_main`, `custom_dialog`, and tiny native JNI libs (`libimage_processing_util_jni.so` 32,544 B, `libsurface_util_jni.so` 4,896 B). PairIP license check and `com.rawcam.app.DEBUG_SET_TEST_MAP` / `TRIGGER_RECORD` keys are present.

## 3. UI design language

### 3.1 MereFrame

Evidence: `mereframe-app-strings.txt`, `mereframe-resources.json` (22 layouts, 135 drawables, 394 app colors, 913 styles).

- **Tone**: highly explanatory, capability-aware copy. Examples: `"This phone can't record 10-bit Log at this size and frame rate"`, `"Processed can't do %1$s at %2$d fps"`, `"Stop recording to change the format"`, `"Stop recording to switch lens"`, `"Log is always 10-bit"`, `"HEVC, about %1$d Mbps"`, `"About %1$s GB a minute"`, `"No RAW video on this lens"`, `"No supported RAW video frame rate on this lens"`.
- **Explain unavailable states instead of silently dropping options**: `"Not on this lens: RAW, merging, Night, Astro or Ultra HDR"`, `"RAW video with no time limit and every look and film"`, `"Zoom runs as one range across the lenses. RAW and Instant RAW video keep the manual lens buttons — those record one lens at a time."`
- **Monitoring language**: `"Parade"`, `"Wave"`, `"Luma"`, `"RGB"` scopes, `"Zebras"`, `"Stripes on highlights above"`, lens guard, report/onboarding flows (`"Check the cameras"`, `"Opens each lens, saves nothing"`, `"Check video speeds"`, `"Takes %1$d min and makes a %2$s s video."`), and film look names/descriptions.
- **Interaction**: top-corner shortcut pinning (`"Tip: hold a top corner of the preview to pin Flash, Ratio, Timer and more there."`, `"Hold to add a shortcut here"`, `"Empty shortcut, hold to choose"`), storage-full and camera-restart failure remediation, and format changes explicitly gated during recording.

### 3.2 MotionCam

Evidence: `motioncam-resources.json` (149 layouts, 49 app colors, 879 app strings).

- **Palette**: dark teal/cyan technical camera UI — background `#00171f`, accent `#00a8e8`, primary `#007ea7`, primary dark `#003459`, accept `#207561`, cancel `#ac0c0c`, border subtle `#40627a8a`, border strong `#66708a9b`, modified value `#ffc20a`, focus/exposure amber `#ffd700`, selected button `#a000a8e8`, capture pressed `#c0003459`, video capture `#c0aa0000`.
- **Layout**: compact equal-size icon toolbar in `camera_top_bar.xml` (equal-weight buttons, padding, content descriptions, hidden text row), `camera_sliding_panel.xml` as `MotionLayout` + flat `CardView` (`cardCornerRadius=0dp`, `cardElevation=0dp`) with centered top drag handle. Dedicated dialogs/popups for FPS, resolution, scenes, tools, visual aids, custom resolution, LUT management, and a bottom-sheet profile editor. Monitoring layouts: histogram, log histogram, level meter, focus rect, exposure rect.
- **Hierarchy**: parameters and monitoring tools share one bottom sliding sheet, keeping the viewfinder controlled by a small top strip and a single adjustable panel.

### 3.3 NativeCamera

Evidence: `nativecam-resources.json`, `nativecam-en-resources.txt`, dex strings.

- App-specific resources are minimal (`activity_main`, `custom_dialog`, one custom `GridView`); most layouts/styles come from CameraX libraries. Branding/monitoring is delivered through the GL overlay shader and a configurable grid rather than a bespoke full-screen control system. The notable idea is computing monitoring (HLG/709 conversion, zebra stripes) in the display-referred domain with explicit 10-bit and profile uniforms.

### 3.4 Iris1 position

- Iris1 already implements the core strengths: token-driven true-black viewfinder (`IrisTokens.kt`), capability-filtered video options, pipeline/profile/FPS/bitrate pickers, manual dials that remain interactive during recording, monitoring overlays with IRE threshold, zebra threshold control, recording clock, storage-aware publish, and typed Camera2 requests with `CAM_VERIFY` evidence. The ideas worth adopting are specific, not a visual overhaul:
  - Recording-lock reasons (`"Stop recording to change the format"`) instead of silent disabled pills.
  - Explicit encoder/muxer health telemetry (PTS regressions, cadence gaps, queue/frame counts) logged per take.
  - Low-latency encoder scheduling hints for sustained high-load recording.
  - Failure-path details covered by the existing bounded startup buffer and `fd.sync()` publish flow; keep those.
  - MotionCam's 100 ms GPU fence-drop and buffer-lease return policy remains a reference for the RAW GPU path; Iris1 already drops/rejects late swaps but does not have a hard fence timeout.

## 4. Prioritized recommendations for Iris1

| Priority | Area | Recommendation | Status |
| --- | --- | --- | --- |
| P0 | Sustained RAW 4K30 (PERF-01B) | Request realtime encoder priority and a short latency queue in `EncodedVideoProbe.toMediaFormat` (API 30+), then verify returned `MediaFormat` keys and sustained fps on the Pixel candidate. | Implemented in code; device verification pending. |
| P0 | Muxer integrity | Guard every muxed sample with a pure-Kotlin monotonic timestamp gate; count and log regressions/negative timestamps instead of letting `MediaMuxer.writeSampleData` fail a take. Emit an end-of-take encoder summary (video/audio sample counts, bytes, regressions, max PTS gap, gaps ≥100 ms). | Implemented + JVM tests. |
| P1 | RAW GPU governor | Add a bounded fence/slot timeout around GPU RAW frame leases (MotionCam's 100 ms policy), returning leases and dropping instead of accumulating backpressure; surface dropped/rejected counts in `CAM_VERIFY`. | Recommended; not implemented (touches volatile `GpuSession`/`P010Output` area with parallel edits). |
| P1 | Recording lock UX | When recording, keep format/bitrate/profile/lens strip visible but disabled with a visible or accessible reason (`Stop recording to change format`), matching MereFrame's copy and PROJECT_PHILOSOPHY's "disable it with a useful reason". | Implemented as disabled-reason semantics and lock-reason helpers on video/audio/pipeline pills, radio rows and the lens strip (locked lens announces `Lens selection locked`); format/source pills remain hidden during recording to preserve the existing clean-HUD instrumentation expectation (`ViewfinderPolishTest`). |
| P2 | Encoder pre-flight | Optional 256×144 encoder-surface pre-flight before long takes, reusing the existing RGB10→P010 fallback decision instead of failing at take start. | Recommended only if startup failures recur; Iris1 already has fallback on bind failure. |
| P2 | Monitoring copy | Clarify monitoring vs bake-in and display-referred zebra (NativeCamera approach) in overlay descriptions; existing Iris1 separation already matches philosophy. | Recommended; no code change needed for current pass. |
| P2 | Capability copy | Add "About GB per minute" / storage estimate near bitrate picker and "Changes profile/frame rate" notes (already partly present). | Implemented video-only storage-per-minute estimate in `BitratePicker` using decimal units; existing resolution/profile notes retained. |

## 5. Implemented changes in this pass

1. `camera-core/src/main/java/dev/iris/camera/EncodedVideoProbe.kt`
   - Adds `ENCODER_PRIORITY_REALTIME = 0` and `ENCODER_LATENCY_FRAMES = 2` on API 30+ via `MediaFormat.KEY_PRIORITY` and `MediaFormat.KEY_LATENCY`.
   - Rationale: MotionCam requests explicit encoder latency and priority; Iris1 previously relied on defaults. Realtime priority plus a two-frame latency request targets encoder-side queuing under sustained 4K load.
   - Verification guard: `CAM_VERIFY` already logs the full `format` at `Video configure`; device validation must confirm the keys/behavior and sustained RAW fps before claiming a PERF-01B win.

2. `camera-core/src/main/java/dev/iris/camera/TrackTiming.kt` + `camera-core/src/test/java/dev/iris/camera/TrackTimingTest.kt`
   - Pure-Kotlin per-track timestamp gate: rejects negative/duplicate/backward PTS after startup rebasing, tracks sample count, regressions, dropped negatives, maximum PTS gap, and gaps ≥100 ms.
   - Three JVM tests cover increasing timestamps/gaps, negative/duplicate/regression rejection, and summary formatting.

3. `camera-core/src/main/java/dev/iris/camera/VideoRecorder.kt` (`Tracks`)
   - Writes now pass through `TrackTiming`; non-monotonic samples are skipped with rate-limited `CAM_VERIFY` warnings instead of risking a muxer abort.
   - `Tracks` records per-track byte counts and emits `Encoder summary file=... video(...) audio(...) pendingBytes=...` before `endVideo`/`muxer.stop()`.

4. `ui-viewfinder/src/main/java/dev/iris/viewfinder/IrisComponents.kt`
   - Adds optional `disabledReason` to `IrisPillButton`, `IrisIconButton` and `IrisRadioRow`. Disabled controls now expose the reason through accessibility `stateDescription` (and as visible detail text on radio rows), following PROJECT_PHILOSOPHY's requirement to distinguish a recording lock with a useful reason.
5. `ui-viewfinder/src/main/java/dev/iris/viewfinder/VideoControls.kt`, `LutSheet.kt`, `StatusBar.kt`
   - Adds pure helpers `RecordingPhase.videoSetupLockReason()` and `CameraState.videoSetupLockReason()` returning `Stop recording to change video settings`, `Saving recording · wait to change video settings`, or `Wait for the current capture to finish`.
   - `VideoPills`, `AudioPill` and `VideoSourcePills` pass lock reasons plus single-choice reasons (`Only one resolution for this pipeline`, etc.) to the shared controls. `LensSelector` announces `Lens selection locked` for disabled non-selected lenses and `Preview unavailable` when live adjustments are off.
   - `StatusBar`'s resolution shortcut now checks the same lock reason explicitly in addition to `setupAvailable`, keeping the dialog closed while recording/capturing.
6. `ui-viewfinder/src/main/java/dev/iris/viewfinder/CreativeControls.kt`
   - Adds `Int.bytesPerMinute()` and displays a dynamically updating `Video only · about <decimal size> a minute` estimate in `BitratePicker` (MereFrame-style storage copy). Uses decimal units through the existing `fileSize()` formatter.
7. Tests: `ui-viewfinder/src/test/java/dev/iris/viewfinder/ViewfinderStatusTest.kt` adds coverage for recording/stopping/capture lock reasons and the bytes-per-minute storage estimate.

Build/test status: `./gradlew assembleDebug testDebugUnitTest --console=plain` → **BUILD SUCCESSFUL in 1m 39s** (180 actionable tasks: 13 executed, 167 up-to-date). JVM tests: **220 tests, 0 failures, 0 errors, 0 skipped**, including the 3 `TrackTimingTest` and 2 new `ViewfinderStatusTest` cases. Debug APK SHA-256 after this pass: `7B09ED7A20DF080DE54EAF6D009C66CC9BF086598B3FEC57D4B448D381FDB4CD`. No device QA run was performed for this pass; the frozen QA candidate and signed beta were untouched. Device validation of the encoder hints, encoder summary, new UI semantics, and the still-untested `P010Output.kt` RAW async edit already present in the tree remains open.

## 6. Evidence index

- MereFrame: `build/inspiration/analysis/mereframe-classes/`, `mereframe-methods/`, `traces/mereframe/`, `mereframe-app-strings.txt`, `mereframe-resources.json`, `strings/mereframe*`.
- MotionCam: `build/inspiration/analysis/motioncam-classes/`, `motioncam-methods/`, `motioncam-resources.json`, `strings/libnative-camera-host.strings.txt`, `strings/libnative-camera-host.demangled.txt`.
- NativeCamera: `build/inspiration/analysis/nativecam-classes/`, `nativecam-package.json`, `nativecam-resources.json`, `strings/nativecam-dex.strings.txt`, `nativecam-manifest.xml.txt`.
- REA setup: `build/inspiration/analysis/rea-opencode-dryrun.json`, `rea-opencode-setup.json`; backup `C:\Users\tawhi\.config\opencode\opencode.json.rea.backup`; pinned JAR `C:\Users\tawhi\.local\share\rea\android\jadx-headless-mcp-0.8.0-all.jar` (SHA-256 `4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372`).
