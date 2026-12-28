# Iris1 live device testing prompt

Use this prompt in a future session authorized for device installation and camera and microphone capture. Build and test the current working tree of Iris1 on an authorized, connected physical Android phone. Read AGENTS.md first. Include uncommitted and new files. The goal is to verify the compact viewfinder and all four capture modes end to end. Compare with the older reference images in `docs/screenshots/`. Do not assume a specific device, lens ID, zoom factor, output size, profile or supported feature.

## Build and collect evidence

1. From the repo root in PowerShell, run the commands below. Record the exact build result, unit test counts, APK hash, device model and Android version. If needed, find the SDK in `local.properties`.

   ```powershell
   $env:GRADLE_USER_HOME = (Resolve-Path .gradle-home).Path
   $env:ANDROID_USER_HOME = (Resolve-Path .android).Path
   ./gradlew assembleDebug
   ./gradlew testDebugUnitTest
   $apk = 'app/build/outputs/apk/debug/app-debug.apk'
   Get-FileHash -Algorithm SHA256 -LiteralPath $apk
   $adb = Join-Path $env:LOCALAPPDATA 'Android/Sdk/platform-tools/adb.exe'
   & $adb devices -l
   ```

2. Pick the authorized physical phone from that output and set `$serial` to its serial. If the choice is ambiguous, ask. If no physical phone is available, report the blocker and leave hardware checks pending. Preserve the installed app's data and existing media. Use a non-sensitive scene and avoid recording conversations.

   **Choose the correct APK before installation.** The previous Pixel 7 Pro installation was release-signed. See the build notes in `build/device-qa/20261228-160935/HANDOFF_REPORT.md` if available. For that installation use the authorized release signing environment, run `./gradlew :app:assembleRelease`, set `$apk = 'app/build/outputs/apk/release/app-release.apk'` and hash it again. Never print signing secrets. Use debug only for a matching debug installation or a fresh install. Stop on missing signing access or signature mismatch. Never uninstall, downgrade or clear data to work around it.

   ```powershell
   $run = Join-Path 'build/device-qa' (Get-Date -Format 'yyyyMMdd-HHmmss')
   New-Item -ItemType Directory -Path $run -Force
   & $adb -s $serial shell getprop ro.product.model
   & $adb -s $serial shell getprop ro.build.version.release
   & $adb -s $serial install -r $apk
   ```

3. Before launch, start a continuous timestamped capture of fresh `CAM_VERIFY` and crash logs in a separate terminal with the same variables. Keep it running through the tests. Do not clear Logcat. Save screenshots and UI hierarchy dumps under the run directory for each mode, expanded panel, recording and failure. Inspect the images yourself. Use current accessibility labels and bounds to drive the UI. Avoid fixed coordinates. Note original settings and restore them at the end.

   ```powershell
   & $adb -s $serial logcat -T 1 -v threadtime 'CAM_VERIFY:V' 'AndroidRuntime:E' '*:S' | Out-File -Encoding utf8 (Join-Path $run 'camera.log')
   ```

   Launch from the first terminal with `& $adb -s $serial shell am start -W -n dev.iris.one/.MainActivity`. Handle camera and microphone permission prompts normally. Confirm the device reports a streaming preview before each capture. Record the discovered routes and supported modes on each lens.

## First checks from the December 28 handoff

1. **Mode switch crash.** Start with RAW ISP, S-Log3, 720p at 30 fps if available. Wait for admission and live meters, then switch Video → Photo. Repeat at least 20 round trips including Clean, different preview sizes, an open format panel and the ALL lens list. Include both quick taps and settled switches. Require the preview and correct lens row to return after each settled switch. Watch for `LayoutNode.onChildRemoved`, black preview, wrong holder size, stale meters or an unexpected process restart. Capture the first failure and surrounding logs before continuing.
2. **Startup and layout.** Cold launch three times with expanded HUD enabled, then once disabled. Check again after preset loading settles. Explicitly close the HUD, open another panel and switch lenses. Confirm the saved startup choice survives. At 0°, 90°, 180° and 270° inspect mode, Tools, format, pipeline, lens labels and recording clock. Check the full Open Gate size, fps and bit depth, including large text. Inspect the separate drop count and battery when present. Changing size or profile should leave the format row open. Switch away during a focus drag and confirm temporary peaking clears while user-enabled peaking stays on.
3. **Audio timing.** Record an uninterrupted 15-second 4K 10-bit Rec.709 clip if supported. Keep PiP, screen recording, UI dumps and screenshots off during this take. Use passive logging only. Repeat for about 50 seconds with a compatible live lens switch, then compare with a 1080p control. Check playback near the start and end. Report `PCM meter` lag, buffer frames, `Audio tail deltaUs`, `audioOffsetUs`, `audioEndDeltaUs`, each track duration, dropped frames and observed sync. Audio end delta equals audio offset plus audio duration minus video duration. Flag any audible drift. For a difference over 250 ms in either direction verify the warning log, brief saved-clip notice, expanded telemetry and playable file. If no mismatch occurs, mark the warning path unverified. Do not treat `Inspection passed` alone as proof of sync.

## Test matrix

| Area | Actions and expected results |
| --- | --- |
| Preview space | Compare idle Photo and Video with `photo_main.png` and `video_mode_10bit.png` or `video_mode_8bit.png`. Expect a status bar and one shortcuts row. Check the visible image, bottom controls and system insets. The shutter must remain reachable. Compare the same framing before and after opening a tool. Check portrait and both sideways grips, narrower windows and larger text where available. |
| Panel transitions | Cycle Tools → format summary → ISO → WB → lens wheel → Pro status → Tools rapidly. Include the mic/source shortcut in Video. At most one editor may be open. The wheel replaces the flat lens list. Same-button tap, Back or a clear area of the preview closes the editor. A dismissal tap must not set a focus point. The next tap should meter or focus when supported. Verify repeated Back from nested pickers dismisses one layer at a time. Check Settings, Presets and Quick review from an open tool. |
| Overlays and lenses | Enable histogram, zebras, IRE threshold, focus peaking, level and guides where available. Close Tools and verify the enabled effects remain. Expanded telemetry should scroll and temporarily hide the histogram. Check ALL/OPT, each available optical lens and at least one physical route where present. Match IDs to confirmed results. Verify controls update, unsupported options disappear or disable, and long lens lists scroll. |
| Photo | Open the DNG/JPEG/Burst summary. Take a JPEG and a DNG where supported. Compare each configured header size against `Still output` and the saved file. Check actual ISO, exposure, orientation, flash where available, EV, locks, WB, tint, MF and Auto reset. Test a supported long exposure. Select a three-frame burst, enable AEB if available, verify three saved frames and their measured offsets. Stop a longer burst manually. On a single-reader fallback, check that the preferred supported format wins. |
| Self-timer | Try 2, 5 and 10 seconds. Test Cancel, Back, volume shutter when enabled, and background/resume on separate countdowns. Wait beyond the original deadline and check no file appeared. Ensure setup cannot change mid-countdown. Let a timed JPEG and a limited timed burst finish once. Reset the timer to Off. |
| LUT | Select a built-in LUT. In JPEG and Rec.709, choose the opposite bake value from the saved default. Compare by holding the preview and the compare button, including after changing LUTs. On release check both the look and bake setting. Apply, reopen, switch looks and cancel via Back. Verify the original choice returns. Check DNG, HLG and Log cannot bake. |
| Video setup | Open the profile/bitrate summary, then the mic/source shortcut. Exercise available sizes, Open Gate, frame rates, bitrate presets and custom input, profiles, pipelines and audio choices. Try out-of-range bitrate values. Verify incompatible changes warn or are unavailable. On two lenses with different limits, request a high rate on A, switch to B and change size or audio. Confirm B keeps its displayed rate when supported. Check S-Log3 cannot start until admitted. |
| Recording | Make a 10–15 second Rec.709 clip with audio, then short clips covering each other available pipeline, bit depth and profile. Compare with `video_recording.png`. Setup and mode rows should be hidden. Check time, audio levels, dropped-frame warning if triggered, Tools, live manual controls, compatible lens switches, disabled incompatible switches and Stop. Check saving, immediate second recording and playback. Verify fixed output geometry across a switch, actual bit depth, color, frame cadence, audio channels/rate, timestamps, sync and orientation. Report measured and target bitrate separately. |
| Timelapse | Open the interval/profile summary. Try available output rates, profiles and bitrate. Use a 1 s interval for at least 12 captured frames. Check AE and AWB locks, advancing counter, stop, save and return to preview. Verify a silent MP4 with the selected output cadence and duration near frames divided by output fps. |
| Light Paint | Test Lighten and Additive with a moving light. Pause, check elapsed time and accumulated frames hold, resume, save and inspect the JPEG. In another take reset and verify no file is published. In both creative modes, check unsupported torch and manual controls are absent, setup is hidden while active and the relevant actions remain accessible. |
| Recovery | Switch modes and lenses rapidly, background/resume while idle, apply a compatible preset and inspect the latest test capture. Check for stale panels, lingering errors, black preview, camera-in-use failures, ANRs and crashes. Verify the startup telemetry preference both ways, then restore original settings. |

## Evidence and report

- For each capture match the timestamp and filename to fresh `CAM_VERIFY` entries. For stills collect `Still TotalCaptureResult`, `Saved file=`, DNG metadata or JPEG EXIF and `Burst summary` as applicable. For video collect `Lens confirmed` when switching, `MP4 file=`, `Inspection file=`, `MP4 geometry`, `Inspection passed` and `Saved video`. For creative captures include locked `TotalCaptureResult`, `Timelapse GPU` and track details or `LightPaint JPEG` and save details.
- Inspect the actual new media locally. Use available metadata and playback tools, including ffprobe if installed. Never treat a request, UI badge or emulator output as proof of hardware compliance. Mark missing proof **Unverified** and unsupported cases **Unsupported** with the observed reason.
- Write a Markdown report under the run directory with Pass, Fail, Unsupported or Unverified per check, links to screenshots and log excerpts, requested versus observed values, and exact reproduction steps for each defect. Summarize findings by severity in chat. Leave source files and existing user media untouched. Do not publish, commit or merge.
