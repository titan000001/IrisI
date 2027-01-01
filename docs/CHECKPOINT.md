# IrisI • Resume here

Read [the project philosophy](../PROJECT_PHILOSOPHY.md) for product intent and feature design guidance. [The documentation record](checkpoints/2027-01-01-project-philosophy.md) records its scope and validation.

**January 1, 2027 · Release on hold · [Circular Iris handoff & QA checklist](checkpoints/2027-01-01-iris-circular-handoff.md) · [MereFrame-inspired UI redesign](checkpoints/2027-01-01-ui-redesign.md) · [Inspiration options, multi-codec, scopes & Pixel verification](checkpoints/2027-01-01-inspiration-options.md) · [Live manual controls and V06–V07](checkpoints/2027-01-01-live-manual-v06.md) · [PERF-01B active recording](checkpoints/2027-01-01-perf01b.md) · [Prior viewfinder measurements](checkpoints/2027-01-01-viewfinder.md)**

> **Release `1.1.1` (`versionCode=4`):** Branch `testing/1.1.1-apk-inspiration` — signed `app-release.apk` SHA-256 `268979D3AF9D0913A89399D01084C3A25D442BC64C16BC92733DC728A0A13B45` (cert SHA-256 `cbb4e7e4654010930a0ef3ef70d27cff0fa479abaf6ba3c74a8d209563ee17df`, verified via `apksigner` & `:app:lintVitalRelease`). `./gradlew assembleDebug :app:assembleQa testDebugUnitTest` passed (**230/230** JVM tests, 44 suites, `:ui-viewfinder:verifyViewfinderBoundary`). Frozen QA APK `build/device-qa/candidate-E0186BA76361.apk`. See [README.md](../README.md) and [2027-01-01-iris-circular-handoff.md](checkpoints/2027-01-01-iris-circular-handoff.md) for full details and the warm-start `Thermal Status 3–4` endurance caveat.

The January 1 record supersedes the December 31 handoff for viewfinder work. The older camera qualification results below remain open until reproduced on the combined build.

- **Latest Pixel checks** — Frozen QA SHA-256 `EAFF…` passed manual Clean/RAW regression, ~3 min Clean sustained (29.98 fps), lens switch, fast start/stop and Home backgrounding. Cooled-start sustained RAW still fell to 29.15 fps (168 dropped frames / 166 GL rejects) after thermal status 2 at 142 s; warm-start RAW fell to 27.79 fps. Sustained RAW 4K30 optimization is the next engineering priority. [Helium round three](checkpoints/archive/qa-helium-r3-20261231-201617/FULL_REPORT.md) remains the earlier broad Pixel and emulator baseline.
- **Workspace** — `testing/iris1-camera-logic` on `7405e0f1339c31dbc11fd8461c67634ed8b1d05e` plus uncommitted changes. Preserve tracked and untracked work, including `RawPhotoPreview.kt`, `IrisTokens.kt` and `LutPalettes.kt`. The commit alone cannot identify the tested build.
- **APK inspiration analysis** — [MereFrame, MotionCam and NativeCamera video/UI comparison](inspiration/2027-01-01-apk-video-ui-analysis.md). Derived original changes implemented: encoder realtime priority + two-frame latency hints in `EncodedVideoProbe`, monotonic timestamp gate (`TrackTiming`) with muxer skip/log, and end-of-take encoder summary in `VideoRecorder.Tracks`. UI pass adds disabled-reason semantics and recording/capture lock reasons to video, audio, pipeline and lens controls (`IrisPillButton`, `IrisIconButton`, `IrisRadioRow`, `VideoPills`, `AudioPill`, `VideoSourcePills`, `LensSelector`), an explicit resolution-shortcut guard, and a video-only storage-per-minute estimate in `BitratePicker`. Build gate passed: `./gradlew assembleDebug testDebugUnitTest` BUILD SUCCESSFUL in 1m 39s, 180 actionable tasks: 13 executed, 167 up-to-date; 220 JVM tests, 0 failures/errors/skipped (2 new `ViewfinderStatusTest` cases). Debug APK SHA-256 `7B09ED7A20DF080DE54EAF6D009C66CC9BF086598B3FEC57D4B448D381FDB4CD`. No device QA for this pass; encoder hints/summary, UI semantics and the existing uncommitted RAW async `P010Output` edit remain unverified on device. Signed beta and frozen QA candidate untouched.
- **Records** — [User feedback, engineering decisions, APK hashes and test history](checkpoints/2026-12-31-history.md) · [Combined retest checklist](checkpoints/2026-12-31-combined-qa.md) · [Full case definitions](FULL_TEST_SUITE.md)

## What remains open

| Priority | Last observation | Next evidence needed |
| --- | --- | --- |
| P1 · Emulator preview | RAW upload stalled for over 12 seconds. RGB8 fallback failed with EGL `0x3003`. The Pixel did not reproduce this. | Capture first-frame and fallback logs, then check missing DNG metadata recovery, JPEG and B05 recording. |
| P1 · Physical RAW 4K30 | Three sustained 3840×2160 clips reached 27.13–28.49 fps. Open Gate and 1080p each reached 29.77 fps. | Compare file timestamps, drops, heat and Clean GPU controls on the combined build. |
| P2 · RAW photo brightness | R2 main-lens median was 49.8 RAW versus 118.7 device preview. R3 changed the photo curve. | Repeat matched exposures across lenses. R3 video appearance does not establish photo brightness. |
| P3 · Bottom actions | JPEG Apply overlaps gesture navigation. Preset confirmation sits flush at the bottom. Zebra remains unchecked. | Recheck the redesigned sheets at compact width, larger text and in both orientations. |

R3 passed all 202 host tests with 28 lint warnings. Helium also verified the manual white balance correction, lock and bitrate accessibility states, several dial and badge fixes, and ten mode-switch cycles. These results apply to the R3 APK only.

## Device state recorded at R3 close

**The [old handoff](HELIUM_QA_HANDOFF.md) predates R3. Its cleanup list is closed.** Helium removed 17/17 R2 and 8/8 R3 media fixtures and matched the 133-file baseline. Do not replay old cleanup scripts or use that count as a future deletion rule. The QA bitrate was restored to 50 Mbps, timer off, signed beta untouched, emulator shut down. The only reported residual fixture was the QA preset `HeliumQATest`. Its confirmed deletion remains part of R02.

## Keep the record current

For each new feedback batch, implementation pass, interrupted run or completed QA run, save a dated [checkpoint](checkpoints/TEMPLATE.md) and link it here. Give concurrent sessions separate filenames. Preserve previous results, mark superseded instructions explicitly and record the exact APK hash before carrying any result forward. Keep full-size images local. Use thumbnails under 1,000 pixels on the long edge in chat.

The [archive](checkpoints/archive/) preserves Markdown reports and feedback independently of the generated build directory. Raw logs, media, dumps and ledgers remain local under `build/iris-qa/`. See the [history](checkpoints/2026-12-31-history.md) to locate a specific run.
