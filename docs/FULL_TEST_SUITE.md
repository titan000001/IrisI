# IrisI full test suite and reporting instructions

## Assignment for the QA agent

Run this suite against the candidate from [the release handoff](TEST_BRANCH_AGENT.md). Use the published signed APK for update and device checks. Record the Git commit and binary SHA-256 separately. Automate all applicable actions via Gradle, ADB, the UI hierarchy and media tools. Continue through independent cases after a failure. Produce a local Markdown report and return its link and a prioritized summary to the requesting agent. Leave source, Git history and GitHub unchanged during QA.

### Scope and setup

1. Read `AGENTS.md`. Default to a dedicated, unlocked emulator with synthetic cameras and host audio capture disabled. Never use an auto-selected ADB target. A physical phone requires explicit permission for the specific device, installation and camera/mic use. Protect existing data, presets, permissions and media. No uninstall, data clearing, downgrade, log clearing, broadcasts to other people or sending media. Use a neutral test scene. Restore settings and leave the app idle. Stop only a disposable AVD you started.
2. Check `git status --short --branch` and `git rev-parse HEAD`. Record local changes. Verify the tag commit, checksum and signer before installing. Run `adb devices -l` and record the model, Android version, API, screen size, density, available storage and AVD name. Redact serials and personal data from reports. Keep test files under ignored `build/iris-qa/`. Keep run-specific media names so only newly generated fixtures are ever eligible for deletion tests.
3. Use Python 3.10+, a compatible JDK, the project wrapper, SDK 37 and platform-tools. Set `ANDROID_HOME` or put ADB on PATH. From the repository root run **one** command below. With no AVD use the first, finish source and host checks, then mark device cases BLOCKED. With an AVD use the second after setting the variables to the chosen emulator and verified APK. The emulator command includes the host step and grants test permissions, so run first-use denial cases on a separate fresh AVD. The runner expects an English UI, default Photo startup, timer off, a RAW-capable synthetic camera with both pipelines, mic emulation and Light Paint. It guards the AVD name and rejects physical targets. Use the agent matrix for other configurations.

```powershell
python scripts/iris_qa.py
# Or, with $serial, $avd and $apk set to verified values
python scripts/iris_qa.py --serial $serial --avd $avd --apk $apk
```

4. The runner writes `REPORT.md`, `gradle.log`, lint XML and, on emulators, `camera.log` and numbered UI dumps under a new UTC run folder. Nonzero exit means inspect failures and blockers. An exit of zero only covers executed runner checks. Use default 20 rounds and 90 seconds for qualification. Label any shortened run. Verify detected control labels against the live UI before attributing a harness failure to the app.
5. Continue with the agent matrix. For an authorized phone, verify the installed signer first, use `adb -s $serial install -r $apk`, and handle permissions through the UI. Stop installation on signature conflict. In a separate terminal collect fresh logs through the last case. Use `adb -s $serial shell am start -W -n dev.iris.one/.MainActivity`. Record the PID after each intended restart. Use `adb -s $serial shell uiautomator dump /data/local/tmp/iris-qa.xml` and `adb -s $serial shell cat /data/local/tmp/iris-qa.xml`. Find enabled nodes by text, content description and package. Tap current bounds, inspect changed state, wait for a streaming result and save step-specific evidence. Use `adb -s $serial exec-out screencap -p` through a binary-safe subprocess. Avoid UI polling during timed recordings. Use the [device guide](VIEWFINDER_DEVICE_QA.md) for additional reproduction details.

```powershell
$run = Join-Path 'build/iris-qa' (Get-Date -Format 'yyyyMMdd-HHmmss')
New-Item -ItemType Directory -Force -Path $run
adb -s $serial logcat -T 1 -v threadtime 'CAM_VERIFY:V' 'AndroidRuntime:E' 'ActivityManager:E' '*:S' | Out-File -Encoding utf8 (Join-Path $run 'device.log')
```

## Automated checks

| ID | Runner action | Required observation |
|---|---|---|
| A01 | Assemble debug, run every debug unit suite, lint all five modules and check the viewfinder boundary. | Build succeeds, JUnit XML has tests and no failures, errors or skips. Count warnings separately. |
| A02 | Install on the named AVD, cold start and read version. | Correct version, live TotalCaptureResult and Photo format control. Compare reported version with candidate. |
| A03 | Select JPEG, capture, open Quick review and go Back. | Fresh still result, byte count matches the new JPEG and review displays that filename. |
| A04 | Select DNG and capture. | Fresh result, direct DNG and matching positive file size. |
| A05 | Switch Photo to Video and back 20 times, waiting each time. | Start recording and Photo format reappear and PID stays constant. |
| A06 | Clean GPU with AAC for 90 seconds. | See recording checks below. |
| A07 | RAW ISP with AAC for 12 seconds. | Same checks on the RAW pipeline. Compare throughput separately. |
| A08 | Light Paint, pause for two seconds, resume and save. | AE/AWB lock, paused count and clock hold, nonblack JPEG exists and start control returns. |
| A09 | Watch process and log while driving A02–A08. | No unexpected PID change, fatal app exception or ANR. Check the log manually for recoverable errors. |

For A06–A07 the runner requires a matching pipeline, monotonic presentation timestamps, nonblack decoded frame, positive frame and audio packet counts, duration within three seconds of the commanded time, a nonempty published file, matching inspection and measured end delta within ±250 ms. Passing this check says nothing about sustained target fps or perceptual sync. Evaluate both below.

## Agent-driven matrix

Run these even when the runner passes. Expand by discovered lens or format where specified. Record one row for every ID and subcase, including failures, unavailable equipment and unsupported capabilities. A missing control alone does not prove missing hardware support. Check discovery telemetry. Synthetic results must stay separate from phone results.

### Build, launch, lifecycle and controls

| ID | Exercise | Acceptance and evidence |
|---|---|---|
| B01 | Compare base to candidate, inspect new files and dependency changes. | No local paths, credentials, debug artifacts, camera IDs or device-specific fallbacks introduced. Camera, renderer and controls respect module boundaries. |
| B02 | Inspect host test and lint XML by module and diff warnings against baseline. | List totals, skipped methods, failing stack traces and new warnings. Include PCM, timestamp pairing, settings, geometry, grading, preset and viewfinder suites. |
| B03 | Install previous official build on a fresh AVD, save a DNG, preset and settings. Install the signed beta over it. | Same signer and package, higher code, retained media, readable presets and matching defaults. Verify versions before and after. |
| B04 | Fresh launch without grants, deny camera, retry, deny permanently and grant in app settings. | No capture on denial. Clear recovery, live preview after grant, one camera session. |
| B05 | Deny mic at first recorded video, allow on retry. On API 28 try denying then granting legacy storage. | Clear errors, no delayed shutter, duplicate recording or phantom file. Photo still works without mic. |
| B06 | Cold launch three times with expanded HUD on, then off. Use launcher and Quick Settings tile where available. | Correct saved startup mode, HUD and readable controls after presets load. No duplicate activity. |
| B07 | Home/resume, screen lock and unlock, then return from picker and Settings. Repeat 10 times. | Preview recovers, torch and audio released when idle in background, no stale callbacks or black surface. |
| B08 | Try API 28, 32, 33 and current SDK image when available. | No unsupported API crash, HLG hidden below 33, legacy permission and tile paths correct. Record API gaps. |
| U01 | Inspect compact and large layouts, enlarged text and all four device quadrants, including diagonal jitter. | Readable status, format, lens row, battery, dropped frames and clock. No clipped shutter, overlap or oscillation. Portrait activity rotates controls coherently. |
| U02 | Cycle Tools, format, ISO, WB, lens wheel, audio, Pro status, Settings, Presets and review. Use same button, Back and preview dismissal. | One editor at a time, Back pops one level. First outside tap dismisses, second tap can focus. Format stays open while changing parameters. |
| U03 | Toggle haptics and keep-awake, try volume modes System, Shutter, Exposure and AF Lock, half-press Focus and camera key. | Correct key ownership, repeats bounded, no unintended captures, haptics and screen timeout follow preferences. Verify tactile effect on hardware. |
| U04 | Change each Settings section, restart, switch to a weaker lens and return. | Defaults persist. Closest supported choices apply without destroying preferences. Hardware diagnostics match discovery. |
| U05 | Enable RGB/luma histogram, zebras at 70/95/100 IRE, peaking, level, grids, ratios, crosshair and torch. Open Pro status. | Tools survive dismissal, HUD scrolls and hides histogram temporarily, effects react to scene, overlays absent from saved output. |

### Lens discovery and manual control

| ID | Exercise | Acceptance and evidence |
|---|---|---|
| L01 | Build a route table from Characteristics and actual results. Include standalone, logical, bound physical, optical breakpoint and front routes where available. | Record opened, bound and active IDs, facing, focal length, zoom, active array, sizes, profiles and supported controls. No duplicate or invented choices. |
| L02 | Use ALL/OPT and lens wheel. Visit each route and perform 20 rapid switches, mixing front and rear. | Correct final confirmed route and lens row, no stale capture or wrong preview orientation. Check long lists scroll. |
| L03 | Perform 20 quick Video–Photo round trips with RAW ISP and S-Log3 if admitted. Vary holder sizes and leave format or ALL open. Include Light Paint and timelapse transitions. | Same process, active preview after settling, no LayoutNode failure, camera-in-use error, stuck meter or blank preview. |
| L04 | Set DNG and nonzero EV. Move to a lens with different RAW and EV capabilities, then back. | Unsupported controls unavailable, JPEG fallback works, original preference recoverable. EV converted in stops and clamped by step and bounds. |
| M01 | Set ISO and shutter at low, middle and high values, repeat with only one manual, reset Auto. | Compare requested and actual ISO, exposure and frame duration in results and saved metadata. No silent manual override by volume EV. |
| M02 | Tap center and corners on front and rear, vary aspect ratio, lock/unlock AE and AF independently. | Metering region follows crop, rotation and mirroring. Check reported AF state and locks. Unsupported regions disabled. |
| M03 | Drag manual focus near/far, leave panel mid-drag, repeat with explicit peaking. | Focus distance changes, transient peaking clears, explicit peaking remains, AF resumes in Auto. |
| M04 | Set WB Kelvin and tint at bounds and midpoint, toggle Auto, change lens. | Valid gains, AWB mode and displayed choices match results. No stale tint on unsupported route. |

### Stills, burst, timer and grading

| ID | Exercise | Acceptance and evidence |
|---|---|---|
| P01 | Single JPEG and DNG on every eligible route, front/rear, portrait and landscape. Test single-output fallback. | Match Still output, Still TotalCaptureResult, saved file, orientation, EXIF/DNG dimensions, ISO, shutter, lens and sensor timestamp. Reopen files. |
| P02 | JPEG quality 90/95/98/100, then baked JPEG and Light Paint. Try supported flash or torch. | Actual requested quality reaches each supported path, metadata retained, exposure and light state agree. No extension or automatic vendor HDR. |
| P03 | Longest practical supported shutter, then double-tap and switch while busy. | One result per accepted intent, no mismatched image or leaked reservation. Next normal capture works. |
| P04 | Three-frame RAW bracket at 0/−1/+1 EV, then continuous burst with manual Stop. | Distinct timestamps, three saved DNGs, measured offsets within sensor limits, Burst summary reconciles saves and drops. Stop drains writer and returns to preview. |
| P05 | Timer off, 2/5/10 seconds, timed JPEG and limited burst. Cancel with button, Back, volume shutter and Home on separate attempts. Try EV and AF during countdown. | Exactly one intended sequence on expiry. No setup changes or file after any cancelled deadline. Restore timer off. |
| G01 | Preview each bundled look, hold compare on preview and button, release, Apply, switch, cancel and Back. | Original image during hold, look and bake choice restored on release. Cancel restores last applied look. |
| G02 | Import generated identity and visible color-change 3D .cube files singly and in a mixed batch with malformed, duplicate and truncated files. Cancel the picker. | Valid files usable after restart, invalid files reported, no partial corruption or duplicate surprises. Check counts and retained original files. |
| G03 | Toggle default bake, override for JPEG and Rec.709, compare monitor-only and baked exports. Test DNG, HLG and Log. | Pixel comparison and grade logs agree with selection. No baking into unsupported outputs. Metadata retained. |
| G04 | Remove only a test import, first cancel then confirm, including active and preset-referenced looks. | Built-ins remain, no stale GPU look or crash, missing look warning or safe fallback. |

### Video and audio

| ID | Exercise | Acceptance and evidence |
|---|---|---|
| V01 | Enumerate supported pipeline, resolution, Open Gate, fps, bit depth, profile and bitrate combinations per lens. Try custom min/max and invalid empty, zero and excessive values. | Valid settings persist, incompatible combinations disabled or clearly resolved. Recheck bitrate after switching from a faster to slower lens and changing audio. |
| V02 | Record 10–15 s for each advertised pipeline/profile/depth combination. Include 8-bit fallback, Main10, standard and Open Gate sizes. | Correct HEVC sequence, size, crop, square pixels, orientation and color metadata. Reopen and decode at start, midpoint and end. |
| V03 | RAW ISP in bright and dim scenes, first frame after a lens switch, then immediate Stop and restart. | Paired sensor timestamp, black/white levels, CFA, gains, shading, RAW upload and grade verification. No corrupted color, stale plane, frozen encoder or accumulating pairing backlog. |
| V04 | Select S-Log3 in daylight and low light. Attempt Start before GPU readiness and after admission. | Early start unavailable. Verify grade test, admission, nonblack decoded frame, Main10 and actual Log acceptance. Report rejection reason separately. |
| V05 | Select HLG on each advertised pipeline. Inspect Clean input dataspace and encoded output. | Clean requires confirmed full- or limited-range BT.2020 HLG input. Confirm actual 10-bit, BT.2020 and HLG transfer. Unsupported paths hidden or rejected without mislabelled output. |
| V06 | During recording use Tools, change supported manual controls, switch compatible lenses and try incompatible routes. | Setup hidden, clock and meters live, Stop reachable. Confirm lens change in results, constant track geometry, audio continuity and correct rotation. |
| V07 | Record three consecutive clips, a fast stop and a recording interrupted by backgrounding or camera loss on a disposable target. | No partial published file, stuck recording, double finalize, mic leak or lost earlier clip. Next recording works. |
| V08 | On a phone run 15 s at 4K Main10, 50 s with compatible live switch, 90 s steady and 1080p control, then a sustained five-minute take if safe. | Measure fps, dropped frames, bitrate, maximum timestamp gap, temperature and space before/after. Flag sustained cadence shortfalls or thermal shutdown. Stop for unsafe conditions. |
| S01 | Try each available mic source and input, mono/stereo where offered, 44.1/48 kHz and each audio bitrate. | Active route, levels, AAC sample rate, channels and measured bitrate match the resolved request. Test unplug only on an authorized setup. |
| S02 | Capture a visible clap or sync marker near start and end during V08 with no UI dumps or screen recording. | Compare playback, packet counts, max gaps, PCM backlog, meter lag, buffer frames, Audio tail and track timing. Report audible drift even inside the warning threshold. |
| S03 | Inspect every clip for end mismatch. If over ±250 ms, check warning log, saved notice and expanded telemetry. | Warning appears on actual mismatch, saved clip remains playable. Without a triggering sample mark warning display UNVERIFIED. |

For every recorded file match `MP4 file=`, `Inspection file=`, `MP4 geometry`, `Inspection passed` and `Saved video` by filename and PID. Compute `audioOffsetUs + audioDurationUs - durationUs` and compare with `audioEndDeltaUs`. Record dropped frames even on a successful save. Keep requested and measured bitrate separate. Inspect the actual new media with available tools, for example `ffprobe -v error -show_streams -show_format -of json clip.mp4` and `ffprobe -v error -show_packets -show_entries packet=stream_index,pts_time,duration_time -of csv clip.mp4`. Check per-track presentation times and final sample duration. For stills use an EXIF/DNG reader. If unavailable, identify missing independent proof.

### Creative modes, presets, review and recovery

| ID | Exercise | Acceptance and evidence |
|---|---|---|
| C01 | Timelapse at 1 s for at least 12 frames, then another interval. Try each advertised profile, output rate and custom bitrate. | Locked AE/AWB, advancing count, clean stop, silent MP4, correct format, cadence and duration within one frame of frames divided by output fps. |
| C02 | Lighten and Additive with a moving light. Pause, wait, resume and save. | Stable counter while paused, distinct blends, correct full output size, JPEG quality, orientation, nonblack file and locks released. |
| C03 | Reset Light Paint during capture and pause. Background both creative modes during locking and saving. | Reset publishes nothing. Busy controls protected, no ghost accumulation, stale locks, duplicate media or stuck session. |
| R01 | Save uniquely named photo, video and creative presets where available. Rename, restart, apply and capture. Test blank and duplicate names. | Correct restored route and supported state, consistent validation and actual saved format. No duplicate session. |
| R02 | Apply preset on a route with missing capability, look or audio input. Cancel then confirm deletion of a disposable preset. | Clear fallback or rejection. Original preferences remain intact, only intended preset removed. |
| R03 | Review fresh JPEG, DNG, MP4 and creative output. Zoom, pan, double-tap, open and play. Open share chooser then cancel. | Current thumbnail, metadata, orientation and URI correct, no unintended send, preview returns. |
| R04 | On disposable media only, verify the displayed filename against the run ledger. Cancel deletion, then confirm. Try empty library on a fresh emulator. | Cancel retains bytes. Confirmation removes only the test item and restores prior thumbnail. Empty or inaccessible item handled cleanly. |
| R05 | Repeat rapid capture, lens and mode changes after permission recovery. Inspect failed write and low space behavior only with isolated fixtures or unit tests. | No crash, ANR, lost previous file, exposed partial output, orphaned reservation or indefinite busy state. Verify next successful capture. Never fill user storage. |
| R06 | Return to initial settings, remove only test fixtures authorized for cleanup, release camera and mic, check final logs. | Record residual media, any setting that could not be restored and outstanding hardware work. No unrelated data touched. |

## Evidence, decisions and report format

Use `PASS` only for the named environment with evidence. Use `FAIL` for a reproducible product mismatch, `BLOCKED` for setup or harness failures, `UNSUPPORTED` for a documented capability absence and `UNVERIFIED` for omitted or inconclusive tests. Preserve the raw runner report and annotate any reclassification. A hardware claim needs real `CAM_VERIFY` evidence from TotalCaptureResult, MediaFormat or DngCreator plus matching file evidence where applicable. Never infer it from a UI badge, request, older run or emulator. Gyro stabilization, cross-lens color matching, smooth-zoom integration and accumulated RAW Light Paint export are outside the active feature set.

The runner seeds `FULL_REPORT.md` next to `REPORT.md` with an entry for every case. Fill in the observations, expand variants, recalculate totals and add separate summaries by host, AVD and authorized phone. Use this structure and **return the report link in chat**.

```markdown
# IrisI candidate QA

## Decision and scope
Candidate, branch, commit, APK, SHA-256, signer comparison, UTC window, environment and equipment gaps.
Exact Gradle summary, tests passed/failed/skipped, lint errors/warnings and counts by status per environment.

## Results
| ID and variant | Target | Status | Requested | Observed | Evidence file and line or timestamp |
|---|---|---|---|---|---|

## Media measurements
| File | Route | Pipeline/profile | Size/fps/bits | Frames/drops | Bitrate | Audio rate/channels | Offset/end delta | Decode |
|---|---|---|---|---|---|---|---|---|

## Findings
For each defect give severity, ID, frequency, exact steps, expected and actual behavior, first bad event, evidence, recovery and retest status.

## Outstanding checks and cleanup
List pending IDs, required device or scene, remaining fixtures and highest-priority next action.
```

Count every ID exactly once per applicable variant and reconcile totals. Keep failures from earlier attempts visible. Recommend **HOLD** for data loss, crashes, corrupt media, unresolved build failures or confirmed critical regressions. Use **TEST ONLY** while hardware evidence is missing. Recommend **READY FOR REVIEW** only when critical device paths have supporting evidence and remaining risks are explicit. Never merge automatically.
