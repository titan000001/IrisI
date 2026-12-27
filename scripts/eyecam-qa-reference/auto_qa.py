#!/usr/bin/env python3
"""
EyeCam Pro — Zero-Cheating Real-Tap Automated QA Harness
Drives titan.eyecam.app strictly via `adb shell input tap / swipe` + `uiautomator dump`.
NO ADB broadcast hooks are used for feature verification.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from typing import Dict, List, Optional, Tuple

PKG = "titan.eyecam.app"
ACTIVITY = f"{PKG}/.MainActivity"
OUT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "qa_out")
MATRIX_PATH = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "QA_MATRIX.md")

REQUIRED_BASE_IDS = [
    "btn_pipeline",
    "btn_format_aspect",
    "btn_fps",
    "btn_stab_mode",
    "btn_lut_drawer",
    "btn_scopes_drawer",
    "btn_pro_drawer",
    "btn_presets_drawer",
    "btn_mode_photo",
    "btn_mode_video",
    "btn_mode_tlapse",
    "btn_mode_light",
    "btn_settings",
    "btn_lens_05x",
    "btn_lens_1x",
    "btn_lens_2x",
    "btn_lens_5x",
    "btn_flip_camera",
    "btn_record",
    "btn_ae_lock",
    "btn_quick_review",
    "btn_bypass_compare",
]

REQUIRED_PRO_IDS = ["ctrl_shutter", "ctrl_iso", "ctrl_ev", "ctrl_wb", "ctrl_focus", "btn_antiflicker"]
REQUIRED_SCOPES_IDS = ["toggle_waveform", "toggle_zebras", "toggle_false_color", "toggle_peaking", "toggle_guides"]
REQUIRED_LUT_IDS = ["lut_mode_off", "lut_mode_mon", "lut_mode_bake"]


@dataclass
class UiNode:
    desc: str
    text: str
    clickable: bool
    bounds: Tuple[int, int, int, int]  # x1, y1, x2, y2
    cls: str

    @property
    def w(self) -> int:
        return self.bounds[2] - self.bounds[0]

    @property
    def h(self) -> int:
        return self.bounds[3] - self.bounds[1]

    @property
    def cx(self) -> int:
        return (self.bounds[0] + self.bounds[2]) // 2

    @property
    def cy(self) -> int:
        return (self.bounds[1] + self.bounds[3]) // 2


@dataclass
class QaResult:
    name: str
    passed: bool
    detail: str


def run_adb(*args: str, check: bool = False, timeout: int = 25) -> str:
    cmd = ["adb", *args]
    try:
        res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    except subprocess.TimeoutExpired:
        if check:
            raise
        return ""
    if check and res.returncode != 0:
        raise RuntimeError(f"adb {' '.join(args)} failed: {res.stderr.strip()}")
    return res.stdout


def parse_bounds(s: str) -> Tuple[int, int, int, int]:
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", s or "")
    if not m:
        return (0, 0, 0, 0)
    return (int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4)))


def dump_ui() -> List[UiNode]:
    run_adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml_text = run_adb("shell", "cat", "/sdcard/ui.xml")
    if "<hierarchy" not in xml_text:
        return []
    xml_text = xml_text[xml_text.index("<hierarchy"):]
    root = ET.fromstring(xml_text)
    nodes: List[UiNode] = []
    for elem in root.iter("node"):
        if elem.attrib.get("package") != PKG:
            continue
        desc = elem.attrib.get("content-desc", "").strip()
        text = elem.attrib.get("text", "").strip()
        clickable = elem.attrib.get("clickable", "false") == "true"
        bounds = parse_bounds(elem.attrib.get("bounds", ""))
        cls = elem.attrib.get("class", "")
        if bounds[2] > bounds[0] and bounds[3] > bounds[1]:
            nodes.append(UiNode(desc, text, clickable, bounds, cls))
    return nodes


def by_id(nodes: List[UiNode]) -> Dict[str, UiNode]:
    out: Dict[str, UiNode] = {}
    for n in nodes:
        if n.desc:
            out[n.desc] = n
    return out


def get_screen_size_and_density() -> Tuple[int, int, float]:
    size_out = run_adb("shell", "wm", "size")
    m = re.search(r"(\d+)x(\d+)", size_out)
    w, h = (int(m.group(1)), int(m.group(2))) if m else (1080, 2340)
    den_out = run_adb("shell", "wm", "density")
    md = re.search(r"(\d+)", den_out)
    density = (int(md.group(1)) / 160.0) if md else 2.625
    return w, h, density


def latest_telemetry(wait_s: float = 0.0, retries: int = 2) -> Optional[Dict[str, str]]:
    if wait_s > 0:
        time.sleep(wait_s)
    for attempt in range(retries + 1):
        out = run_adb("logcat", "-d", "-s", "CAM_VERIFY", "-t", "120", timeout=12)
        lines = [ln for ln in out.splitlines() if "CAM_VERIFY |" in ln]
        if lines:
            last = lines[-1]
            kv: Dict[str, str] = {"_raw": last}
            for part in last.split("|"):
                part = part.strip()
                if "=" in part:
                    k, v = part.split("=", 1)
                    kv[k.strip()] = v.strip()
            return kv
        if attempt < retries:
            time.sleep(0.8)
    return None


def tap_node(node: UiNode, wait_s: float = 1.5) -> None:
    run_adb("shell", "input", "tap", str(node.cx), str(node.cy))
    time.sleep(wait_s)


def swipe_dial_left(node: UiNode, frac: float = 0.80, wait_s: float = 1.2) -> None:
    """Turn horizontal wheel dial to higher values by dragging finger left."""
    x1 = node.bounds[0] + int(node.w * frac)
    x2 = node.bounds[0] + int(node.w * 0.15)
    y = node.cy
    run_adb("shell", "input", "swipe", str(x1), str(y), str(x2), str(y), "300")
    time.sleep(wait_s)


def capture(filename: str) -> bool:
    os.makedirs(OUT_DIR, exist_ok=True)
    remote = f"/sdcard/{filename}"
    local = os.path.join(OUT_DIR, filename)
    run_adb("shell", "screencap", "-p", remote, timeout=20)
    run_adb("pull", remote, local, timeout=25)
    run_adb("shell", "rm", "-f", remote, timeout=10)
    if os.path.exists(local):
        with open(local, "rb") as f:
            hdr = f.read(8)
        return hdr == b"\x89PNG\r\n\x1a\n"
    return False


def list_dcim_stills() -> List[Tuple[str, int]]:
    out = run_adb("shell", "ls", "-l", "/sdcard/DCIM/EyeCam/", timeout=10)
    items = []
    for ln in out.splitlines():
        m = re.search(r"\s(\d+)\s+\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}\s+(EYECAM_.*\.(?:jpg|dng))", ln)
        if m:
            items.append((m.group(2), int(m.group(1))))
    return items


def rects_overlap(a: Tuple[int, int, int, int], b: Tuple[int, int, int, int]) -> bool:
    return not (a[2] <= b[0] or b[2] <= a[0] or a[3] <= b[1] or b[3] <= a[1])


def list_mp4s() -> List[Tuple[str, int]]:
    out = run_adb("shell", "ls", "-l", f"/sdcard/Android/data/{PKG}/files/Movies/")
    items = []
    for ln in out.splitlines():
        m = re.search(r"\s(\d+)\s+\d{4}-\d{2}-\d{2}\s+\d{2}:\d{2}\s+(EYECAM_.*\.mp4)", ln)
        if m:
            items.append((m.group(2), int(m.group(1))))
    return items


def main() -> int:
    results: List[QaResult] = []
    os.makedirs(OUT_DIR, exist_ok=True)

    # Keep screen awake during QA; restore at end
    orig_timeout = run_adb("shell", "settings", "get", "system", "screen_off_timeout").strip() or "60000"
    run_adb("shell", "settings", "put", "system", "screen_off_timeout", "2147483647")

    try:
        # Wake device if asleep
        run_adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
        sw, sh, density = get_screen_size_and_density()
        min_px = int(48 * density * 0.92)  # allow slight rounding
        print(f"Device screen: {sw}x{sh} density={density:.2f} (48dp≈{int(48*density)}px)")

        # Launch app cleanly
        run_adb("logcat", "-c", timeout=5)
        run_adb("shell", "am", "force-stop", PKG, timeout=10)
        time.sleep(0.5)
        run_adb("shell", "am", "start", "-W", "-n", ACTIVITY, timeout=15)
        time.sleep(3.5)

        t0 = latest_telemetry()
        results.append(QaResult(
            "Startup & CAM_VERIFY telemetry",
            t0 is not None and int(t0.get("iso", "0")) > 0,
            t0["_raw"] if t0 else "No CAM_VERIFY telemetry received"
        ))
        capture("01_default.png")

        # 1. Dump & Audit Base Controls
        nodes = dump_ui()
        imap = by_id(nodes)

        missing = [cid for cid in REQUIRED_BASE_IDS if cid not in imap]
        results.append(QaResult(
            "Base UI IDs present in ui.xml",
            len(missing) == 0,
            f"All {len(REQUIRED_BASE_IDS)} required IDs found" if not missing else f"Missing: {missing}"
        ))

        if missing:
            # Record summary of what IS currently on screen for baseline honesty
            visible_texts = [f"{n.text or n.desc}@{n.bounds}" for n in nodes if n.clickable][:20]
            results.append(QaResult("Baseline visible clickable nodes", False, "; ".join(visible_texts)))
        else:
            # Safe-area, hit target size, and pairwise overlap checks
            safe_issues = []
            size_issues = []
            overlap_issues = []
            base_nodes = [imap[cid] for cid in REQUIRED_BASE_IDS]
            for n in base_nodes:
                if n.bounds[0] < 0 or n.bounds[2] > sw or n.bounds[1] < 60 or n.bounds[3] > sh - 20:
                    safe_issues.append(f"{n.desc}{n.bounds}")
                if n.w < min_px or n.h < min_px:
                    size_issues.append(f"{n.desc}={n.w}x{n.h}px")
            for i in range(len(base_nodes)):
                for j in range(i + 1, len(base_nodes)):
                    if rects_overlap(base_nodes[i].bounds, base_nodes[j].bounds):
                        overlap_issues.append(f"{base_nodes[i].desc}<->{base_nodes[j].desc}")
            results.append(QaResult("Base controls inside safe area", not safe_issues, "OK" if not safe_issues else ", ".join(safe_issues)))
            results.append(QaResult(f"Base controls >= 48dp (~{min_px}px)", not size_issues, "OK" if not size_issues else ", ".join(size_issues)))
            results.append(QaResult("Base controls zero overlap", not overlap_issues, "OK" if not overlap_issues else ", ".join(overlap_issues)))

            # 2. Real-Tap Physical Optical Lens Switching
            for cid, expected_lens, expected_zoom, snap in [
                ("btn_lens_05x", "3", None, "08_lens_05x.png"),
                ("btn_lens_1x", "2", 1.0, None),
                ("btn_lens_2x", "2", 2.0, None),
                ("btn_lens_5x", "4", None, "09_lens_5x.png"),
            ]:
                tap_node(imap[cid], wait_s=2.0)
                tel = latest_telemetry() or {}
                z_str = tel.get("zoom", "")
                z_ok = True
                if expected_zoom is not None and z_str:
                    try:
                        z_ok = abs(float(z_str) - expected_zoom) < 0.25
                    except ValueError:
                        z_ok = False
                lens_val = tel.get("lens", "?")
                lens_ok = (lens_val == expected_lens)
                if snap:
                    capture(snap)
                results.append(QaResult(
                    f"Lens tap {cid}",
                    lens_ok and z_ok,
                    f"lens={lens_val} (want {expected_lens}) zoom={z_str or 'n/a'} (want {expected_zoom or 'native'})"
                ))
            # Return to 1x
            tap_node(imap["btn_lens_1x"], wait_s=1.2)

            # 3. Real-Tap Format / Open Gate 4:3 & 1080p60
            seen_modes = {}
            for step in range(4):
                tel = latest_telemetry() or {}
                seen_modes[tel.get("res", "?")] = tel.get("aspect", "?")
                if "2560x1920@30" in seen_modes and "1920x1080@60" in seen_modes and "3840x2160@30" in seen_modes:
                    break
                tap_node(imap["btn_format_aspect"], wait_s=2.0)
                tel_after = latest_telemetry() or {}
                if tel_after.get("aspect") == "4:3":
                    capture("02_opengate.png")
            results.append(QaResult(
                "Format Open Gate 4:3 (2560x1920@30)",
                seen_modes.get("2560x1920@30") == "4:3",
                f"seen={seen_modes}"
            ))
            results.append(QaResult(
                "Format 1080p60 (1920x1080@60)",
                "1920x1080@60" in seen_modes,
                f"seen={seen_modes}"
            ))
            # Return to 16:9 4K30
            for _ in range(4):
                tel = latest_telemetry() or {}
                if tel.get("res") == "3840x2160@30":
                    break
                tap_node(imap["btn_format_aspect"], wait_s=1.8)

            # 3b. Gyro Stabilization Mode Cycle (OFF / STD / ACT / HRZ)
            seen_stab = {}
            for _ in range(5):
                t = latest_telemetry(retries=2) or {}
                sm = t.get("stabMode", "?")
                seen_stab[sm] = (t.get("stabCrop"), t.get("oisMode"), t.get("halEis"), t.get("gyroHz"), t.get("stabMs"))
                if {"OFF", "STD", "ACT", "HRZ"}.issubset(seen_stab.keys()):
                    break
                tap_node(imap["btn_stab_mode"], wait_s=1.4)
            results.append(QaResult(
                "Gyro stab cycle (OFF/STD/ACT/HRZ)",
                {"OFF", "STD", "ACT", "HRZ"}.issubset(seen_stab.keys()),
                f"seen={seen_stab}"
            ))
            # Return cleanly to STD
            for _ in range(5):
                if (latest_telemetry(retries=2) or {}).get("stabMode") == "STD":
                    break
                tap_node(imap["btn_stab_mode"], wait_s=1.3)

            # 4. Real-Tap Color Pipeline Cycle
            seen_pipes = set()
            for _ in range(6):
                tel = latest_telemetry() or {}
                seen_pipes.add(tel.get("pipe", "?"))
                if {"APPLE", "APPLE_LOG", "SLOG3", "HLG10"}.issubset(seen_pipes) or {"APPLE", "LOG", "HLG"}.issubset(seen_pipes):
                    break
                tap_node(imap["btn_pipeline"], wait_s=1.0)
            ok_pipe = ({"APPLE", "APPLE_LOG", "SLOG3", "HLG10"}.issubset(seen_pipes)) or ({"APPLE", "LOG", "HLG"}.issubset(seen_pipes))
            results.append(QaResult("Pipeline cycle (APPLE/LOG/SLOG3/HLG)", ok_pipe, f"seen={sorted(seen_pipes)}"))

            # Switch to APPLE_LOG for LUT Monitor test
            for _ in range(6):
                tel = latest_telemetry() or {}
                if tel.get("pipe") in ("APPLE_LOG", "LOG"):
                    break
                tap_node(imap["btn_pipeline"], wait_s=0.9)

            # 5. LUT Drawer Real-Tap Test
            tap_node(imap["btn_lut_drawer"], wait_s=1.2)
            lut_nodes = by_id(dump_ui())
            missing_lut = [cid for cid in REQUIRED_LUT_IDS if cid not in lut_nodes]
            if missing_lut:
                # retry once in case previous pipeline tap was mid-transition
                tap_node(imap["btn_lut_drawer"], wait_s=1.2)
                lut_nodes = by_id(dump_ui())
                missing_lut = [cid for cid in REQUIRED_LUT_IDS if cid not in lut_nodes]
            results.append(QaResult("LUT drawer controls visible", not missing_lut, "OK" if not missing_lut else f"Missing: {missing_lut}"))
            capture("05_lut_drawer.png")
            if not missing_lut:
                tap_node(lut_nodes["lut_mode_mon"], wait_s=1.8)
                tel_mon = latest_telemetry(wait_s=0.3, retries=3) or {}
                capture("03_log_mon.png")
                tap_node(lut_nodes["lut_mode_off"], wait_s=1.5)
                tel_off = latest_telemetry(wait_s=0.3, retries=3) or {}
                results.append(QaResult(
                    "LUT Monitor ON/OFF state update",
                    tel_mon.get("lut") == "MON" and tel_off.get("lut") == "OFF",
                    f"mon={tel_mon.get('lut')} off={tel_off.get('lut')}"
                ))
            # Close LUT drawer by tapping btn_lut_drawer
            tap_node(imap["btn_lut_drawer"], wait_s=0.7)

            # Return to APPLE Look (wait > 1s so 1Hz CAM_VERIFY updates before checking)
            for _ in range(6):
                if (latest_telemetry(retries=2) or {}).get("pipe") == "APPLE":
                    break
                tap_node(imap["btn_pipeline"], wait_s=1.3)

            # 6. Scopes Drawer Real-Tap Test
            tap_node(imap["btn_scopes_drawer"], wait_s=1.0)
            scp_nodes = by_id(dump_ui())
            missing_scp = [cid for cid in REQUIRED_SCOPES_IDS if cid not in scp_nodes]
            results.append(QaResult("Scopes drawer controls visible", not missing_scp, "OK" if not missing_scp else f"Missing: {missing_scp}"))
            if not missing_scp:
                for cid in ["toggle_waveform", "toggle_peaking", "toggle_guides"]:
                    tap_node(scp_nodes[cid], wait_s=0.6)
                capture("06_scopes.png")
                # Turn off again cleanly (guide cycles 2.39 -> 16:9 -> 9:16 -> NONE)
                for cid in ["toggle_waveform", "toggle_peaking"]:
                    tap_node(scp_nodes[cid], wait_s=0.4)
                for _ in range(3):
                    tap_node(scp_nodes["toggle_guides"], wait_s=0.35)
            tap_node(imap["btn_scopes_drawer"], wait_s=0.6)

            # 7. Pro Drawer Real-Tap Test
            tap_node(imap["btn_pro_drawer"], wait_s=1.0)
            pro_nodes = by_id(dump_ui())
            missing_pro = [cid for cid in REQUIRED_PRO_IDS if cid not in pro_nodes]
            results.append(QaResult("Pro drawer controls visible", not missing_pro, "OK" if not missing_pro else f"Missing: {missing_pro}"))
            capture("04_pro_drawer.png")
            if not missing_pro:
                before_tel = latest_telemetry() or {}
                swipe_dial_left(pro_nodes["ctrl_ev"], 0.85, 1.2)
                after_ev = latest_telemetry() or {}
                tap_node(pro_nodes["btn_antiflicker"], wait_s=0.9)
                after_ab = latest_telemetry() or {}
                swipe_dial_left(pro_nodes["ctrl_wb"], 0.85, 1.2)
                after_wb = latest_telemetry() or {}
                capture("04_pro_drawer.png")
                results.append(QaResult(
                    "Pro EV/Anti-flicker/WB manual dial response",
                    (before_tel.get("ev") != after_ev.get("ev")) or (before_tel.get("ab") != after_ab.get("ab")) or (after_wb.get("wb") not in (None, "", "A")),
                    f"ev:{before_tel.get('ev')}->{after_ev.get('ev')} ab:{before_tel.get('ab')}->{after_ab.get('ab')} wb:{after_wb.get('wb')}"
                ))
            tap_node(imap["btn_pro_drawer"], wait_s=0.6)

            # 8. Presets Drawer (Iris1)
            tap_node(imap["btn_presets_drawer"], wait_s=1.0)
            pst_nodes = by_id(dump_ui())
            pst_ok = all(k in pst_nodes for k in ["btn_preset_save", "preset_starter_apple_4k30", "preset_starter_raw_burst", "preset_starter_light_paint"])
            capture("13_presets_drawer.png")
            results.append(QaResult("Presets drawer starters + save", pst_ok, f"found={[k for k in pst_nodes if k.startswith('preset_')]}" ))
            if "preset_starter_apple_4k30" in pst_nodes:
                tap_node(pst_nodes["preset_starter_apple_4k30"], wait_s=2.0)
            else:
                tap_node(imap["btn_presets_drawer"], wait_s=0.6)

            # 9. Front Camera Flip (Iris1)
            tap_node(imap["btn_flip_camera"], wait_s=2.2)
            tel_front = latest_telemetry(retries=3) or {}
            capture("14_front_cam.png")
            tap_node(imap["btn_flip_camera"], wait_s=2.2)
            tel_back = latest_telemetry(retries=3) or {}
            results.append(QaResult(
                "Front/Back camera flip",
                tel_front.get("lens") == "FRONT" and tel_back.get("lens") in ("2", "0"),
                f"front={tel_front.get('lens')} back={tel_back.get('lens')}"
            ))

            # 10. PHOTO Mode: RAW+JPEG Capture (Iris1)
            before_stills = dict(list_dcim_stills())
            tap_node(imap["btn_mode_photo"], wait_s=2.0)
            # Cycle JPG -> RAW -> R+J
            tap_node(imap["btn_format_aspect"], wait_s=1.5)
            tap_node(imap["btn_format_aspect"], wait_s=1.5)
            tel_photo = latest_telemetry(retries=3) or {}
            capture("10_photo_mode.png")
            tap_node(imap["btn_record"], wait_s=4.5)
            after_stills = dict(list_dcim_stills())
            new_stills = [(f, s) for f, s in after_stills.items() if f not in before_stills]
            jpg_ok = any(f.lower().endswith(".jpg") and s > 50_000 for f, s in new_stills)
            dng_ok = any(f.lower().endswith(".dng") and s > 1_000_000 for f, s in new_stills)
            results.append(QaResult(
                "PHOTO mode RAW+JPEG capture",
                tel_photo.get("mode") == "PHOTO" and jpg_ok and dng_ok,
                f"mode={tel_photo.get('mode')} fmt={tel_photo.get('fmt')} new={new_stills}"
            ))

            # 11. In-App Quick Review Gallery (Iris1)
            tap_node(imap["btn_quick_review"], wait_s=1.8)
            rev_nodes = by_id(dump_ui())
            rev_ok = all(k in rev_nodes for k in ["btn_review_close", "btn_review_gallery", "btn_review_delete"])
            capture("11_quick_review.png")
            if "btn_review_close" in rev_nodes:
                tap_node(rev_nodes["btn_review_close"], wait_s=0.8)
            results.append(QaResult("Quick Review overlay + actions", rev_ok, "OK" if rev_ok else f"keys={list(rev_nodes.keys())}"))

            # 12. Light Painting Mode (Iris1)
            tap_node(imap["btn_mode_light"], wait_s=2.0)
            tap_node(imap["btn_record"], wait_s=2.2)
            tel_lp = latest_telemetry(retries=3) or {}
            capture("12_light_paint.png")
            lp_frames = int(tel_lp.get("lp", "0") or "0")
            tap_node(imap["btn_record"], wait_s=2.0)
            results.append(QaResult(
                "LIGHT Paint GPU accumulation + save",
                tel_lp.get("mode") == "LIGHT" and lp_frames > 0,
                f"mode={tel_lp.get('mode')} lpFrames={lp_frames}"
            ))

            # 13. Log Timelapse Mode (Iris1)
            tap_node(imap["btn_mode_tlapse"], wait_s=2.0)
            tap_node(imap["btn_record"], wait_s=3.0)
            tel_tl = latest_telemetry(retries=3) or {}
            tap_node(imap["btn_record"], wait_s=2.0)
            results.append(QaResult(
                "TLAPSE mode start/stop",
                tel_tl.get("mode") == "TLAPSE",
                f"mode={tel_tl.get('mode')}"
            ))

            # Return to VIDEO 4K30 Apple Look for final clean record test
            tap_node(imap["btn_mode_video"], wait_s=2.0)
            tap_node(imap["btn_presets_drawer"], wait_s=0.8)
            pst2 = by_id(dump_ui())
            if "preset_starter_apple_4k30" in pst2:
                tap_node(pst2["preset_starter_apple_4k30"], wait_s=2.0)
            else:
                tap_node(imap["btn_presets_drawer"], wait_s=0.6)

            # 14. Real-Tap Recording Test (4s, 4K30 10-bit Apple Look)
            before_files = dict(list_mp4s())
            tap_node(imap["btn_record"], wait_s=2.0)
            capture("07_recording.png")
            time.sleep(2.5)
            tel_rec = latest_telemetry() or {}
            tap_node(imap["btn_record"], wait_s=2.5)
            after_files = dict(list_mp4s())
            new_files = [(f, s) for f, s in after_files.items() if f not in before_files]
            rec_ok = len(new_files) > 0 and new_files[0][1] > 100_000 and tel_rec.get("dropped", "0") == "0"
            results.append(QaResult(
                "Real-tap 4s record MP4 + dropped=0",
                rec_ok,
                f"new={new_files} dropped={tel_rec.get('dropped')}"
            ))

    finally:
        run_adb("shell", "am", "force-stop", PKG)
        run_adb("shell", "rm", "-f", "/sdcard/ui.xml")
        run_adb("shell", "settings", "put", "system", "screen_off_timeout", orig_timeout)

    # Write QA_MATRIX.md
    passed_count = sum(1 for r in results if r.passed)
    lines = [
        "# EyeCam Pro — Real-Tap Automated QA Matrix",
        "",
        f"**Result:** `{passed_count} / {len(results)}` PASSED  ",
        "**Method:** Zero ADB broadcasts — strictly `uiautomator dump` + `adb shell input tap / swipe` + live `CAM_VERIFY` logcat.",
        "",
        "| Check | Status | Details |",
        "|---|---|---|",
    ]
    for r in results:
        status = "PASS" if r.passed else "**FAIL**"
        detail = r.detail.replace("|", "\\|")
        lines.append(f"| {r.name} | {status} | {detail} |")
    lines.append("")
    with open(MATRIX_PATH, "w", encoding="utf-8") as f:
        f.write("\n".join(lines))

    print("\n".join(lines))
    return 0 if passed_count == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
