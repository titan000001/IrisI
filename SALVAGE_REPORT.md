# Phase 0 — Audit & Salvage

December 14, 2026 · Review only

`Iris1` initially contained only `AGENTS.md` and `GOAL.md`. I treated the adjacent `IrisI` and `RawLens` (branded Iris1) working trees as the previous implementations. Both have local changes. Paths below are relative to `Iris1`.

**Recommendation** — Keep the DNG pairing and writing logic, RAW frame geometry, color transforms, output checks and PCM metering. Hardware binning and selectable recording audio remain open. No `CAM_VERIFY` logging was found in either app’s production sources. The device results below are historical. No feature passes the new hardware gate on this audit alone.

## 1. DNG capture

| File | Reusable logic |
|---|---|
| `../IrisI/app/src/main/java/com/example/camera/RawSequenceRecorder.kt` | `RawSequenceRecorder.start`, `captureNext` and `writeIfPaired` (52–193) check RAW support, capture `RAW_SENSOR`, write with `DngCreator`, sync and rename a temporary file, then close the image. One write finishes before the next capture. |
| `../IrisI/app/src/main/java/com/example/camera/RawSensorGeometry.kt` | `RawSensorGeometry.select` finds the closest advertised RAW size matching the pixel array or pre-correction active array. |
| `../IrisI/app/src/main/java/com/example/camera/RawCaptureLifecycle.kt` | `RawCaptureLifecycle.beginWrite` requires equal image and result timestamps. Its state guards prevent overlapping writes and premature teardown. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/FramePairing.kt` | `FramePairing` matches out-of-order images and results by timestamp, expires unmatched frames and releases buffers under pressure. Salvage for burst work. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/RawFrameSaveJob.kt` | `RawFrameSaveInput` and `RawFrameSaveJob.run` preserve shutter-time settings. Extract only the original DNG branch at lines 116–117. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/DngSaver.kt` | `DngSaver.save` and `writeAndroid` (134, 324) handle the platform writer and orientation. Keep AI, merged and alternative writer paths separate. |

`../IrisI/TEST_RESULTS.md` records a 4080×3072 DNG on Pixel 7 Pro. File presence leaves metadata fidelity, sequence throughput and burst safety unverified.

## 2. Open Gate and binning

| File | Reusable logic |
|---|---|
| `../RawLens/app/src/main/java/com/matthew/rawlens/VideoCameraRoute.kt` | `resolveVideoCameraRoute` and `VideoCameraRoute.bind` / `frameResult` demonstrate direct and logical camera routing, physical output binding and result selection. Replace the slash/hyphen ID parser with discovered relationships. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/VideoCrop.kt` | `VideoCrop.resolve` centers the crop and preserves the available gate subject to row alignment. Validate even width and height divisible by four before calling. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/EncodedVideoLadder.kt` | `EncodedVideoLadder.resolveSizes`, `encodedVideoCrop` and `encodedVideoHeight` separate RAW stream choice from output dimensions. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/VideoResolution.kt` | `EncodedVideoResolution.resolve` / `fitGate` and `RawVideoResolution.dimensions` calculate native, fitted and half-size output. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/RawFrameMetadata.kt` | `RawFrameMetadataFactory.capture` reads physical results, including `SENSOR_RAW_BINNING_FACTOR_USED` and `SENSOR_PIXEL_MODE` where available (308–311). |
| `../RawLens/app/src/main/java/com/matthew/rawlens/RawBayerLayout.kt` | `RawBayerLayout.requiresRemosaic` decides how to interpret grouped Bayer data. Missing metadata cannot confirm a sensor mode. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/RawVideoRecorder.kt` | `RawVideoRecorder.binningActive` checks Bayer layout and width alignment. Only reuse the eligibility check and audio timing. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/CrawWriter.kt` and `../RawLens/app/src/main/cpp/craw_writer_jni.cpp` | `CrawWriter.encodeFrame` delegates to native processing. `binRgb` and `binRemosaic` reduce captured pixels in software. |
| `../IrisI/app/src/main/java/com/example/camera/VideoOutputGeometry.kt` | `VideoOutputGeometry.matches` rejects silent resolution changes while allowing rotated dimensions. |

**Device evidence** — `../RawLens/docs/ui-review/2026-11-29/OPEN_GATE_FINAL_VERIFICATION.md` reports Pixel 7 Pro 4080×3072 BT.709 HEVC Main10 and 4080×3072 / 2040×1536 CRAW files with audio. This establishes the exposed RAW stream and software reduction. It leaves unbinned 50 MP readout and selectable hardware binning unproven.

## 3. Log, Rec.709 and HLG

| File | Reusable logic |
|---|---|
| `../RawLens/app/src/main/java/com/matthew/rawlens/EncodedVideoProfile.kt` | `EncodedVideoProfile.targetColors` and `requiresTenBit` define BT.709, S-Log3 and BT.2020 HLG signaling. HLG requires 10-bit. Custom Log uses SDR carrier tags, so tags alone cannot identify the curve. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/VfVideoGrade.kt` | `VfVideoGrade.sonySlog3`, `bt709Oetf` and `hlgOetf` provide CPU references for render tests. |
| `../RawLens/app/src/main/assets/shaders/vf/vf_mhcyuv.comp` | `slogEncode`, `bt709Encode` and `hlgEncode` apply the recorded transforms. Port the math to `render-core`. The Vulkan compute pipeline cannot run unchanged on GLES 3.0. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/EncodedVideoProbe.kt` | `EncodedVideoProbe.toMediaFormat`, `bitrateForEncoder` and `largestGateSize` help negotiate encoder targets. |
| `../IrisI/app/src/main/java/com/example/camera/IrisLogTransfer.kt` and `../IrisI/app/src/main/java/com/example/camera/IspLogAdmission.kt` | `IrisLogTransfer.contrastCurve` and `IspLogAdmission.observe` / `endRecording` compare all three returned tone curves with the request. This is experimental 8-bit ISP Log. |
| `../IrisI/app/src/main/java/com/example/camera/EncodedVideoInspection.kt` and `../IrisI/app/src/main/java/com/example/camera/HevcSequenceInfo.kt` | `EncodedVideoInspection.inspect` / `validate` and `HevcSequenceInfo.parseAnnexB` verify samples, dimensions, HEVC 10-bit luma/chroma and BT.2020 HLG tags. |

`../IrisI/KNOWN_LIMITATIONS.md` reports two 1080p HLG clips with plausible metadata but near-black sampled frames. Visual correctness remains open. Its older GPU Log tests do not validate the current ISP curve path. Keep native camera HLG capability checks separate from RAW-to-HLG rendering.

## 4. Pro Audio

| File | Reusable logic and gaps |
|---|---|
| `../IrisI/app/src/main/java/com/example/camera/AudioMonitorManager.kt` | `AudioMonitorManager` enumerates inputs, requests a preferred device, tries sample rates, applies monitor gain and calculates peak/RMS dBFS. It pauses during recording. |
| `../IrisI/app/src/main/java/com/example/camera/RecorderLevels.kt` | Top-level `recorderLevels` converts CameraX amplitude to peak dBFS and clipping. It cannot supply stereo RMS. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/AudioPcmRecorder.kt` | `AudioPcmRecorder.start`, `anchorFor` and `peakDbfs` provide stereo capture with mono fallback, timestamps and live peaks. Source is fixed to `CAMCORDER` at 48 kHz. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/EncodedVideoRecorder.kt` | `EncodedVideoRecorder.onPcmChunk` aligns audio with video and removes pauses. Lines 1520–1550 declare stereo PCM16 at 48 kHz and queue samples for muxing. |
| `../RawLens/app/src/main/java/com/matthew/rawlens/AacAudioEncoder.kt` | `AacAudioEncoder` is an isolated reference. `bitrateFor` fixes mono/stereo at 64/128 kbps. No production caller was found. |

**Gap** — Neither recorder connects user-selected mic source, sample rate and audio bitrate end to end. Preview gain and device choice cannot establish what was recorded.

## 5. Hardcoding and files to leave behind

No executable Pixel-specific camera ID mapping was found in the audited paths. The following assumptions can still select the wrong lens, advertise unsupported settings or mislabel output.

- `../IrisI/app/src/main/java/com/example/camera/CameraController.kt` — Extract only the checks in `CameraController.bindCameraSession` and `toggleVideoRecording`. Lines 177–241, 289–315 and 664–667 assume the first rear lens is primary, use 4.5/3.0 mm fallbacks, fixed zoom labels, a 0.4–12× switch range and a fallback 4032×3024 sensor. They can inflate reported limits to at least 4× zoom, ISO 3200 and 0.5 s. Facing and focal ratio cannot confirm a physical switch.
- `../IrisI/app/src/main/java/com/example/model/CameraModels.kt` — `VideoResolution` hardcodes 4032×3024 and 2016×1512. `CameraController` maps these to UHD/FHD with 4:3 requested. A different native gate can fail exact-size validation. `VideoCodecFormat.HEVC_LOG` is a monitor look only.
- `RawSequenceRecorder.kt` (above) opens the selected ID directly and fixes EXIF orientation to 1. A physical-only child may require its logical parent. Derive orientation per capture.
- `../RawLens/app/src/main/java/com/matthew/rawlens/RawCameraController.kt` — Retain physical output binding at 1571–1578 and pairing patterns. Leave behind the combined preview, vendor, burst and root control flow. The Lapis branch assumes ID `"0"` and sizes 4080×2304, 4080×3060 and 8160×6120 (674–677, 5035–5050, 5268–5277).
- `../RawLens/app/src/main/java/com/matthew/rawlens/LapisRootProfile.kt`, `../RawLens/app/src/main/java/com/matthew/rawlens/LapisRootSession.kt` and `../RawLens/app/src/main/java/com/matthew/rawlens/LapisHexaDng.kt` — Exclude the firmware-specific profile, camera `"0"` session checks and hardcoded DNG source ID. These belong to Lapis firmware.
- `EncodedVideoProbe.kt` and `VideoResolution.kt` (above) use 3840×2160 at 30 fps / 75 Mbps as probe defaults and 3840/2560/1920 as output widths. Treat them as candidates subject to lens and encoder support.
- `../IrisI/app/src/main/java/com/example/ui/screens/ViewfinderScreen.kt`, `../IrisI/app/src/main/java/com/example/ui/sheets/VideoAndStabSheet.kt` and `../IrisI/app/src/main/java/com/example/viewmodel/CineRigViewModel.kt` — Leave behind the preset cycling, requested-mode HUD and monitor-only audio wiring. The historical 4K HUD accompanied a 1080p file. Keep the later output checks.
- `../RawLens/app/src/main/java/com/matthew/rawlens/MainActivity.kt` and `../RawLens/app/src/main/java/com/matthew/rawlens/VideoResolutionControls.kt` — Leave behind `MainActivity` and its picker extensions. They couple dialogs, preferences, recording and resolution labels. Keep the independent geometry functions above.

## Review boundary

Only this report was added. No app code, UI, branch or modules were created. The destination has no Gradle wrapper. No fresh device capture was performed.
