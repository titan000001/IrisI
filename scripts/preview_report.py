"""Summarize IrisI CAM_VERIFY preview windows. No device access required."""

import argparse
import json
import math
import re
from pathlib import Path


def qa_preview_layer(listing):
    """Resolve one QA SurfaceView; Android 17 wraps layer names in state dumps."""
    layers = []
    for line in listing.splitlines():
        name = line.strip()
        if name.startswith('RequestedLayerState{'):
            match = re.match(r'RequestedLayerState\{(.+?#\d+)(?:\s|\})', name)
            if not match:
                continue
            name = match[1]
        if (re.search(r'SurfaceView\[dev\.iris\.one\.qa(?:/|\])', name) and '(BLAST)' in name
                and 'Background' not in name):
            layers.append(name)
    if len(layers) != 1:
        raise ValueError(f'Expected one QA preview layer, found {len(layers)}')
    return layers[0]


def rows(lines):
    # A lens or mode switch creates another GL thread. Scope metadata to that
    # thread to avoid attributing old frames to a new stream during a switch.
    sessions = {}
    for line in lines:
        match = re.search(r'(\d+)\s+(\d+)\s+I\s+CAM_VERIFY:\s+(.*)', line)
        if not match:
            continue
        pid, tid, event = match.groups()
        key = (pid, tid)
        if event.startswith('GPU first frame '):
            size = re.search(r'output=Dimensions\(width=(\d+), height=(\d+)\)', event)
            sessions[key] = 'x'.join(size.groups()) if size else 'unknown'
        elif event.startswith(('Preview ', 'RecordingPreview ')) and 'swapFps=' in event:
            fields = dict(re.findall(r'(\w+)=(\S+)', event))
            if not {'frames', 'displays', 'meanUploadMs', 'meanDisplayMs', 'swapFps', 'rejected'} <= fields.keys():
                raise ValueError('Incomplete preview window: ' + event)
            kind, pipeline, profile, _ = event.split(maxsplit=3)
            fields['phase'] = 'REC' if kind == 'RecordingPreview' else 'idle'
            yield (pid, tid, pipeline, profile, sessions.get(key, 'unknown'), fields)


def report(lines):
    yield 'Mode PID:TID   Pipeline   Profile    Output      swaps/s  upload_ms  display_ms  rejected  swaps/frames  max gaps ms: source / swap / added   encode_ms'
    for pid, tid, pipeline, profile, output, f in rows(lines):
        display = f['meanDisplayMs']
        display = 'n/a' if display == 'null' else f'{float(display):.2f}'
        gaps = ' / '.join(f'{float(f[k]):.2f}' if k in f else 'n/a'
                          for k in ('maxSourceGapMs', 'maxSwapGapMs', 'maxAddedDelayMs'))
        yield (f'{f["phase"]:4} {pid}:{tid} {pipeline:10} {profile:10} {output:11} {float(f["swapFps"]):7.2f} '
               f'{float(f["meanUploadMs"]):10.2f} {display:>11} {f["rejected"]:>9}  {f["displays"]}/{f["frames"]}  {gaps}  {f.get("meanEncodeMs", "n/a")}')


def presentation_gaps(samples):
    """SurfaceFlinger --latency: desired, actual presentation, frame ready (ns)."""
    previous = None
    for sample in samples:
        times = set()
        for line in sample.splitlines():
            parts = line.split()
            if len(parts) == 3 and parts[1].isdigit():
                actual = int(parts[1])
                if 0 < actual < 2**63 - 1:
                    times.add(actual)
        # Discard the first snapshot (it contains idle frames) and require
        # overlap to avoid counting gaps caused by missing ring buffer data.
        if previous is not None and previous in times:
            for current in sorted(t for t in times if t > previous):
                yield (current - previous) / 1e6
                previous = current
        previous = max(times, default=None)


def presentation_report(samples, fps):
    gaps = sorted(presentation_gaps(samples))
    if not gaps:
        return 'No overlapping presentation samples; panel cadence unverified.'
    limit = 1500 / fps
    late = sum(g >= limit for g in gaps)
    return (f'SurfaceFlinger: {len(gaps)} intervals over {sum(gaps)/1000:.2f}s; '
            f'p95={gaps[math.ceil(.95*len(gaps))-1]:.2f} ms, p99={gaps[math.ceil(.99*len(gaps))-1]:.2f} ms, '
            f'max={gaps[-1]:.2f} ms, >= {limit:.2f} ms: {late} ({100*late/len(gaps):.2f}%)')


def presentation_delay(samples, lines):
    """Match auto-timestamped display buffers only within their EGL swap call."""
    presented = {}
    for sample in samples:
        for line in sample.splitlines():
            if re.fullmatch(r'\d+\s+\d+\s+\d+', line.strip()):
                desired, actual, _ = map(int, line.split())
                if 0 < desired <= actual < 2**63 - 1:
                    presented.setdefault(desired, set()).add(actual)
    for line in lines:
        match = re.search(r'CAM_VERIFY: RecordingSwap sourceNs=(\d+) beforeNs=(\d+) afterNs=(\d+)', line)
        if not match:
            continue
        source, before, after = map(int, match.groups())
        candidates = [t for t in presented if source <= before <= t <= after]
        if len(candidates) == 1:
            actual = presented[candidates[0]]
            if len(actual) == 1:
                yield (next(iter(actual)) - source) / 1e6


def delay_report(samples, lines):
    delays = sorted(presentation_delay(samples, lines))
    if not delays:
        return 'No unique swap matches; source-to-presentation delay unverified.'
    return (f'Source to SurfaceFlinger presentation: {len(delays)} matched samples; '
            f'p50={delays[math.ceil(.5*len(delays))-1]:.2f} ms, '
            f'p95={delays[math.ceil(.95*len(delays))-1]:.2f} ms, max={delays[-1]:.2f} ms')


def recordings(lines):
    """Pair the live display with the inspected take, including repeated takes in one PID."""
    active = {}
    for line in lines:
        match = re.search(r'(\d+)\s+\d+\s+I\s+CAM_VERIFY:\s+(.*)', line)
        if not match:
            continue
        pid, event = match.groups()
        values = dict(re.findall(r'(\w+)=(\S+)', event))
        if event.startswith('Recording file='):
            active[pid] = (values['file'], None)
        elif pid in active and event.startswith('RecordingPreview '):
            active[pid] = (active[pid][0], next(rows([line])))
        elif pid in active and event.startswith('Inspection file='):
            name, sample = active[pid]
            if name != values['file']:
                continue
            del active[pid]
            if sample is None or (sample[2], sample[3]) != (values['pipeline'], values['requested']):
                continue
            f = sample[-1]
            pacing = ''
            if 'intervals' in f:
                startup = float(f['startGapMs'])
                start_label = f'{startup:.2f} ms' if startup > 0 else 'unavailable'
                pacing = (f'; startup gap {start_label}; steady p95/p99 {f["p95Ms"]}/{f["p99Ms"]} ms, '
                          f'late swaps/sources {f["lateSwaps"]}/{f["lateSources"]} over {f["intervals"]} intervals')
            yield (f'{name} {sample[2]} {sample[3]} {values["width"]}x{values["height"]}: '
                   f'viewfinder {float(f["swapFps"]):.2f} swaps/s, max gap {float(f["maxSwapGapMs"]):.2f} ms; '
                   f'file {float(values["fps"]):.2f} fps, max gap {int(values["maxVideoDeltaUs"]) / 1000:.2f} ms, '
                   f'dropped={values["dropped"]}, monotonic={values["ptsMonotonic"]}{pacing}')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('log', type=Path, help='threadtime Logcat file')
    parser.add_argument('--presentation', type=Path, help='JSON array of recording-only SurfaceFlinger snapshots')
    parser.add_argument('--fps', type=int, help='Selected recording frame rate')
    args = parser.parse_args()
    if args.presentation:
        if not args.fps or args.fps < 1:
            parser.error('Provide --fps for the selected recording mode')
        samples = json.loads(args.presentation.read_text())
        print(presentation_report(samples, args.fps))
        with args.log.open(encoding='utf-8-sig', errors='replace') as log:
            print(delay_report(samples, log))
    with args.log.open(encoding='utf-8-sig', errors='replace') as log:
        table = list(report(log))
        log.seek(0)
        clips = list(recordings(log))
    if len(table) == 1:
        parser.error('No complete preview windows. Capture at least three seconds of stable preview.')
    print('\n'.join(table))
    print('GL swaps and thread wall times only. Output is the render plan size, not encoded file metadata.')
    if clips:
        print('Matched recording inspections:')
        print('\n'.join(clips))
