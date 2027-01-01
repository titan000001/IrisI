# January 1, 2027 · Viewfinder and preview measurements

[Current checkpoint](../CHECKPOINT.md) · [Combined qualification checklist](2026-12-31-combined-qa.md)

## Scope

Working tree based on `7405e0f`. Preserve existing uncommitted work. The user requested a larger preview, lighter controls, consistent pickers and hardware checks. Keep the Pixel on Home between tests, preserve the installed beta, and use `dev.iris.one.qa` only for temporary device testing.

## Earlier candidates

- VF-01, QA SHA-256 `A4F08C2C2772C8CA4AAE62DAC722222E3E3C06FF78C2145B048994AEF37725AE`: Pixel 7 Pro, Android 17. SurfaceFlinger measured 1080 × 1440 photo and 1080 × 1920 video in portrait. The photo and video logs contain TotalCaptureResult records. Evidence: `build/device-qa/vf01/`. Six Compose tests passed. Both temporary packages removed.
- VF-02: manual labels, standalone icons, reduced borders, translucent controls. Six Compose tests passed before the bracket selection test was added. No APK hash recorded for this intermediate UI test. Do not transfer the result to the latest APK.
- Rendering: added preview swap timing, reused matrix storage, skipped identical shading maps, and limited histogram-only offscreen draws to readback frames. AEB: explicit frame count and exposure step choices, requested sequence readout, and cancellation when a previously selected bracket becomes unsupported.

## Combined qualification

VF-02 QA `6875068863C175D18FAF3AFA569F09445497FF6C8E35E58CC62DBA85087F3AFE`, before frame-gap instrumentation: `./gradlew assembleDebug :app:assembleQa :ui-viewfinder:assembleDebugAndroidTest testDebugUnitTest` succeeded in 3m 1s (247 tasks, 27 executed, 220 up-to-date). 205 JVM and 7 Compose tests passed. Pixel 7 Pro: 3840×2160 render plan with histogram enabled, Clean Rec.709 29.85–29.97 swaps/s, Clean Log 29.63–30.01, RAW ISP Log 29.76–30.06. Video TotalCaptureResult reported 30 fps requested and 33,337,750 ns frame duration. RAW ISP used a 4080×3072 paired sensor input. These windows have no frame-gap measurements. Home sent and both temporary packages removed. Local screenshots may include personal content; keep private.

Review `build/device-qa/vf02/verify.log` with `python scripts/preview_report.py build/device-qa/vf02/verify.log`. Compare only like modes, profiles, sizes, monitoring settings and thermal conditions. Swap rate is a GL submission measurement. Check capture timestamps separately. Use actual file inspection for recording FPS. No sustained recording, power improvement, or release qualification is established by a preview run.

Still open: matched RAW brightness, sustained 4K30 RAW ISP and Clean recording, API 37 emulator recovery, audio route persistence, independent stabilization and signed upgrade verification.

## Recording-specific viewfinder lag

RAW ISP Log follow-up, `build/device-qa/record-003855/raw.log`, same recording candidate as Clean below. `TotalCaptureResult` confirmed recording at a requested 30 fps. 3840×2160 HEVC 10-bit, 50 Mbps requested, 11.751 s. Preview 30.06 swaps/s, maximum swap interval 47.08 ms and source interval 33.71 ms. MP4 29.87 fps, max delta 33.71 ms, monotonic timestamps, 351 submissions and 351 encoded frames, inspection passed. Estimated shortfall two frames versus nominal duration; no GL rejects or codec drops. Verified QA ownership, removed clip and temporary package, confirmed Home. Short clips do not establish sustained behavior. Measure presentation intervals and input-to-screen delay across a longer take before attributing hitches to the encoder.

The user's symptom occurs while recording. Idle results above do not establish recording performance. On the recording candidate `18FD10961FEE1DF27B2AAB0D6956E848C844CE4D0BDD7AD74C9C59EE31188976`, the renderer queues the live image before encoder submission. RecordingPreview measures completed EGL swaps over the take, including the transition from the previous idle swap for maximum gaps. It cannot determine panel presentation latency or how often the worst gap recurs. No equivalent pre-change measurement is available.

`./gradlew assembleDebug :app:assembleQa testDebugUnitTest`: BUILD SUCCESSFUL in 1m 34s, 216 actionable tasks: 16 executed, 200 up-to-date. 207 JVM tests passed. Five Python reporting tests passed. `./gradlew assembleDebug`: BUILD SUCCESSFUL in 8s, 157 actionable tasks: 1 executed, 156 up-to-date.

- Clean GPU Log, `build/device-qa/record-003457/clean.log`: recording=true, 3840×2160 HEVC 10-bit, 50 Mbps requested, 11.717 s. Preview 29.93 swaps/s, longest interval 54.39 ms vs 34.34 ms source. MP4 29.87 fps, max delta 34.34 ms, timestamps monotonic, 350 submissions and 350 encoded frames. Inspection estimated a two-frame shortfall versus nominal duration; GL reported zero codec drops. Test clip verified by name, path and QA owner and removed. Pipeline picker selection failed after the take, requiring a separate RAW run.
