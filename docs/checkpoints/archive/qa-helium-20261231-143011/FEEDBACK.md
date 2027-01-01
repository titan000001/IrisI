> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: User-provided Helium transcript for qa-helium-20261231-143011.  
> Original SHA-256: `31a488bee0a6d9c24306e0948d11d7916ba9f828a76fd50672ffbdaa15a0097e`

Ran list connected ADB devices and mDNS services
Edited qa_lib.py
Ran check battery, charging status, and thermals
Ran run pass 4b cool video performance and extended A09 tests · Exited with code 1
Created pass6_leftovers.py

Connected to the Pixel 7 Pro over wireless ADB (`31%` AC charging, `Thermal Status: 0`, `34.1 °C`, `VIRTUAL-SKIN: 35.2 °C`, camera idle). Running **Pass #4b** (`pass4_video_perf.py`: 3× cool RAW ISP 4K30 with background cooldown between clips, Open Gate `2560×1920`, RAW ISP `1080p30`, `CLEAN_GPU` `4K30` & `1080p30`, and extended `A09` with font-scale changes). Waiting for completion.

Checked task Run pass 4b cool video performance and extended A09 tests

Pass #4b is running smoothly over wireless ADB (`raw_4k30_cool_1` and `raw_4k30_cool_2` recorded; battery charging up from `34%` to `36%`, `PID 6322` constant). Pulling each ~130 MB 4K clip over Wi-Fi takes ~45–60 s. Waiting for the remaining clips and extended `A09` to finish.

Ran summarize 3x cool RAW ISP 4K30 and Open Gate results
Created pass4c_controls_a09.py
Ran run pass 4c RAW 1080p30, Clean GPU 4K30/1080p30, and extended A09 · Exited with code 1
Analyzed p4_raw_4k30_cool_1_strip.png
Analyzed p4_raw_og30_strip.png

Pass #4b recorded all **3× cool RAW ISP 4K30** clips plus **Open Gate `2560×1920`** (`PID 6322`, zero `0x505`/GL errors/ANRs, `codecDrops=0`):
- `raw_4k30_cool_1` (`status 1`, skin `41.7→42.2 °C`): **`22.30 fps`** (`79` drops, max gap `100.03 ms`, `meanFrameMs=44.64`: upload `9.31`, encode `34.79`, display `0.94`).
- `raw_4k30_cool_3` (`status 2`, skin `42.8→43.1 °C`): **`16.81 fps`** (`138` drops, max gap `100.06 ms`, `meanFrameMs=59.11`: upload `14.55`, encode `43.71`, display `1.48`).
- `raw_4k30_cool_2` (`status 2`, skin `43.1→43.5 °C`): **`14.16 fps`** (`162` drops, max gap `133.39 ms`, `meanFrameMs=69.97`: upload `17.58`, encode `51.52`, display `1.73`).
- `raw_og30` (`2560×1920`, `status 2`, skin `43.2→43.4 °C`): **`20.97 fps`** (`95` drops, max gap `100.04 ms`, `meanFrameMs=47.32`: upload `12.90`, encode `33.31`, display `1.47`).
- Every clip fell back from RGB10 to `P010` (`No compatible EGL RGB10 config for encoder=true`).

Now running **Pass #4c** (`pass4c_controls_a09.py`: `raw_1080p30`, `clean_4k30`, `clean_1080p30`, and extended `A09` with font-scale changes + `4K VIDEO ↔ PHOTO` transitions). Waiting for completion.

Ran check advertised RAW ISP resolutions in Resolution dialog
Edited pass4c_controls_a09.py
Ran re-run pass 4c with scrollable container bounds · Exited with code 1

Fixed dialog scrolling in `pass4c_controls_a09.py` (using the scrollable container's bounds so the swipe doesn't dismiss the sheet) and re-launched it to finish `raw_1080p30`, `clean_4k30`, `clean_1080p30`, and extended `A09`. Waiting for completion.

Ran check p4c_cfg2 labels
Ran check exact advertised Video capabilities for key=2
Ran check advertised RAW_ISP resolutions for key=2
Edited pass4c_controls_a09.py
Ran run pass 4c RAW 1080p30, Clean GPU controls, and extended A09 · Exited with code 1

Added empty-dump retries to `pass4c_controls_a09.py` (confirmed `1920×1080` is advertised on both `RAW_ISP` and `CLEAN_GPU` for `key=2`, below `CHANGES FRAME RATE`). Waiting for `raw_1080p30`, `clean_4k30`, `clean_1080p30`, and extended `A09` to complete.

Ran inspect Resolution dialog scroll dumps
Ran read exact Resolution dialog node bounds
Edited pass4c_controls_a09.py
Ran run pass 4c with orientation-aware dialog scroll

Aha — the `Resolution` dialog was rotated 90° (landscape) while the phone was on its side, so vertical swipes were dismissing the sheet instead of scrolling it. Added orientation-aware X/Y scrolling to `pass4c_controls_a09.py` and re-launched it. Waiting for completion.

Checked task Run pass 4c with orientation-aware dialog scroll

`raw_1080p30`, `clean_4k30`, and `clean_1080p30` all finished cleanly (`PID 6322`, battery charging at `42%`). Waiting for extended `A09` (`4K VIDEO ↔ PHOTO` + font-scale changes) to wrap up.

Ran summarize pass 4c video control clips and extended A09
Ran run pass 6 leftover dials, compact width, P05, duplicate LUT, and Log timelapse
Analyzed p4c_raw_1080p30_strip.png
Analyzed p4c_clean_4k30_strip.png

Pass #4 (**Video Performance & Stability**) is complete across 9 clips + extended `A09` (`PID 6322` constant, zero `0x505`/GL errors/ANRs):
- `raw_1080p30` (`status 1`): **`29.99 fps`** (`0` drops, `meanFrameMs=23.87`, upload `6.84`, encode `16.12`, display `1.01`).
- `clean_4k30` (`status 2`): **`28.54 fps`** (`15` drops, `meanFrameMs=34.54`, upload `0.58`, encode `32.83`, display `1.30`).
- `clean_1080p30` (`status 2`): **`29.99 fps`** (`0` drops, `meanFrameMs=12.36`, upload `0.66`, encode `10.07`, display `1.64`).
- Extended `A09` (`10` rounds `4K VIDEO ↔ PHOTO` with `font_scale` `1.0 → 1.3 → 1.6 → 1.0`): **PASS** (`10/10` same PID, `0` non-RGB10 errors).
- Also confirmed same-scene `mean_luma` difference is shared across the RAW pipeline (`RAW_ISP`: `34.0–34.8` vs `CLEAN_GPU`: `77.6–78.0`).

Now running **Pass #6** (`pass6_leftovers.py`: `EV` dial, `WB` lock check, bitrate validation screenshots + restore `50 Mbps`, zebra dial, compact `360dp` width, `P05` timer cancel, duplicate `.cube` reuse, and 10-bit Log timelapse + MediaStore metadata). Waiting for completion.

Analyzed p6_compact_360dp_thumb.png
Analyzed p6_ev_open_thumb.png
Created pass6b_leftovers.py
Ran run pass 6b fresh EV, bitrate/zebra, P05, duplicate LUT, and Log timelapse · Exited with code 1
Ran check WB 6000K manual gains in device.log
Ran check full 6000K WB TotalCaptureResult gains

Found two real defects while inspecting Pass #6 screenshots:
1. **P1 — Manual WB `6000K` (`tint=0`) produces a severe green cast** on `key=2` (p6_ev_open_thumb.png (`qa-helium-20261231-143011/thumbs/p6_ev_open_thumb.png`)): applied `RggbGains(red=1.05, greenEven=1.03, greenOdd=1.03, blue=1.0)` vs AUTO WB's `R≈2.1, G=1.0, B≈1.5`.
2. **P2 — `LCK`/`AE/AF lock` disappears from the manual strip when `WB` is open** (`lock_nodes=[]` in both `p3_wb_open` and `p6_wb_open`).

Waiting for `pass6b_leftovers.py` (fresh `EV` dial, bitrate screenshots + restore `50 Mbps`, zebra dial, `P05` timer cancel, duplicate `.cube` import reuse, and 10-bit Log timelapse) to complete.

Created pass6c_finish.py
Ran run pass 6c bitrate/zebra, P05 cancel, duplicate LUT, and Log timelapse

**EV dial passed** (`0 EV` → `+0.33 EV` → `-0.17 EV` → `0 EV`, `evSteps=['-1', '0', '1', '2']`). Running `pass6c_finish.py` to capture bitrate validation screenshots, restore `50 MBPS`, capture the zebra dial, test `P05` timer cancel, duplicate `.cube` reuse, and 10-bit Log timelapse + MediaStore metadata. Waiting for completion.

Ran inspect why pass 6c could not find main buttons
Ran read initial auto-rotation settings
Created pass6d_final.py
Ran run pass 6d bitrate/zebra, P05, duplicate LUT, and Log timelapse · Exited with code 1

Running `pass6d_final.py` (battery `44%`, `35.2 °C`, portrait locked) to finish bitrate validation screenshots + restore `50 MBPS`, zebra dial, `P05` timer cancel, duplicate `.cube` import reuse, and 10-bit Log timelapse + MediaStore metadata. Waiting for completion.

Ran check p6d_s1 screen contents
Edited pass6d_final.py
Ran run pass 6d with orientation-aware Settings scroll · Exited with code 1

IrisI's accelerometer-rotated `Settings` sheet put rows sideways while the phone rested on its side. Added orientation-aware X/Y scrolling to `pass6d_final.py` and re-launched it to finish bitrate validation + restore `50 MBPS`, zebra dial, `P05` timer cancel, duplicate `.cube` reuse, and 10-bit Log timelapse + MediaStore metadata. Waiting for completion.

Ran run P05 cancel, duplicate cube import, and 10-bit Log timelapse · Exited with code 1

Running the 3 orientation-independent checks (`P05` timer cancel, duplicate `.cube` import reuse, and 10-bit Log timelapse + MediaStore metadata). Waiting for completion.

Ran check P05 back state and run duplicate cube + 10-bit Log timelapse · Exited with code 1

**P05 timer cancel (Back)** passed (`new_files={}`). Checking whether Back exited the app after cancelling and running duplicate `.cube` import reuse + 10-bit Log timelapse. Waiting for completion.

Ran check p6d_lut screen state
Ran wait for UI ready and run duplicate cube + 10-bit Log timelapse · Exited with code 1

Adding an explicit UI-ready wait before tapping `LUT` and running duplicate `.cube` import reuse + 10-bit Log timelapse. Waiting for completion.

Ran check device wake/lock state and p6e_wait contents
Ran run 10-bit Log timelapse and duplicate .cube reuse checks · Exited with code 1

Cleared the stray Docs preview (`com.google.android.apps.docs`), battery is now `50%`. Running `10-bit Log` timelapse + MediaStore check and duplicate `.cube` import reuse. Waiting for completion.

Ran check timelapse logs and newly created MP4 files
Ran run complete 10-bit Log timelapse and duplicate .cube reuse check · Exited with code 1
Created pass6g_run.py
Ran run pass 6g 10-bit Log timelapse and duplicate .cube reuse · Exited with code 1

The partial timelapse confirmed `LOG` grade (`maxError=0`, `outputBits=10`, AE/AWB locked at `frame=212`, exact 1.0 s capture spacing and `1/24s` output PTS) with SDR container tags (`color-standard=1, color-transfer=3`). Running `pass6g_run.py` to complete a full 12+ frame timelapse (stopped via the UI `Stop` button), check MediaStore metadata, and run the duplicate `.cube` import reuse check. Waiting for completion.

Analyzed p6g_timelapse_log_strip.png
Ran inspect saved 10-bit Log timelapse MP4, MediaStore, and logs
Ran clean up only new QA media fixtures and verify baseline preserved · Exited with code 1
Created cleanup_r06.py
Ran execute R06 cleanup and verify final device state · Exited with code 1
Edited cleanup_r06.py
Edited cleanup_r06.py
Ran run safe R06 cleanup and verify 133 baseline files intact
Ran scan full campaign device.log for errors and fallbacks

**10-bit Log timelapse** saved cleanly (`IRIS_1798713264596...mp4`, `28` frames, `0` dropped, `23.999 fps`, `1166700 µs` exact, `measuredBps=51,392,104`, `GPU grade profile=LOG maxError=0`, SDR container tags `color-standard=1, color-transfer=3`, flat Log look confirmed visually in contact strip). Waiting for safe **R06 cleanup** (`cleanup_r06.py`) to finish verifying all 133 baseline files remain untouched before writing `FULL_REPORT.md`.

Created FULL_REPORT.md

QA pass complete — **Release Decision: HOLD**. Full report saved to [FULL_REPORT.md](../qa-helium-20261231-143011/FULL_REPORT.md).

- **Verified build & host (`A01`, `B02` — PASS):** `app-qa.apk` (`dev.iris.one.qa`, `1.1.1-beta.1-qa`, code `3`, SHA-256 `B67368F30D606879111E9C75F0C8C73B05D544E7811387A9F70F1D4DF6CA4428`). `BUILD SUCCESSFUL in 2m 32s`, `202/202` JUnit tests (`0` fail/err/skip), `0` lint errors / `28` warnings (unchanged vs baseline). Report: [REPORT.md](../20261231T083021603271Z/REPORT.md).
- **No app edits, commits, or Gradle clean.** `dev.iris.one` (`1.1.1-beta.1`) and `physical-7405e0f` left untouched. Global log scan (`6,145` lines): **`0` `0x505`**, **`0` GL errors**, **`0` ANRs**, **`0` crashes**, **`0` `RAW photo preview unavailable`**, `46` expected recoverable `RGB10 → P010` negotiation warnings.

### Highlights & Passes
- **Pass #1 (Photo preview source):** All 7 physical lenses (`2`–`8`) & 4 optical routes (`0.6×`, `1×`, `4.8×`, `Front`) confirmed `RAW`/`SENSOR_RAW` when ON (with exact CFAs & `0` fallbacks), `ISP`/`DEVICE` when OFF, and cold-start persistence both ways. No non-RAW route exists on Pixel 7 Pro (`UNSUPPORTED`).
- **Pass #2 & `P04` (Shared RAW reader & AEB):** Idle `0` files (ON/OFF), single DNG (`25,107,212 B`, `4080×3072`, `GBRG`, `dngDirect=true`), timed 2s DNG, long-exp `1/4s` DNG, JPEG, 3-frame bursts ON & OFF (`3/3` distinct, `saved=3 dropped=0`), continuous burst (`9/9` distinct, `saved=9 dropped=0`), and exact **`P04` ±1 EV** (`-1.000 / 0.000 / +1.000`) & **±2 EV** (`-2.000 / 0.000 / +2.000`, `999.97 ms` +2 EV) log2 ratios.
- **Pass #3 (Controls & scaling):** `font_scale` `1.0`/`1.3`/`1.6` (all 5 a11y names, `0` clipping), `HELD 1/37` companion, `mf_peaking_cleanup` (`true → false`), `photo_format_stays_open`, `WB` tint (`TINT 2`), `EV` dial (`0 → +0.33 → -0.17 → 0 EV`, `evSteps=[-1,0,1,2]`).
- **Pass #4 (`A09` ext. & `V08`):** Extended `A09` (`10×` `4K VIDEO ↔ PHOTO` + font-scale changes) **PASS** (`PID 6322 → 6322`, `0` non-RGB10 errors). `RAW_ISP 1080p30`: **`29.99 fps`** (`0` drops). `CLEAN_GPU 4K30`: **`28.54 fps`** (`15` drops). `CLEAN_GPU 1080p30`: **`29.99 fps`** (`0` drops).
- **Pass #5 & `P05`:** **`B06`** **PASS** (was FAIL on `7405e0f`: `3/3` cold launches expanded ON, `3/3` collapsed OFF). Torch off after background/resume **PASS**. `P05` `5S` cancel via Back **PASS** (`0` files). **`10-bit Log` timelapse** **PASS** (`28` frames, `0` dropped, `23.999 fps`, `1166700 µs` exact, `GPU grade profile=LOG maxError=0`, SDR container tags `color-standard=1, color-transfer=3`, flat Log look confirmed visually in p6g_timelapse_log_strip.png (`qa-helium-20261231-143011/thumbs/p6g_timelapse_log_strip.png`)).

### Defects for Codex to Triage
1. **P1 — Manual WB `6000K` (`tint=0`) severe green cast (`key=2`, `M04`):** Applied `RggbGains(red=1.05, greenEven=1.03, greenOdd=1.03, blue=1.0)` vs AUTO WB `R≈2.1, G=1.0, B≈1.5` (p6_ev_open_thumb.png (`qa-helium-20261231-143011/thumbs/p6_ev_open_thumb.png`)).
2. **P1 — `RAW_ISP 4K30` drops to `14.16–22.30 fps` (Open Gate `20.97 fps`) via `P010` fallback (`V08`):** `meanEncodeMs` dominates (`34.79 ms` at `status 1`, `43.71–51.52 ms` at `status 2`, vs `32.83 ms` on `CLEAN_GPU 4K30`). Baseline was `17.18–22.07 fps`.
3. **P2 — Shared RAW demosaic pipeline ~2× darker than `ISP`/`CLEAN_GPU` & magenta highlight clipping:** `Front` (`ISO 82, 1/30s`): mean luma `104.8` vs `174.7`; same-scene video: `RAW_ISP` `34.0–34.8` vs `CLEAN_GPU` `77.6–78.0`; magenta cast in blown-out window highlights.
4. **P2 — `LCK`/`AE/AF lock` disappears from manual strip when `WB` is open** (`lock_nodes=[]`).
5. **P2 — Empty video bitrate input leaves `Apply bitrate` reporting `enabled=true`** despite `clickable=false` (p3b_br_empty.xml (`qa-helium-20261231-143011/dumps/p3b_br_empty.xml`)).
6. **P3 — UI polish:** `JPEG quality` dial `APPLY 98%` is left-aligned (p3b_jpeg_dial_thumb.png (`qa-helium-20261231-143011/thumbs/p3b_jpeg_dial_thumb.png`)); `MF` arc mixes meters and diopters; `wm size` resize while Settings was sideways clipped a modal picker.

### Cleanup & Next Steps
- **Cleanup (`R06` — PASS):** `133` baseline → `176` before → **`43` `IRIS_17987*` deleted** → **`133` after** (`0` missing, `0` residual). Temp `.cube` files deleted. `font_scale=1.0`, `wm size 1080x2340`, `Active Camera Clients: []`, battery `58%` charging. (`dev.iris.one.qa` `Default video bitrate` remains `100 MBPS`, was `50 MBPS`.)
- **Next unfinished cases:** Duplicate `.cube` import reuse (manual picker step), portrait screenshots of bitrate errors & zebra dial, bright-scene `P04`, `P05` remaining cancel variants, `M01`, `M02`, `G03`, `V04`, `V06`, `R01`, `R02`, and AVD-only `B03`/`B04`/`B05`/`B08`.
