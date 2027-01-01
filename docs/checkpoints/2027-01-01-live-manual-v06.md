# January 1, 2027 · Manual controls during recording and V06–V07

[Current checkpoint](../CHECKPOINT.md) · [PERF-01B](2027-01-01-perf01b.md)

## Scope and status

January 1, 2027, 14:53–15:46 UTC+6 · Codex · Live manual controls PASS on the tested Pixel. V06 and V07 PARTIAL.

User reported inaccessible manual controls while recording and requested automatic progression to the next stage. Pixel 7 Pro, Android 17, portrait, temporary debug-signed dev.iris.one.qa 1.1.1-beta.1-qa. Testing on testing/iris1-camera-logic at 7405e0f plus working changes. This record covers the combined workspace, including concurrent edits to Viewfinder.kt, ViewfinderPolishTest.kt and VideoRecorder.kt. All evidence paths below are relative to build/device-qa/. Release remains on hold.

## Reproduction and implementation

- On PERF-01B QA SHA-256 `5E1768D336F74DBE6E4D36EBE81730C6125A8C8B8DA05E3AD557F2CD17261FC4`, manual-145337 showed that starting a take dismissed ISO. Tapping ISO again exposed no dial. The clip recorded with automatic exposure.
- Keep the same manual panel through preview and recording. Close setup panels when recording starts, reset on lens change or finalization, and send selection and dismissal through lambdas tied to current panel state. Setup stays locked. EV requires Auto ISO and shutter. The existing active lens and frame interval determine the available settings.
- ViewfinderPolishTest covers a dial kept open across Start, live edits, closing and reopening, stable framing and Stop. SessionEngineTest checks the controls flow, frame interval cap, exposure compensation, mode lock, single session and finalization.
- Intermediate QA SHA-256 `91E45F7CB2EA7132C87C9AC451F0C91FD6E8D924B8DF25A9A1B652DD3B975778`, live-check-150836. Clean Log confirmed ISO 2500, exposure 3,992,968 ns, focus 2.969563 diopters, AWB off and EV +10 steps after restoring AE. The 59.123 s file averaged 29.67 fps with a 293.655 ms maximum gap. Eight Compose tests passed. The subsequent camera revision keeps CONTROL_AE_TARGET_FPS_RANGE constant across Auto and manual requests while setting the manual sensor frame duration.

## Combined camera candidate

QA SHA-256 `DD2BD3E37CC8F123B191CF91AC3955D456EC044F0179453E9AE0394957C38B5C`. All takes below used 3840×2160 HEVC 10-bit, 30 fps, 50 Mbps requested, with AAC stereo. Hardware evidence comes from CAM_VERIFY Video TotalCaptureResult with recording=true and the matching MP4 inspections.

| Case | Evidence | Observation |
| --- | --- | --- |
| Clean Log with live edits | manual-152305, installed APK hash checked during concurrent run | ISO 500, exposure 3,992,968 ns, focus 2.969563 diopters, AWB off, then AE on and EV +10 steps. 55.593 s, 29.986 fps, maximum gap 62.377 ms. Inspection reported a one-frame shortfall. |
| V06 Clean Rec.709 | live-check-153704, iso.log, switch.log, shutter.log and saved.log | Opened ISO mid-take, stepped to 800 and switched from main to ultrawide. Lens confirmed via zoom, delta 33.354 ms. Shutter drag after switch produced ISO 799 and 3,993,605 ns with AE off. 28.392 s, 29.903 fps, maximum gap 66.922 ms. Inspection reported a three-frame shortfall, with 21.334 ms maximum audio packet gap. |
| V07 fast Stop and Home | live-check-153704, fast.log and home.log | Two subsequent takes finalized once each. 1.299 s with 39 frames and 4.231 s with 127 frames. Both had monotonic timestamps and maximum gaps below 34 ms. |
| RAW ISP Log with live edits | live-check-153957, start through saved.log | Opened ISO after Start. Auto ISO 320 to manual 2500, 3,992,968 ns shutter, AF off with focus from 0 to 2.9005 diopters, AWB off with gain changes, AE restored and EV +10 steps. 56.432 s, 1,693 frames, 30.001 fps, zero reported drops, 47.622 ms maximum gap. Thermal status 0 to 1. |

All five files had increasing video timestamps. The RAW preview averaged 30.018 swaps/s with 8 late swaps out of 1,695 intervals. The Clean Log presentation sample in manual-152305/clean.json matched 17 frames at 105.05 ms median and 122.03 ms p95 from source to presentation. These samples cover part of one take. Lighting and heat differed between runs. The measurements cannot isolate the effect of the FPS range change or establish sustained 4K30 performance.

## Build and cleanup

- Combined build `./gradlew assembleDebug :app:assembleQa :ui-viewfinder:assembleDebugAndroidTest testDebugUnitTest` succeeded in 5s with 247 actionable tasks, 1 executed and 246 up-to-date. Standalone `./gradlew assembleDebug` succeeded in 4s with 157 actionable tasks, 1 executed and 156 up-to-date. The wrapper needed access to the local Gradle cache after the sandboxed download failed.
- 211 JVM tests and 8 Python reporting tests passed. The 8 Compose tests ran on the intermediate UI build, before the final camera change. See live-check-150836/compose.txt. No emulator or other OEM tested in this pass.
- live-check-152338 and live-check-152800 ended before recording. The first found the phone busy and the second could not select the requested profile. Local driver for the subsequent checks is live_check_stage.py with --switch or --closed --raw-only.
- Removed verified QA media rows 26861, 26864 and 26867–26870 from these runs. Temporary QA and viewfinder test packages absent at close. Signed dev.iris.one last update stayed at 2026-12-30 22:18:38. No release, upgrade or commit.

## Handoff

This supersedes the PERF-01B request to start the manual and lens-switch checks. The tested SHA identifies the combined changes. Earlier results remain specific to their recorded builds. Keep release on hold. V06 still needs incompatible routes, tool and rotation checks. V07 still needs explicit microphone release and restart verification after an interruption. Forced camera loss was not exercised. Next run V08 with matched lighting and thermal conditions for Clean and RAW, including the 1080p control. The short recording authorization did not cover a five-minute stress take. Stop at severe heat. Follow the [test suite](../FULL_TEST_SUITE.md) for timing and audio evidence.
