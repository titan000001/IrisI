# IrisI UI Reference Screenshots

Real-device (Pixel 7 Pro `cheetah`, Android 17 / SDK 37) and emulator (`Medium_Phone_API_37.0`) screenshots captured after the Tactile Material You overhaul, 8-bit HEVC fallback, and real-device polish fixes (`DualExposureWheel` shutter rounding/spacing + `StatusBar` compact video labels).

| File | Device | Surface / Mode | Key Details |
| :--- | :--- | :--- | :--- |
| [photo_main.png](photo_main.png) | Pixel 7 Pro | `PHOTO` | Full HUD, `0.6×`/`1×`/`4.8×`/`Front`, Torch, `ISO`/`SS`/`MF`/`WB`/`EV`/`LOCK`, all 4 modes, centered `10-BIT` review badge |
| [photo_dual_wheel.png](photo_dual_wheel.png) | Pixel 7 Pro | `PHOTO` — ISO/SS Wheel | Concentric outer amber ISO (`47`–`11906`) + inner cyan shutter (`1/37732`–`8.3s`) + center auto-reset |
| [photo_wb_arc.png](photo_wb_arc.png) | Pixel 7 Pro | `PHOTO` — WB Arc | `K`/`TINT` toggle, arched preset nodes (`AWB`/Tungsten/Fluorescent/Daylight/Cloudy), Kelvin gradient arc |
| [photo_mf_arc.png](photo_mf_arc.png) | Pixel 7 Pro | `PHOTO` — MF Arc | Curved cyan arc (`∞`, `3.3m`, `0.88m`, `3.39D`, `9.52D`), center AF lock badge |
| [photo_ev_arc.png](photo_ev_arc.png) | Pixel 7 Pro | `PHOTO` — EV Arc | Zero-detent amber arc verified at `+2.83 EV` (`evSteps=17` in `TotalCaptureResult`) |
| [photo_lens_arc.png](photo_lens_arc.png) | Pixel 7 Pro | `PHOTO` — Lens Wheel | Expandable `RadialLensArc` with runtime `0.6×`/`1×`/`4.8×`/`Front` nodes |
| [photo_torch_on.png](photo_torch_on.png) | Pixel 7 Pro | `PHOTO` — Torch ON | Hardware flash LED active with cyan glowing squircle button |
| [photo_overlays.png](photo_overlays.png) | Pixel 7 Pro | `PHOTO` — Overlays | Live RGB histogram, `HIST`, `ZEBRA 95` + `IRE` |
| [video_mode_10bit.png](video_mode_10bit.png) | Pixel 7 Pro | `VIDEO` (10-bit `Main10`) | `4K 30p 10b` status bar, `CLEAN 10-BIT`, `CAM 48 KHZ`, stereo audio meter, coral shutter |
| [video_mode_8bit.png](video_mode_8bit.png) | Emulator | `VIDEO` (8-bit `Main`) | 8-bit `HEVCProfileMain` fallback (`OG 320×240`, `REC_709`, legible muted disabled pills) |
| [video_recording.png](video_recording.png) | Emulator | `VIDEO` — Recording | Red-tinted status pill, pulsing coral stop square, `● 00:03` timer |
| [timelapse_mode.png](timelapse_mode.png) | Pixel 7 Pro | `LAPSE` | `1080p 24p 10b` status bar, interval/fps/`10-BIT LOG`/bitrate pills, violet `START` button |
| [light_paint_mode.png](light_paint_mode.png) | Pixel 7 Pro | `PAINT` | `LIGHTEN`/`ADDITIVE` blend toggle, frame counter, amber `START` button |
| [lut_loupe.png](lut_loupe.png) | Pixel 7 Pro | Full-screen LUT Loupe | Embossed top bar, live preview strip, `ADD .CUBE` / `+ BATCH` buttons |
| [presets_sheet.png](presets_sheet.png) | Pixel 7 Pro | Presets Sheet | `RAW Open Gate Log`, `RAW Burst AEB`, `Light Painting` starter cards |
| [settings_sheet.png](settings_sheet.png) | Pixel 7 Pro | Settings Sheet | `CLEAN 10-BIT` default pipeline, glowing `BenchSwitch` toggles, `01–03` sections |
| [launcher_icon.png](launcher_icon.png) | Emulator | App Drawer | Adaptive launcher icon (radial slate, cyan/violet iris blades, amber 12 o'clock pip) |
