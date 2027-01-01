# IrisI project philosophy

Written January 1, 2027. This document explains the product intent behind IrisI and gives future agents a basis for making implementation decisions. It draws from the user's requests, [AGENTS.md](AGENTS.md), [GOAL.md](GOAL.md), the camera audits, and recorded engineering decisions.

Read this alongside `AGENTS.md` before developing a feature. `AGENTS.md` contains the engineering requirements. This document explains their purpose and offers design guidance derived from them. Current user instructions govern the active task. Resolve conflicts explicitly and update the affected documents when the user changes direction.

## Purpose and creative promise

IrisI is an Android camera for photographers and filmmakers who want deliberate control over capture, image development, framing, and sound. It should make the device's available imaging capabilities understandable and usable through a calm, responsive viewfinder.

The creative promise is that a person can choose a setting, understand its effect, see a trustworthy representation of the image, and obtain a saved result whose properties can be verified. The app should support both a quick capture and a carefully prepared take without making the underlying controls unpredictable.

RAW stills, manual exposure, open gate, Log, HDR, LUTs, and creative accumulation belong to that purpose. Their value comes from useful control and reliable output. Feature count alone does not establish quality.

The user's recent feedback makes three expectations especially concrete. Supported manual controls must remain usable during recording. Pinch zoom must remain smooth during recording. UI polish must include the interaction logic, layout, and behavior under real capture load. Treat these as continuing product requirements when implementing later features.

## Creative control and image integrity

Preserve the distinction between sensor capture, image development, monitoring, and the saved deliverable. Every operation belongs to one or more of those stages, and the user should understand which stages it affects.

Use accurate names for the following concepts.

| Concept | Meaning for IrisI | Implementation consequence |
| --- | --- | --- |
| Sensor RAW still | A supported `RAW_SENSOR` image with its matching capture metadata, written through the supported DNG path | Preserve sensor samples, timestamps, calibration, CFA geometry, and metadata fidelity |
| RAW ISP video | Sensor RAW frames developed by the app and encoded into a video format | Explain the processing route and verify the encoded output format separately |
| Clean GPU video | An advertised camera stream passed through the app's GPU and encoding path | Respect the source stream's processing and color properties when interpreting its pixels |
| Open gate | A supported stream and output arrangement preserving the available sensor aspect and field of view | Check advertised geometry, crop, and encoded dimensions |
| Hardware binning | A sensor mode established by suitable device evidence | Keep software resizing and Bayer reduction accurately named |
| Monitoring LUT | A viewing transform used to judge the image | Keep its effect confined to the intended preview path |
| Baked look | A transform deliberately applied to saved pixels | Make the choice explicit and verify the saved result |
| Light painting | Accumulation of frames using the chosen blend | Describe the domain being accumulated and export in a format appropriate to that domain |

An HEVC file made from RAW input contains developed, encoded video. Rendered RGB accumulation does not retain the original sensor mosaic. The roadmap's accumulated sensor-raw DNG extension therefore needs its own capture and data design. A DNG filename cannot establish that property.

Keep image processing intentional. The existing engineering rule prohibits enabling vendor extensions or stock HDR+ processing without an explicit request. Additional denoising, tone mapping, sharpening, stabilization, or color matching needs a clear purpose, suitable capability checks, an understood performance cost, and evidence of its effect. A proposed advanced processing feature can be designed and tested without silently becoming part of the default capture path.

## Honest color and useful monitoring

Treat color as an end-to-end contract. Source interpretation, black and white calibration, white balance, color matrix, working gamut, transfer function, bit depth, LUT domain, and output signaling must agree.

Choosing Log in a menu expresses intent. Verify the transfer applied to pixels as well as the encoded file's properties. Container tags alone cannot establish a custom Log curve. HLG requires the appropriate pixel transform, color signaling, and 10-bit path. Check both metadata and decoded image content when qualifying those features.

Make Preview Only and Bake In behavior unambiguous. Respect the profile restrictions of the implemented LUT path. A creative preview must not quietly alter a master that the user expects to grade later. Likewise, disabling a monitoring tool must remove its effect fully. Histograms, zebras, peaking, guides, and level indicators should help the user evaluate the image while retaining clear relationships to the relevant signal.

Assess RAW photo brightness with matched exposure, white balance, boost, framing, and scene content. A visual difference between pipelines is a finding to investigate. Change development math from measured evidence and reference behavior, then examine shadows, highlights, and color together.

## A universal camera built from discovered capabilities

The active lens and capture route define what the app can do. Discover camera relationships, sizes, frame rates, manual ranges, dynamic range profiles, RAW support, encoder constraints, and audio inputs at runtime.

Support both independently exposed cameras and logical multi-camera devices with physical children. Camera identifiers are opaque values. Derive optical relationships from the available characteristics and verify the actual route. Keep Pixel observations scoped to the tested Pixel configuration.

A capability is often a combination of constraints. RAW support on a lens does not establish a particular RAW video frame rate. An encoder's 10-bit support does not establish a compatible HLG camera stream. Evaluate the full camera, surface, rendering, codec, audio, and lifecycle combination.

The UI should present working choices for the current lens and mode. Follow the existing No Fake UI rule by exposing controls only for implemented behavior in the active phase. Hide options that do not apply. When a visible option helps explain a temporary restriction, disable it with a useful reason. Distinguish unsupported hardware, a recording lock, a missing permission, an unavailable accessory, and a recoverable session failure.

Resolve a saved preference against current capabilities without discarding the user's original preference for another lens or accessory. Explain material fallbacks. Recheck capabilities after route changes and failures when the evidence justifies doing so.

## Recording as a continuous creative interaction

Starting a take should preserve access to controls that can safely change while the stream remains active. Keep ISO, shutter, focus, white balance, exposure compensation, and appropriate locks available according to the active capabilities and exposure mode. Exposure compensation depends on automatic exposure behavior. Communicate that relationship.

Separate live adjustments from setup changes that require a new stream or track configuration. Protect the established output geometry, profile, cadence, encoder, and sound continuity during a take. Use explicit state transitions for changes that require reconfiguration.

Keep an active manual editor open when recording begins if it remains applicable. Keep Stop reachable while a dial, monitoring tool, or zoom control is in use. A control's visible response, dispatched intent, applied camera request, and returned metadata should form one coherent interaction.

Smooth zoom requires coordination across touch handling, target state, frame timing, preview rendering, and encoder rendering. Use bounded updates and apply the latest target at a predictable frame boundary. Preserve immediate reversal at a limit. A long queue of obsolete gesture events creates lag even when every event eventually executes.

For the same source frame, preview and saved output should share the intended zoom and framing transform. Account for that transform in tap-to-focus, metering, reticles, rotation, mirroring, and overlays. Distinguish digital crop from an optical route change in labels and telemetry.

Pinch gestures must cooperate with tap-to-focus and panel dismissal. Once a gesture is recognized as a pinch, its remaining events should not produce an accidental focus tap. Provide a discoverable precision control and accessible adjustment when a supported feature would otherwise depend entirely on a gesture.

Treat a lens change as a transaction. Probe the proposed route, confirm the sensor and output behavior, and commit the new state when confirmation succeeds. Recovery should restore the previous usable framing and controls. Define what a lens-selection lock protects, including whether manual lens-strip taps are blocked, and keep that behavior consistent with its label.

## The image stays spatially stable

The person holding the camera should be able to open a dial or drawer without having the subject move under their finger. Preserve the viewfinder's bounds and framing as control panels open, close, and animate. Place controls around or over a stable preview.

Keep changes in capture aspect ratio separate from changes in panel visibility. A deliberate format change can alter framing. Opening a settings editor should preserve the current composition. Verify preview bounds and focus mapping through these transitions.

Rotation and mirroring must have explicit ownership. Apply sensor orientation, device orientation, preview mirroring, and file rotation once in their intended stages. Verify decoded files as well as the visible preview. Ensure guides and metering agree with the image the user sees.

## Visual character and accessibility

The viewfinder uses a true black `#000000` base. The image is the visual center. Controls should feel precise, tactile, legible, and restrained. Use shared tokens and components so changes remain coherent across sheets, dials, badges, and utility pages.

The current token system uses cyan for primary and active states, amber for manual emphasis, and coral red for recording. Read the current values from `ui-viewfinder`'s `IrisTokens.kt`. Pair color with text, shape, selection state, or an icon so the meaning remains understandable without color alone.

Keep the resting interface concise. Reveal detailed controls through a clear hierarchy and avoid competing editors. Progressive disclosure should preserve access to essential capture actions. An uncluttered screen still needs discoverable controls and clear status.

Interactive targets should provide at least 48 dp of usable space. Support larger text, compact width, display cutouts, gesture navigation, and the keyboard. Important actions such as Apply, Save, Cancel, Delete, and Stop must remain visible and reachable in the configurations the app supports. Use scrolling and clear overflow cues when needed.

Prevent translucent HUDs from overlapping each other or a drawer's text. Reserve room for recording time and audio meters. Move or temporarily suppress secondary monitoring when necessary, while preserving the image's bounds and the controls essential to the current task.

Expose one coherent accessibility node for each action with its name, value, enabled state, and selected state where appropriate. Dials need meaningful ranges and accessible adjustment. Decorative icons should not create duplicate announcements. Haptic feedback should communicate useful detents and boundaries and respect the user's setting.

Use domain-specific units consistently. Keep focal length, optical magnification, digital zoom, focus distance, diopters, exposure time, EV, bitrate, and sample rate distinguishable. Short labels can save space while an accessible description supplies the full meaning.

## State, architecture, and ownership

Preserve the three responsibility layers defined by `AGENTS.md`. Supporting modules may assist them without mixing their responsibilities.

| Area | Responsibility | Boundary to preserve |
| --- | --- | --- |
| `camera-core` | Discovery, camera requests and sessions, capture metadata, media codecs and muxing, audio capture, and capture state | Own Camera2 and media resources, expose typed commands and immutable state |
| `render-core` | GLES resources, source transforms, RAW development, LUTs, GPU monitoring, and accumulation | Consume rendering contracts and keep GPU resource ownership explicit |
| `ui-viewfinder` | Compose controls, layout, gestures, accessibility, and presentation of state | Dispatch intent and display supported behavior |
| `app` | Android application entry points, permissions, lifecycle, and integration | Coordinate platform interactions through the existing contracts |
| `stab-core` | Supporting motion, calibration, and stabilization calculations | Integrate through clear contracts and verify the full live pipeline |

The phrase Pure Kotlin in the existing rules describes the language and separation of camera logic from UI and rendering. `camera-core` currently uses Android camera and media APIs and is an Android library. Preserve that factual distinction when planning modules.

Keep requested values, applied values, observed metadata, persistent preferences, and temporary editor drafts distinguishable. A requested ISO is not proof of the returned ISO. A saved startup preference does not imply that the current route can apply it.

Use explicit ownership for images, planes, surfaces, GL names, buffers, codecs, microphones, sessions, and files. Bound queues and memory. Pair frames with appropriate metadata by timestamp. Make cancellation and error paths release resources predictably. The success path alone cannot establish a safe capture lifecycle.

Shared settings should have a clear source of truth. Settings pages and live controls should agree where they represent the same preference. Preserve drafts until Apply, honor Cancel, migrate existing settings carefully, and keep interrupted writes from corrupting the last usable configuration.

## Performance the user can feel and measure

Judge performance through preview responsiveness, saved frame cadence, interaction latency, sound continuity, memory use, and sustained behavior. An average frame rate can conceal pauses. A high display refresh rate does not establish timely delivery of camera frames.

Measure capture timestamps, upload and rendering work, queue pressure, encoder submissions, decoded frame timestamps, maximum gaps, dropped or rejected frames, and audio timing where relevant. Explain what each counter measures. Keep source-to-presentation estimates scoped to the available clock and sampling evidence.

Compare the same route, dimensions, frame rate, profile, bitrate, scene, and thermal conditions when attributing an improvement. Distinguish startup from steady state and short checks from sustained capture. Software emulation helps reproduce logic and compatibility problems, while device qualification establishes actual camera, codec, sensor, and thermal behavior.

Avoid optimizations that silently lower resolution, change transfer functions, weaken metadata fidelity, or move corruption into a later frame. Reduce measured waste while preserving the capture contract. Check recovery, lens changes, EOS, and resource reuse after changing asynchronous processing.

## Reliability and respect for the user's work

A saved file is the product of the capture session. Publish it only when the relevant write or finalization has succeeded. An interrupted operation should leave a clear outcome and a usable next capture. Protect earlier successful files when the current operation fails.

Handle permission denial, backgrounding, surface loss, rapid Start and Stop, unavailable microphones, camera contention, storage errors, and session reconfiguration deliberately. Prevent duplicate finalization, delayed unintended captures, stuck recording state, and microphone leaks.

Test with the authorized target and package. Preserve existing installations, preferences, and personal media outside the agreed test scope. Identify disposable test media through the exact generated filename, path, ownership, and run evidence before removing it. Existing cleanup scripts and old device inventories are historical records that require fresh validation.

Maintain a local gallery bridge that helps the user inspect the actual captured item and understand sharing or deletion. Keep capture success separate from thumbnail or gallery refresh failures so the app reports the true outcome.

## Evidence is part of implementation

The existing No Telemetry, No Merge rule requires real `CAM_VERIFY` evidence that the hardware obeyed a feature's request. Unit tests, emulator tests, visual inspection, and device telemetry answer different questions. Use them together and state the limits of each result.

| Claim | Useful evidence |
| --- | --- |
| Manual controls applied | Relevant `TotalCaptureResult` values from the active route, including recording state where applicable |
| Correct RAW capture | Matching image and result timestamps, valid DNG creation and metadata, and inspection of the output |
| Correct video format | Actual `MediaFormat`, bitstream properties where needed, dimensions, timestamps, and decoded content |
| Smooth recording zoom | Real gesture input, per-frame crop behavior, decoded output, cadence, and absence of unintended metering or session restarts |
| Reliable audio | Requested and routed input evidence, actual format, packet timing, meters, and appropriate listening checks |
| Stable layout | Preview bounds, screenshots, touch and accessibility behavior at the supported display configurations |
| Sustained performance | Repeated comparable takes with duration, thermal conditions, file cadence, preview measurements, and failure recovery |

Run `./gradlew assembleDebug` after changes as required by `AGENTS.md` and report the exact result. Add focused host and UI checks for the behavior being changed. Use [the full test suite](docs/FULL_TEST_SUITE.md) to determine affected regression coverage.

Identify a tested APK by SHA-256, build output, package, and relevant environment. Record the working-tree state when uncommitted changes are present. Results from an older binary remain evidence for that binary. A roadmap checkbox or a class copied into the repository does not establish a working integration.

Distinguish implemented, host tested, emulator tested, device verified, and still unverified behavior in reports. Preserve negative results and test-harness failures accurately. A harness timeout deserves its own diagnosis before it is attributed to the app.

## How to decide whether a feature fits

Begin with the person's capture problem and the observable behavior that would solve it. Write a brief design note before a substantial feature, covering the following questions.

1. What creative task becomes easier or more reliable?
2. Which lenses, modes, routes, and output combinations can support it?
3. What changes in sensor capture, development, monitoring, saved media, or audio?
4. Can it operate during recording, and what state transitions does it require?
5. How will it preserve framing, metering, accessibility, and essential controls?
6. Which layer owns each part, including resources and failure recovery?
7. What happens when support, permission, storage, or an accessory is unavailable?
8. What is the expected latency, memory, throughput, and thermal cost?
9. What evidence would establish that the implementation works?

Use those answers to choose scope and acceptance checks. A small complete feature with a clear contract is a useful milestone. Keep larger experimental work behind a truthful development status until the integrated path has been measured.

For stabilization, account for gyro availability, timing, intrinsics, crop, rolling shutter, OIS interaction, and latency. For temporal processing, account for frame history, motion, scene changes, and memory. For scopes, define which signal is measured and ensure the scope cannot leak into the saved picture. These considerations explain the hardware-gated integrations in the merge notes. They do not establish that those integrations already work.

Reference apps and imported code can suggest interaction patterns or algorithms. Inspect their assumptions and adapt useful ideas to IrisI's contracts, capabilities, and visual system. The presence of an APK or source archive in the workspace grants no conclusion about its behavior, compatibility, or integration status.

When evaluating a change, prioritize capture integrity and recoverability, reliable control and composition, accurate capability and state reporting, responsive operation, and visual refinement. All contribute to production quality. A visual improvement that makes Stop harder to reach needs redesign. A performance improvement that changes the saved format needs an explicit product decision.

## Working memory for future agents

Keep this file focused on durable principles. Put changing implementation status, defects, APK hashes, devices, test counts, and cleanup details in dated checkpoints. Updating this philosophy does not certify the app as production ready or authorize a release.

Use the following reading path.

1. [AGENTS.md](AGENTS.md) establishes architecture and engineering gates.
2. This file explains the intent behind those gates and the product decisions they support.
3. [GOAL.md](GOAL.md) records the master roadmap.
4. [docs/CHECKPOINT.md](docs/CHECKPOINT.md) points to current work and superseding evidence.
5. [docs/FULL_TEST_SUITE.md](docs/FULL_TEST_SUITE.md) defines repeatable qualification cases.
6. [docs/EYECAM_MERGE_NOTES.md](docs/EYECAM_MERGE_NOTES.md) distinguishes salvaged components from integrations awaiting qualification.
7. [SALVAGE_REPORT.md](SALVAGE_REPORT.md) explains inherited algorithms, assumptions, and evidence limits.
8. [UI references](docs/screenshots/README.md) and [settings references](docs/screenshots/settings/README.md) provide historical visual context. Compare them with the active task and current implementation.

At handoff, explain the behavior changed, why it fits this philosophy, the exact checks completed, unresolved risks, and the next useful engineering step. Preserve existing work and current authorization. Make the next agent able to continue from evidence without reconstructing intent from a conversation.
