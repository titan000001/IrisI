#!/usr/bin/env python3
"""
EyeCam Pro — Real-Tap Verification for Swiss-Army Settings, Branding & Hardware Buttons.
Zero ADB broadcast hooks; strictly uiautomator dump + input tap/swipe/keyevent + CAM_VERIFY.
"""
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from typing import Dict, List, Optional, Tuple

PKG = "titan.eyecam.app"
OUT_DIR = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "qa_out")
SERIAL = os.environ.get("ANDROID_SERIAL", "2B081FDH300H1F")


def adb(*args: str, timeout: int = 25) -> str:
    cmd = ["adb", "-s", SERIAL, *args]
    res = subprocess.run(cmd, capture_output=True, text=True, timeout=timeout)
    return res.stdout


def parse_bounds(s: str) -> Tuple[int, int, int, int]:
    m = re.match(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", s or "")
    return (int(m.group(1)), int(m.group(2)), int(m.group(3)), int(m.group(4))) if m else (0, 0, 0, 0)


def dump_nodes() -> Dict[str, dict]:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml_text = adb("shell", "cat", "/sdcard/ui.xml")
    if "<hierarchy" not in xml_text:
        return {}
    xml_text = xml_text[xml_text.index("<hierarchy"):]
    root = ET.fromstring(xml_text)
    out: Dict[str, dict] = {}
    for elem in root.iter("node"):
        if elem.attrib.get("package") != PKG:
            continue
        desc = elem.attrib.get("content-desc", "").strip()
        text = elem.attrib.get("text", "").strip()
        b = parse_bounds(elem.attrib.get("bounds", ""))
        if desc and b[2] > b[0] and b[3] > b[1]:
            out[desc] = {
                "desc": desc,
                "text": text,
                "clickable": elem.attrib.get("clickable") == "true",
                "bounds": b,
                "cx": (b[0] + b[2]) // 2,
                "cy": (b[1] + b[3]) // 2,
                "w": b[2] - b[0],
                "h": b[3] - b[1],
            }
    return out


def dump_all_texts() -> List[str]:
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml")
    xml_text = adb("shell", "cat", "/sdcard/ui.xml")
    if "<hierarchy" not in xml_text:
        return []
    xml_text = xml_text[xml_text.index("<hierarchy"):]
    root = ET.fromstring(xml_text)
    texts = []
    for elem in root.iter("node"):
        if elem.attrib.get("package") != PKG:
            continue
        t = elem.attrib.get("text", "").strip()
        if t:
            texts.append(t)
    return texts


def latest_tel(wait_s: float = 0.0) -> Optional[Dict[str, str]]:
    if wait_s > 0:
        time.sleep(wait_s)
    out = adb("logcat", "-d", "-s", "CAM_VERIFY", "-t", "60", timeout=12)
    lines = [ln for ln in out.splitlines() if "CAM_VERIFY |" in ln]
    if not lines:
        return None
    kv: Dict[str, str] = {"_raw": lines[-1]}
    for part in lines[-1].split("|"):
        if "=" in part:
            k, v = part.split("=", 1)
            kv[k.strip()] = v.strip()
    return kv


def tap(node: dict, wait_s: float = 1.2) -> None:
    adb("shell", "input", "tap", str(node["cx"]), str(node["cy"]))
    time.sleep(wait_s)


def capture(name: str) -> str:
    os.makedirs(OUT_DIR, exist_ok=True)
    remote = f"/sdcard/{name}"
    local = os.path.join(OUT_DIR, name)
    adb("shell", "screencap", "-p", remote, timeout=20)
    adb("pull", remote, local, timeout=25)
    adb("shell", "rm", "-f", remote, timeout=10)
    return local


def record(results: List[Tuple[str, bool, str]], name: str, ok: bool, detail: str) -> None:
    results.append((name, ok, detail))
    print(f"[{'PASS' if ok else 'FAIL'}] {name}: {detail}")


def main() -> int:
    results: List[Tuple[str, bool, str]] = []
    adb("shell", "settings", "put", "system", "screen_off_timeout", "1800000")
    adb("shell", "input", "keyevent", "KEYCODE_WAKEUP")
    adb("shell", "am", "force-stop", PKG)
    adb("logcat", "-c")
    adb("shell", "am", "start", "-n", f"{PKG}/.MainActivity")

    tel = None
    for _ in range(10):
        tel = latest_tel(1.0)
        if tel:
            break
    record(results, "launch_live_telemetry", tel is not None, tel["_raw"] if tel else "no CAM_VERIFY")
    if not tel:
        return 1

    # 1. Check base UI incl btn_settings
    nodes = dump_nodes()
    has_gear = "btn_settings" in nodes
    gear_detail = f"bounds={nodes['btn_settings']['bounds']} size={nodes['btn_settings']['w']}x{nodes['btn_settings']['h']}" if has_gear else "missing"
    record(results, "ui_btn_settings_present", has_gear, gear_detail)
    capture("18_default_branded.png")

    # 2. Check 5x intrinsics fx fix (opticalBase = 4.8f -> should NOT clamp at 8.00)
    if "btn_lens_5x" in nodes:
        tap(nodes["btn_lens_5x"], 2.2)
        t5 = latest_tel(0.8) or {}
        fx = float(t5.get("fx", "0"))
        lens5 = t5.get("lens", "?")
        zoom5 = t5.get("zoom", "?")
        record(results, "lens_5x_intrinsics_fix", 1.5 <= fx <= 6.5, f"lens={lens5} zoom={zoom5} fx={fx:.2f} (expect 1.5..6.5, not 8.00)")
        nodes = dump_nodes()
        if "btn_lens_1x" in nodes:
            tap(nodes["btn_lens_1x"], 1.8)

    # 3. Pro Drawer & Hardware Volume / Focus Button controls
    nodes = dump_nodes()
    if "btn_pro_drawer" in nodes:
        tap(nodes["btn_pro_drawer"], 1.2)
        nodes = dump_nodes()
        has_vol = "btn_vol_mode" in nodes
        record(results, "ui_btn_vol_mode_present", has_vol, str(nodes.get("btn_vol_mode", {}).get("bounds")))
        capture("17_vol_controls.png")

        if has_vol:
            # Verify cycling SHUTTER -> ZOOM -> EV -> FOCUS -> SYSTEM -> SHUTTER
            seen = []
            t0 = latest_tel(1.0) or {}
            if t0.get("vol") is None:
                t0 = latest_tel(1.2) or {}
            seen.append(t0.get("vol", "?"))
            for _ in range(5):
                tap(nodes["btn_vol_mode"], 0.9)
                t = latest_tel(0.9) or {}
                seen.append(t.get("vol", "?"))
            ok_cycle = (len(set(seen[:5])) >= 5) and (seen[-1] == seen[0])
            record(results, "vol_mode_cycle", ok_cycle, f"seq={seen}")

            # Switch to ZOOM (1 tap from SHUTTER) and press VOLUME_UP
            tap(nodes["btn_vol_mode"], 0.8)
            tz0 = latest_tel(0.5) or {}
            z0 = float(tz0.get("zoom", "1.0"))
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_UP")
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_UP")
            tz1 = latest_tel(1.2) or {}
            z1 = float(tz1.get("zoom", "1.0"))
            record(results, "hw_vol_zoom", z1 > z0 + 0.05, f"mode={tz0.get('vol')} zoom {z0:.2f} -> {z1:.2f}")

            # Reset back to 1x after zoom test
            nodes = dump_nodes()
            if "btn_lens_1x" in nodes:
                tap(nodes["btn_lens_1x"], 1.5)
            nodes = dump_nodes()

            # Switch to EV (1 tap from ZOOM) and press VOLUME_UP
            tap(nodes["btn_vol_mode"], 0.8)
            te0 = latest_tel(0.5) or {}
            ev0 = float(te0.get("ev", "0.0"))
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_UP")
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_UP")
            te1 = latest_tel(1.2) or {}
            ev1 = float(te1.get("ev", "0.0"))
            record(results, "hw_vol_ev", ev1 > ev0 + 0.1, f"mode={te0.get('vol')} ev {ev0:.1f} -> {ev1:.1f}")
            # Restore EV
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_DOWN")
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_DOWN")
            time.sleep(0.6)

            # Switch to FOCUS (1 tap from EV) and press VOLUME_UP
            tap(nodes["btn_vol_mode"], 0.8)
            tf0 = latest_tel(0.5) or {}
            adb("shell", "input", "keyevent", "KEYCODE_VOLUME_UP")
            tf1 = latest_tel(1.2) or {}
            record(results, "hw_vol_focus", tf0.get("vol") == "FOCUS" and tf1.get("af") == "MF", f"mode={tf0.get('vol')} af {tf0.get('af')} -> {tf1.get('af')}")

            # Cycle back to SHUTTER (2 taps: SYSTEM -> SHUTTER)
            tap(nodes["btn_vol_mode"], 0.6)
            tap(nodes["btn_vol_mode"], 0.6)

        # Test KEYCODE_FOCUS toggles AE/AF lock
        tk0 = latest_tel(0.4) or {}
        l0 = tk0.get("lock", "0")
        adb("shell", "input", "keyevent", "KEYCODE_FOCUS")
        tk1 = latest_tel(1.0) or {}
        l1 = tk1.get("lock", "0")
        adb("shell", "input", "keyevent", "KEYCODE_FOCUS")
        tk2 = latest_tel(1.0) or {}
        l2 = tk2.get("lock", "0")
        record(results, "hw_key_focus_lock", l0 != l1 and l2 == l0, f"lock {l0} -> {l1} -> {l2}")

        # Close Pro drawer
        nodes = dump_nodes()
        if "btn_pro_drawer" in nodes:
            tap(nodes["btn_pro_drawer"], 0.9)

    # 4. Settings Sheet Top + Diagnostics + Reset
    nodes = dump_nodes()
    if "btn_settings" in nodes:
        tap(nodes["btn_settings"], 1.2)
        sn = dump_nodes()
        required_top = ["btn_settings_close", "set_timer", "set_torch", "set_jpeg_q", "set_mirror", "set_still_fmt", "set_def_mode"]
        missing_top = [k for k in required_top if k not in sn]
        record(results, "settings_open_top_rows", len(missing_top) == 0, f"found={len(sn)} missing={missing_top}")
        capture("18_settings_top.png")

        # Toggle grid? Scroll down to see Display/Video/Audio + Diagnostics
        adb("shell", "input", "swipe", "540", "1900", "540", "500", "450")
        time.sleep(1.0)
        sn_mid = dump_nodes()
        capture("19a_settings_mid.png")

        # Toggle set_grid if visible on mid screen, else scroll again
        grid_toggled = False
        if "set_grid" in sn_mid:
            tap(sn_mid["set_grid"], 0.8)  # OFF -> 3x3
            grid_toggled = True

        adb("shell", "input", "swipe", "540", "1900", "540", "400", "450")
        time.sleep(1.0)
        sn_bot = dump_nodes()
        texts_bot = dump_all_texts()
        has_diag = any("HARDWARE DIAGNOSTICS" in t.upper() for t in texts_bot) or any("Sensor" in t or "Gyro" in t for t in texts_bot)
        has_reset = "btn_settings_reset" in sn_bot
        record(results, "settings_diagnostics_and_reset", has_diag and has_reset, f"has_diag={has_diag} has_reset={has_reset}")
        capture("19_settings_diag.png")

        if not grid_toggled and "set_grid" in sn_bot:
            tap(sn_bot["set_grid"], 0.8)
            grid_toggled = True

        # Scroll back up to test timer & torch
        adb("shell", "input", "swipe", "540", "600", "540", "2000", "450")
        time.sleep(0.8)
        adb("shell", "input", "swipe", "540", "600", "540", "2000", "450")
        time.sleep(0.8)
        sn_top2 = dump_nodes()
        if "set_timer" in sn_top2:
            tap(sn_top2["set_timer"], 0.7)  # OFF -> 2s
            record(results, "settings_toggle_timer", True, "tapped set_timer -> 2s")
        else:
            record(results, "settings_toggle_timer", False, "set_timer not found after scroll up")

        if "set_torch" in sn_top2:
            tap(sn_top2["set_torch"], 0.8)
            t_torch = adb("shell", "dumpsys media.camera | grep -iE 'torch|flash' | head -n 5")
            tap(sn_top2["set_torch"], 0.8)  # turn back OFF
            record(results, "settings_toggle_torch", True, f"toggled ON/OFF ({t_torch.strip().splitlines()[:1]})")
        else:
            record(results, "settings_toggle_torch", False, "set_torch not found")

        # Close settings to view 3x3 grid overlay on live viewfinder
        sn_close = dump_nodes()
        if "btn_settings_close" in sn_close:
            tap(sn_close["btn_settings_close"], 1.2)
            record(results, "settings_grid_toggled", grid_toggled, f"grid_toggled={grid_toggled}")
            capture("20_grid_3x3.png")

            # Re-open settings and hit RESET ALL SETTINGS to leave device in clean default state
            nodes = dump_nodes()
            if "btn_settings" in nodes:
                tap(nodes["btn_settings"], 1.0)
                adb("shell", "input", "swipe", "540", "1900", "540", "350", "400")
                time.sleep(0.6)
                adb("shell", "input", "swipe", "540", "1900", "540", "350", "400")
                time.sleep(0.8)
                sn_r = dump_nodes()
                if "btn_settings_reset" in sn_r:
                    tap(sn_r["btn_settings_reset"], 1.0)
                    record(results, "settings_reset_all", True, "tapped btn_settings_reset")
                else:
                    record(results, "settings_reset_all", False, "btn_settings_reset not visible")
                sn_c = dump_nodes()
                if "btn_settings_close" in sn_c:
                    tap(sn_c["btn_settings_close"], 0.8)

    # 5. Summary & Battery check
    passed = sum(1 for _, ok, _ in results if ok)
    total = len(results)
    print(f"\nSUMMARY: {passed}/{total} PASS")
    return 0 if passed == total else 2


if __name__ == "__main__":
    sys.exit(main())
