> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: User-provided Helium transcript for physical-7405e0f.  
> Original SHA-256: `a99f53058b9a0a9067442ecc130e3eef905f50d9de29ddc3ed06190155245a9f`

Ran inspect phone state, APK, and telemetry
Ran check runner resume, PID, UI, and thermals
Analyzed output.txt:L80-138
Analyzed metadata.py:L1-35
Analyzed measure.py:L1-17
Analyzed assess.py:L1-6
Created qa.py
Ran launch Iris1 and capture initial state
Analyzed resume-20261231.png
Analyzed resume-20261231-launch.log:L1-60
Ran open Timelapse mode and inspect settings
Ran enumerate Timelapse configuration options · Exited with code 1
Ran enumerate Timelapse configuration options

Waiting for the Timelapse options enumeration command (`task-65`) to finish before starting the C01 Timelapse captures.

Created run_c01.py
Ran execute C01 Timelapse tests and validation
Analyzed A09-check.txt:L1-4
Analyzed A04-expanded.json:L1-14
Analyzed B01.json:L1-69
Analyzed lint-diff.json:L1-410

`C01` Timelapse tests (`run_c01.py`, `task-71`) are running on the Pixel 7 Pro: a 1 s / 10-bit Log / 24 fps / 50 Mbps take (≥ 12 frames), custom bitrate validation (`0`, empty, `200`), a 2 s / Rec. 709 / 30 fps / 25 Mbps take, and restoring Timelapse defaults. Waiting for completion.

Analyzed C01-bitrate-validation.json:L1-55
Analyzed C01-run1-1s-log-24p.log:L1-36
Analyzed C01-run2-2s-rec709-30p-25m.log:L1-36
Analyzed C01-summary.json:L1-120
Ran test Timelapse invalid bitrate Apply behavior

Waiting for Timelapse invalid bitrate validation (`task-85`) to finish.

Ran record C01 PASS and inspect Light Paint UI
Created run_c02_c03.py
Ran run C02 Additive and C03 creative recovery tests

Running `C02` (Additive Light Paint) and `C03` (Reset during capture/pause and backgrounding during locking/saving for both creative modes) in `task-95`. Waiting for completion.

Analyzed C03-creative.log:L1-172
Analyzed C03-creative.log:L1-172
Ran check timelapse bitrate history and logcat buffer
Ran diagnose Timelapse bitrate 75 Mbps jump
Ran inspect Timelapse bitrate dialog XML bounds
Canceled start continuous CAM_VERIFY logcat capture
Ran check exact bitrate value after each invalid Apply
Ran check exact events between 50 and 75 Mbps · Exited with code 1
Ran print events 554-588
Ran inspect checked radio items in bitrate dialog
Ran record C02/C03 verdicts and repro 75 Mbps jump

Waiting for the `C02`/`C03` verdict updates and the `75 Mbps` Timelapse bitrate jump repro check (`task-118`) to finish.

Created run_ui_part1.py
Ran inspect Settings, U05 Tools/HUD, and U02 panel cycling

Running `run_ui_part1.py` (`task-124`) to enumerate Settings, exercise `U05` (Monitoring Tools, Torch, Pro status HUD), and exercise `U02` (panel cycling, Back dismissal, outside tap vs second tap focus). Waiting for completion.

Created run_ui_part2.py
Ran run U05 overlays, U02 Back, U03 keys, and U04 diagnostics · Exited with code 1

Running `run_ui_part2.py` (`task-130`) for `U05` overlays/HUD, `U02` format-stays-open and nested Back dismissal, `U03` keep-awake and volume/focus keys, and `U04` Settings hardware diagnostics. Waiting for completion.

Edited run_ui_part2.py
Ran run updated UI part 2 (U05/U02/U03/U04) · Exited with code 1

Running updated `run_ui_part2.py` (`task-136`) across `U05`, `U02`, `U03`, and `U04`. Waiting for completion.

Created run_ui_part3.py
Ran run U03 keys and U04 Settings persistence/diagnostics · Exited with code 1

Running `run_ui_part3.py` (`task-142`) for `U03` volume/focus/camera keys and `U04` Settings hardware diagnostics and persistence across restart. Waiting for completion.

Edited run_ui_part3.py
Ran complete U03 keys and U04 Settings diagnostics/persistence

Running updated `run_ui_part3.py` (`task-148`) for `KEYCODE_FOCUS`, `KEYCODE_CAMERA`, `Haptic dial feedback`, and `U04` Settings diagnostics & restart persistence. Waiting for completion.

Created run_b06_b07_u01.py
Ran run B06, B07, U01, and Video format check · Exited with code 1

Running `run_b06_b07_u01.py` (`task-154`) for `U02` Video format row check, `B06` (3× cold launch HUD on/off + QS tile), `B07` (10× Home/resume + background release), and `U01` (4 orientations + `font_scale=1.3`). Waiting for completion.

Ran verify phone settings, torch state, and B06/B07 logs
Ran check torch off, B06 expanded logs, and B07 exit
Ran verify B06 HUD save, B07 torch resume, and U02 profile dialog
Ran finish U02 Video format, U01 font 1.3, and B07 returns · Exited with code 1

Waiting for `task-164` (exact `ActivityRecord` count, `U02` Video format stays-open check, `U01` `font_scale=1.3`, and `B07` Settings/LUT return checks).

Ran finish U02 S-Log3 row, U01 font 1.3, and B07 returns

Waiting for `task-168` (`U01` `font_scale=1.3` and `B07` Settings/LUT return checks) to finish.

Ran record UI verdicts and inspect manual 3A panels

Waiting for `task-174` to finish inspecting the `ISO`, `SS`, `MF`, `WB`, and `EV` panel controls.

Ran get exact bounds for manual 3A wheels and sliders
Created run_lens_manual.py
Ran run Step 4 lens and manual 3A test batch · Exited with code 1

Running `run_lens_manual.py` (`task-182`) across `M01` (ISO/SS + volume EV interaction), `M02` (tap metering & AE/AF locks rear/front), `M03` (MF drag + peaking), `M04` (WB K/tint + lens switch), `L04` (EV across lenses), and `L03` (20 rapid RAW ISP S-Log3 Video↔Photo round trips + LP/TL transitions). Waiting for completion.

Ran finish M03/M04 Auto verification and run L03 20 round trips · Exited with code 1

Running `task-186` to inspect `M03`/`M04` Auto logs and peaking lines, verify WB/MF Auto reset, and execute `L03` (20 rapid Video↔Photo round trips with RAW ISP + S-Log3 + open format/ALL + Light Paint/Timelapse transitions). Waiting for completion.

Ran verify WB AUTO and MF AUTO buttons and check M01 AWB state

Waiting for `task-190` to verify `WB AUTO`, `MF AUTO`, and `M01`'s initial AWB state.

Ran verify M01/M03/M04 Auto and run L03 20 round trips

Running `task-194` to verify `M01`/`M03`/`M04` Auto restoration and execute `L03` (20 rapid Video↔Photo round trips with RAW ISP + S-Log3 + open format/ALL + LP/TL transitions). Waiting for completion.

Ran trace why WB flipped back to OFF in stream log
Ran check exact tap coordinates for 6000K WB jump
Created run_p01_p02.py
Ran run P01 (all 7 routes + landscape) and P02 quality/torch/overlays · Exited with code 1
Edited run_p01_p02.py
Ran run P01 (all 7 routes + landscape) and P02 quality/torch/overlays
Created run_p03_p05.py
Ran generate QA .cube LUT test fixtures for G02

Running `run_p01_p02.py` (`task-210`) for `P01` (JPEG+DNG across all 7 routes + `1×` landscape) and `P02` (JPEG quality `90`/`95`/`100`/`98`, `U04` section `01` persistence, torch JPEG, overlays-ON JPEG). In parallel, prepared `run_p03_p05.py` and the 5 `.cube` LUT test fixtures for `G02`. Waiting for `task-210` to complete.

Ran run P03, P04 (AEB/burst), and P05 (self-timer & cancels) · Exited with code 1
Ran check P02 quality/torch logs and M01 ISO-only AWB state
Created run_lut_g01_g04.py

Running `run_p03_p05.py` (`task-217`) for `P03` (long shutter, double-tap, lens switch while busy), `P04` (3-frame RAW bracket AEB + continuous burst), and `P05` (self-timer `2`/`5`/`10 s` + all 4 cancel paths). Also verified `M01` ISO-only (`awbMode=AUTO`), `P02` monotonic JPEG qualities (`90`/`95`/`100`/`98`), and prepared `run_lut_g01_g04.py` and the 5 `.cube` test files. Waiting for `task-217`.

Created run_p04_p05_fixed.py
Ran run fixed P04 (AEB/burst) and P05 (self-timer & cancels)

Running `run_p04_p05_fixed.py` (`task-226`) for `P04` (3-frame RAW AEB bracket + continuous burst with manual Stop) and `P05` (self-timer `2`/`5`/`10 s`, timed JPEG, and Cancel button / Back / Home / Volume shutter cancellation). Waiting for completion.

Ran run G01 LUT preview/compare, G03 bake, and G02 picker cancel · Exited with code 1
Ran inspect P04 AEB 3rd frame and EV offset logs
Ran read P04 AEB 12:54 lines from continuous stream log

Running `run_lut_g01_g04.py` (`task-230`) for `G01` (bundled looks/compare/apply/cancel), `G03` (monitor-only vs baked JPEG pixel diff, DNG/HLG/Log cannot bake, default bake persistence), and `G02` (push `.cube` fixtures + external picker cancel return). Meanwhile, confirmed from `stream-20261231.log` that `P04` AEB saved all 3 DNGs (`saved=3 dropped=0`, `75,321,636 B`), with measured offsets `0.0`, `-0.106`, and `+1.0 EV` for requested `0`, `-2.0`, and `+2.0 EV`. Will add the 3rd DNG to the cleanup ledger once `task-230` completes.

Created run_lut_complete.py
Ran complete G01, G03 bake pixel diff, G02 picker cancel, and bake persistence · Exited with code 1

Running `run_lut_complete.py` (`task-239`) after adding the 3rd `P04` AEB DNG to the cleanup ledger. Testing `G01` (`Hold to compare original` + `Preview only` toggle + Cancel), `G03` (monitor-only vs baked JPEG pixel delta + DNG/HLG/S-Log3 checks + default bake persistence), and `G02` (external document picker cancel return). Waiting for completion.

Ran verify G03 bake logs and run G02 single .cube import · Exited with code 1
Ran run G02 single and mixed batch .cube imports · Exited with code 1

Waiting for `task-245` (`G02` single and mixed-batch `.cube` imports) to complete.

Ran run G02 17-pt single+batch LUT import and G04 safe removal

Running `task-249` to test `G02` with valid 17×17×17 `.cube` LUTs (single import, mixed 5-file batch with duplicate/malformed/truncated, restart persistence) and `G04` (safe removal of ONLY our QA test imports, checking cancel then confirm). Waiting for completion.

Ran record Step 5 verdicts, run G04 cleanup, and check bake persistence · Exited with code 1
Ran complete G04 safe LUT removal and U04 bake persistence
Created run_video_matrix.py

Running `task-255` to remove ONLY our QA LUT imports (`G04`, verifying cancel first) and verify section `03` default-bake persistence (`U04`). Prepared `run_video_matrix.py` for Step 6 (cold `RAW ISP` 4K30 repro, `V02`/`V03`/`V04`/`V05`, `V06`, `V07`). Waiting for `task-255` to complete.

Ran run Step 6a video matrix (RAW ISP 4K30 repro, V02-V07) · Exited with code 1
Created run_audio_v08.py
Created run_presets_review.py

Running `run_video_matrix.py` (`task-263`) starting from cool state (`Thermal Status: 1`, battery `31.8°C`, `20.7 GiB` free): cold `RAW ISP` 4K30 repro (`V08`), `CLEAN GPU` `1080p30` control, `Open Gate`, `S-Log3` (`V04`), `HLG 10-bit` (`V05`), `RAW ISP` `1080p30` & `Open Gate` & `S-Log3` & `HLG`, `V06` live switch + Tools, and `V07` consecutive/fast-stop/background-interrupt clips. Meanwhile prepared `run_audio_v08.py` and `run_presets_review.py`. Waiting for `task-263`.

Edited run_video_matrix.py
Edited run_video_matrix.py
Ran run video matrix steps 2-11 (V02-V07) · Exited with code 1
Edited run_video_matrix.py
Edited run_audio_v08.py
Ran run video matrix steps 2-11 (V02-V07) · Exited with code 1

Cold `RAW ISP` 4K30 repro completed and **reproduced the cadence failure a 3rd time** (`22.07 fps`, `273` frames, `98` drops, max gap `100.22 ms`, thermal `1 → 1`, battery `31.8°C → 31.8°C`, `55.88 Mbps` vs `50 Mbps`, audio `48 kHz × 2`, `191.4 kbps`, `+64.6 ms` end delta) — confirming a structural throughput shortfall even while cool. Now running `run_video_matrix.py` (`task-278`) across `CLEAN GPU` & `RAW ISP` (`1080p30`, `Open Gate`, `S-Log3`, `HLG 10-bit`), `V06` live switch + Tools, and `V07` consecutive/fast-stop/background-interrupt clips. Waiting for completion.

Edited run_video_matrix.py
Edited run_video_matrix.py
Ran run video matrix steps 5-11 (HLG, RAW ISP, V06, V07)

Clean GPU 1080p30 Rec.709 (`29.99 fps`, `0` drops, `33.74 ms` max gap), Open Gate `2560×1920` 30p (`29.99 fps`, `0` drops, `gate=true`), and 1080p30 S-Log3 (`29.99 fps`, `0` drops, `logAccepted=true`) all completed cleanly at thermal `1 → 1`. Now running steps 5–11 (`task-285`): `HLG 10-bit`, `RAW ISP` (`1080p30`, `Open Gate`, `S-Log3`, `HLG 10-bit`), `V06` live switch + Tools, and `V07` consecutive/fast-stop/background-interrupt clips. Waiting for completion.

Ran run V01, S01 audio matrix, V08 50s live switch, and A06 90s repeat
Ran check V05 HLG dataspace, V06 switch, and V03 RAW ISP logs
Ran compare GPU EOS frameMs and check V04/V07 logs

`run_video_matrix.py` (`task-285`) completed cleanly with exact `frameMs` root-cause scaling for `RAW ISP`:
- **Clean GPU:** `1080p30` Rec.709 (`12.89 ms`, `0` drops), `S-Log3` (`9.07 ms`, `0` drops, `maxError=0`), `HLG 10-bit` (`9.49 ms`, `0` drops, `maxError=0`, `colr=[9, 18, 9, false]`), Open Gate `2560×1920` (`17.01 ms`, `0` drops).
- **RAW ISP:** `1080p30` Rec.709 (`18.89 ms`, `0` drops), `S-Log3` (`21.63 ms`, `0` drops), `HLG 10-bit` (`24.90 ms`, `0` drops), Open Gate (`29.14 ms`, `20` drops, `28.06 fps`), `4K30` (`41.68 ms`, `98` drops, `22.07 fps` even at `31.8°C`).
- **`V06` & `V07`:** Live Tools + `1× → 0.6× → 1×` switch kept constant `1920×1080` geometry and uninterrupted `48 kHz × 2` AAC (`maxIntervalMs=21.333 ms`). All 3 consecutive, fast-stop, background-interrupt, and post-bg clips passed inspection with clean camera release.

Now waiting for `run_audio_v08.py` (`task-289`: `V01`, `S01` audio matrix, `V08` 50 s live-switch, and controlled `A06` 90 s repeat) to complete.

Ran record Step 6 verdicts and run R01-R05 checks · Exited with code 1

Recorded Step 6 verdicts (`A06`, `V04`, `V05`, `V06`, `V07`, `G03` → `PASS`; `V08` → `FAIL` with 3/3 `RAW ISP` 4K30 reproduction and `frameMs` scaling root cause; `V01`, `V02`, `V03`, `S01`, `S02`, `S03` → `UNVERIFIED` with exact remaining gaps). Now running `run_presets_review.py` (`task-298`) for `R01`, `R02`, `R03`, and `R05`. Waiting for completion.

Edited run_presets_review.py
Ran run R01, R02, R03, and R05 tests · Exited with code 1

Running fixed `run_presets_review.py` (`task-304`) for `R01`, `R02`, `R03`, and `R05`. Note: the previous preset input appeared as `__Temp` (`Rename __Temp` / `Delete __Temp` controls are visible) — I will make sure it is cleanly deleted as well. Waiting for completion.

Ran complete R01 rename, R02 delete, R03 review/share, and R05 churn · Exited with code 1

Running `task-308` to complete `R01` (rename + blank validation), `R02` (cancel then confirm deletion of QA presets only), `R03` (Quick Review zoom/pan/double-tap + share chooser cancel), and `R05` (rapid churn + DNG capture). Waiting for completion.

Ran clean QA presets, run R05, and audit media ledger

Waiting for `task-314` to delete the remaining QA presets, run `R05` (rapid churn + DNG capture), and audit today's media ledger for cleanup.

Created run_final_cleanup_r06.py
Ran clean up 78 QA fixtures, restore check, and release camera/mic

Running `run_final_cleanup_r06.py` (`task-320`): removing ONLY today's 78 ledger-tracked test fixtures (preserving all 133 pre-existing files), verifying original settings across cold launch, releasing camera & mic, and auditing `stream-20261231.log`. Waiting for completion.

Ran inspect all E CAM_VERIFY errors in continuous stream log
Killed task Start continuous CAM_VERIFY logcat capture
Analyzed stream-20261231.log:L1545-1580
Analyzed stream-20261231.log:L1650-1685
Ran record final verdicts and reconcile 59 case counts
Ran list pending/fail/unverified cases and all MP4 rows
Ran record M01/M03 verdicts and verify final reconciled totals
Created generate_final_report.py
Ran generate final FULL_REPORT.md and verify clean repo

The physical Pixel 7 Pro QA campaign for **IrisI `v1.1.1-beta.1`** (`dev.iris.one`, commit `7405e0f1339c31dbc11fd8461c67634ed8b1d05e`) is complete. No source code, APK, or Git history was modified (`git status --short --branch` is clean).

### Report

- Original folder: build/iris-qa/physical-7405e0f/
- **Links:** [FULL_REPORT.md](../physical-7405e0f/FULL_REPORT.md) · [RESUME.md](../physical-7405e0f/RESUME.md) · state.json (`physical-7405e0f/state.json`) · stream-20261231.log (`physical-7405e0f/evidence/stream-20261231.log`)

### Release Decision: **HOLD**

### Reconciled Coverage (59 Total Cases, `seq = 2792`, `active = None`)

| Environment | PASS | FAIL | BLOCKED | UNVERIFIED | UNSUPPORTED | PENDING | Total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Host | 3 | 0 | 0 | 0 | 0 | 0 | 3 |
| AVD | 0 | 0 | 0 | 0 | 0 | 4 | 4 |
| Phone (Pixel 7 Pro) | 29 | 2 | 0 | 21 | 0 | 0 | 52 |
| **Combined** | **32** | **2** | **0** | **21** | **0** | **4** | **59** |

All prior attempts (including Dec 30's two `V08` failures, `A06` 117 s `BLOCKED`, and transient harness errors) are preserved.

### Key Findings (No P0 Crashes/ANRs/Data Loss)

- **P1 · `V08` / `V03` (`FAIL` — 3/3 repro at 4K30):** `RAW_ISP` cannot sustain 30 fps at `4K30` (or `Open Gate`) on Pixel 7 Pro / Mali-G710 due to per-frame cost exceeding `33.33 ms`, even while cool (`31.8°C`, thermal `1`):
  - `RAW_ISP 1080p30`: `18.89–24.90 ms/fr`, **`29.99 fps`, `0` drops** (Rec.709, S-Log3, HLG)
  - `RAW_ISP Open Gate (2560×1920)`: `29.14 ms/fr`, **`28.06 fps`, `20` drops** (`67.24 ms` max gap)
  - `RAW_ISP 4K30` (cool `31.8°C`, thermal `1`): `41.68 ms/fr`, **`22.07 fps`, `98` drops** (`100.22 ms` max gap) — matching Dec 30's `21.21 fps` (`th=1`) and `17.18 fps` (`th=2`).
  - By contrast, `CLEAN_GPU` held **`29.99 fps`, `0` drops** (`1080p30` Rec.709/S-Log3/HLG & `Open Gate`), **`29.99 fps`, `1` drop** (`50 s` 4K30 live switch), and **`29.79 fps`, `19` drops** on the controlled **`A06` `90.47 s` repeat (`PASS`, thermal `1→2`, `33.2°C`)**.
- **P2 · `A09` (`GL_OUT_OF_MEMORY` `0x505`):** Two recoverable `E CAM_VERIFY: GPU CLEAN_GPU failed ... draw encoder=false GL error 0x505` errors in `GradeProgram.draw` during `VIDEO 4K30 → PHOTO` transitions (`12:32:05.917`, `12:32:16.476`) under `font_scale=1.3` reconfiguration.
- **P2 · `B06` (`FAIL` — 3/3 cold launches):** Toggling `Pro status` emits `HUD expanded=true` without saving `AppSettings.expanded`; all 3 cold launches loaded `expanded=false`.
- **P3 observations:** Invalid bitrate UX (no inline error text / `Apply` stays enabled / `0.000001 Mbps` min), Gallery labels 10-bit Log timelapse as `REC_709` from container tags, background torch re-enables on resume after camera release, bright-scene AEB compression (`0 / -2 / +2` → `0.0 / -0.106 / +1.0 EV`), Photo format row auto-closes on `DNG`/`JPEG`, duplicate `.cube` batch import adds a second UUID-prefixed copy.

### Key Highlights Verified

- **`C01` Timelapse (`PASS`):** `1 s/24p/10-bit Log/50 Mbps` (21 fr, `0.875 s`, `diff=0.0 fr`, `logAccepted=true`) and `2 s/30p/Rec.709/25 Mbps` (10 fr, `0.333 s`, `diff=0.0 fr`), both silent HEVC Main10, AE/AWB locked.
- **`C03` (`PASS`), `L03` (`PASS` — 20/20 `RAW_ISP` `S-Log3` round trips), `V04`/`V05`/`V06`/`V07` (`PASS`), `P02`/`P04`/`P05` (`PASS`), `G01`/`G02`/`G03`/`G04` (`PASS`), `M01`/`M02`/`M04` (`PASS`), `R01`/`R02`/`R05`/`R06` (`PASS`).**
- **`S01`–`S03`:** `CAMCORDER 48 kHz` (`192/256/320 kbps`) and `MIC 44.1 kHz` (`128 kbps`) matched requested rates/bitrates; all end deltas `+47.7 ms` to `+82.2 ms` (inside `±250 ms`).

### Cleanup & Restoration Confirmed

- **Media:** **85 / 85** campaign test fixtures removed (`7` Dec 30 + `78` Dec 31), **`0` remaining**. All **133** pre-existing personal files untouched (`133 → 133`).
- **LUTs & Presets:** All 4 QA `.cube` imports and `/sdcard/Download/IrisQA_LUTs` removed; QA presets `__Temp` and `_Renamed` deleted (only the 3 starter presets remain).
- **Settings & Hardware:** Original `AppSettings` verified on cold launch; Android system settings restored (`0 / 0 / 1.0`); camera & mic released (`Active Camera Clients: []`); final idle thermal status `1` (`32.7°C`, `46%`, `21.51 GiB` free).
- **Privacy:** Device serial verified absent from `state.json`, `FULL_REPORT.md`, and `RESUME.md`.

### Remaining Follow-Up (Separate Session / Human Assistance)

- **AVD-only (`PENDING`, 4 cases — emulator launch was not authorized here):** `B03`, `B04`, `B05`, `B08` (plus empty-library `R04`) on `Medium_Phone_API_37.0`.
- **Physical/human checks (`UNVERIFIED`):** `U01` (4-quadrant tilt & diagonal jitter), `U03` (tactile haptics feel), `L02`/`P01` (physical landscape orientation), `C02` (moving-light comparison), `S02` (clap/sync marker), plus `ffprobe`-based start/mid/end decode (`V02`) and non-RAW lens fallback (`L04`) when an external device/tool is available.
