# Iris1 overnight verification • December 15, 2026

## Stage 1 — Milestone 5B

The Pixel 7 Pro (Android API 37) ran the locally signed debug build over wireless ADB. The update used the existing debug signer and preserved app data. The build on `phase-5b-monitoring-creative` was committed as `1852286d8928f5eb3a105e5af4a7e244a1b097fb` from `cf98c49`. The working tree was clean after that commit.

`./gradlew testDebugUnitTest assembleDebug` exited 0. The closing run printed `BUILD SUCCESSFUL in 5s` with 145 actionable tasks, 1 executed and 144 up-to-date. All 102 unit tests passed, with zero errors or skips. The viewfinder boundary task passed. The app compiled with `DeviceLevelSensor.kt` and reported gravity sensor readings on the phone.

| Check | Observed CAM_VERIFY evidence | Result |
|---|---|---|
| HIST, ZEBRA, PEAK, LEVEL, GUIDE | All five flags active, 95 IRE, 3×3. Y/R/G/B sums 1.5992002 / 1.5992004 / 1.5992002 / 1.5992006 over 160×120. Roll −9.93° and pitch +3.87° changed with sensor samples. | Pass |
| 10 lens switches | Physical output 2 → 3 → 4 → 2 → 4 → 3 → 2 → 3 → 4 → 3 → 2. Each switch produced a new first capture result and GPU frame. | Pass |
| 1 s Log timelapse | AE and AWB locks true at frame 106. Six GPU submissions, six HEVC 10/10-bit frames, 1920×1080 at 24 fps, verified PTS, square pixels, mean/max luma 33.19/46.55. | Pass |
| Lighten | AE and AWB locked. GPU read back 54 frames in 3.243 s. JPEG 4080×3072, 3,161,275 bytes, EXIF 6 (90°), mean/max luma 45.19/81.11 in DCIM/Iris1. | Pass |
| 4K main lens | Output 2, 3840×2160 Clean GPU Rec. 709, 109 frames in 3.648 s, luma 16.92/41.61. | Pass |
| 4K secondary rear lens | Output 3, 3840×2160 Clean GPU Rec. 709, 98 frames in 3.280 s, luma 12.65/252.87. | Pass |
| Extra Rec. 709 timelapse | Six of six 10-bit frames at 24 fps, verified PTS, square pixels, both locks confirmed. Low light, mean/max luma 2.11/4.79. | Pass |
| Extra Additive | Reset restarted at frame 0, resume continued at 45, 96 frames read back. JPEG 4080×3072, EXIF 6, mean/max luma 64.05/229.58. | Pass |

Both 4K clips passed finished-file inspection with HEVC luma/chroma depth 10/10, density (1.0, 1.0), SAR 1/1, zero reported drops and stereo AAC at 48 kHz. The timelapses are silent. Light painting exports a rendered JPEG. Accumulated sensor-raw DNG export remains separate on the roadmap.

The battery readings spanned 26.1–32.3°C and 74–71%. The required blocks each ended with a confirmed process exit and screen sleep restored. ADB dropped on the first launch for the extra Rec. 709 check. The stop command failed while offline, so process exit was unconfirmed until the device reappeared on a new wireless port. I force-stopped the app immediately on reconnect and repeated the test. No AndroidRuntime fatal error appeared in the captured test logs. Process absence and stay-on value 0 were checked again before development resumed.

## Stage 2 — Milestone 6 integration

The shared camera contract went in first on phase-6-polish-presets. Three parallel tracks then implemented optical grouping and the preset store, the MediaStore and orientation bridge, and the viewfinder controls and review sheets. The session engine installs a complete preset after closing the previous camera owner. One queued gallery refresh can follow an in-flight metadata read during burst publication.

The integrated ./gradlew testDebugUnitTest assembleDebug gate exited 0 with BUILD SUCCESSFUL in 5s and 145 actionable tasks, 1 executed and 144 up-to-date. All 147 tests passed across camera-core (117), render-core (11), and ui-viewfinder (19). The UI boundary passed. This checkpoint includes the fixes for inactive timelapse cadence preservation and signed-zero pan bounds. Gradle runs were serialized after overlapping workers encountered an output-snapshot error.

The tests cover standalone and logical camera fixtures, optical grouping, atomic JSON replacement and recovery, preset adaptation, delayed preview surfaces, busy-session guards, gallery updates, readout formatting and bounded zoom. Hardware results follow separately.

## Stage 3 — Pixel regression checkpoint

The first soak completed all capture types. A subsequent build passed 151 tests, including four new DNG metadata and orientation cases. The latest gate at this checkpoint exited 0 in 1m 27s with 145 actionable tasks, 19 executed and 126 up-to-date.

| Check | First observed result |
|---|---|
| Lens groups and HUD | 0.6×, 1×, 4.8× and Front resolved from the hardware. ALL exposed 2 through 8. Both HUD states and 10 PHOTO plus 10 VIDEO switches produced real capture and GPU results. |
| DNG | 4080×3072. ISO 744 and 66,661,364 ns. DngCreator wrote tags into IFD0. The platform EXIF reader returned zero. A bounded fallback now reads those exact values and corrects unrotated DNG previews. |
| Long DNG | Requested 4 s. Sensor and DNG both measured 3.999893856 s at ISO 99. |
| Manual AEB | Three DNGs, zero drops, ISO 400. Sensor offsets 0, −2.00077 and +2.00019 EV. |
| Clean JPEG + Classic Film | 12,533,760 pixels changed. All five monitors active, live histogram Y sum 1.09327. JPEG re-encoding now keeps the source EXIF exposure and optics. |
| RAW S-Log3 | 3840×2160, Main10, SAR 1/1, 98 frames, 5 drops. Mean/max luma 24.98/38.02. |
| RAW HLG | Auto ISO 744 produced mean/max luma 0.141/2.4304. CAM_VERIFY logged `java.lang.IllegalArgumentException: Black verification frame for HLG_10BIT` and blocked publication. Manual ISO 6400 measured 6398 and passed the unchanged check with luma 2.84/116.83, 3840×2160, 120 frames, 10 drops, standard 6 and transfer 7. |
| Open Gate starter | 4080×3072 sensor input to 2560×1920 at 100 Mbps target, 122 frames and one drop. Equal horizontal and vertical scale 1.59375. |
| Clean GPU S-Log3 | 3840×2160, 102 frames and one drop. Edge and noise both 0, luma 39.00/51.07. All four verified clips had HEVC 10/10-bit video, square pixels and 48 kHz stereo AAC. |
| Timelapse | 1 s Log with AE/AWB locked. Six of six frames, zero drops, 24 fps, PTS verified, 10/10 bits, mean luma 28.31. |
| Lighten starter | 45 frames, locked AE and AWB, 3.011 s, 4080×3072 JPEG, EXIF 6 and mean/max luma 4.88/18.14. |
| Preset persistence | Saved Night Test, applied RAW Burst AEB, restored Night Test, force-stopped and reloaded identical JSON. A new process restored ISO 400, 50 ms, JPEG, Classic Film bake and all five overlays. The still measured 49,991,606 ns at ISO 400. A disposable preset was renamed and deleted. |
| Quick Review | DNG, JPEG and MP4 thumbnails and metadata verified. A baked JPEG showed ISO 400, 1/20 s, ƒ/1.85, 6.81 mm and 90°. Double-tap zoom 2× and pan were logged. Cancel kept the selected file. Confirm removed a separate disposable JPEG and restored the prior thumbnail. |

The low-light HLG rejection was a handled inspection failure. No AndroidRuntime crash was observed. The most recent test ended with the process absent, screen sleep enabled and the phone at Home. Candidate verification and the final retained-file inventory follow.
