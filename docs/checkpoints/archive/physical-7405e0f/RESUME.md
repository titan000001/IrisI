> **Historical evidence only.** Read the [current checkpoint](../../../CHECKPOINT.md) before acting. Older cleanup and resume steps are obsolete.
>
> Source: build/iris-qa/physical-7405e0f/RESUME.md.  
> Original SHA-256: `211eb3d7d8907c4b331d3c7130e09515a302aaa17083a77c36bf173b9c7f0a9c`

# IrisI QA Campaign Complete (HOLD)

All independently executable Pixel 7 Pro (`v1.1.1-beta.1`, commit `7405e0f1339c31dbc11fd8461c67634ed8b1d05e`) cases are complete.

- **Reconciled counts (59 total):** 32 PASS · 2 FAIL (`B06`, `V08`) · 0 BLOCKED · 21 UNVERIFIED · 0 UNSUPPORTED · 4 PENDING (`B03`, `B04`, `B05`, `B08` — AVD-only).
- **Release decision:** **HOLD** (see [FULL_REPORT.md](FULL_REPORT.md)).
- **Cleanup:** 85/85 test fixtures removed (133 pre-existing personal files untouched), QA LUTs and presets removed, original settings restored, camera & mic released (`Active Camera Clients: []`).
- **Next steps (separate session):**
  1. Authorize and run AVD-only cases (`B03`, `B04`, `B05`, `B08`, empty-library `R04`) on `Medium_Phone_API_37.0` (note `installed.apk` is the backed-up `v1.1.0` build for `B03`).
  2. Optionally collect human-assisted checks (`U01` 4-quadrant tilt, `U03` haptics feel, `L02`/`P01` physical landscape, `C02` moving light, `S02` clap sync marker).
  3. Triage P1/P2 engineering fixes in [FULL_REPORT.md](FULL_REPORT.md).
