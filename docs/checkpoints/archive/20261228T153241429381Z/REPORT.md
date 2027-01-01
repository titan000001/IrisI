> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/20261228T153241429381Z/REPORT.md.  
> Original SHA-256: `ac7ebca5ec2ab7b88be9aae48379c5d4735d0e9689ff5fcad5b162cb9a4bc1c9`

# IrisI QA 20261228T153241429381Z

Checkout 5641c0e2a3849ad2bf26f7a3eda5fa4aeb39a1e2 + working changes
Target IrisBetaQA. Physical verification pending.

APK app-release.apk SHA-256 502f4efe4bbd2472873e652a0827916ff735eb295fcc7e99f2ea369598b1bddf
Runner results {'PASS': 9}

| ID | Result | Observation |
|---|---|---|
| A01 | PASS | BUILD SUCCESSFUL in 6s / 241 actionable tasks: 6 executed, 235 up-to-date. JUnit {'tests': 202, 'failures': 0, 'errors': 0, 'skipped': 0}. Lint {'Warning': 28}. Build (`20261228T153241429381Z/gradle.log`) |
| A02 | PASS | Android 17, versionName=1.1.1-beta.1, PID 7056, live preview |
| A03 | PASS | Saved file=DCIM/Iris1/IRIS_1798471986699_f3eba826-127c-4bdf-a6e7-f9bc9f2032d4.jpg bytes=61173 dimensions=1856x1392 iso=100 exposureTimeNs=4361629 activePhysicalId=0 dngDirect=false timestampNs=575065994061 frameDurationNs=33331760 rotation=90 |
| A04 | PASS | Saved file=DCIM/Iris1/IRIS_1798472005605_0d3ee1f4-03d9-4cf7-b69b-96af12590e98.dng bytes=5177888 dimensions=1856x1392 iso=100 exposureTimeNs=4230419 activePhysicalId=0 dngDirect=true timestampNs=593929319794 frameDurationNs=33331760 rotation=90 |
| A05 | PASS | 20 settled Video to Photo round trips in PID 7056 |
| A06 | PASS | Inspection file=IRIS_1798472224088_93fd566a-3c40-4110-b62c-adb1ea6de906.mp4 pipeline=CLEAN_GPU requested=REC_709 gate=true requestedBps=10000000 measuredBps=50624 durationUs=91148300 frames=1491 dropped=1243 fps=16.357957306938253 width=320 height=240 codec=video/hevc bits=8 chromaBits=8 colorStandard=1 transfer=3 range=2 frameOffsetUs=45574150 meanLuma=204.926585951973 maxLuma=254.99999999999997 nonBlack=true logAccepted=false audio=audio/mp4a-latm hz=48000 channels=2 audioRequestedBps=192000 audioMeasuredBps=191992 audioTrackBps=192000 videoTrackBps=null ptsMonotonic=true maxVideoDeltaUs=214022 audioPackets=4275 maxAudioDeltaUs=21334 audioDurationUs=91206500 audioOffsetUs=6500 audioEndDeltaUs=64700 |
| A07 | PASS | Inspection file=IRIS_1798472341436_4eafea9f-e100-4ac1-9b07-65f294596a93.mp4 pipeline=RAW_ISP requested=REC_709 gate=true requestedBps=10000000 measuredBps=1570339 durationUs=13016500 frames=110 dropped=280 fps=8.45081243037683 width=320 height=240 codec=video/hevc bits=8 chromaBits=8 colorStandard=1 transfer=3 range=2 frameOffsetUs=6508250 meanLuma=203.96315609808423 maxLuma=254.99999999999997 nonBlack=true logAccepted=false audio=audio/mp4a-latm hz=48000 channels=2 audioRequestedBps=192000 audioMeasuredBps=192054 audioTrackBps=192000 videoTrackBps=null ptsMonotonic=true maxVideoDeltaUs=418567 audioPackets=612 maxAudioDeltaUs=21334 audioDurationUs=13059600 audioOffsetUs=3604 audioEndDeltaUs=46704 |
| A08 | PASS | LightPaint saved blend=LIGHTEN elapsedMs=6113 Output(path=DCIM/Iris1/IRIS_1798472390988_7664d6c7-a08e-476d-b4d3-fd484fb46359.jpg, bytes=50029, dimensions=Dimensions(width=1856, height=1392)) |
| A09 | PASS | No unexpected PID change, app crash or ANR detected. Log (`20261228T153241429381Z/camera.log`) |

See camera.log and numbered UI dumps when present. All omitted checks are UNVERIFIED.
Complete the remaining matrix in docs/FULL_TEST_SUITE.md before making a release decision.
