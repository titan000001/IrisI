> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/20261231T141615524148Z/FULL_REPORT.md.  
> Original SHA-256: `d2b90a61910f925ddcadcea607d43f059e78ba297fa666aecf005348d972e1b3`

# IrisI full QA report

# IrisI QA 20261231T141615524148Z

Checkout 7405e0f1339c31dbc11fd8461c67634ed8b1d05e + working changes
Target host only. Physical verification pending.

## Decision and scope

Pending agent review. Physical verification outstanding.
Initial coverage across 59 cases {'PASS': 1, 'UNVERIFIED': 58}.

| ID | Status | Action | Acceptance | Observation and evidence |
|---|---|---|---|---|
| A01 | PASS | Assemble debug, run every debug unit suite, lint all five modules and check the viewfinder boundary. | Build succeeds, JUnit XML has tests and no failures, errors or skips. Count warnings separately. | [Runner A01](REPORT.md) |
| A02 | UNVERIFIED | Install on the named AVD, cold start and read version. | Correct version, live TotalCaptureResult and Photo format control. Compare reported version with candidate. | Pending |
| A03 | UNVERIFIED | Select JPEG, capture, open Quick review and go Back. | Fresh still result, byte count matches the new JPEG and review displays that filename. | Pending |
| A04 | UNVERIFIED | Select DNG and capture. | Fresh result, direct DNG and matching positive file size. | Pending |
| A05 | UNVERIFIED | Switch Photo to Video and back 20 times, waiting each time. | Start recording and Photo format reappear and PID stays constant. | Pending |
| A06 | UNVERIFIED | Clean GPU with AAC for 90 seconds. | See recording checks below. | Pending |
| A07 | UNVERIFIED | RAW ISP with AAC for 12 seconds. | Same checks on the RAW pipeline. Compare throughput separately. | Pending |
| A08 | UNVERIFIED | Light Paint, pause for two seconds, resume and save. | AE/AWB lock, paused count and clock hold, nonblack JPEG exists and start control returns. | Pending |
| A09 | UNVERIFIED | Watch process and log while driving A02–A08. | No unexpected PID change, fatal app exception or ANR. Check the log manually for recoverable errors. | Pending |
| B01 | UNVERIFIED | Compare base to candidate, inspect new files and dependency changes. | No local paths, credentials, debug artifacts, camera IDs or device-specific fallbacks introduced. Camera, renderer and controls respect module boundaries. | Pending |
| B02 | UNVERIFIED | Inspect host test and lint XML by module and diff warnings against baseline. | List totals, skipped methods, failing stack traces and new warnings. Include PCM, timestamp pairing, settings, geometry, grading, preset and viewfinder suites. | Pending |
| B03 | UNVERIFIED | Install previous official build on a fresh AVD, save a DNG, preset and settings. Install the signed beta over it. | Same signer and package, higher code, retained media, readable presets and matching defaults. Verify versions before and after. | Pending |
| B04 | UNVERIFIED | Fresh launch without grants, deny camera, retry, deny permanently and grant in app settings. | No capture on denial. Clear recovery, live preview after grant, one camera session. | Pending |
| B05 | UNVERIFIED | Deny mic at first recorded video, allow on retry. On API 28 try denying then granting legacy storage. | Clear errors, no delayed shutter, duplicate recording or phantom file. Photo still works without mic. | Pending |
| B06 | UNVERIFIED | Cold launch three times with expanded HUD on, then off. Use launcher and Quick Settings tile where available. | Correct saved startup mode, HUD and readable controls after presets load. No duplicate activity. | Pending |
| B07 | UNVERIFIED | Home/resume, screen lock and unlock, then return from picker and Settings. Repeat 10 times. | Preview recovers, torch and audio released when idle in background, no stale callbacks or black surface. | Pending |
| B08 | UNVERIFIED | Try API 28, 32, 33 and current SDK image when available. | No unsupported API crash, HLG hidden below 33, legacy permission and tile paths correct. Record API gaps. | Pending |
| U01 | UNVERIFIED | Inspect compact and large layouts, enlarged text and all four device quadrants, including diagonal jitter. | Readable status, format, lens row, battery, dropped frames and clock. No clipped shutter, overlap or oscillation. Portrait activity rotates controls coherently. | Pending |
| U02 | UNVERIFIED | Cycle Tools, format, ISO, WB, lens wheel, audio, Pro status, Settings, Presets and review. Use same button, Back and preview dismissal. | One editor at a time, Back pops one level. First outside tap dismisses, second tap can focus. Format stays open while changing parameters. | Pending |
| U03 | UNVERIFIED | Toggle haptics and keep-awake, try volume modes System, Shutter, Exposure and AF Lock, half-press Focus and camera key. | Correct key ownership, repeats bounded, no unintended captures, haptics and screen timeout follow preferences. Verify tactile effect on hardware. | Pending |
| U04 | UNVERIFIED | Change each Settings section, restart, switch to a weaker lens and return. | Defaults persist. Closest supported choices apply without destroying preferences. Hardware diagnostics match discovery. | Pending |
| U05 | UNVERIFIED | Enable RGB/luma histogram, zebras at 70/95/100 IRE, peaking, level, grids, ratios, crosshair and torch. Open Pro status. | Tools survive dismissal, HUD scrolls and hides histogram temporarily, effects react to scene, overlays absent from saved output. | Pending |
| L01 | UNVERIFIED | Build a route table from Characteristics and actual results. Include standalone, logical, bound physical, optical breakpoint and front routes where available. | Record opened, bound and active IDs, facing, focal length, zoom, active array, sizes, profiles and supported controls. No duplicate or invented choices. | Pending |
| L02 | UNVERIFIED | Use ALL/OPT and lens wheel. Visit each route and perform 20 rapid switches, mixing front and rear. | Correct final confirmed route and lens row, no stale capture or wrong preview orientation. Check long lists scroll. | Pending |
| L03 | UNVERIFIED | Perform 20 quick Video–Photo round trips with RAW ISP and S-Log3 if admitted. Vary holder sizes and leave format or ALL open. Include Light Paint and timelapse transitions. | Same process, active preview after settling, no LayoutNode failure, camera-in-use error, stuck meter or blank preview. | Pending |
| L04 | UNVERIFIED | Set DNG and nonzero EV. Move to a lens with different RAW and EV capabilities, then back. | Unsupported controls unavailable, JPEG fallback works, original preference recoverable. EV converted in stops and clamped by step and bounds. | Pending |
| M01 | UNVERIFIED | Set ISO and shutter at low, middle and high values, repeat with only one manual, reset Auto. | Compare requested and actual ISO, exposure and frame duration in results and saved metadata. No silent manual override by volume EV. | Pending |
| M02 | UNVERIFIED | Tap center and corners on front and rear, vary aspect ratio, lock/unlock AE and AF independently. | Metering region follows crop, rotation and mirroring. Check reported AF state and locks. Unsupported regions disabled. | Pending |
| M03 | UNVERIFIED | Drag manual focus near/far, leave panel mid-drag, repeat with explicit peaking. | Focus distance changes, transient peaking clears, explicit peaking remains, AF resumes in Auto. | Pending |
| M04 | UNVERIFIED | Set WB Kelvin and tint at bounds and midpoint, toggle Auto, change lens. | Valid gains, AWB mode and displayed choices match results. No stale tint on unsupported route. | Pending |
| P01 | UNVERIFIED | Single JPEG and DNG on every eligible route, front/rear, portrait and landscape. Test single-output fallback. | Match Still output, Still TotalCaptureResult, saved file, orientation, EXIF/DNG dimensions, ISO, shutter, lens and sensor timestamp. Reopen files. | Pending |
| P02 | UNVERIFIED | JPEG quality 90/95/98/100, then baked JPEG and Light Paint. Try supported flash or torch. | Actual requested quality reaches each supported path, metadata retained, exposure and light state agree. No extension or automatic vendor HDR. | Pending |
| P03 | UNVERIFIED | Longest practical supported shutter, then double-tap and switch while busy. | One result per accepted intent, no mismatched image or leaked reservation. Next normal capture works. | Pending |
| P04 | UNVERIFIED | Three-frame RAW bracket at 0/−1/+1 EV, then continuous burst with manual Stop. | Distinct timestamps, three saved DNGs, measured offsets within sensor limits, Burst summary reconciles saves and drops. Stop drains writer and returns to preview. | Pending |
| P05 | UNVERIFIED | Timer off, 2/5/10 seconds, timed JPEG and limited burst. Cancel with button, Back, volume shutter and Home on separate attempts. Try EV and AF during countdown. | Exactly one intended sequence on expiry. No setup changes or file after any cancelled deadline. Restore timer off. | Pending |
| G01 | UNVERIFIED | Preview each bundled look, hold compare on preview and button, release, Apply, switch, cancel and Back. | Original image during hold, look and bake choice restored on release. Cancel restores last applied look. | Pending |
| G02 | UNVERIFIED | Import generated identity and visible color-change 3D .cube files singly and in a mixed batch with malformed, duplicate and truncated files. Cancel the picker. | Valid files usable after restart, invalid files reported, no partial corruption or duplicate surprises. Check counts and retained original files. | Pending |
| G03 | UNVERIFIED | Toggle default bake, override for JPEG and Rec.709, compare monitor-only and baked exports. Test DNG, HLG and Log. | Pixel comparison and grade logs agree with selection. No baking into unsupported outputs. Metadata retained. | Pending |
| G04 | UNVERIFIED | Remove only a test import, first cancel then confirm, including active and preset-referenced looks. | Built-ins remain, no stale GPU look or crash, missing look warning or safe fallback. | Pending |
| V01 | UNVERIFIED | Enumerate supported pipeline, resolution, Open Gate, fps, bit depth, profile and bitrate combinations per lens. Try custom min/max and invalid empty, zero and excessive values. | Valid settings persist, incompatible combinations disabled or clearly resolved. Recheck bitrate after switching from a faster to slower lens and changing audio. | Pending |
| V02 | UNVERIFIED | Record 10–15 s for each advertised pipeline/profile/depth combination. Include 8-bit fallback, Main10, standard and Open Gate sizes. | Correct HEVC sequence, size, crop, square pixels, orientation and color metadata. Reopen and decode at start, midpoint and end. | Pending |
| V03 | UNVERIFIED | RAW ISP in bright and dim scenes, first frame after a lens switch, then immediate Stop and restart. | Paired sensor timestamp, black/white levels, CFA, gains, shading, RAW upload and grade verification. No corrupted color, stale plane, frozen encoder or accumulating pairing backlog. | Pending |
| V04 | UNVERIFIED | Select S-Log3 in daylight and low light. Attempt Start before GPU readiness and after admission. | Early start unavailable. Verify grade test, admission, nonblack decoded frame, Main10 and actual Log acceptance. Report rejection reason separately. | Pending |
| V05 | UNVERIFIED | Select HLG on each advertised pipeline. Inspect Clean input dataspace and encoded output. | Clean requires confirmed full- or limited-range BT.2020 HLG input. Confirm actual 10-bit, BT.2020 and HLG transfer. Unsupported paths hidden or rejected without mislabelled output. | Pending |
| V06 | UNVERIFIED | During recording use Tools, change supported manual controls, switch compatible lenses and try incompatible routes. | Setup hidden, clock and meters live, Stop reachable. Confirm lens change in results, constant track geometry, audio continuity and correct rotation. | Pending |
| V07 | UNVERIFIED | Record three consecutive clips, a fast stop and a recording interrupted by backgrounding or camera loss on a disposable target. | No partial published file, stuck recording, double finalize, mic leak or lost earlier clip. Next recording works. | Pending |
| V08 | UNVERIFIED | On a phone run 15 s at 4K Main10, 50 s with compatible live switch, 90 s steady and 1080p control, then a sustained five-minute take if safe. | Measure fps, dropped frames, bitrate, maximum timestamp gap, temperature and space before/after. Flag sustained cadence shortfalls or thermal shutdown. Stop for unsafe conditions. | Pending |
| S01 | UNVERIFIED | Try each available mic source and input, mono/stereo where offered, 44.1/48 kHz and each audio bitrate. | Active route, levels, AAC sample rate, channels and measured bitrate match the resolved request. Test unplug only on an authorized setup. | Pending |
| S02 | UNVERIFIED | Capture a visible clap or sync marker near start and end during V08 with no UI dumps or screen recording. | Compare playback, packet counts, max gaps, PCM backlog, meter lag, buffer frames, Audio tail and track timing. Report audible drift even inside the warning threshold. | Pending |
| S03 | UNVERIFIED | Inspect every clip for end mismatch. If over ±250 ms, check warning log, saved notice and expanded telemetry. | Warning appears on actual mismatch, saved clip remains playable. Without a triggering sample mark warning display UNVERIFIED. | Pending |
| C01 | UNVERIFIED | Timelapse at 1 s for at least 12 frames, then another interval. Try each advertised profile, output rate and custom bitrate. | Locked AE/AWB, advancing count, clean stop, silent MP4, correct format, cadence and duration within one frame of frames divided by output fps. | Pending |
| C02 | UNVERIFIED | Lighten and Additive with a moving light. Pause, wait, resume and save. | Stable counter while paused, distinct blends, correct full output size, JPEG quality, orientation, nonblack file and locks released. | Pending |
| C03 | UNVERIFIED | Reset Light Paint during capture and pause. Background both creative modes during locking and saving. | Reset publishes nothing. Busy controls protected, no ghost accumulation, stale locks, duplicate media or stuck session. | Pending |
| R01 | UNVERIFIED | Save uniquely named photo, video and creative presets where available. Rename, restart, apply and capture. Test blank and duplicate names. | Correct restored route and supported state, consistent validation and actual saved format. No duplicate session. | Pending |
| R02 | UNVERIFIED | Apply preset on a route with missing capability, look or audio input. Cancel then confirm deletion of a disposable preset. | Clear fallback or rejection. Original preferences remain intact, only intended preset removed. | Pending |
| R03 | UNVERIFIED | Review fresh JPEG, DNG, MP4 and creative output. Zoom, pan, double-tap, open and play. Open share chooser then cancel. | Current thumbnail, metadata, orientation and URI correct, no unintended send, preview returns. | Pending |
| R04 | UNVERIFIED | On disposable media only, verify the displayed filename against the run ledger. Cancel deletion, then confirm. Try empty library on a fresh emulator. | Cancel retains bytes. Confirmation removes only the test item and restores prior thumbnail. Empty or inaccessible item handled cleanly. | Pending |
| R05 | UNVERIFIED | Repeat rapid capture, lens and mode changes after permission recovery. Inspect failed write and low space behavior only with isolated fixtures or unit tests. | No crash, ANR, lost previous file, exposed partial output, orphaned reservation or indefinite busy state. Verify next successful capture. Never fill user storage. | Pending |
| R06 | UNVERIFIED | Return to initial settings, remove only test fixtures authorized for cleanup, release camera and mic, check final logs. | Record residual media, any setting that could not be restored and outstanding hardware work. No unrelated data touched. | Pending |

## Media measurements

## Findings

## Outstanding checks and cleanup
