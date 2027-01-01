> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: User-provided Helium transcript for qa-helium-20261231-174051.  
> Original SHA-256: `61981624d7b760d10c1ec185f115533f2fd12e50f7139460c36d2b42ee3dbbad`

Created run_m04_part2.py
Ran run M04 part 2 (tint, lenses, reopen, video, RAW vs ISP) · Exited with code 1
Ran check top activity and call state passively · Exited with code 1
Ran inspect p2_pre.xml nodes
Ran collapse shade and run M04 part 2 · Exited with code 1
Created run_priority3_controls.py

`run_m04_full.py` captured the full `3200K`/`5500K`/`6000K`/`6500K` WB matrix and lock availability checks before stopping on `TINT` button accessibility labels (`Decrease Tint` / `Increase Tint`).

Key verified results so far:
- **P1 M04 green/cyan cast still reproduces:** Every manual Kelvin setting on `key=2` logs `source=D55 reference=RggbGains(red=0.87200916, greenEven=1.0, greenOdd=1.0, blue=1.1985554)` vs real `auto=RggbGains(red=2.334288, greenEven=1.0, greenOdd=1.0, blue=1.5464226)`, driving `R/G` to `0.746–0.900` instead of `~2.33`.
- **P2 lock availability regression on both-manual:** Auto+WB (`LCK` enabled), ISO-only (`AF` enabled), and MF-only (`AE` enabled) behave properly, but setting **both** `ISO=80` and `MF=1.135266` (`aeMode=OFF, afMode=OFF`) left `LCK` (`AE/AF lock`) showing `enabled=true`.
- Also noted the `5500K` arc readout vs `6000K` highlighted tick position.

Waiting for `run_m04_part2.py` (tint, lens switches, reopen, video WB, RAW vs ISP comparison, and single DNG check) to complete.

Checked task Collapse shade and run M04 part 2

`run_m04_part2.py` is progressing cleanly and has completed tint, lens-switch, reopen, and video WB checks (`m04_auto_again` reached at 91% battery). Waiting for the RAW vs ISP photo preview comparison and single DNG capture to finish.

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

Analyzed raw_vs_isp_RAW_1__thumb.png
Analyzed raw_vs_isp_ISP_1__thumb.png
Analyzed raw_vs_isp_ISP_Front_thumb.png
Ran check ADB status and M04 part 2 WB telemetry
Ran inspect pulled DNG metadata and thermal state

M04 and RAW vs ISP photo preview comparison completed:
- **P1 M04 (`source=D55`) confirmed across all 4 optical lenses** (`key=2`, `key=3`, `key=4`, `key=8`): every lens uses `reference=RggbGains(0.86–0.89, 1.0, 1.0, 1.17–1.23)` instead of the sensor's actual `AUTO` gain scale, producing severe green/blue casts on all manual Kelvin presets. Tint steps work monotonically (`-6`: `G=1.1588`, `0`: `G=1.1468`, `+6`: `G=1.1349`), gains hold steady on identical requests, and reopening resets WB to `AUTO`.
- **P2 RAW vs ISP preview brightness at matched exposure:** `1×` (`ISO 62, 1/33s`, `postRawBoost=100`): RAW `mean_luma=66.61` (`p50=49.8`, `sh_std=10.37`) vs ISP `118.68` (`p50=118.7`, `sh_std=5.58`). `0.6×` (`ISO 103/104, 1/33s`, `postRawBoost=117`): RAW `76.58` vs ISP `141.72`. `4.8×` (`ISO 286, 1/19s vs 1/18s`, `postRawBoost=796`): RAW `124.90` vs ISP `161.76`.

Waiting for the single DNG pull/inspection and pre-V08 thermal reading to finish.

Ran close camera to cool phone and inspect AVDs/DNG logs
Ran start API 37 emulator for B04/B05
Ran check Pixel 7 Pro thermal cooldown
Ran check device log anomalies, emulator boot, and thermal
Created run_emulator_b04_b05.py
Ran check Pixel thermal and emulator boot status
Ran run V08 video and P010 timing suite on Pixel · Exited with code 1
Ran run B04/B05 permission tests on API 37 emulator

DNG verification completed cleanly (`IRIS_1798718193246.dng`, `25,107,212 B`, `4080×3072`, `GBRG` CFA `[1,2,0,1]`, `ISO 64`, `0.02999143 s`, `Orientation=6`, `WhiteLevel=1023`, `dngDirect=true`). Global log check so far shows `0` `0x505`, `0` GL errors, `0` ANRs, `0` fatal exceptions, and `0` `Reader busy` warnings.

After cooling the Pixel 7 Pro from Thermal Status 4 (`47.9°C`) back down to `VIRTUAL-SKIN 41.9°C` (`Status 2`), I started two parallel suites on strictly scoped targets:
- Pixel 7 Pro: `run_priority2_v08.py` (V08 100 Mbps Rec.709 10-bit clips, `P010 timing`, buffer counts, quick stop, live lens switch, Log timelapse, and extended A09).
- API 37 emulator (`emulator-5554`): `run_emulator_b04_b05.py` (B04 camera permission denial/retry/recovery and B05 mic denial/photo continuity).

Edited run_emulator_b04_b05.py
Ran re-run B04/B05 on API 37 emulator with exact buttons

Updated `run_emulator_b04_b05.py` to tap the exact `ALLOW CAMERA` and `OPEN APP SETTINGS` buttons and grant Camera through Android Settings UI rather than `pm grant`. Running alongside V08 on the Pixel 7 Pro.

Analyzed b04v2_08_recovered_thumb.png
Analyzed b05v2_03_after_mic_deny_thumb.png
Analyzed b05v2_02_mic_prompt_thumb.png
Analyzed emu_camera_v2.log:L1-100
Checked task Run V08 video and P010 timing suite on Pixel
Ran check V08 progress and inspect emulator B05 video XML
Ran complete B05 mic retry check and stop emulator
Ran read P010 timing and GL telemetry for raw_4k30_cool_1
Created run_v08_fast.py
Ran run remaining V08 clips and A09 without Wi-Fi pulls
Created run_remaining_regressions.py

Completed both API 37 emulator permission cases and shut down the emulator cleanly:
- **B04 (PASS):** Fresh launch → deny #1 → `ALLOW CAMERA` → deny #2 → `OPEN APP SETTINGS` → granted Camera in Android Settings UI → single camera session (`opening_count=1`), live preview restored, `0` crashes. Synthetic camera `key=10` cleanly hid unsupported `ISO`/`SS`/`WB` controls.
- **B05 (PASS for mic flow; separate synthetic-camera DNG failure found):** Tapping `VIDEO` triggered the mic prompt; denying returned cleanly to `PHOTO` (`0` crashes, `0` phantom files). Retrying and allowing opened `VIDEO` with live audio meters. **Defect (emulator synthetic camera `key=10`):** capturing DNG threw `java.lang.IllegalArgumentException: Missing metadata fields for tag BaselineExposure (c62a)` in `DngCaptureWriter.kt:160` (`postRawBoost=null`).

On the Pixel 7 Pro, `raw_4k30_cool_1` already finished recording (`18.90 fps`, `frames=196`, `rejected=116`, `codecDrops=0`, `audioEndDeltaUs=51095`):
- `P010 timing`: **`async=true`**, `meanIssueMs=1.66 ms`, **`meanMapMs=24.35 ms`**, **`meanSinkMs=10.11 ms`** (plus `meanUploadMs=14.15 ms`, `meanDisplayMs=2.32 ms`, total `meanFrameMs=52.41 ms`).

Waiting for `run_v08_fast.py` (remaining V08 clips, quick stop, Open Gate, 1080p paths, Clean GPU, live lens switch, Log timelapse, and extended A09) to finish.

Checked task Run remaining V08 clips and A09 without Wi-Fi pulls
Ran summarize completed V08 clips so far · Exited with code 1
Ran print V08 clip metrics collected so far

`run_v08_fast.py` is running smoothly on the Pixel 7 Pro (`PID 16528` steady). Completed `RAW_ISP 4K30` clips so far all show `async=true` double-buffered P010 with `meanMapMs` (`23.4–31.6 ms`) dominating alongside `meanUploadMs` (`13.4–19.5 ms`) and `meanSinkMs` (`9.7–11.9 ms`):
- `cool_1`: `18.90 fps`
- `cool_2`: `17.15 fps` (status 3)
- `cool_3`: `16.74 fps` (status 3)
- `warm`: `16.00 fps` (status 3)

Waiting for quick stop, Open Gate, 1080p paths, Clean GPU, live lens switch, Log timelapse, and extended A09 to complete.

Ran summarize full V08 and A09 telemetry results
Ran run Priority #3 controls, dials, bitrate, rotation suite
Analyzed output.txt:L1-90

`run_v08_fast.py` completed cleanly (`PID 16528 → 16528`, `0` `codecDrops`, `0` non-RGB10 errors in 10× A09 rounds). Key `P010 timing` results:
- **`CLEAN_GPU 4K30` improved sharply with `async=true`:** `meanEncodeMs` dropped from `32.83 ms` (prior run) to **`15.29 ms`** (`meanMapMs=4.32 ms`, `meanSinkMs=9.22 ms`), lifting cadence to **`29.80 fps`** (`2` drops, even at thermal status 3). Live lens switch (`1× → 0.6×`) held `28.23 fps`.
- **`RAW_ISP 4K30` remains stalled on GPU readback + RAW upload:** `16.00–18.90 fps` across 4 clips (`async=true`, `meanIssueMs=1.09–1.80 ms`, **`meanMapMs=23.43–31.56 ms`**, `meanSinkMs=9.72–11.95 ms`, `meanUploadMs=13.40–19.47 ms`). `RAW_ISP Open Gate` measured `21.81 fps`.
- **`RAW_ISP 1080p30` (`async=false`) at thermal status 3:** dropped to `25.30 fps` (`meanIssueMs=21.89 ms`, `meanUploadMs=13.59 ms`). `CLEAN_GPU 1080p30` locked at `30.00 fps` (`0` drops).

Waiting for `run_priority3_controls.py` (portrait JPEG/zebra dials, bitrate validation, rotation, resize, keyboard, and compact font scaling) to complete.

Checked task Run Priority #3 controls, dials, bitrate, rotation suite
Ran run remaining regressions (P05, M01, M02, V04, R01) · Exited with code 1
Analyzed p3_jpeg_dial_portrait_thumb.png
Analyzed p3_zebra_dial_portrait_thumb.png
Analyzed p3_br_empty_thumb.png
Analyzed p3_jpeg_dial_resize_compact_thumb.png
Analyzed p3_jpeg_dial_rot90_thumb.png
Analyzed p3_jpeg_dial_rot270_thumb.png
Analyzed p3_settings_compact_rot90_thumb.png
Analyzed p3_vf_compact_f1_6_thumb.png
Analyzed p3_br_zero_thumb.png
Analyzed p3_br_high_thumb.png
Analyzed p3_br_decimal_75_5_thumb.png
Analyzed 01d_jpeg_quality.png

`run_priority3_controls.py` finished cleanly (`vf_compact_font_1.0/1.3/1.6`, rotation, resize, keyboard, and bitrate recovery all checked). Key visual and accessibility findings:
- **P2 regression — Portrait `JPEG quality` and `Default zebra threshold` dial sheets clip `APPLY` off the bottom edge:** The button is now horizontally centered, but vertically pushed below the viewport in both normal portrait and compact resized sheets (only the top yellow arc of the button is visible).
- **P2 — `Apply bitrate` accessibility node still reports `enabled=true` on invalid input** (`""`, `"0"`, `"9999"`), despite `clickable=false`, dimmed visual state, inline red error, and no invalid write. Valid decimal `75.5` enabled `APPLY` and saved `75.5 MBPS`.
- **Compact `360dp` + `1.6×` font scale viewfinder** (`p3_vf_compact_f1_6_thumb.png`) fits cleanly with zero overlap/clipping (gracefully drops `ISO` from the compact top bar; `10-BIT` thumbnail badge slightly touches both rounded edges).

Waiting for `run_remaining_regressions.py` (`P05` button/volume/Home cancellations, `M01`, `M02`, `V04` S-Log3, and `R01`/`R02` presets sheet) to finish.

Created run_remaining_v2.py
Ran run remaining regressions v2 (P05, M01, M02, V04, LAPSE, R01)

`run_remaining_regressions.py` exited early because `Self-timer` cycles `OFF → 2S → 5S → 10S` on tap rather than opening a picker dialog. Launched `run_remaining_v2.py` to cycle the timer properly and complete `P05` (button/volume/Home cancellations), `M01`, `M02`, `V04` (S-Log3), `LAPSE` Log timelapse, and `R01`/`R02` presets.

Checked task Run remaining regressions v2 (P05, M01, M02, V04, LAPSE, R01)
Analyzed remaining_v2_results.json:L1-85

`run_remaining_v2.py` has completed `M01` (PASS: `iso_only` hit exact `400`/`500`, `ss_only` capped preview exposure at `33.33 ms` while holding `186`/`187` ISO, `both_manual` hit exact `250`). The `P05` `5S` cancel checks ran out of the 5-second window during the wireless `dump_ui`/`screencap` round-trip (`timer_mid_texts` was down to `2s`), so I'll re-run those three cancels using the `10S` timer with immediate cancellation after `run_remaining_v2.py` finishes `M02`, `V04`, `LAPSE`, and `R01`/`R02`.

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

[Helium service error, connection details omitted]

Analyzed remaining_v2_results.json:L1-368
Analyzed r2_v04_slog3_thumb.png
Analyzed r2_r01_sheet_thumb.png
Created run_p05_and_r06_cleanup.py
Ran run P05 10S cancels and R06 safe cleanup · Exited with code 1
Ran check connected ADB targets
Ran check mDNS, scan device.log globally, and list created files
Ran reconcile V08 counts, bitrate XML, dial bounds, and preset logs
Ran extract exact Inspection metrics for all 12 MP4 clips
Created FULL_REPORT.md

Release decision: **HOLD**. No application source files, Git history, or signed beta `dev.iris.one` were modified.

Full report with exact telemetry, tables, screenshots, and cleanup ledger:
[FULL_REPORT.md](../qa-helium-20261231-174051/FULL_REPORT.md)

### Build & Host QA
- Verified `app/build/outputs/apk/qa/app-qa.apk` SHA-256: `A2BA12FAC1691F652BDC7BD8513BD44B915769161563AFFE5549A29269CC69B9` (debug signer `AB149B15…` matched existing `dev.iris.one.qa`; updated in place, `dev.iris.one` untouched).
- Host QA (`scripts/iris_qa.py`): **PASS** — `BUILD SUCCESSFUL in 2m 23s`, **`202/202` JUnit passed** (`0` fail/error/skip), **`28` lint warnings** (`0` errors, `0` new warnings). Output: [REPORT.md](../20261231T114035788653Z/REPORT.md).
- Global physical `device.log` (`3,582` lines): **`0` `0x505`**, **`0` GL errors**, **`0` ANRs**, **`0` fatal exceptions**, **`0` `Reader busy`**, **`0` `RAW photo preview unavailable`**, **`0` alloc/direct fallbacks**, `37` expected `RGB10 → P010` negotiations.

### Prioritized Findings for Codex
1. **P1 — `M04` manual WB green/cyan cast persists on all 4 optical lenses:** Every lens logs `source=D55` using `daylightGains` (`R≈0.86–0.90, G=1.0, B≈1.17–1.25`) instead of the sensor's actual `AUTO` gain scale (`R≈1.13–2.62, G=1.0–1.13, B≈1.00–2.41`), e.g. `key=2` `5500K` submits `R=1.000, G=1.147, B=1.374` (`R/G=0.872` vs `AUTO 2.334`). Tint steps work monotonically (`-6`: `1.1588`, `0`: `1.1468`, `+6`: `1.1349`), identical requests hold steady gains, and reopening resets to `AUTO`.
2. **P1 — `V08` `RAW_ISP 4K30` remains `16.00–18.90 fps` despite `async=true` P010:**
   - **`CLEAN_GPU 4K30` jumped to `29.80 fps` (`2` drops)** with `meanEncodeMs=15.29 ms` (down from `32.83 ms`, `meanMapMs=4.32 ms`). Live lens switch (`1× → 0.6×`) held `28.23 fps` (`maxGap=326.99 ms`, matching `deltaUs=326982`).
   - **`RAW_ISP 4K30`** stays stalled on GPU readback + upload (`meanMapMs=23.43–31.56 ms`, `meanUploadMs=13.40–19.47 ms`, `meanSinkMs=9.72–11.95 ms`, `meanFrameMs=52.41–61.90 ms`). Open Gate: `21.81 fps`.
   - **`RAW_ISP 1080p30`** (`async=false`) dropped to `25.30 fps` at thermal status 3 (`meanIssueMs=21.89 ms`). `CLEAN_GPU 1080p30`: `30.00 fps` (`0` drops).
   - All 12 clips: `codecDrops=0`, `ptsMonotonic=true`, `audioEndDeltaUs` `+51.09` to `+73.70 ms`, exact `encodeAttempts == submitted == frame-count`.
3. **P2 — `RAW` photo preview brightness vs `ISP` at matched exposure:** `1×` (`ISO 62, 1/33s`, `postRawBoost=100`): RAW `mean=66.61, p50=49.8, sh_std=10.37` vs ISP `mean=118.68, p50=118.7, sh_std=5.58` (video `RAW_ISP` brightness improved substantially: `70.1–95.8` vs `98.4–111.0`).
4. **P2 — Portrait `JPEG quality` & `Default zebra threshold` dial sheets clip `APPLY` off the bottom edge:** Horizontally centered now, but text nodes `'APPLY 98%'` / `'APPLY 95 IRE'` have `bounds=[0,0][0,0]` (`[2299..2340]`, `41 px` tall container). Compact resize shows only `11 px` of text.
5. **P2 — `LCK` stays `enabled=true` when BOTH `ISO` and `MF` are manual:** `Auto`, `Auto+WB` (**fixed**), `ISO-only` (`AF`), and `MF-only` (`AE`) are correct, but `ISO=80` + `MF=1.135266` (`aeMode=OFF, afMode=OFF`) reverted `LCK` to `AE/AF lock`, `enabled=true`.
6. **P2 — `Apply bitrate` accessibility semantics:** Outer `Apply bitrate` node reports `enabled=true, clickable=false` on **all** inputs (`""`, `"0"`, `"0.5"`, `"9999"`, and valid `"75.5"`), indicating `contentDescription("Apply bitrate")` sits on a non-clickable wrapper. Visual disable, inline error, no invalid write, and valid `75.5 MBPS` save all work.
7. **P2 (API 37 emulator `key=10`) — `DngCaptureWriter.kt:160` throws `Missing metadata fields for tag BaselineExposure (c62a)`** when `postRawBoost=null` on virtualscene camera `key=10`.
8. **P3 polish:** `5500K` WB arc highlights `6000K` tick; `MF` `0.105m` slightly overlaps right arc tick; `10-BIT` badge on compact `1.6×` review thumbnail touches rounded edges.

### Passed / Confirmed Cases
- **A09 (ext.):** `10/10` `4K VIDEO ↔ PHOTO` + font scale (`1.0/1.3/1.6`) rounds, `PID 16528 → 16528`, `0` non-RGB10 errors.
- **M01 / M02 / V04 / V06 / P01 (Pixel DNG) / R01 (save):** All passed (`S-Log3` `maxError=0`, `DNG` `4080×3072` `GBRG` `ISO 64` `0.02999143 s` `dngDirect=true`, live switch `2 → 3`).
- **Emulator B04 / B05 (`Medium_Phone_API_37.0`):** Both passed (cleanly shut down afterward).
- **Controls:** `MF` arc uses meters throughout (`∞`–`0.105m`); compact `360dp` + `1.6×` viewfinder fits cleanly.

### Pending Cleanup & Unfinished Checks
The Pixel 7 Pro disconnected from wireless ADB right after `run_remaining_v2.py` finished (`adb mdns services` empty). System display settings (`font_scale=1.0`, `wm size reset`, `user_rotation=0`, `accelerometer_rotation=1`) were already restored. On reconnect, run run_p05_and_r06_cleanup.py (`qa-helium-20261231-174051/run_p05_and_r06_cleanup.py`) (update `SERIAL`) to:
- Finish `P05` `10S` timer cancels (button/volume/Home),
- Delete saved preset `HeliumQATest`,
- Restore `dev.iris.one.qa` `Default video bitrate` to **`50 MBPS`**,
- Remove the exact `17` files created in this run (`5` DNGs + `12` MP4s listed in `FULL_REPORT.md`).

Still unverified/blocked: bright-scene `P04`, `G03`, `R02`, duplicate `.cube` picker reuse, `LAPSE` 10-bit Log re-verification, `B03` (no prior debug-signed QA APK), and `B08` (API 37 only).
