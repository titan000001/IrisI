> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: User-provided Helium transcript for qa-helium-r3-20261231-201617.  
> Original SHA-256: `4a144a93ed88efa934315c0f96d6758241e89e87f5c2a2989ce555793db7d7f8`

Analyzed HELIUM_QA_HANDOFF.md:L1-41
Ran check APK hash, ADB, git status, and AVDs
Ran run round-three host QA (iris_qa.py)
Ran create r3 run folder and snapshot device baseline

Verified the round-three APK hash (`6B9CB2C13AAF0BDD3CA994F2878960ECE62724304084F5FD56FEDC645A7A36FF`). Pixel 7 Pro is connected and cool (`Thermal Status: 0`, `VIRTUAL-SKIN 30.1°C`, `54%` battery, `19G` free). Started host QA (`scripts/iris_qa.py`) and device baseline snapshot in parallel.

Ran cross-checked r2 cleanup and install r3 QA APK
Analyzed r2_cleanup_ledger.json:L1-120
Ran cross-check and remove remaining 5 exact r2 DNGs
Created run_r3_m04_wb.py
Ran run round-3 M04 WB retest on Pixel 7 Pro · Exited with code 1
Ran start API 37 emulator for DNG recovery test
Created run_r3_controls.py
Created run_r3_emulator.py
Ran re-run round-3 M04 WB retest with 45s screencap timeout · Exited with code 1
Ran run round-3 emulator B04, B05, and key=10 DNG recovery
Created run_r3_v03_v08.py
Created run_r3_brightness_dng_p05_r02.py

Round-three host QA passed (`BUILD SUCCESSFUL in 3m 45s`, `202/202` JUnit, `28` lint warnings, `0` errors). Exact-path cleanup of the prior run's `17` media files completed (`17/17` deleted, `133` remaining = exact baseline match), and `dev.iris.one.qa` was updated in place (`dev.iris.one` untouched).

Now running in parallel on strictly scoped targets:
- Pixel 7 Pro: `run_r3_m04_wb.py` (M04 `source=AUTO`, settled flag, frame count, 5500K/6000K/extremes/tint, lenses, reopen, video WB).
- API 37 emulator (`emulator-5554`): `run_r3_emulator.py` (`B04`, `B05`, and `key=10` virtual camera DNG failure & recovery).

Analyzed r3_emu_camera.log:L1-256
Analyzed r3_b04_recovered_thumb.png
Analyzed r3_dng_fail_after_thumb.png
Ran check emulator state and shut down emulator
Analyzed r3_m04_wb_results.json:L1-198
Analyzed r3_m04_03_5500k_thumb.png
Analyzed r3_m04_04_6000k_a_thumb.png
Ran run round-3 V03 and V08 suite on Pixel 7 Pro · Exited with code 1

Two major round-three results already verified:
- **M04 (`key=2` `5500K`/`6000K`) — FIXED:** Exact `source=AUTO` frozen reference (`settled=true, frames=12`, `reference=(2.2905445, 1.0, 1.0, 1.5807942)` → exact `gains=(2.290545, 1.000000, 1.000000, 1.580794)`), neutral color (`r/g=1.048, b/g=0.927`, **no green cast**), and `5500K` detent sits cleanly left of `6000K` with `6000K` no longer falsely highlighted. (Will complete `tint`, extremes, other lenses, reopen, and video WB right after V08.)
- **P1 regression on API 37 emulator (`Medium_Phone_API_37.0`, `key=10`) — GPU hang/timeout after `client=true` RAW upload:** Reproduced twice (`PID 3751` and `PID 4089`). Immediately after `RAW plane submitted bytes=2457600 client=true rect=[0,0,1280,960]`, the render thread stalled inside `GradeProgram.upload` (`glGetUniformLocation`), hit `GPU RAW_ISP timed out, pending=1`, and all 3 fallback retries failed with `create RGB8 window EGL 0x3003`, leaving `"Preview unavailable · tap a lens to retry"` (blocking the emulator `key=10` DNG `BaselineExposure` recovery check). Emulator cleanly shut down afterward.

Waiting for `run_r3_v03_v08.py` (`V03`, `V08`, Log timelapse, and `A09`) to complete on the Pixel 7 Pro.

Checked task Run round-3 V03 and V08 suite on Pixel 7 Pro
Ran summarize completed V03/V08 metrics so far
Analyzed r3_v03_raw_4k_preview_thumb.png

`run_r3_v03_v08.py` is actively running on the Pixel 7 Pro (`PID 31422`), and the early round-three numbers show a huge jump in `RAW_ISP` performance with `client=true` cropped upload (`bytes=18768000, rect=[0,386,4080,2300]`):
- **`raw_4k30_cool_2` (`3840×2160`, status 2):** **`28.49 fps`** (`15` drops; **`meanMapMs=6.05 ms`**, `meanEncodeMs=15.55 ms`, `meanFrameMs=31.50 ms` — vs `16.00–18.90 fps` / `meanMapMs=23.4–31.6 ms` in round two!).
- **`raw_4k30_cool_3` (`3840×2160`, status 2):** **`27.13 fps`** (`29` drops; `meanMapMs=8.03 ms`, `meanEncodeMs=17.64 ms`).
- *(Note: `raw_4k30_cool_1` had selected `1920×1440`, hitting `29.77 fps` with `2` drops and `meanMapMs=1.07 ms`.)*
- `r3_v03_raw_4k_preview_thumb.png`: clean edges, zero Bayer artifacts/seams, accurate shading and rotation.

Waiting for the remaining V08 clips, Log timelapse, and A09 to finish.

Ran summarize r3 V03/V08 part 1 metrics
Created run_r3_v08_part2.py
Ran run round-3 V08 part 2 (1080p, Clean 4K, A09) · Exited with code 1

Round-three `V03`/`V08` part 1 finished cleanly (`PID 31422` steady) with massive gains from `client=true` cropped RAW upload:
- **`RAW_ISP Open Gate` (`2560×1920`, status 3):** **`29.77 fps`** (`2` drops — up from `21.81 fps` / `84` drops; `meanMapMs=2.49 ms`, `meanEncodeMs=8.17 ms`, `bytes=25002240 rect=[0,4,4080,3064]`).
- **`RAW_ISP 4K30` (`3840×2160`, status 2):** **`27.13–28.49 fps`** (`15–29` drops — up from `16.00–18.90 fps`!; `meanMapMs=6.05–8.03 ms`, `meanEncodeMs=15.55–17.64 ms`, `meanUploadMs=14.30–16.58 ms`, `bytes=18768000 rect=[0,386,4080,2300]`).
- **`RAW_ISP 1920×1440` (status 2):** **`29.77 fps`** (`2` drops, `meanMapMs=1.07 ms`).
- **`RAW_ISP 4K30` quick stop:** **`26.43 fps`** (`6` drops).

Waiting for `run_r3_v08_part2.py` (`raw_1080p30` with expected `async=true`, `clean_1080p30`, `clean_4k30`, and `A09`) to complete.

Ran read round-3 raw_1080p30 P010 timing and FPS
Ran run round-3 Controls retest (dials, bitrate, locks, 1.6x)

`RAW_ISP 1080p30` now runs `async=true` with `client=true` cropped upload and jumped from `25.30 fps` (`48` drops) to **`29.77 fps` (`2` drops)**: `meanIssueMs=1.04 ms`, `meanMapMs=0.79 ms`, `meanSinkMs=2.74 ms`, `meanEncodeMs=4.64 ms`, `meanUploadMs=11.84 ms`, `meanFrameMs=18.14 ms`.

Waiting for `run_r3_controls.py` (lock states, JPEG/zebra portrait+compact+sideways+dismiss, bitrate `Apply bitrate` node + keyboard, `MF` endpoint, and `10-BIT` badge at `1.6×` font scale) to complete.

Analyzed r3c_lock_both_manual_thumb.png
Analyzed r3c_jpeg_portrait_thumb.png
Analyzed r3c_jpeg_compact_thumb.png
Analyzed r3c_mf_endpoint_thumb.png
Analyzed r3c_compact_1_6_thumb.png
Analyzed r3c_br_empty_thumb.png
Created run_r3_final_sweep.py
Ran run round-3 final sweep (bitrate, zebra, M04, P05, R02, A09)

`run_r3_controls.py` verified several major round-three fixes:
- **Lock matrix (`key=2`) — FIXED:** Auto (`LCK` enabled), Auto+WB (`LCK` enabled), ISO-only (`AF` enabled), MF-only (`AE` enabled), **both manual (`AE/AF lock`, `enabled=false, clickable=false`)**, and recovery (`LCK` enabled).
- **`MF` `0.105m` tick overlap — FIXED.**
- **`10-BIT` badge at `360dp` + `1.6×` font scale — FIXED.**
- **`JPEG quality` dial `APPLY 98%` / `APPLY 99%`:** Text is now fully visible (`bounds=[419,2257][661,2340]`) and dismiss cancels cleanly (`98%` retained), **but the button still overlaps the bottom white Android gesture bar** (needs `navigationBarsPadding()`).

Waiting for `run_r3_final_sweep.py` (zebra dial, bitrate `Apply bitrate` semantics & restore `50 MBPS`, remaining log-only M04 checks across lenses/tint/extremes/video/reopen, `P05` `10S` cancels, `R02` on `HeliumQATest`'s own row, and `A09`) to complete.

Checked task Run round-3 final sweep (bitrate, zebra, M04, P05, R02, A09)
Analyzed r3_final_sweep.json:L1-213
Ran scan R3 logs, clean R3 fixtures, verify R02/beta/camera
Ran extract exact R3 MP4 Inspection and GL reconciliation
Analyzed r2_cleanup_ledger.json:L1-180
Analyzed r3_cleanup_ledger.json:L1-73
Analyzed r3_m04_wb_results.json:L1-198
Analyzed r3_v03_v08_results.json:L1-767
Analyzed r3_v08_part2_results.json:L1-109
Analyzed r3_controls_results.json:L1-228
Analyzed r3_final_sweep.json:L1-213
Analyzed r3_emulator_results.json:L1-110
Analyzed REPORT.md:L1-13
Analyzed r3_emu_camera.log:L1-256
Analyzed git_head.txt:L1
Analyzed git_status.txt:L1-47
Analyzed FULL_REPORT.md:L1-158
Ran verify R3 log counts and dump
Analyzed r3_emu_camera.log:L1-256
Analyzed initial_thermal.txt:L1-87
Analyzed r3_m04_03_5500k_thumb.png
Analyzed r3_v03_raw_4k_preview_thumb.png
Analyzed r3c_lock_both_manual_thumb.png
Analyzed r3c_jpeg_portrait_thumb.png
Analyzed r3c_mf_endpoint_thumb.png
Analyzed r3c_compact_1_6_thumb.png
Analyzed r3_dng_fail_after_thumb.png
Created FULL_REPORT.md

I have finished the Round Three QA pass and written the full report to [FULL_REPORT.md](../qa-helium-r3-20261231-201617/FULL_REPORT.md) (host summary: [REPORT.md](../20261231T141615524148Z/REPORT.md)). All source changes were preserved untouched.

### Release Decision: **HOLD**
- **Candidate:** `app/build/outputs/apk/qa/app-qa.apk` (`dev.iris.one.qa` `1.1.1-beta.1-qa`, `versionCode=3`)
- **Verified SHA-256:** `6B9CB2C13AAF0BDD3CA994F2878960ECE62724304084F5FD56FEDC645A7A36FF`
- **Host (`A01`/`B02`):** **PASS** — `BUILD SUCCESSFUL in 3m 45s`, JUnit `202/202` (`0` fail/err/skip), Lint `0` errors / `28` warnings.
- **Physical Log Scan (`device.log`, `2,846` lines):** `0` `0x505`, `0` GL errors, `0` ANRs, `0` fatals, `0` `Reader busy`, `0` `RAW photo preview unavailable`, `0` allocation/direct fallbacks (`28` expected Mali-G710 `RGB10 surface rejected` → `P010` negotiations).

---

### Prioritized Failures & Regressions for Codex

1. **NEW P1 Regression (API 37 Emulator `key=10`) — `client=true` RAW upload hangs `GradeProgram.upload` 12+ s → `EGL 0x3003`**
   - Reproduced on `PID 3751` (once + 3 `EGL 0x3003` retries) and `PID 4089` (twice at `20:25:26.002` and `20:25:39.549`).
   - Exact telemetry (r3_emu_camera.log (`qa-helium-r3-20261231-201617/emulator/r3_emu_camera.log`)):
     ```text
     I CAM_VERIFY: RAW plane submitted bytes=2457600 client=true rect=[0,0,1280,960]
     E CAM_VERIFY: GPU RAW_ISP timed out, pending=1 render stack=android.opengl.GLES20.glGetUniformLocation(Native Method) <- dev.iris.render.GradeProgram.loc(GradeProgram.kt:46) <- dev.iris.render.GradeProgram.upload(GradeProgram.kt:194) <- dev.iris.render.GpuSession.submitRaw$lambda$10(GpuSession.kt:127)
     W CAM_VERIFY: RAW photo preview unavailable key=10, using device preview
     I CAM_VERIFY: [0] Preview failed key=10 attempt=0: java.util.concurrent.ExecutionException: java.lang.IllegalStateException: create RGB8 window EGL 0x3003
     ```
   - Leaves `"Preview unavailable · tap a lens to retry"` with no shutter or `DNG` pill (r3_dng_fail_after_thumb.png (`qa-helium-r3-20261231-201617/emulator/r3_dng_fail_after_thumb.png`)), blocking emulator `BaselineExposure (c62a)` DNG, JPEG recovery, and `B05` `Start recording`. Physical Pixel 7 Pro (`Mali-G710`) was unaffected.

2. **P1 (Physical Pixel 7 Pro) — `RAW_ISP 4K30` jumped to `27.13–28.49 fps`, still short of locked `30 fps`**
   - Major R2 → R3 gains (`async=true`, `client=true` sub-rect upload verified on all 7 clips, `codecDrops=0`, `ptsMonotonic=true`, exact `encodeAttempts == submitted == frame-count`):
     - `3840×2160` (`cool_2`, `cool_3`, `warm`, `quick_stop`): **`26.43–28.49 fps`** (R2: `16.00–17.22`), `meanMapMs` **`6.05–8.03 ms`** (R2: `23.43–31.56 ms`), `meanUploadMs` `14.30–17.42 ms`, `meanSinkMs` `7.36–8.01 ms`, `meanFrameMs` `31.50–35.47 ms`.
     - `2560×1920` Open Gate (thermal status `3`): **`29.77 fps`**, `2` drops (R2: `21.81 fps`).
     - `1920×1080` (`async=true` now): **`29.77 fps`**, `2` drops (R2: `25.30 fps`).
   - Note: `raw_4k30_cool_1` requested `"3840"` before the picker switched and actually recorded `1920×1440` (`29.77 fps`, `2` drops).

3. **P3 (UI inset polish) — Bottom Android gesture-bar overlap on modal actions**
   - `JPEG quality` `APPLY 98%` text is now fully visible and centered, **but** its button (`[419,2257][661,2340]`) overlaps the bottom gesture bar (r3c_jpeg_portrait_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3c_jpeg_portrait_thumb.png`)).
   - `Delete “HeliumQATest”?` dialog buttons `Cancel` (`[561,2273][761,2340]`) and `Confirm delete preset` (`[782,2273][1032,2340]`) also sit flush at `y=2340` (r3f_prd2.xml (`qa-helium-r3-20261231-201617/dumps/r3f_prd2.xml`)). Add `navigationBarsPadding()`.

---

### Verified Fixed in Round Three
- **`M04` Manual WB:** Green/cyan cast **fixed** across all 4 optical lenses (`2, 3, 4, 8`), `tint=-8/+8`, `2000K`, `VIDEO`, and reopen via `source=AUTO settled=true` (`5500K` `r/g=1.048, b/g=0.927`; r3_m04_03_5500k_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3_m04_03_5500k_thumb.png`)).
- **Lock Matrix:** Both manual (`ISO` + `MF`) now disables `LCK` (`AE/AF lock`, `enabled=false, clickable=false`; r3c_lock_both_manual_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3c_lock_both_manual_thumb.png`)).
- **Bitrate Semantics:** `Apply bitrate` reports `enabled=false, clickable=false` with inline error on `""`/`"0"`/`"9999"`, and `enabled=true, clickable=true` on `"0.5"`/`"75.5"` (`75.5` saved, restored to `50 MBPS`).
- **Polish items:** `5500K` arc highlight, `MF` `0.105m` tick clearance (r3c_mf_endpoint_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3c_mf_endpoint_thumb.png`)), and `10-BIT` badge at `360dp` + `1.6×` (r3c_compact_1_6_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3c_compact_1_6_thumb.png`)).
- **Extended `A09`:** `10/10` rounds OK (`PID 17708 → 17708`, `0` non-RGB10 errors across font scales `1.0 / 1.3 / 1.6`).
- **`V03` Visuals:** Clean `RAW_ISP` edges, shading, and rotation (r3_v03_raw_4k_preview_thumb.png (`qa-helium-r3-20261231-201617/thumbs/r3_v03_raw_4k_preview_thumb.png`)).
- **`P05` `10S` Cancel:** `button`, `back`, `home` **PASS** (`0` files). `volume` fired `1` DNG (cleaned up) because `Volume buttons` was left at default `SYSTEM`.

---

### Cleanup & Remaining Unverified Cases
- **Cleanup:** Prior run **`17/17` deleted** (`150 → 133`, r2_cleanup_ledger.json (`qa-helium-r3-20261231-201617/r2_cleanup_ledger.json`)); Round Three **`8/8` deleted** (`141 → 133`, r3_cleanup_ledger.json (`qa-helium-r3-20261231-201617/r3_cleanup_ledger.json`)). Exact baseline `133` preserved. `Default video bitrate = 50 MBPS`, `Self-timer = OFF`, `dev.iris.one` untouched, emulator shut down.
- **Residual artifact:** User preset `HeliumQATest` remains saved in `dev.iris.one.qa` (Cancel passed; confirmed delete script missed `desc="Confirm delete preset"`).
- **Still unverified:** Physical `RAW` vs `ISP` brightness retest, `CLEAN_GPU 1080p30/4K30` R3 control clips, `LAPSE` Log direct transfer, `P05` `volume` with `Volume buttons = Shutter`, `R02` confirmed delete of `HeliumQATest`, bright-scene `P04`, `G03`, duplicate `.cube` picker reuse, `Zebra` dial gesture-bar check, `B03`, and `B08`.
