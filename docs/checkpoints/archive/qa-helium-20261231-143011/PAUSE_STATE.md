> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/qa-helium-20261231-143011/PAUSE_STATE.md.  
> Original SHA-256: `ff8245e01e02e4619f062920663020facb6f1b3b474c2d375fe0dc5ba41e30dc`

# IrisI QA Pause Checkpoint (Battery Guard Stopped at 10%)

- **Paused at:** 2026-12-31 15:26 (+06:00) — automatic battery guard stopped cleanly at **`10%`** (`37.2 °C`, `thermal_status=3`).
- **Build under test:** `app/build/outputs/apk/qa/app-qa.apk` (`dev.iris.one.qa`, `1.1.1-beta.1-qa`, code `3`, SHA-256 `B67368F30D606879111E9C75F0C8C73B05D544E7811387A9F70F1D4DF6CA4428`).
- **Run folder:** `build/iris-qa/qa-helium-20261231-143011/`
- **Host QA folder:** `build/iris-qa/20261231T083021603271Z/`
- **Untouched:** `dev.iris.one` (`1.1.1-beta.1`), `physical-7405e0f`, and all `133` pre-existing personal media files.
- **Safe phone state:** `font_scale=1.0`, `wm size reset`, app backgrounded (`KEYCODE_HOME`), `Active Camera Clients: []`.
- **Settings changed to restore at cleanup:** `Default video bitrate` is currently `100 MBPS` (was `50 MBPS`, changed during `pass3b` bitrate validation). Everything else should be back to default (`PHOTO`, `DNG`, `Prefer RAW preview=ON`, `Start with expanded telemetry HUD=OFF`, `Self-timer=OFF`).

## Completed So Far
1. **Host QA (`A01`, `B02`) — PASS**: `BUILD SUCCESSFUL in 2m 32s`, `202/202` JUnit tests (`camera-core`: 154, `render-core`: 19, `stab-core`: 4, `ui-viewfinder`: 25; `0` fail/err/skip), `0` lint errors / `28` warnings (unchanged vs baseline `20261230T160007270874Z`).
2. **Pass #1 (Photo preview source & persistence) — DONE** (`pass1_results.json`): All 7 physical lenses (`2`–`8`) + 4 optical routes (`0.6×`, `1×`, `4.8×`, `Front`) confirmed `RAW`/`SENSOR_RAW` when ON (with CFA, sizes, GPU first frame, 0 fallbacks) and `ISP`/`DEVICE` when OFF; cold-start persistence verified both ways. Observations: RAW preview significantly darker than ISP at identical exposure (Front ISO 82 1/30s: mean luma `104.8` vs `174.7`; `0.6×`: `30.2` vs `110.5`; `4.8×`: `39.0` vs `85.8`); magenta highlight clipping on blown-out `0.6×` window. No non-RAW route exists on Pixel 7 Pro (`UNSUPPORTED`).
3. **Pass #2 (Shared RAW reader & P04) — DONE** (`pass2c_results.json`):
   - Idle `0` files (ON & OFF), `0` errors.
   - Single DNG (`4080×3072`, `25,107,212 B`, `GBRG`, `dngDirect=true`), timed 2s DNG, long-exp `1/4s` DNG (`249.99 ms`), JPEG (`4080×3072`).
   - 3-frame RAW burst (0 EV): `3/3` distinct timestamps, `saved=3 dropped=0`.
   - **P04 AEB ±1 EV**: `3/3` distinct, `saved=3 dropped=0`, exact `-1.0 / 0.0 / +1.0` log2 ratios (`124.99 / 249.99 / 499.99 ms`, `ISO 60`).
   - **P04 AEB ±2 EV**: `3/3` distinct, `saved=3 dropped=0`, exact `-2.0 / 0.0 / +2.0` log2 ratios (`62.49 / 249.99 / 999.97 ms`, `ISO 60`).
   - Continuous RAW burst (∞, manual Stop): `9/9` distinct timestamps, `saved=9 dropped=0`, clean drain.
   - RAW preview OFF compare: `idle=0`, DNG `1`, JPEG `1`, 3-frame burst `3/3` distinct, `saved=3 dropped=0`.
4. **Pass #3 (Partial)** (`pass3_results.json`, `pass3b_results.json`):
   - Font scales `1.0` / `1.3` / `1.6`: all 5 accessibility names present, zero clipping, readable Pro status gracefully hides ISO at `1.6×`.
   - `HELD 1/37` companion confirmed; `mf_peaking_cleanup` (`showFocusPeaking=true → false`); `photo_format_stays_open` (`true/true/true/true`); `WB` tint (`TINT 2`, `WhiteBalance(kelvin=6000, tint=2)`).
   - **Findings**: (a) `JPEG quality` arc dial `APPLY 98%` button is left-aligned instead of centered/full-width. (b) Bitrate empty field shows inline error and sets `Apply bitrate` `clickable=false`, **but** still reports `enabled=true` in accessibility tree. (c) `MF` mixes units (`3.3m`/`0.88m` vs `3.39D`/`9.52D`). (d) `WB` open state hid the `LCK`/`AF` item from the manual strip — needs re-verification on resume.
5. **Pass #5 (Partial)** (`pass5_results.json`):
   - **B06 (`Start with expanded telemetry HUD`) — PASS** (was FAIL on baseline `7405e0f`): 3/3 cold launches expanded when ON (`PID 421`, `903`, `1316`), 3/3 collapsed when OFF (`PID 1758`, etc.).
   - **Torch background/resume — PASS**: ON → Home → Resume → cleanly OFF.
6. **Pass #4 (Partial — Warm 2/3 RAW ISP 4K30 clips)** (`pass4_results.json`):
   - `raw_4k30_1`: `16.61 fps` (`170` frames / `10.24 s`, `137` dropped, `138` gaps, max gap `100.11 ms`, `103.12 Mbps`, `35.7→35.8 °C`, `status 1→2`). GL submission: `meanFrameMs=59.96 ms` (`meanUploadMs=13.39`, `meanEncodeMs=45.81`, `meanDisplayMs=1.48`), `codecDrops=0`.
   - `raw_4k30_2`: `16.37 fps` (`167` frames / `10.20 s`, `139` dropped, `140` gaps, max gap `101.14 ms`, `102.91 Mbps`, `36.5→36.7 °C`, `status 2`). GL submission: `meanFrameMs=60.54 ms` (`meanUploadMs=14.45`, `meanEncodeMs=45.34`, `meanDisplayMs=1.42`), `codecDrops=0`.
   - Both fell back: `RGB10 surface rejected, negotiating P010: No compatible EGL RGB10 config for encoder=true`.
   - Both show magenta highlight clipping on bright outdoor window; zero `0x505`, GL errors, ANR, or PID change (`6322`).

## Remaining to Run After Charging & Cooling
1. Fix `"Rec. 709"` space in `pass4_video_perf.py` (option text is `'Rec. 709'`), run **3× cool RAW ISP 4K30**, **Open Gate `2560×1920`**, **RAW ISP `1080p30`**, **CLEAN_GPU `4K30` & `1080p30`**, and **extended `A09` (`4K VIDEO ↔ PHOTO` + font-scale changes)**.
2. Re-run `pass3b` leftover pieces: `EV` dial (with exposure in AUTO), `zebra` dial, bitrate `empty`/`zero`/`decimal`/`excessive` screenshots, compact `360dp` width (with app foreground), and verify `LCK`/`AF` visibility when `WB` is open.
3. Re-run `pass5` leftover pieces: duplicate `.cube` import reuse under different names, `10-bit Log` timelapse + MediaStore metadata (fix `force-stop com.google.android.documentsui` cleanup).
4. Revisit remaining suite gaps (`M01`, `M02`, `P04` bright scene, `P05` cancellations, `G03`, `V04`, `V06`, `R01`, `R02`).
5. Restore `Default video bitrate` to `50 MBPS`, remove ONLY new QA fixtures (diff against `initial_media_ls.txt` — pre-existing count was `133`), remove QA `.cube` files from `/sdcard/Download/`, write final `FULL_REPORT.md`.
