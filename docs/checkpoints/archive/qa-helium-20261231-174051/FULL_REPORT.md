> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/qa-helium-20261231-174051/FULL_REPORT.md.  
> Original SHA-256: `6c7cd64ebd5de2c5a4e70a85df9c3ff421da1baa78b95b3ba375a7f2959ba118`

# IrisI Candidate QA Report — Helium Retest Pass

## Decision and Scope

- **Release Decision:** **HOLD** (P1 `M04` manual WB green/cyan cast persists on all 4 optical lenses; P1 `RAW_ISP 4K30` remains below 30 fps at `16.00–18.90 fps`; P2 `JPEG quality` / `Zebra threshold` portrait sheets clip `APPLY` below viewport; P2 `LCK` stays enabled when both `ISO` and `MF` are manual; P2 `Apply bitrate` accessibility semantics report `enabled=true, clickable=false`; emulator synthetic camera `key=10` DNG save throws `BaselineExposure (c62a)`).
- **Candidate APK:** `app/build/outputs/apk/qa/app-qa.apk` (**IrisI QA**)
- **Package / Version:** `dev.iris.one.qa` (`1.1.1-beta.1-qa`, `versionCode=3`, `minSdk=28`, `targetSdk=37`)
- **APK SHA-256:** `A2BA12FAC1691F652BDC7BD8513BD44B915769161563AFFE5549A29269CC69B9` (verified exact match before install).
- **Signer:** Debug-signed (`C=US, O=Android, CN=Android Debug`, SHA-256 `AB149B159B51198766D7187E51DAAD04CE5574BD39316032C0276F33727A55DB`). Matches existing `dev.iris.one.qa` install (`firstInstallTime=2026-12-31 14:30:51`, updated in place `lastUpdateTime=2026-12-31 17:41:33`). Signed beta `dev.iris.one` (`1.1.1-beta.1`, `lastUpdateTime=2026-12-30 22:18:38`, signer `CBB4E7E4...`) was left completely untouched. Debug-signed QA cannot qualify a signed upgrade or prove release-build performance.
- **Git Base:** `7405e0f1339c31dbc11fd8461c67634ed8b1d05e` on `testing/iris1-camera-logic` with 31 modified tracked files and 4 untracked paths (`app/src/qa/`, `camera-core/src/main/java/dev/iris/camera/RawPhotoPreview.kt`, `docs/HELIUM_QA_HANDOFF.md`, `docs/screenshots/settings/`). Preserved untouched; no app edits, commits, merges, or Gradle clean performed.
- **UTC Window:** `2026-12-31T11:40Z` – `2026-12-31T12:50Z` (local `+06:00`: `17:40–18:50`).
- **Environments:**
  - **Host:** Windows 10/11, Python `3.15.2` (`PIL`, `numpy`, `cv2` available; `ffprobe`/`ffmpeg` not in PATH).
  - **Physical Phone:** Google Pixel 7 Pro (`cheetah`, Android 17 / API 37, `1080×2340` @ `420 dpi`, serial `<REDACTED_SERIAL>`).
  - **Emulator:** `Medium_Phone_API_37.0` (`sdk_gphone64_x86_64`, Android 17 / API 37, `-no-audio -no-snapshot-save -camera-back virtualscene -camera-front emulated`; shut down cleanly after `B04`/`B05`). No API 28/32/33 system images installed.
- **Run Folders:**
  - Host QA: `build/iris-qa/20261231T114035788653Z/`
  - Physical & Emulator QA: `build/iris-qa/qa-helium-20261231-174051/`
  - Prior run preserved intact: `build/iris-qa/qa-helium-20261231-143011/`
  - Baseline preserved intact: `build/iris-qa/physical-7405e0f/`
- **Host Gradle / Test / Lint (`A01`, `B02`):**
  - `BUILD SUCCESSFUL in 2m 23s` (`241 actionable tasks: 49 executed, 192 up-to-date`)
  - JUnit: **`202` passed, `0` failed, `0` errors, `0` skipped**
  - Lint: **`0` Fatal, `0` Error, `28` Warnings** (`app`: 10, `camera-core`: 9, `render-core`: 3, `stab-core`: 0, `ui-viewfinder`: 6) — **0 new warnings** vs prior `B67368F3` run (`202` tests, `28` warnings).
- **Global Physical Log Scan (`device.log`, `3,582` lines):**
  - `0x505`: **0** · `GL_ERROR`/`glError`: **0** · `ANR in dev.iris.one.qa`: **0** · `FATAL EXCEPTION`: **0** · `Reader busy`: **0** · `RAW photo preview unavailable`: **0** · `Allocation/direct fallback`: **0**
  - `RGB10 surface rejected`: **37** (expected recoverable Mali-G710 negotiation to `P010` once per video session entry).

---

## Results Summary

### Host

| ID | Target | Status | Summary | Evidence |
|---|---|---|---|---|
| **A01** | Host | **PASS** | `BUILD SUCCESSFUL in 2m 23s`; `202/202` JUnit (`0` fail/err/skip); `28` lint warnings (`0` errors). | `20261231T114035788653Z/REPORT.md` |
| **B02** | Host | **PASS** | Lint counts unchanged across all 5 modules (`10/9/3/0/6`). | `20261231T114035788653Z/*-lint.xml` |

### Physical Phone (`Pixel 7 Pro`, API 37)

| ID / Area | Status | Requested | Observed | Evidence |
|---|---|---|---|---|
| **M04** Manual WB Kelvin presets (`key=2`) | **FAIL (P1)** | `AUTO`, `3200K`, `5500K`, `6000K`, `6500K` at `tint=0`, fixed `ISO 80, 1/30s` | Every manual Kelvin preset logs `source=D55 reference=RggbGains(red=0.87200916, greenEven=1.0, greenOdd=1.0, blue=1.1985554)` vs `auto=RggbGains(red=2.334288, greenEven=1.0, greenOdd=1.0, blue=1.5464226)`. Drives `R/G = 0.746–0.900` instead of `~2.33`, producing severe neon green/cyan cast. Identical requests hold identical gains. | `m04_full_results.json`, `device.log` (`17:46:50–17:48:16`), `thumbs/m04_03_5500k_tint0_thumb.png`, `thumbs/m04_05_3200k_tint0_thumb.png` |
| **M04** Tint direction & monotonicity (`key=2`) | **PASS (gain math)** | `5500K`, `tint=-6 / 0 / +6` | `tint=-6` → `G=1.158762`, `tint=0` → `G=1.146777`, `tint=+6` → `G=1.134915`. HAL returns exact requested gains monotonically (still green due to `source=D55`). | `m04_part2_results.json`, `device.log` |
| **M04** Lens switch with manual WB (`0.6×`, `4.8×`, `Front`, `1×`) | **FAIL (P1)** | `5500K, tint=0` across all 4 optical lenses | Same `source=D55` bug on **every** lens: `key=3` ref `(0.863,1.0,1.230)` vs auto `(1.829,1.0,2.410)` (`r/g=0.290`); `key=4` ref `(0.880,1.0,1.166)` vs auto `(1.133,1.0,2.060)` (`r/g=0.450`); `key=8` ref `(0.894,1.0,1.199)` vs auto `(2.618,1.134,1.000)` (`r/g=0.263, b/g=1.586`); `key=2` (`r/g=0.042`). | `m04_part2_results.json`, `device.log` |
| **M04** Reopen & video switch with manual WB | **PASS (resets to Auto)** | Force-stop reopen with `5500K` active, then switch to `VIDEO` | App reopened with `awbMode=AUTO` (`gains=(2.33–2.35, 1.0, 1.55)`). `VIDEO` inherited `AUTO`. Return to `AUTO` verified neutral (`r/g=1.005, b/g=0.997`). | `m04_part2_results.json` |
| **RAW appearance** vs `ISP` photo preview (matched exp) | **FAIL (P2 brightness)** | Same tripod framing, `Prefer RAW photo preview` ON vs OFF | **`1×` (`ISO 62, 1/33s`, `postRawBoost=100`):** RAW `mean_luma=66.61` (`p50=49.8`, `sh_pct=41.55%`, `sh_std=10.37`) vs ISP `mean_luma=118.68` (`p50=118.7`, `sh_pct=11.74%`, `sh_std=5.58`) — ISP is `1.78×` mean / `2.38×` median brighter with `~2×` cleaner shadows. **`0.6×` (`ISO 103/104, 1/33s`, `postRawBoost=117`):** RAW `76.58` (`p50=71.1`) vs ISP `141.72` (`p50=156.3`). **`4.8×` (`ISO 286, 1/19s vs 1/18s`, `postRawBoost=796`):** RAW `124.90` vs ISP `161.76`. Color balance matches well (`1×` RAW `r/g=1.002, b/g=0.998` vs ISP `1.034, 0.997`). No magenta clipping observed in this indoor window scene (`hi_magenta_pct=0.0–0.003%`). *(Note: `Front` ISP capture was physically obstructed/dark, excluded from brightness ratio.)* | `m04_part2_results.json`, `thumbs/raw_vs_isp_RAW_1__thumb.png`, `thumbs/raw_vs_isp_ISP_1__thumb.png` |
| **RAW appearance** Video (`RAW_ISP` vs `CLEAN_GPU`) | **IMPROVED** | `Rec.709`, `10-bit`, `100 Mbps` | `RAW_ISP` `meanLuma` rose to `70.1–95.8` (vs prior `34.0–34.8`), close to `CLEAN_GPU` `98.4–111.0` (vs prior `77.6–78.0`). | `device.log` (`Inspection file=`) |
| **DNG metadata** (`P01` single `1×`) | **PASS** | Single `RAW_DNG` capture | `IRIS_1798718193246.dng`, `25,107,212 B`, `4080×3072`, `BitsPerSample=16`, `Compression=1`, `Make=Google`, `Model=Pixel 7 Pro`, `Orientation=6`, `CFAPattern=[1,2,0,1]` (`GBRG`), `ExposureTime=0.02999143`, `ISO=64`, `FocalLength=6.81`, `DNGVersion=[1,4,0,0]`, `WhiteLevel=1023`, `dngDirect=true`. | `pulled/IRIS_1798718193246.dng`, `device.log` (`17:56:33`) |
| **V08** Video performance & `P010 timing` | **FAIL (P1 RAW 4K30)** | `100 Mbps`, `Rec.709`, `10-bit` across RAW 4K/OG/1080p, Clean 4K/1080p, live switch, quick stop | See full V08 table below. **`CLEAN_GPU 4K30` jumped to `29.80 fps` (`2` drops, `meanEncodeMs=15.29 ms` vs prior `32.83 ms`!)** with `async=true` double-buffered P010. **`RAW_ISP 4K30` stayed `16.00–18.90 fps`** (`meanMapMs=23.43–31.56 ms` + `meanUploadMs=13.40–19.47 ms`). **`RAW_ISP 1080p30` (`async=false`) dropped to `25.30 fps` at status 3** (`meanIssueMs=21.89 ms`). `0` `codecDrops`, `100%` exact `encodeAttempts == submitted == frame-count`, monotonic PTS, audio end deltas `+51.09` to `+73.70 ms`. | `v08_fast_results.json`, `device.log` |
| **A09 (ext.)** `10× 4K VIDEO ↔ PHOTO` + font scale (`1.0/1.3/1.6`) | **PASS** | 10 round-trips, constant PID | `PID 16528 → 16528` (`10/10` OK), **`0` non-RGB10 errors**, `0` `0x505`, `0` GL errors, `0` ANRs. | `v08_fast_results.json` |
| **Controls #3** Lock availability (`key=2`) | **FAIL (P2 both-manual)** | Auto, Auto+WB, ISO-only, MF-only, Both manual | Auto: `LCK` (`AE/AF lock`, `enabled=true`). Auto+WB open: `LCK` (`AE/AF lock`, `enabled=true`) **FIXED**. ISO-only (`aeMode=OFF`): `AF` (`enabled=true`). MF-only (`afMode=OFF`): `AE` (`enabled=true`). **BOTH manual (`ISO=80`, `MF=1.135266`, `aeMode=OFF, afMode=OFF`):** `LCK` (`AE/AF lock`, **`enabled=true`**) — **BUG!** | `m04_full_results.json`, `thumbs/m04_lock_both_manual_thumb.png`, `device.log` (`17:44:58–17:45:50`) |
| **Controls #3** `MF` arc units | **PASS (minor overlap)** | Check meters throughout & `∞` at 0 | Uses meters throughout (`∞`, `3.28m`, `0.881m`, `0.295m`, `0.105m`). Minor polish: `0.105m` slightly overlaps right arc tick mark. | `thumbs/probe_mf_open_thumb.png` |
| **Controls #3** Portrait `JPEG quality` & `Zebra threshold` dials | **FAIL (P2 clipping)** | Centered `APPLY` button in portrait & compact resize | Horizontally centered (**FIXED**), **but vertically clipped below the bottom viewport edge**! `APPLY 98%` / `APPLY 95 IRE` text nodes have `bounds=[0,0][0,0]`, container only `[2299..2340]` (`41 px` tall). Compact resize (`945×2048`) shows only `11 px` of text (`[2037..2048]`). | `p3_controls_results.json`, `thumbs/p3_jpeg_dial_portrait_thumb.png`, `thumbs/p3_zebra_dial_portrait_thumb.png`, `thumbs/p3_jpeg_dial_resize_compact_thumb.png` |
| **Controls #3** `Default video bitrate` validation & keyboard | **FAIL (P2 a11y semantics)** | Empty, `0`, `0.5`, `9999`, decimal `75.5` | Visual state, keyboard, inline red error (`"Enter a supported rate in Mbps with up to six decimal places."`), no invalid write, and valid decimal recovery (`75.5 MBPS` saved) all **work**. **Bug:** outer `Apply bitrate` node reports `enabled=true, clickable=false` on **all** inputs (`""`, `"0"`, `"0.5"`, `"9999"`, AND valid `"75.5"`), indicating `contentDescription("Apply bitrate")` sits on a non-clickable wrapper instead of the Button. | `p3_controls_results.json`, `dumps/p3_br_*.xml`, `thumbs/p3_br_empty_thumb.png`, `thumbs/p3_br_decimal_75_5_thumb.png` |
| **Controls #3** Rotation, resize, compact `360dp` + `1.6×` font scale | **PASS** | Rot `90°`/`270°` & compact `945×2048` @ `1.0/1.3/1.6` | Settings & pickers stay portrait-coherent (no sideways modal clipping). All 6 manual strip buttons & labels clean at `360dp` + `1.6×` (`ISO` gracefully dropped from top bar; `10-BIT` thumbnail badge slightly touches edges). | `thumbs/p3_settings_compact_rot90_thumb.png`, `thumbs/p3_vf_compact_f1_6_thumb.png` |
| **M01** Manual ISO & SS | **PASS** | `ISO` only, `SS` only, both manual | `iso_only`: req `400/500` → actual `400/500` (`exp` held `29991430`). `ss_only`: req `66.67/76.92 ms` → preview capped `33.33 ms`, ISO `187` → `186`. `both_manual`: req `ISO 250, 76.92 ms` → preview `250, 33.33 ms`. | `remaining_v2_results.json` |
| **M02** Tap metering & AE/AF lock toggle | **PASS** | Center, top-left, bottom-right taps + `LCK` toggle | Metering points tracked accurately: `(0.500, 0.391)`, `(0.173, 0.131)`, `(0.826, 0.659)`. `LCK` ON sent `aeLocked=true, afLocked=true, afTriggers=[1]`; OFF sent `false/false, afTriggers=[2]`. | `remaining_v2_results.json` |
| **V04** `S-Log3` admission & grade | **PASS** | Select `S-Log3` in `VIDEO` | `GPU grade profile=LOG ... maxError=0`, `outputBits=10, profile=LOG, gradeVerified=true`, `Start recording` `enabled=true`. | `remaining_v2_results.json`, `thumbs/r2_v04_slog3_thumb.png` |
| **V06** Live lens switch during 4K30 recording | **PASS** | `CLEAN_GPU 4K30`, switch `1× → 0.6×` mid-clip | `Lens confirmed 2 -> 3 path=swap elapsedMs=11522 activePhysicalId=3 outputPhysicalId=3`, `499` frames, `28.23 fps`, `maxGap=326.99 ms` (matches `deltaUs=326982`), `aEnd=54.79 ms`, `SAR=1/1`. | `v08_fast_results.json`, `device.log` |
| **R01** Save user preset | **PASS (note)** | Save `HeliumQATest` in Presets sheet | Logged `Preset saved CameraPreset(..., name=HeliumQATest, isStarter=false, mode=PHOTO, ...)`. *(Note: initial sheet dump showed `enabled=false` on rows/Save during empty-name/transition state; deletion & duplicate validation not yet finished due to ADB disconnect.)* | `remaining_v2_results.json`, `device.log` (`18:48:15`), `thumbs/r2_r01_sheet_thumb.png` |
| **P05** Timer cancels (button / volume / Home) | **UNVERIFIED** | Cancel `5S` timer | `dump_ui`+`screencap` over Wi-Fi took ~3–4 s inside the `5S` window, so countdown reached `2–3 s` and fired before cancel arrived (`4` DNGs saved). `10S` immediate-cancel retry was blocked by Wi-Fi ADB disconnect. | `remaining_v2_results.json` |
| **P04** Bright-scene AEB, **G03** Bake-in, **R02** Preset fallback, Duplicate `.cube` picker, **LAPSE** Log re-run | **UNVERIFIED** | — | Not completed before Wi-Fi ADB disconnected (`lapse_log` stayed in `VIDEO` mode; recorded an extra clean `4K30` `CLEAN_GPU` clip instead). | — |

### Emulator (`Medium_Phone_API_37.0`, API 37 synthetic camera)

| ID | Target | Status | Observed | Evidence |
|---|---|---|---|---|
| **B04** Camera permission deny/retry/permanent/grant | **PASS** | API 37 AVD | Deny #1 → `Camera access required` / `ALLOW CAMERA`. Deny #2 → `OPEN APP SETTINGS`. Granted Camera in Android Settings UI → single session (`opening_count=1`), live preview restored, `0` crashes. Synthetic camera `key=10` cleanly hid unsupported `ISO`/`SS`/`WB`, showing only `MF`/`EV`/`AF`. | `emulator/b04_b05_v2_results.json`, `emulator/b04v2_08_recovered_thumb.png` |
| **B05** Mic permission deny/retry | **PASS (separate DNG bug)** | API 37 AVD | Tapping `VIDEO` triggered mic prompt; denying returned cleanly to `PHOTO` (`0` crashes, `0` phantom files). Retrying & allowing opened `VIDEO` with live audio meters (`L peak -72 RMS -78 dBFS`). | `emulator/b04_b05_v2_results.json`, `emulator/b05v2_03_after_mic_deny_thumb.png` |
| **P01 (emu)** `RAW_DNG` on synthetic `key=10` | **FAIL (P2 compat)** | API 37 AVD | `DngCaptureWriter.kt:160` threw `java.lang.IllegalArgumentException: Missing metadata fields for tag BaselineExposure (c62a)` (`postRawBoost=null` on virtualscene `key=10`). | `emulator/emu_camera_v2.log` (`18:09:03.851`) |
| **B03** Signed upgrade, **B08** Multi-API | **BLOCKED / UNSUPPORTED** | — | No prior debug-signed QA APK available for `B03` (`app-release.apk` uses different package/signer). Only API 37 system image is installed (no API 28/32/33). | — |

---

## V08 Media & `P010 timing` Measurements (`Pixel 7 Pro`, `100 Mbps`, `Rec.709`, `10-bit HEVC`, `48 kHz 2 ch AAC`)

*(All 12 clips: `codecDrops=0`, `ptsMonotonic=true`, `nonBlack=true`, `SAR=1/1`, `rotation-degrees=90`, `audioPackets` proportional to duration, `audioEndDeltaUs` `+51.09` to `+73.70 ms`, `encodeAttempts == GPU EOS submitted == encoded frame-count`, `0` allocation/direct fallbacks, `0` `0x505` / GL errors.)*

| Clip | Pipeline / Output | `async` | Thermal (`st`, Skin °C) | Dur / Frames (Drops) | **FPS** (Prior) | Mbps | `maxGap` / `aEnd` ms | `meanIssue` / **`meanMap`** / `meanSink` ms | `meanUpload` / `meanEncode` / `meanDisplay` / `meanFrame` ms |
|---|---|---|---|---|---|---|---|---|---|
| `raw_4k30_cool_1` | `RAW_ISP` `3840×2160` | `true` | `2→2`, `~42` | `10.37 s` / `196` (`115`) | **`18.90`** (`22.30`) | `104.15` | `100.03` / `51.09` | `1.66` / **`24.35`** / `10.11` | `14.15` / `36.42` / `2.32` / `52.41` |
| `raw_4k30_cool_2` | `RAW_ISP` `3840×2160` | `true` | `3→3`, `45.1→45.5` | `10.20 s` / `175` (`131`) | **`17.15`** (`14.16`) | `101.45` | `100.24` / `61.29` | `1.09` / **`31.56`** / `9.72` | `13.40` / `42.54` / `2.68` / `57.97` |
| `raw_4k30_cool_3` | `RAW_ISP` `3840×2160` | `true` | `3→3`, `45.3→45.4` | `10.57 s` / `177` (`140`) | **`16.74`** (`16.81`) | `100.25` | `200.07` / `73.70` | `1.80` / **`23.43`** / `11.95` | `19.47` / `37.58` / `2.69` / `59.22` |
| `raw_4k30_warm` | `RAW_ISP` `3840×2160` | `true` | `3→3`, `44.9→44.7` | `10.37 s` / `166` (`145`) | **`16.00`** (`16.37`) | `101.82` | `134.30` / `63.30` | `1.42` / **`31.40`** / `10.49` | `16.23` / `43.67` / `2.68` / `61.90` |
| `raw_4k30_quick_stop` | `RAW_ISP` `3840×2160` | `true` | `3→3`, `45.1→45.2` | `1.80 s` / `31` (`23`) | **`17.22`** | `112.63` | `100.05` / `71.09` | `2.83` / **`27.25`** / `10.75` | `17.33` / `40.07` / `2.92` / `56.85` |
| `raw_og30` | `RAW_ISP` `2560×1920` | `true` | `3→3`, `45.3→45.5` | `10.27 s` / `224` (`84`) | **`21.81`** (`20.97`) | `103.04` | `99.89` / `64.31` | `1.62` / **`19.00`** / `6.67` | `15.55` / `27.59` / `2.56` / `45.28` |
| `raw_1080p30` | `RAW_ISP` `1920×1080` | `false` | `3→3`, `45.3→45.2` | `10.24 s` / `259` (`48`) | **`25.30`** (`29.99`) | `101.10` | `66.88` / `66.30` | `21.89` / `0.00` / `2.21` | `13.59` / `24.20` / `1.61` / `39.12` |
| `clean_1080p30` | `CLEAN_GPU` `1920×1080` | `false` | `3→3`, `44.9→44.9` | `10.40 s` / `312` (`0`) | **`30.00`** (`29.99`) | `100.71` | `36.80` / `65.60` | `8.22` / `0.00` / `2.64` | `0.68` / `10.94` / `1.78` / `13.37` |
| **`clean_4k30`** | `CLEAN_GPU` `3840×2160` | `true` | `3→3`, `45.1→45.2` | `10.37 s` / `309` (`2`) | **`29.80`** (`28.54`) | `100.51` | `66.80` / `68.89` | `1.30` / **`4.32`** / `9.22` | `0.96` / `15.29` / `2.55` / **`18.75`** |
| `clean_4k30_lens_switch` | `CLEAN_GPU` `3840×2160` | `true` | `3→3`, `45.0→45.7` | `17.67 s` / `499` (`31`) | **`28.23`** | `101.23` | `326.99` / `54.79` | `1.57` / **`5.28`** / `11.74` | `1.16` / `19.18` / `2.87` / `23.19` |
| `clean_4k30_extra_1` *(was `lapse_log`)* | `CLEAN_GPU` `3840×2160` | `true` | `3→3` | `13.44 s` / `361` (`42`) | `26.86` | `102.25` | `99.74` / `53.09` | `1.76` / `8.64` / `13.99` | `1.22` / `24.89` / `3.51` / `29.59` |
| `clean_4k30_extra_2` *(was `r2_lapse`)* | `CLEAN_GPU` `3840×2160` | `true` | — | `14.54 s` / `380` (`56`) | `26.13` | `103.42` | `100.06` / `65.89` | `2.04` / `8.95` / `16.70` | — |

*(Note: `raw_4k30_cool_1` was recorded at `status 2`; subsequent clips ran at `status 3` (`44.7–45.7 °C`). No thermal shutdowns occurred. `TOTAL PSS` remained bounded: `525–691 MB` RAW, `359–631 MB` Clean.)*

---

## Prioritized Findings for Codex

1. **P1 — Manual WB (`source=D55`) produces severe green/cyan cast on all 4 Pixel 7 Pro optical lenses (`M04`):**
   - **Root cause proven by new telemetry:** All 7 physical lenses (`2–8`) emit `daylightGains` around `R≈0.86–0.90, G=1.0, B≈1.17–1.25`, while actual sensor `AUTO` gains are `R≈1.13–2.62, G=1.0–1.13, B≈1.00–2.41`. Because `source=D55` uses `daylightGains` directly instead of the measured `AUTO` reference, `5500K` on `key=2` submits `R=1.000, G=1.147, B=1.374` (`R/G=0.872` vs `AUTO 2.334`).
   - **Evidence:** `device.log` (`17:46:50–17:48:16`), `m04_full_results.json`, `m04_part2_results.json`, `thumbs/m04_03_5500k_tint0_thumb.png`, `thumbs/m04_05_3200k_tint0_thumb.png`.
   - **Note:** Tint direction/step math (`-6` → `G=1.1588`, `0` → `1.1468`, `+6` → `1.1349`) is working cleanly!
2. **P1 — `RAW_ISP 4K30` stays at `16.00–18.90 fps` despite `async=true` double-buffered P010 (`V08`):**
   - **Contrast with `CLEAN_GPU 4K30`:** Double-buffering halved `CLEAN_GPU 4K30` `meanEncodeMs` (`32.83 → 15.29 ms`, **`28.54 → 29.80 fps`**!).
   - **Why `RAW_ISP 4K30` still stalls:** On Mali-G710, `meanMapMs` is **`23.43–31.56 ms`** (vs `4.32 ms` on `CLEAN_GPU`) because the GPU demosaic+color+shading+P010-pack pass is still running when `glMapBufferRange` arrives. Combined with `meanUploadMs` (`13.40–19.47 ms`) and `meanSinkMs` (`9.72–11.95 ms`), `meanFrameMs` is `52.41–61.90 ms`. Even with `meanMapMs=0`, `upload + sink + issue + display = 28–35 ms`.
   - **Also:** `raw_1080p30` uses `async=false` and dropped to `25.30 fps` at thermal status 3 (`meanIssueMs=21.89 ms`).
3. **P2 — `RAW` photo preview remains ~1.8×–2.4× darker than `ISP` at matched exposure (`key=2`, `key=3`, `key=4`):**
   - `1×` (`ISO 62, 1/33s`, `postRawBoost=100`): RAW `mean=66.61, p50=49.8, sh_std=10.37` vs ISP `mean=118.68, p50=118.7, sh_std=5.58`.
   - Video `RAW_ISP` brightness improved substantially (`70.1–95.8` vs `98.4–111.0`).
4. **P2 — Portrait `JPEG quality` and `Default zebra threshold` dial sheets clip `APPLY` below the viewport:**
   - Button is now horizontally centered, but vertically pushed off-screen (`bounds=[419,2299][661,2340]`, text `'APPLY 98%'` has `bounds=[0,0][0,0]`). Compact resize shows only `11 px` of text.
   - **Evidence:** `thumbs/p3_jpeg_dial_portrait_thumb.png`, `thumbs/p3_zebra_dial_portrait_thumb.png`, `thumbs/p3_jpeg_dial_resize_compact_thumb.png`.
5. **P2 — `LCK` (`AE/AF lock`) stays `enabled=true` when BOTH `ISO` and `MF` are manual:**
   - `Auto`, `Auto+WB` (**fixed**), `ISO-only` (`AF`), and `MF-only` (`AE`) are all correct. With `ISO=80` + `MF=1.135266` (`aeMode=OFF, afMode=OFF`), `LCK` reverted to `AE/AF lock`, `enabled=true`.
   - **Evidence:** `m04_full_results.json`, `thumbs/m04_lock_both_manual_thumb.png`.
6. **P2 — `Apply bitrate` accessibility node reports `enabled=true, clickable=false` on ALL inputs:**
   - Visually and functionally invalid input (`""`, `"0"`, `"9999"`) disables the button, shows inline error, and prevents writes; valid `75.5` saves `75.5 MBPS`. Likely `contentDescription("Apply bitrate")` is attached to a non-clickable wrapper rather than the `Button`.
   - **Evidence:** `dumps/p3_br_empty.xml`, `p3_br_zero.xml`, `p3_br_high.xml`, `p3_br_decimal_75_5.xml`.
7. **P2 (Emulator `key=10`) — `DngCaptureWriter.kt:160` throws `Missing metadata fields for tag BaselineExposure (c62a)`:**
   - Reproduces when `postRawBoost=null` on API 37 `virtualscene` camera `key=10`.
   - **Evidence:** `emulator/emu_camera_v2.log` (`18:09:03.851`).
8. **P3 — Minor visual polish:**
   - `5500K` WB preset readout says `5500K` while yellow highlighted tick on arc stays at `6000K` (`thumbs/m04_03_5500k_tint0_thumb.png`).
   - `MF` `0.105m` label slightly overlaps right arc tick (`thumbs/probe_mf_open_thumb.png`).
   - `10-BIT` badge on compact `1.6×` review thumbnail slightly touches side corners (`thumbs/p3_vf_compact_f1_6_thumb.png`).

---

## Cleanup Accounting & Next Unfinished Cases

- **Phone disconnected from wireless ADB** (`adb mdns services` empty) right after `run_remaining_v2.py` finished, preventing automated `R06` cleanup and `P05` `10S` retry.
- **Exact residual state on Pixel 7 Pro (`dev.iris.one.qa` only; `dev.iris.one` untouched):**
  - `Default video bitrate`: **`100 MBPS`** (restore to **`50 MBPS`**).
  - User preset **`HeliumQATest`** saved at `18:48:15` (delete after verifying).
  - `17` media files created in this run (`5` DNGs + `12` MP4s; baseline was `133` files):
    - `/sdcard/DCIM/Iris1/IRIS_1798718193246_322e962f-b0c7-4bca-b0c2-5311aceae91e.dng`
    - `/sdcard/DCIM/Iris1/IRIS_1798720762968_51a968c7-409b-4121-8acf-4a4126320829.dng`
    - `/sdcard/DCIM/Iris1/IRIS_1798720773970_cd4ec3b2-6675-4b54-a8e1-e817595c3220.dng`
    - `/sdcard/DCIM/Iris1/IRIS_1798720788874_61ba4834-6409-41e6-8e75-0547f33f7a5d.dng`
    - `/sdcard/DCIM/Iris1/IRIS_1798720816794_8c95fee3-132b-4976-9052-2903fd1d2f98.dng`
    - `/sdcard/Movies/Iris1/IRIS_1798718848799_fad15cdd-8034-4d29-9a10-ccf38f1950e4.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719160584_437d000b-65c8-4a0d-ab99-dde595ea5ca6.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719269353_055b5bf2-d2a3-4730-8855-caa1249cf877.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719373346_6af8ddb1-715f-4053-b0e2-795491f98e9c.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719472992_98e77f4f-89d4-40a2-b8a2-9255f7ab1207.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719566607_f26c5596-e5c8-408a-b4e4-ecd100147322.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719668137_9d71165e-1c96-4c4f-877f-934d1b53ade4.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719765121_8e0e20ef-15b1-4f3b-990c-bb2913542ef0.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719855812_085b0960-7464-4e50-80ea-fef39482db03.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719948377_4e264422-6847-4eb2-8117-96c8a2b9ddff.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798719989367_df937c9c-0a1c-4aae-995e-3ffa92ab7999.mp4`
    - `/sdcard/Movies/Iris1/IRIS_1798721229329_09052015-c3a8-47bf-b56c-416cc442296f.mp4`
  - System settings (`font_scale=1.0`, `wm size reset`, `user_rotation=0`, `accelerometer_rotation=1`) were already restored by `run_priority3_controls.py`.
- **Emulator:** Cleanly shut down (`adb emu kill`).
- **Next unfinished cases on reconnect:** Run `run_p05_and_r06_cleanup.py` (with current serial) for `P05` `10S` button/volume/Home cancels, delete `HeliumQATest`, restore `50 MBPS`, remove the 17 listed files; then bright-scene `P04`, `G03`, `R02`, duplicate `.cube` document picker reuse, and `LAPSE` 10-bit Log re-verification.
