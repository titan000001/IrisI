> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/physical-7405e0f/TIMING.md.  
> Original SHA-256: `16fb2ac9c8ac7604be93c143bc8ebf628d0839dae6e6a92e175023051fae7e51`

# Video timing and validation

Each row uses the file name, capture process and final inspection. The independent check reads MP4 sample counts and decode intervals directly from stts, with no composition offsets. GPU drops at EOS and cadence drops inferred by the inspection can differ at track boundaries. A06 sample duration sums to 117.17446 s versus the inspected 117.17580 s, a 1.34 ms difference. No full independent video decode or perceptual sync test was performed.

|Case|Pipeline|Sensor fps request|Track frames / seconds|Track fps|GPU drops / inspection drops|Max gap ms|Audio packets / max gap ms|Audio offset + duration − video duration (µs)|Audio tail µs|Peak PCM lag µs / backlog blocks|Evidence|
|---|---|---|---|---|---|---|---|---|---|---|---|
|V08|CLEAN_GPU|30|450 / 15.1720|29.66|5 / 5|66.700|714 / 21.333|395 + 15232400 − 15172200 = 60595|17575|215120 / 2|Log (`physical-7405e0f/evidence/V08-158.log`) · MP4 (`physical-7405e0f/evidence/V08-9f607fb4-metadata.json`)|
|A06|CLEAN_GPU|30|3375 / 117.1745|28.80|139 / 140|100.044|5495 / 21.333|7000 + 117233700 − 117175800 = 64900|15192|228818 / 2|Log (`physical-7405e0f/evidence/A06-recovered.log`) · MP4 (`physical-7405e0f/evidence/A06-3e5810de-metadata.json`)|
|A07|RAW_ISP|30|261 / 12.3044|21.21|108 / 108|100.033|579 / 21.333|2208 + 12354200 − 12304400 = 52008|7050|191601 / 0|Log (`physical-7405e0f/evidence/A07-203.log`) · MP4 (`physical-7405e0f/evidence/A07-96aa58bd-metadata.json`)|
|V03|RAW_ISP|30|212 / 12.3378|17.18|160 / 158|100.044|580 / 21.333|7208 + 12380500 − 12337800 = 49908|28|215105 / 1|Log (`physical-7405e0f/evidence/V03-209.log`) · MP4 (`physical-7405e0f/evidence/V03-58c9254a-metadata.json`)|

## High priority · RAW ISP 4K30 cadence failed twice

Select main rear lens, Video, RAW ISP, Rec.709, 4K 30p, Main10, 50 Mbps with stereo AAC. Record 12 seconds. The sensor logged a 30 fps request and frame duration of 33.34 ms. The first file delivered 21.21 fps at thermal status 1. The second delivered 17.18 fps at status 2. Both had gaps near 100 ms. The first GPU EOS report at 22:56:22.741 logged 108 drops. The second at 22:58:52.095 logged 160. Both saved successfully and returned to preview. The first dropped frame is not individually timestamped. The specific bottleneck remains undetermined. Retest from cold against Clean GPU and lower resolution on this phone. Review the supported format list if sustained 30 fps is unavailable.

Clean GPU was closer to target at 29.66 and 28.80 fps. A06 missed its 90-second stop guard and is excluded as a timed pass. Neither warning presentation above 250 ms nor audible synchronization is established.
