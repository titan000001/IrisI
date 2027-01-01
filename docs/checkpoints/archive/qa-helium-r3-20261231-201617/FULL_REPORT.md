> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/qa-helium-r3-20261231-201617/FULL_REPORT.md.  
> Original SHA-256: `e82751b9d96eb02d01a1a6eacf907f3c367abfa41b6e78dc3bada43fbda40ec1`

# IrisI Candidate QA Report — Round Three Verification & Cleanup Pass

## Decision and Scope

- **Release Decision:** **HOLD**
  - **NEW P1 Regression (API 37 Emulator `key=10`):** `RAW plane submitted ... client=true` hangs 12+ seconds inside `GradeProgram.upload` (`glGetUniformLocation` at `GradeProgram.kt:46` / `GradeProgram.kt:194`), triggering `E CAM_VERIFY: GPU RAW_ISP timed out, pending=1`, then cascading into `java.lang.IllegalStateException: create RGB8 window EGL 0x3003` (`EglOutputs.kt:42`) across all fallback retries and leaving `"Preview unavailable · tap a lens to retry"` with no shutter or `DNG` pill. Reproduced across `PID 3751` (once + 3 `EGL 0x3003` retries) and `PID 4089` (twice).
  - **P1 Performance (Physical `Pixel 7 Pro`):** `RAW_ISP 4K30` jumped dramatically from `16.00–18.90 fps` → **`27.13–28.49 fps`** (drops down ~80%, `meanMapMs` cut ~4× from `23.43–31.56 ms` → `6.05–8.03 ms`), but remains slightly short of locked `30 fps` because `meanUploadMs=14.30–16.58 ms` + `meanMapMs=6.05–8.03 ms` + `meanSinkMs=7.36–8.01 ms` keep `meanFrameMs` at `31.50–35.47 ms`.
  - **Remaining unverified coverage:** Physical `RAW` vs `ISP` matched-exposure brightness retest, `CLEAN_GPU 1080p30/4K30` R3 control clips, `LAPSE` Log direct-transfer check, `P05` `volume` cancel with `Volume buttons = Shutter`, `R02` confirmed deletion of `HeliumQATest`, bright-scene `P04`, `G03`, duplicate `.cube` picker reuse, `B03` (blocked — no prior debug-signed QA APK), and `B08` (API 37 image only).
- **Candidate APK:** `app/build/outputs/apk/qa/app-qa.apk` (**IrisI QA**)
- **Package / Version:** `dev.iris.one.qa` (`1.1.1-beta.1-qa`, `versionCode=3`, `minSdk=28`, `targetSdk=37`)
- **APK SHA-256:** `6B9CB2C13AAF0BDD3CA994F2878960ECE62724304084F5FD56FEDC645A7A36FF` (verified exact match before install).
- **Signer:** Debug-signed (`AB149B159B51198766D7187E51DAAD04CE5574BD39316032C0276F33727A55DB`). Matched installed `dev.iris.one.qa` and updated in place (`firstInstallTime=2026-12-31 14:30:51`, `lastUpdateTime=2026-12-31 20:20:32`). Signed beta `dev.iris.one` (`1.1.1-beta.1`, `lastUpdateTime=2026-12-30 22:18:38`, signer `CBB4E7E4...`) verified untouched at start and end. Debug-signed QA cannot qualify a signed upgrade or prove release-build performance.
- **Git Base:** `7405e0f1339c31dbc11fd8461c67634ed8b1d05e` on `testing/iris1-camera-logic` with existing uncommitted working-tree changes preserved untouched (41 modified tracked files + 5 untracked paths in `git_status.txt`: `app/src/qa/`, `camera-core/src/main/java/dev/iris/camera/RawPhotoPreview.kt`, `docs/HELIUM_QA_HANDOFF.md`, `docs/screenshots/settings/`, `ui-viewfinder/src/main/java/dev/iris/viewfinder/IrisTokens.kt`). No app source edits, commits, merges, or Gradle clean performed.
- **Run Date / Timezone:** `2026-12-31`, local `+06:00` (started `20:16:17`).
- **Environments:**
  - **Host:** Windows, `python scripts/iris_qa.py` (no device args, per-command `safe.directory` env vars).
  - **Physical Phone:** Google Pixel 7 Pro (`cheetah`, Android 17 / API 37, `1080×2340` @ `420 dpi`, serial `<REDACTED_SERIAL>`, baseline `19G` free, `54%` battery, `Thermal Status: 0`, `VIRTUAL-SKIN: 29.89°C` / initial snapshot in `initial_thermal.txt`, `font_scale=1.0`, `user_rotation=0`, `accelerometer_rotation=0`).
  - **Emulator:** `Medium_Phone_API_37.0` (`sdk_gphone64_x86_64`, Android 17 / API 37, `renderer=Android Emulator OpenGL ES Translator (NVIDIA GeForce RTX 3050 Laptop GPU/PCIe/SSE2)`). Cleanly shut down after testing.
- **Run Folders:**
  - Host QA: `build/iris-qa/20261231T141615524148Z/`
  - Physical & Emulator QA: `build/iris-qa/qa-helium-r3-20261231-201617/`
  - Prior runs preserved intact: `build/iris-qa/qa-helium-20261231-174051/`, `build/iris-qa/qa-helium-20261231-143011/`, `build/iris-qa/physical-7405e0f/`
- **Host Gradle / Test / Lint (`A01`, `B02`):**
  - `BUILD SUCCESSFUL in 3m 45s` (`241 actionable tasks: 62 executed, 179 up-to-date`)
  - JUnit: **`202` passed, `0` failed, `0` errors, `0` skipped**
  - Lint: **`0` Fatal, `0` Error, `28` Warnings** (unchanged vs Round Two)
- **Global Physical Log Scan (`device.log`, `2,846` lines):**
  - `0x505`: **0** · `GL_ERROR`: **0** · `glError`: **0** · `ANR in dev.iris.one.qa`: **0** · `FATAL EXCEPTION`: **0** · `Reader busy`: **0** · `RAW photo preview unavailable`: **0** · `Allocation fallback`: **0** · `direct fallback`: **0**
  - `RGB10 surface rejected`: **28** (expected recoverable Mali-G710 negotiation to `P010` per video session entry)

---

## Results Summary

### Host

| ID | Target | Status | Summary | Evidence |
|---|---|---|---|---|
| **A01** | Host | **PASS** | `BUILD SUCCESSFUL in 3m 45s`; `202/202` JUnit (`0` fail/err/skip); `28` lint warnings (`0` errors). | `20261231T141615524148Z/REPORT.md` |
| **B02** | Host | **PASS** | Lint warning count unchanged (`28`, `0` errors). | `20261231T141615524148Z/REPORT.md` |

### Physical Phone (`Pixel 7 Pro`, API 37)

| ID / Area | Status | Requested | Observed | Evidence |
|---|---|---|---|---|
| **R2 Pending Cleanup** | **PASS** | Delete exact 17 media paths from `qa-helium-20261231-174051` | Cross-checked exact path & byte size against original baseline (`133`), pre-cleanup device listing (`150`), and R2 log. **`deleted=17/17`, `post=133`, `baseline=133`, `matches_baseline_exact=true`**. | `r2_cleanup_ledger.json` |
| **M04** Manual WB (`key=2`, `5500K` & `6000K`) | **PASS (FIXED)** | `AUTO`, `5500K`, `6000K`, `tint=0` | `5500K`: `Manual WB key=2 source=AUTO reference=RggbGains(red=2.2905445, greenEven=1.0, greenOdd=1.0, blue=1.5807942) settled=true frames=12 requested=WhiteBalance(kelvin=5500, tint=0) gains=RggbChannelVector{R:2.290545, G_even:1.000000, G_odd:1.000000, B:1.580794}`; neutral image (`r_over_g=1.048, b_over_g=0.927`; Auto baseline `r_over_g=1.040, b_over_g=1.016`). **No green cast.** `6000K`: `r_over_g=0.978, b_over_g=1.064`, `source=AUTO ref=(2.1877503, 1.0, 1.0, 1.6396674) settled=true frames=6`. | `r3_m04_wb_results.json`, `thumbs/r3_m04_03_5500k_thumb.png` |
| **M04** Tint, `2000K`, all 4 optical lenses, `VIDEO`, reopen | **PASS (FIXED)** | `tint=-8/+8`, `2000K`, `0.6×`/`4.8×`/`Front`/`1×`, `VIDEO`, reopen | Every lens & mode used `source=AUTO settled=true`: `tint=-8` → `(2.143527, 1.0, 1.0, 1.450925)`; `tint=+8` → `(2.203790, 1.0, 1.0, 1.491717)`; `2000K` → `(1.388763, 1.0, 1.0, 3.000000)` (clamped cleanly at `B=3.0`); `key=3` (`0.6×`) → `(2.104820, 1.0, 1.0, 1.994852)`; `key=4` (`4.8×`) → `(1.263691, 1.0, 1.0, 2.167240)`; `key=8` (`Front`) → `(2.153987, 1.0, 1.0, 1.037913)`; `key=2` `1×` → `(2.042569, 1.0, 1.0, 1.568280)`; `VIDEO` → `(2.085701, 1.0, 1.0, 1.549060)`. Reopen reset cleanly to `awbMode=AUTO`. *(Note: `extreme_high` emitted no `Manual WB key=` line within the short capture window.)* | `r3_final_sweep.json`, `device.log` |
| **V03** `RAW_ISP` preview upload & visuals | **PASS** | `RAW_ISP` `4K`, `Open Gate`, `1080p` | Visual inspection of `thumbs/r3_v03_raw_4k_preview_thumb.png`: clean edges, zero stale pixels/seams/Bayer artifacts, accurate shading and rotation. Sub-rect upload verified: `bytes=18768000 client=true rect=[0,386,4080,2300]` (`16:9`) and `bytes=25002240 client=true rect=[0,4,4080,3064]` (`4:3`). | `r3_v03_v08_results.json`, `r3_v08_part2_results.json`, `thumbs/r3_v03_raw_4k_preview_thumb.png` |
| **V08** `RAW_ISP` performance & `P010 timing` | **IMPROVED / FAIL (P1 4K30)** | `100 Mbps`, `Rec.709`, `10-bit`, `30 fps` | See full V08 table below. `RAW_ISP 4K30` rose `16.00–18.90` → **`27.13–28.49 fps`**; `RAW_ISP Open Gate` rose `21.81` → **`29.77 fps`** (`2` drops); `RAW_ISP 1080p30` (`async=true` now!) rose `25.30` → **`29.77 fps`** (`2` drops). All 7 clips: `codecDrops=0`, `ptsMonotonic=true`, `encodeAttempts == submitted == frame-count`, `audioEndDeltaUs` `50.90–80.60 ms`. | `r3_v03_v08_results.json`, `r3_v08_part2_results.json`, `device.log` |
| **Controls** Lock matrix (`key=2`) | **PASS (FIXED)** | Auto, Auto+WB open, ISO-only, both manual, MF-only, recovery | Auto (`AE/AF lock`, `enabled=true, clickable=true`); Auto+WB open (`enabled=true, clickable=true`); ISO-only (`AF lock`, `enabled=true, clickable=true`); **both manual (`AE/AF lock`, `enabled=false, clickable=false`)** confirmed visually; MF-only (`AE lock`, `enabled=true, clickable=true`); recovery (`AE/AF lock`, `enabled=true, clickable=true`). | `r3_controls_results.json`, `thumbs/r3c_lock_both_manual_thumb.png` |
| **Controls** `Default video bitrate` validation | **PASS (FIXED)** | `""`, `"0"`, `"0.5"`, `"9999"`, `"75.5"`, restore `50 MBPS` | Named `Apply bitrate` node semantics fixed: `""` / `"0"` / `"9999"` → `enabled=false, clickable=false` + inline error `"Enter a supported rate in Mbps with up to six decimal places."`; `"0.5"` / `"75.5"` → `enabled=true, clickable=true`, no error; `75_5_saved=true`; restored to **`50 MBPS`** (`bitrate_restored_50=true`). | `r3_final_sweep.json` |
| **Controls** `JPEG quality` dial (`APPLY`) | **PASS (P3 inset polish)** | Portrait & compact resize, dismiss cancel | `APPLY 98%` text is now **fully visible** and horizontally centered (`bounds=[419,2257][661,2340]` portrait, `[352,1953][594,2048]` compact). Dismiss cancels cleanly (`98%` retained). **Remaining P3:** button overlaps bottom white Android gesture bar (missing `navigationBarsPadding()`). | `r3_controls_results.json`, `thumbs/r3c_jpeg_portrait_thumb.png` |
| **Controls** `5500K` arc highlight, `MF` `0.105m`, `10-BIT` @ `1.6×` | **PASS (FIXED)** | Visual check of all 3 R2 P3 items | `5500K` detent sits cleanly left of `6000K` and `6000K` label is white (no longer highlighted yellow); `MF` `0.105m` sits cleanly above right arc tick; `10-BIT` badge fits cleanly inside gallery thumbnail frame. | `thumbs/r3_m04_03_5500k_thumb.png`, `thumbs/r3c_mf_endpoint_thumb.png`, `thumbs/r3c_compact_1_6_thumb.png` |
| **P05** `10S` timer cancellation | **PARTIAL PASS** | Cancel via `button`, `back`, `volume`, `home` | `button`: **PASS** (`0` files). `back`: **PASS** (`0` files). `home`: **PASS** (`0` files). `volume`: fired `1` DNG (`IRIS_1798729016313_...dng`, subsequently deleted in R3 cleanup) because `Volume buttons` was left at default `SYSTEM` (not `Shutter`). Timer reset to `OFF` (`p05_timer_reset_off=true`). | `r3_final_sweep.json` |
| **R02** Delete `HeliumQATest` preset | **PARTIAL (Cancel PASS)** | Open row Delete → `Cancel` → confirm delete | Found `HeliumQATest`; Cancel retained it (`retained_after_cancel=true`). Confirm dialog `Delete “HeliumQATest”?` has `Cancel` (`[561,2273][761,2340]`) and `Confirm delete preset` (`[782,2273][1032,2340]`, note: flush with bottom gesture bar). Script searched text `"DELETE"` instead of `desc="Confirm delete preset"`, so `HeliumQATest` remains saved (`deleted_on_confirm=false`). | `r3_final_sweep.json`, `dumps/r3f_prd2.xml` |
| **A09 (ext.)** `10× 4K VIDEO ↔ PHOTO` + font scale `1.0/1.3/1.6` | **PASS** | 10 rounds, constant PID | `PID 17708 → 17708`, **`10/10` rounds OK**, `0` non-RGB10 errors. | `r3_final_sweep.json` |
| **R3 Media Cleanup** | **PASS** | Delete exact 8 media files created in R3 | **`deleted=8/8`, `before=141`, `after=133`, `baseline=133`, `exact_match_baseline=true`**. `Active Camera Clients: []`. | `r3_cleanup_ledger.json` |
| **RAW vs ISP brightness**, **CLEAN_GPU R3**, **LAPSE Log**, **P04**, **G03**, **dup `.cube`** | **UNVERIFIED** | — | Not executed in R3 (`run_r3_v08_part2.py` stopped on Pipeline sheet scroll before `CLEAN_GPU`/`LAPSE`; prioritized V08/Controls/final sweep before wrap-up). | — |

### Emulator (`Medium_Phone_API_37.0`, API 37 synthetic camera)

| ID | Target | Status | Observed | Evidence |
|---|---|---|---|---|
| **B04** Camera permission deny / retry / permanent / grant | **PASS** | API 37 AVD | Recovered to `PHOTO` `1280×960` (`opening_count=1`, `fatals=0`, live `DNG` & `LUT` pills present) after granting permission. | `emulator/r3_emulator_results.json` |
| **P01 / RAW_ISP Preview (`key=10`)** | **FAIL (NEW P1 REGRESSION)** | API 37 AVD | Immediately after `RAW plane submitted bytes=2457600 client=true rect=[0,0,1280,960]`, render thread hung 12+ seconds in `GradeProgram.upload` (`glGetUniformLocation`), causing `GPU RAW_ISP timed out, pending=1` → fallback retries failed with `IllegalStateException: create RGB8 window EGL 0x3003` (`EglOutputs.kt:42`), showing `"Preview unavailable · tap a lens to retry"` with no shutter or `DNG` pill. Reproduced on `PID 3751` and twice on `PID 4089`. | `emulator/r3_emulator_results.json`, `emulator/r3_emu_camera.log`, `emulator/r3_dng_fail_after_thumb.png` |
| **P01 (`BaselineExposure c62a`)**, **JPEG recovery**, **B05 `Start recording`** | **BLOCKED** | API 37 AVD | Blocked by the new P1 `key=10` `client=true` GPU hang / `EGL 0x3003` failure (`new_files_after_failed_dng=[]`, `emu_key10_jpeg_recovery` `pass=false`, `b05_after_mic_allow` `video_open=false`). `b05_after_mic_deny` returned cleanly to `PHOTO` (`returned_to_photo=true`). | `emulator/r3_emulator_results.json` |
| **B03** / **B08** | **BLOCKED / UNSUPPORTED** | — | No prior debug-signed QA APK for `B03`. Only API 37 emulator system image installed. | — |

---

## V08 Media & `P010 timing` Measurements (`Pixel 7 Pro`, `RAW_ISP`, `100 Mbps`, `Rec.709`, `10-bit HEVC`, `48 kHz 2 ch AAC`)

*(All 7 R3 clips: `async=true`, `codecDrops=0`, `ptsMonotonic=true`, `nonBlack=true`, `SAR=1/1`, `rotation-degrees=90`, `encodeAttempts == GPU EOS submitted == encoded frame-count`, `0` allocation/direct fallbacks, `0` `0x505` / GL errors. `client=true` sub-rect upload verified on every clip.)*

| Clip | Output | Thermal (`st`, Skin °C) | Dur / Frames (Drops) | **R3 FPS** (R2 FPS) | Mbps | `maxVideoDelta` / `aEnd` ms | `aPkt` | `meanIssue` / **`meanMap`** / `meanSink` ms | `meanUpload` / `meanEncode` / `meanDisplay` / `meanFrame` ms |
|---|---|---|---|---|---|---|---|---|---|
| `raw_4k30_cool_1` *(recorded `1920×1440`)* | `1920×1440` | `2→2`, `42.92→43.16` | `10.34 s` / `308` (`2`) | **`29.77`** | `104.12` | `66.96` / `62.40` | `486` | `1.30` / `1.07` / `3.33` | `13.86` / `5.83` / `1.56` / `21.28` |
| `raw_4k30_cool_2` | `3840×2160` | `2→2`, `42.82→43.60` | `10.14 s` / `289` (`15`) | **`28.49`** (`17.15`) | `101.44` | `100.43` / `58.49` | `478` | `1.80` / **`6.05`** (`31.56`) / `7.36` | `14.30` / `15.55` / `1.83` / **`31.50`** (`57.97`) |
| `raw_4k30_cool_3` | `3840×2160` | `2→2`, `43.08→43.93` | `10.21 s` / `277` (`29`) | **`27.13`** (`16.74`) | `102.02` | `100.43` / `50.90` | `481` | `1.76` / **`8.03`** (`23.43`) / `7.55` | `15.81` / `17.64` / `2.17` / **`35.47`** (`59.22`) |
| `raw_4k30_warm` | `3840×2160` | `2→2`, `43.89→44.75` | `10.24 s` / `278` (`29`) | **`27.14`** (`16.00`) | `101.62` | `100.43` / `80.60` | `482` | `1.85` / **`6.26`** (`31.40`) / `8.01` | `16.58` / `16.42` / `2.08` / **`34.92`** (`61.90`) |
| `raw_4k30_quick_stop` | `3840×2160` | `2→2`, `44.36→44.62` | `1.74 s` / `46` (`6`) | **`26.43`** (`17.22`) | `109.07` | `100.54` / `67.89` | `84` | `3.44` / **`6.09`** (`27.25`) / `7.77` | `17.42` / `17.10` / `2.15` / **`35.42`** (`56.85`) |
| `raw_og30` (Open Gate) | `2560×1920` | `3→3`, `44.74→45.16` | `10.38 s` / `309` (`2`) | **`29.77`** (`21.81`) | `98.81` | `66.94` / `66.59` | `489` | `1.33` / **`2.49`** (`19.00`) / `4.28` | `17.38` / `8.17` / `1.56` / **`27.08`** (`45.28`) |
| `raw_1080p30` | `1920×1080` | `2→2`, `43.62→43.80` | `10.24 s` / `305` (`2`) | **`29.77`** (`25.30`) | `100.34` | `66.99` / `77.30` | `482` | `1.04` / `0.79` / `2.74` | `11.84` / `4.64` / `1.65` / **`18.14`** (`39.12`) |

*(Note: `raw_4k30_cool_1` requested `"3840"` before the resolution picker changed from `1920×1440`; `cool_2`, `cool_3`, `warm`, and `quick_stop` are all true `3840×2160`. Thermal stayed status `2` for 4K/1080p and status `3` for Open Gate — slightly cooler than R2's status `3` `44.7–45.7°C`, though Open Gate still hit `29.77 fps` at status `3`!)*

---

## Prioritized Findings for Codex

1. **NEW P1 REGRESSION (API 37 Emulator `key=10`) — `client=true` RAW upload hangs render thread 12+ s in `GradeProgram.upload` → `EGL 0x3003`:**
   - **Sequence (`PID 3751` at `20:24:41.322–20:24:54.331` and `PID 4089` at `20:25:13.646–20:25:26.002` & `20:25:27.346–20:25:39.549`):**
     ```text
     I CAM_VERIFY: RAW plane submitted bytes=2457600 client=true rect=[0,0,1280,960]
     E CAM_VERIFY: GPU RAW_ISP timed out, pending=1 render stack=android.opengl.GLES20.glGetUniformLocation(Native Method) <- dev.iris.render.GradeProgram.loc(GradeProgram.kt:46) <- dev.iris.render.GradeProgram.upload(GradeProgram.kt:194) <- dev.iris.render.GpuSession.submitRaw$lambda$10(GpuSession.kt:127)
     W CAM_VERIFY: RAW photo preview unavailable key=10, using device preview
     I CAM_VERIFY: [0] Preview failed key=10 attempt=0: java.util.concurrent.ExecutionException: java.lang.IllegalStateException: create RGB8 window EGL 0x3003
     ```
   - **Impact:** Leaves emulator `key=10` stuck on `"Preview unavailable · tap a lens to retry"` with no shutter or `DNG` pill (`emulator/r3_dng_fail_after_thumb.png`), blocking DNG `BaselineExposure (c62a)`, JPEG recovery, and `B05` recording checks. Note: physical Pixel 7 Pro (`Mali-G710`) handled `client=true` without hangs; emulator runs `Android Emulator OpenGL ES Translator (NVIDIA GeForce RTX 3050 Laptop GPU/PCIe/SSE2)`.
   - **Secondary observation:** After the timed-out `GpuSession.close`, subsequent `EglOutputs.init$window(EglOutputs.kt:42)` calls hit `EGL_BAD_ALLOC` (`0x3003`) on all 3 fallback attempts (likely leaked/still-connected `ANativeWindow` surface from the hung render thread).
2. **P1 (Physical `Pixel 7 Pro`) — `RAW_ISP 4K30` improved to `27.13–28.49 fps`, still short of locked `30 fps`:**
   - R2 → R3 gains are massive (`meanMapMs`: `23.43–31.56` → **`6.05–8.03 ms`**; `dropped`: `115–145` → **`15–29`**; `Open Gate` & `1080p30` now **`29.77 fps`** with `2` drops).
   - Remaining 4K30 budget breakdown: `meanUploadMs=14.30–16.58 ms` + `meanMapMs=6.05–8.03 ms` + `meanSinkMs=7.36–8.01 ms` + `meanIssueMs=1.76–1.85 ms` + `meanDisplayMs=1.83–2.17 ms` (`meanFrameMs=31.50–35.47 ms`).
   - **Evidence:** `r3_v03_v08_results.json`, `r3_v08_part2_results.json`, `device.log`.
3. **P3 (UI inset polish) — Bottom gesture-bar overlap on `JPEG quality` dial & `Delete` preset confirmation:**
   - `APPLY 98%` text is now fully readable and centered, **but** its button (`bounds=[419,2257][661,2340]`) overlaps the white bottom Android gesture bar (`thumbs/r3c_jpeg_portrait_thumb.png`).
   - Similarly, `Delete “HeliumQATest”?` confirmation buttons `Cancel` (`[561,2273][761,2340]`) and `Confirm delete preset` (`[782,2273][1032,2340]`) sit flush at `y=2340` (`dumps/r3f_prd2.xml`). Add `navigationBarsPadding()` to modal bottom action rows.
4. **Verified FIXED since Round Two (closed):**
   - `M04` manual WB green/cyan cast across all 4 optical lenses (`2, 3, 4, 8`), tint, `2000K`, and `VIDEO` (`source=AUTO settled=true`).
   - `LCK` (`AE/AF lock`) disabled when both `ISO` and `MF` are manual (`enabled=false, clickable=false`).
   - `Apply bitrate` accessibility semantics (`enabled=false, clickable=false` on invalid; `enabled=true, clickable=true` on valid).
   - `RAW_ISP 1080p30` now runs `async=true` (`29.77 fps`, `2` drops).
   - `5500K` arc highlight mismatch (`6000K` no longer falsely yellow).
   - `MF` `0.105m` tick overlap.
   - `10-BIT` review thumbnail badge clipping at `360dp` + `1.6×` font scale.

---

## Cleanup Accounting & Residual State

- **Round Two media cleanup (`r2_cleanup_ledger.json`):** **`17/17` exact cross-checked paths deleted** (5 DNGs + 12 MP4s). Device count: `150 → 133` (exact match to original baseline `133`).
- **Round Three media cleanup (`r3_cleanup_ledger.json`):** **`8/8` exact cross-checked paths deleted** (1 DNG + 7 MP4s). Device count: `141 → 133` (exact match to baseline `133`).
  - `/sdcard/DCIM/Iris1/IRIS_1798729016313_dccc19e0-522a-4ca4-b572-6641b3a69c0d.dng` (`25,107,212 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727545365_1d503133-ffa9-42cc-9d33-fcf338e59d13.mp4` (`134,898,118 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727639938_251ff0d1-123e-4245-bce8-a0a7099e968c.mp4` (`128,872,793 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727736075_a99cbad6-c0f1-4c67-9d4e-5d6925b2a1de.mp4` (`130,469,444 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727820284_306196c2-ad5c-4d17-81a9-0e569a061388.mp4` (`130,376,749 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727902135_d73c4bac-eaf4-4963-a945-b3cc5ad134ea.mp4` (`23,777,326 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798727981980_cef182c8-3e7d-45f3-aa47-0ba09e95e28b.mp4` (`128,438,479 B`)
  - `/sdcard/Movies/Iris1/IRIS_1798728173755_e6ab9f0e-8105-4761-bd41-209998b0c2ff.mp4` (`128,740,943 B`)
- **Device state restored:** `Default video bitrate = 50 MBPS`, `Self-timer = OFF`, `font_scale=1.0`, `wm size 1080×2340`, `user_rotation=0`, `accelerometer_rotation=0` (original value preserved), `Active Camera Clients: []`, `dev.iris.one` untouched (`2026-12-30 22:18:38`), emulator cleanly shut down.
- **One residual QA artifact:** User preset **`HeliumQATest`** remains saved in `dev.iris.one.qa` (Cancel verified; confirmed delete needs tapping `desc="Confirm delete preset"`).

## Unverified / Next Cases

1. Fix & retest emulator `key=10` `client=true` `GradeProgram.upload` hang + `EGL 0x3003`, then re-run `BaselineExposure (c62a)` DNG, JPEG recovery, and `B05` `Start recording`.
2. Physical `RAW` vs `ISP` matched-exposure brightness re-comparison (`key=2`, `key=3`, `key=4`).
3. `CLEAN_GPU 1080p30` / `CLEAN_GPU 4K30` R3 control clips and `LAPSE` Log direct-transfer check.
4. `P05` `volume` cancel with `Volume buttons = Shutter`.
5. `R02` confirmed deletion of `HeliumQATest` using `desc="Confirm delete preset"`.
6. Bright-scene `P04`, `G03`, duplicate `.cube` picker reuse, `Zebra` dial gesture-bar check, `B03`, and `B08`.
