> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/qa-helium-20261231-143011/FULL_REPORT.md.  
> Original SHA-256: `1bd0d453d1311489cd944e848b4eb0382958c4a17839bd9ceca267085e0b6b02`

# IrisI Candidate QA Report — Helium Pass

## Decision and Scope

- **Release Decision:** **HOLD** (pending triage/fixes for P1/P2 defects below, remaining suite items, and release review).
- **Candidate APK:** `app/build/outputs/apk/qa/app-qa.apk` (**IrisI QA**)
- **Package / Version:** `dev.iris.one.qa` (`1.1.1-beta.1-qa`, `versionCode=3`, `minSdk=28`, `targetSdk=37`)
- **Signer:** Debug-signed (`CN=Android Debug`, SHA-256 `AB149B159B51198766D7187E51DAAD04CE5574BD39316032C0276F33727A55DB`). Leaves signed beta `dev.iris.one` (`1.1.1-beta.1`, `lastUpdateTime=2026-12-30 22:18:38`) untouched; cannot qualify a signed upgrade or prove release-build performance.
- **APK SHA-256:** `B67368F30D606879111E9C75F0C8C73B05D544E7811387A9F70F1D4DF6CA4428` (verified match before install).
- **Git Base:** `7405e0f1339c31dbc11fd8461c67634ed8b1d05e` + 28 modified tracked files & 4 untracked paths on branch `testing/iris1-camera-logic` (preserved untouched; no edits, commits, or Gradle clean).
- **Target Device:** Google Pixel 7 Pro (`cheetah`, Android 17 / API 37, `1080×2340` @ `420 dpi`, `21 GB` free, serial `<REDACTED_SERIAL>`).
- **Run Folders:**
  - Host QA: `build/iris-qa/20261231T083021603271Z/`
  - Physical QA: `build/iris-qa/qa-helium-20261231-143011/`
  - Baseline preserved intact: `build/iris-qa/physical-7405e0f/`
- **Host Gradle / Test / Lint (`A01`, `B02`):**
  - `BUILD SUCCESSFUL in 2m 32s` (`241 actionable tasks: 49 executed, 192 up-to-date`)
  - JUnit: **`202` passed, `0` failed, `0` errors, `0` skipped** (`camera-core`: 154, `render-core`: 19, `stab-core`: 4, `ui-viewfinder`: 25)
  - Lint: **`0` Fatal, `0` Error, `28` Warnings** (`app`: 10, `camera-core`: 9, `render-core`: 3, `stab-core`: 0, `ui-viewfinder`: 6) — **0 new warnings** vs `20261230T160007270874Z`.
- **Global Log Scan (`device.log`, `6,145` lines):**
  - `0x505`: **0** · `GL_ERROR`/`glError`: **0** · `ANR in dev.iris.one.qa`: **0** · `FATAL EXCEPTION`: **0** · `RAW photo preview unavailable`: **0** · `Reader busy`: **0**
  - `RGB10 surface rejected, negotiating P010`: **46** (expected recoverable negotiation fallback on Mali-G710 once per video/timelapse session entry).

---

## Regression Pass Results

| ID / Area | Target | Status | Summary & Observed Evidence | Evidence |
|---|---|---|---|---|
| **A01** Build, unit tests, lint, boundary | Host | **PASS** | `BUILD SUCCESSFUL in 2m 32s`, `202/202` JUnit, `0` lint errors / `28` warnings. | `20261231T083021603271Z/REPORT.md` |
| **B02** Lint & test diff vs baseline | Host | **PASS** | All 5 modules unchanged (`10/9/3/0/6` warnings). | `20261231T083021603271Z/*-lint.xml` |
| **Pass #1** Photo preview source (`SENSOR_RAW` vs `DEVICE`) | Pixel 7 Pro | **PASS (with visual findings)** | All 7 physical lenses (`2`–`8`) & 4 optical routes (`0.6×`→3, `1×`→2, `4.8×`→4, `Front`→8) showed `RAW` badge, `Preview · RAW sensor (Iris demosaic)`, `photoPreview=SENSOR_RAW`, exact CFAs (`GBRG`: 2/5, `RGGB`: 3, `BGGR`: 4/6, `GRBG`: 7/8), `0` fallback warnings. Disabling `Prefer RAW photo preview` switched every optical lens to `ISP`/`DEVICE`. Cold-start persistence verified both OFF (`PID 18990`) & ON (`PID 19479`). **Note:** RAW preview is ~2× darker than ISP at identical exposure (`Front` ISO 82 1/30s: mean luma `104.8` vs `174.7`), and `0.6×` shows magenta highlight clipping in blown-out window highlights. | `pass1_results.json`, `thumbs/p1_*` |
| **Pass #1** Non-RAW route fallback | Pixel 7 Pro | **UNSUPPORTED** | All discovered physical routes (`2`–`8`) on Pixel 7 Pro advertise RAW. | `device.log` (`Video capabilities key=2..8`) |
| **Pass #2** Idle zero files (ON & OFF) | Pixel 7 Pro | **PASS** | `0` files saved while preview idle (RAW ON 5–6 s, RAW OFF 4 s), `0` queue errors. | `pass2c_results.json` |
| **Pass #2** Single DNG, JPEG, timed 2s DNG, long-exp `1/4s` DNG | Pixel 7 Pro | **PASS** | All `4080×3072`, DNG `25,107,212 B`, `CFA=[1,2,0,1]` (`GBRG`), `dngDirect=true`, exact ISO/exp match (`0.01666s`, `0.24999s`, plus earlier `0.07692s` DNG). Zero phantom saves or reader stalls. | `pass2c_results.json`, `pass2_results.json` |
| **Pass #2** 3-frame RAW burst (0 EV, ON & OFF) | Pixel 7 Pro | **PASS** | ON: `3/3` distinct timestamps, `saved=3 dropped=0 bytes=75321636`. OFF: `3/3` distinct, `saved=3 dropped=0`. | `pass2c_results.json` |
| **Pass #2** Continuous RAW burst (∞, manual Stop) | Pixel 7 Pro | **PASS** | `9/9` distinct timestamps, `saved=9 dropped=0 bytes=225964908`, clean drain. | `pass2c_results.json` |
| **P04** AEB ±1 EV & ±2 EV (indoor/normal scene) | Pixel 7 Pro | **PASS** | **±1 EV:** `ISO 60`, `124.99 / 249.99 / 499.99 ms`, `log2 = -1.000 / 0.000 / +1.000`, `saved=3 dropped=0`. **±2 EV:** `ISO 60`, `62.49 / 249.99 / 999.97 ms`, `log2 = -2.000 / 0.000 / +2.000`, `saved=3 dropped=0`. Bright-scene P04 not yet run (`UNVERIFIED`). | `pass2c_results.json` |
| **Pass #3** Font scaling (`1.0`/`1.3`/`1.6`) & a11y names | Pixel 7 Pro | **PASS** | All 5 a11y labels (`ISO sensitivity`, `Shutter speed`, `Manual focus`, `White balance`, `Exposure compensation`) present, `0` clipping. Pro status gracefully drops ISO at `1.6×`. | `pass3_results.json`, `thumbs/p3_font_*` |
| **Pass #3** Arc dials, `HELD`, peaking cleanup, format persistence | Pixel 7 Pro | **PASS (with defects)** | `HELD 1/37` confirmed; `mf_peaking_cleanup` (`true → false`); `photo_format_stays_open` (`open_after_jpeg/burst/dng=true`, `closed_on_outside_tap=true`); `WB` tint (`TINT 2`, `WhiteBalance(kelvin=6000, tint=2)`); `EV` dial (`0` → `+0.33` → `-0.17` → `0 EV`, `evSteps=[-1,0,1,2]`). **Defects:** P1 green cast at `6000K` manual WB; P2 `LCK`/`AF` disappears when `WB` open; P3 `JPEG quality` `APPLY 98%` left-aligned; P2 empty bitrate `Apply bitrate` reports `enabled=true` despite `clickable=false`; P3 `MF` mixes meters and diopters. | `pass3_results.json`, `pass3b_results.json`, `pass6_results.json`, `pass6b_results.json`, `thumbs/p3b_jpeg_dial_thumb.png`, `thumbs/p6_ev_open_thumb.png` |
| **Pass #3** Bitrate validation screenshots, zebra dial, compact `360dp` width | Pixel 7 Pro | **UNVERIFIED** | Partial evidence gathered: inline error + `clickable=false`/`enabled=true` verified in `p3b_br_empty.xml`; `p6_compact_360dp_thumb.png` captured sideways Settings dialog rotation mismatch; full portrait screenshots of `zero`/`decimal`/`excessive`/zebra dial still pending. | `dumps/p3b_br_empty.xml`, `thumbs/p6_compact_360dp_thumb.png` |
| **Pass #4 / V08** Video performance & GL timing | Pixel 7 Pro | **FAIL (sustained 4K30 RAW)** | See full table below. `RAW_ISP 4K30`: `22.30 fps` cool (`status 1`), `14.16–16.81 fps` warm (`status 2`). Baseline was `17.18–22.07 fps`. `RAW_ISP 1080p30`: **`29.99 fps` (0 drops)**. `CLEAN_GPU 4K30`: **`28.54 fps` (15 drops)**. `CLEAN_GPU 1080p30`: **`29.99 fps` (0 drops)**. All clips used `P010` fallback (`meanEncodeMs` dominates). | `pass4_results.json`, `pass4b_results.json`, `pass4c_results.json` |
| **A09 (ext.)** 10× `4K VIDEO ↔ PHOTO` + font-scale changes | Pixel 7 Pro | **PASS** | `PID 6322 → 6322` (`10/10` constant), `0` `0x505`, `0` GL errors, `0` ANRs, `0` crashes (`10` expected recoverable `RGB10 → P010` warnings). | `pass4c_results.json` |
| **B06** Expanded telemetry HUD (3 cold launches each) | Pixel 7 Pro | **PASS (FIXED vs `7405e0f`)** | ON: `3/3` cold launches expanded (`PID 421`, `903`, `1316`). OFF: `3/3` cold launches collapsed (`PID 1758`, etc.). | `pass5_results.json`, `thumbs/p5_b06_expanded_on_1_thumb.png` |
| **Pass #5** Torch stays off after background/resume | Pixel 7 Pro | **PASS** | Turned torch ON → `KEYCODE_HOME` → Resume → cleanly OFF (`Turn torch on`). | `pass5_results.json`, `thumbs/p5_torch_resumed_thumb.png` |
| **Pass #5 / C01** 10-bit Log timelapse + gallery metadata | Pixel 7 Pro | **PASS** | `IRIS_1798713264596...mp4`: `1920×1080`, `28` frames, `0` dropped, `23.999 fps`, `1166700 µs` (`28/24s` exact), `51.39 Mbps` (req `50 Mbps`), `GPU grade profile=LOG maxError=0`, `outputBits=10`, AE/AWB locked (`frame=125`, `aeState=3, awbState=3`). Container tags are SDR (`color-standard=1, color-transfer=3`); flat Log curve confirmed visually. Gallery preview `thumbnail=true`, `decoded=189×106`. | `device.log`, `thumbs/p6g_timelapse_log_strip.png` |
| **P05** Self-timer cancel (`5S` via `KEYCODE_BACK`) | Pixel 7 Pro | **PASS** | Cancelled mid-countdown with `0` files saved; stayed in app (`dev.iris.one.qa`). Button/volume/Home cancel variants still `UNVERIFIED`. | `pass6d_results.json` |
| **Pass #5** Duplicate `.cube` import reuse | Pixel 7 Pro | **UNVERIFIED** | Blocked by DocumentsUI / Google Drive preview hijack during automated picking. Temp `.cube` files cleaned from `/sdcard/Download/`. | `pass6g_run.py` log |
| **M01, M02, G03, V04, V06, R01, R02** & rest | Pixel 7 Pro | **UNVERIFIED** | Not yet executed in this QA candidate session. | — |
| **B03, B04, B05, B08** (AVD-only) | AVD | **PENDING** | Deferred to emulator pass (no AVD running). | — |
| **R06** Safe cleanup | Pixel 7 Pro | **PASS** | `133` baseline → `176` before → **`43` `IRIS_17987*` deleted** → **`133` after** (`0` missing, `0` residual). QA `.cube` files deleted. `dev.iris.one` untouched. `font_scale=1.0`, `wm size 1080x2340`, `Active Camera Clients: []`. **Note:** `dev.iris.one.qa` `Default video bitrate` remains `100 MBPS` (was `50 MBPS`). | `cleanup_ledger.json` |

---

## Video Media & GL Timing Measurements (`Pass #4`)

*(Requested bitrate `100 Mbps`, `30 fps`, `Rec. 709`, `10-bit HEVC`, `48 kHz 2 ch AAC ~191 kbps`; all clips monotonic DTS, `codecDrops=0`, `0` `0x505` / GL errors; all clips hit `RGB10 → P010` fallback.)*

| Clip | Pipeline / Output | Thermal (`status`, Skin °C) | Duration / Frames | FPS | Drops / Gaps | Max Gap | `meanFrame` / `Upload` / **`Encode`** / `Display` ms | Mean Luma |
|---|---|---|---|---|---|---|---|---|
| `raw_4k30_cool_1` | `RAW_ISP` `3840×2160` | `1→1`, `41.7→42.2` | `10.27 s` / `229` | **`22.30`** | `79 / 79` | `100.03 ms` | `44.64` / `9.31` / **`34.79`** / `0.94` | `34.0` |
| `raw_4k30_cool_3` | `RAW_ISP` `3840×2160` | `2→2`, `42.8→43.1` | `10.47 s` / `176` | `16.81` | `138 / 139` | `100.06 ms` | `59.11` / `14.55` / **`43.71`** / `1.48` | `34.6` |
| `raw_4k30_1` (warm) | `RAW_ISP` `3840×2160` | `1→2`, `42.8→43.2` | `10.24 s` / `170` | `16.61` | `137 / 138` | `100.11 ms` | `59.96` / `13.39` / **`45.81`** / `1.48` | `45.1` |
| `raw_4k30_2` (warm) | `RAW_ISP` `3840×2160` | `2→2`, `43.3→43.7` | `10.20 s` / `167` | `16.37` | `139 / 140` | `101.14 ms` | `60.54` / `14.45` / **`45.34`** / `1.42` | `45.4` |
| `raw_4k30_cool_2` | `RAW_ISP` `3840×2160` | `2→2`, `43.1→43.5` | `10.24 s` / `145` | **`14.16`** | `162 / 164` | `133.39 ms` | `69.97` / `17.58` / **`51.52`** / `1.73` | `34.8` |
| `raw_og30` | `RAW_ISP` `2560×1920` (OG) | `2→2`, `43.2→43.4` | `10.54 s` / `221` | `20.97` | `95 / 95` | `100.04 ms` | `47.32` / `12.90` / **`33.31`** / `1.47` | `30.1` |
| `raw_1080p30` | `RAW_ISP` `1920×1080` | `1→1`, `42.1→42.9` | `10.27 s` / `308` | **`29.99`** | **`0 / 0`** | `37.81 ms` | `23.87` / `6.84` / **`16.12`** / `1.01` | `34.0` |
| `clean_4k30` | `CLEAN_GPU` `3840×2160` | `2→2`, `42.9→42.9` | `10.34 s` / `295` | **`28.54`** | `15 / 15` | `70.03 ms` | `34.54` / `0.58` / **`32.83`** / `1.30` | **`78.0`** |
| `clean_1080p30` | `CLEAN_GPU` `1920×1080` | `2→2`, `43.2→43.4` | `10.20 s` / `306` | **`29.99`** | **`0 / 0`** | `38.28 ms` | `12.36` / `0.66` / **`10.07`** / `1.64` | **`77.6`** |

*(Baseline `physical-7405e0f` RAW 4K was `17.18–22.07 fps`.)*

---

## Defects & Findings (Prioritized for Codex)

1. **P1 — Manual WB `6000K` (`tint=0`) produces a severe green cast on `key=2` (`M04`):**
   - **Repro:** Open Photo mode on `1×` (`key=2`) → open `WB` → select `6000K` (`tint=0`).
   - **Actual:** `First TotalCaptureResult` logs `RggbGains(red=1.0496, greenEven=1.0314, greenOdd=1.0314, blue=1.0)` and preview turns vivid green (vs AUTO WB `R≈2.07–2.19, G=1.0, B≈1.46–1.58`).
   - **Evidence:** `device.log` (`16:17:52.256`), `thumbs/p6_ev_open_thumb.png`.
2. **P1 — Sustained `RAW_ISP 4K30` drops to `14.16–22.30 fps` (Open Gate `20.97 fps`) via `P010` fallback (`V08`):**
   - **Actual:** Every session rejects RGB10 (`No compatible EGL RGB10 config for encoder=true`) and negotiates `P010`. `meanEncodeMs` dominates (`34.79 ms` at `status 1`, `43.71–51.52 ms` at `status 2`, vs `32.83 ms` on `CLEAN_GPU 4K30`). `RAW_ISP 1080p30` locks at `29.99 fps` (`0` drops).
   - **Evidence:** `pass4_results.json`, `pass4b_results.json`, `pass4c_results.json`.
3. **P2 — Shared RAW demosaic pipeline renders ~2× darker than `ISP`/`CLEAN_GPU` & clips bright highlights magenta:**
   - **Actual:** Identical exposure `Front` (`ISO 82, 1/30s`): `RAW` mean luma `104.8` vs `ISP` `174.7`. Identical scene video: `RAW_ISP` `34.0–34.8` vs `CLEAN_GPU` `77.6–78.0`. Blown-out outdoor window shows magenta/pink cast in `0.6×` RAW photo preview and RAW 4K30 clips.
   - **Evidence:** `thumbs/p1_raw_on_opt_Front_compact_thumb.png`, `thumbs/p1_raw_off_opt_Front_compact_thumb.png`, `thumbs/p1_raw_on_opt_0.6__compact_thumb.png`, `thumbs/p4c_raw_1080p30_strip.png`, `thumbs/p4c_clean_4k30_strip.png`.
4. **P2 — `LCK`/`AE/AF lock` disappears from the manual strip when `WB` drawer is open:**
   - **Repro:** Reset all manual controls to AUTO → tap `WB`. Only 5 items (`ISO`, `SS`, `MF`, `WB`, `EV`) appear; `LCK` is gone (`lock_nodes=[]`).
   - **Evidence:** `pass6_results.json`, `thumbs/p3_wb_open_thumb.png`, `thumbs/p6_ev_open_thumb.png`.
5. **P2 — Empty video bitrate input leaves `Apply bitrate` reporting `enabled=true` in accessibility tree:**
   - **Repro:** Settings → `Default video bitrate` → clear text field. Inline error appears and `clickable=false`, but `enabled=true` in accessibility semantics.
   - **Evidence:** `dumps/p3b_br_empty.xml`.
6. **P3 — UI polish & orientation edge cases:**
   - `JPEG quality` arc dial `APPLY 98%` button is left-aligned instead of centered/full-width (`thumbs/p3b_jpeg_dial_thumb.png`).
   - `MF` arc mixes meters (`3.3m`, `0.88m`) and diopters (`3.39D`, `9.52D`) (`thumbs/p3_mf_open_thumb.png`).
   - Resizing (`wm size 945x2048`) while Settings was sideways left a modal picker clipped/unrotated (`thumbs/p6_compact_360dp_thumb.png`).

---

## Outstanding Checks & Cleanup Accounting

- **Cleanup:** `43/43` QA media files deleted (`133` baseline preserved, `0` missing, `0` residual), `helium_qa_dup_a/b.cube` deleted, `font_scale=1.0`, `wm size 1080x2340`, `Active Camera Clients: []`, `dev.iris.one` untouched.
- **Unrestored QA-only setting:** `dev.iris.one.qa` `Default video bitrate` is `100 MBPS` (was `50 MBPS`).
- **Next unfinished cases:** Duplicate `.cube` import reuse (manual picker step), portrait screenshots of bitrate errors & zebra dial, bright-scene `P04`, `P05` button/volume/Home cancellations, `M01`, `M02`, `G03`, `V04`, `V06`, `R01`, `R02`, and AVD-only `B03`/`B04`/`B05`/`B08`.
