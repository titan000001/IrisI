# January 1, 2027 · MereFrame-inspired optical-minimal UI redesign

[Current checkpoint](../CHECKPOINT.md) · [Inspiration options & Pixel verification](2027-01-01-inspiration-options.md)

## Status: BUILD + UNIT TESTS + PIXEL 7 PRO VISUAL CHECK PASSED

Branch: `testing/1.1.1-apk-inspiration` on `0107c1e` plus uncommitted edits.
- Debug APK SHA-256: `D5FC22C8D437865820D13A90445E1BA8CE7DD529651592B8A3F5719820F71A9D`
- QA APK SHA-256: `C73F48C5F3AF62270FD7F1939AE7FD9AD1C85F29A0DBF22AC29EBAAE28621618` (`build/device-qa/candidate-C73F48C5F3AF.apk`)
- Build gate: `./gradlew assembleDebug :app:assembleQa testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL in 1m 53s` (`216 actionable tasks: 16 executed, 200 up-to-date`), including `:ui-viewfinder:verifyViewfinderBoundary` and 226 JVM unit tests (0 failures/errors/skipped).

## Design changes applied

1. **Neutral graphite palette & restrained accents** (`IrisTokens.kt`) — replaced cold blue-slate (`#0E1114`/`#262E38`/`#3A4554`) with OLED black `#000000` + neutral graphite (`#101113`/`#1A1B1E`/`#25272B`) and subtle translucent white hairlines (`#1FFFFFFF`/`#38FFFFFF`). Calmed cyan (`#38D3C0`), tungsten amber (`#F0B443`), and true cinema red (`#FF453A`).
2. **Borderless calm surfaces & sheet headers** (`ControlSurface.kt`) — removed neon vertical accent bar from `IrisPageHeader`, added circular `Surface2` close button, sleek `36×4 dp` sheet drag handle, `18 dp` rounded frosted `IrisFloatingOverlayDrawer` with `0.5 dp` hairline, and `0.5 dp` `IrisDockedTray`.
3. **Matte switches, filled segmented track & unboxed pills** (`IrisComponents.kt`) — replaced glowing nested-ring `BenchSwitch` with clean flat capsule (`48×28 dp`), replaced underline tab marker with filled `Surface3` capsule inside `IrisSegmentedTrack`, toned down `irisChoice` borders (`0.5 dp` subtle / `1 dp` active), and gave active overlay pills soft `accent.copy(alpha = 0.16f)` backgrounds.
4. **Frameless top HUD & lens bar** (`StatusBar.kt`) — soft `0.5 dp` resting `StatusBar` (red `1 dp` only while recording), unboxed `● VIDEO` dot badge, clean `0.5 dp` `LensSelector` glass capsule.
5. **Flat tool tiles** (`MonitoringOverlays.kt`) — borderless `14 dp` rounded `Surface2`/`AccentPrimaryContainer` tiles for `Histo`, `Zebra`, `False`, `Peak`, `Level`, and `Guide` with subtle corner indicator dots on configurable tiles.
6. **Settings cards & MereFrame-style plain-English subtitles** (`SettingsSheet.kt`) — `16 dp` rounded `Surface1` grouped cards with `0.5 dp` hairlines, calm neutral right-aligned values, and concise explanations for record locks (`AE`/`AF`/`AWB`) and auto peaking/zebras.
7. **Precision cinema shutter button** (`Viewfinder.kt`) — crisp `78 dp` `2 dp` ring with `62 dp` solid disc (`26 dp` rounded square stop state) without double-ring glow.

## Pixel 7 Pro screenshots (isolated `dev.iris.one.qa`, zero media saved, beta untouched)

- `build/device-qa/ui-redesign/01_video_idle.png`
- `build/device-qa/ui-redesign/02_tools_drawer.png`
- `build/device-qa/ui-redesign/03_settings_top.png`
- `build/device-qa/ui-redesign/04_settings_controls.png`
- `build/device-qa/ui-redesign/05_settings_optics.png`

Signed beta `dev.iris.one` metadata remained unchanged; `dev.iris.one.qa` was uninstalled and device returned to Home.

## Plain-language video & audio selector pass

Replaced broadcast/developer jargon across `VideoControls.kt`, `LutSheet.kt`, `PreferredInput.kt`, `CreativeControls.kt`, `ViewfinderTools.kt`, `SettingsSheet.kt`, and `ViewfinderStatusTest.kt`:
- Color look: `709` → `Standard (Rec.709)`, `HLG` → `HDR (HLG 10-bit)`, `SLOG3` → `Flat Log (S-Log3 10-bit)` (each with plain explanation).
- Frame rate & resolution: `30P` → `30 fps` (with feel descriptions), `OG` → `Full ·` (*"Uses the whole sensor — crop later for any app"*).
- Pipeline & codec: `CLEAN 10-BIT` → `Standard 10-bit`, `RAW ISP` → `RAW Sensor`, top-bar pill `10-bit` / `8-bit` / `RAW` (no duplicate `Standard`), codec sheet explains `HEVC`, `H.264`, and `AV1`.
- Audio: `Microphone mode`, `Which mic` (`Automatic (recommended)`), `Sample rate` (`48.0 kHz` video standard / `44.1 kHz` music), `Audio quality` (`128–320 kbps` plain quality labels).
- Bitrate picker explains *"Higher bitrate keeps more detail in motion, but makes larger files."*

Pixel 7 Pro screenshots inspected (`build/device-qa/plain-labels/01_video_bar.png` through `05_audio_sheet.png`, `dev.iris.one.qa` uninstalled cleanly, beta untouched).
Final build after deduplicating top-bar pill: `./gradlew assembleDebug testDebugUnitTest --console=plain` → `BUILD SUCCESSFUL in 1m 15s` (`180 actionable tasks: 11 executed, 169 up-to-date`), Debug APK SHA-256 `DB6C14EFF13BA34083FB6966ABF6C0EEF29B358F1083802F4F5CA7747EDC2602`.
