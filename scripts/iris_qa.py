"""Run IrisI host checks and optional disposable-AVD smoke tests. Python 3.10+."""
import argparse
from collections import Counter
from datetime import datetime, timezone
import hashlib
import os
from pathlib import Path
import re
import shutil
import subprocess as sp
import time
import traceback
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
PKG = 'dev.iris.one'
MODULES = ('app', 'camera-core', 'render-core', 'stab-core', 'ui-viewfinder')


def require(condition, message):
    if not condition:
        raise AssertionError(message)


def output(*command, timeout=45):
    return sp.check_output(command, timeout=timeout, cwd=ROOT, stderr=sp.STDOUT).decode('utf-8', 'replace').strip()


def host(run):
    env = os.environ.copy()
    for key, directory in [('ANDROID_USER_HOME', '.android'), ('GRADLE_USER_HOME', '.gradle-home')]:
        if (ROOT / directory).is_dir():
            env.setdefault(key, str(ROOT / directory))
    wrapper = r'.\gradlew.bat' if os.name == 'nt' else './gradlew'
    log = run / 'gradle.log'
    with log.open('wb') as stream:
        result = sp.run([wrapper, 'assembleDebug', 'testDebugUnitTest', 'lintDebug',
                         ':ui-viewfinder:verifyViewfinderBoundary', '--console=plain', '--continue'],
                        cwd=ROOT, env=env, stdout=stream, stderr=sp.STDOUT, timeout=2400)
    summary = ' / '.join(re.findall(r'(?m)^(?:BUILD .*|\d+ actionable tasks.*)$', log.read_text(errors='replace')))
    require(result.returncode == 0, summary + ' See gradle.log')
    tests, lint = Counter(), Counter()
    for module in MODULES:
        build = ROOT / module / 'build'
        suites = list((build / 'test-results/testDebugUnitTest').glob('TEST-*.xml'))
        if (ROOT / module / 'src/test').exists():
            require(suites, f'Missing {module} JUnit XML')
        for suite in suites:
            root = ET.parse(suite).getroot()
            for field in ('tests', 'failures', 'errors', 'skipped'):
                tests[field] += int(root.get(field, '0'))
        report = build / 'reports/lint-results-debug.xml'
        lint.update(issue.get('severity') for issue in ET.parse(report).findall('issue'))
        shutil.copyfile(report, run / f'{module}-lint.xml')
    require(tests['tests'] and not any(tests[k] for k in ('errors', 'failures', 'skipped')),
            f'Incomplete tests {dict(tests)}')
    require(not (lint['Fatal'] or lint['Error']), str(lint))
    return f'{summary}. JUnit {dict(tests)}. Lint {dict(lint)}. [Build](gradle.log)'


class Emulator:
    def __init__(self, args, run):
        sdk = os.getenv('ANDROID_HOME') or os.getenv('ANDROID_SDK_ROOT') or os.path.join(
            os.getenv('LOCALAPPDATA', ''), 'Android', 'Sdk')
        adb = shutil.which('adb') or str(Path(sdk) / 'platform-tools' / ('adb.exe' if os.name == 'nt' else 'adb'))
        self.adb = [adb, '-s', args.serial]
        self.run = run
        self.sequence = 0
        self.log = run / 'camera.log'
        require(re.fullmatch(r'emulator-\d+', args.serial), 'Refusing non-emulator target')
        require(self.shell('getprop', 'ro.kernel.qemu') == '1' and
                self.shell('getprop', 'ro.boot.qemu.avd_name') == args.avd, 'Wrong AVD')
        require(self.shell('getprop', 'sys.boot_completed') == '1', 'AVD still booting')

    def shell(self, *args):
        return output(*self.adb, 'shell', *args)

    def start(self, apk):
        result = output(*self.adb, 'install', '-r', '-g', str(apk), timeout=150)
        require('Success' in result, result)
        self.shell('am', 'force-stop', PKG)
        self.shell('am', 'start', '-W', '-n', PKG + '/.MainActivity')
        self.pid = self.shell('pidof', PKG)
        require(self.pid.isdigit(), 'No app PID')
        self.wait_log('Live TotalCaptureResult', 0)
        self.wait_ui('Photo format')
        version = re.search(r'versionName=(\S+)', self.shell('dumpsys', 'package', PKG))
        return f'Android {self.shell("getprop", "ro.build.version.release")}, {version[0]}, PID {self.pid}, live preview'

    def logs(self, offset):
        with self.log.open('rb') as stream:
            stream.seek(offset)
            return '\n'.join(line for line in stream.read().decode(errors='replace').splitlines()
                             if re.search(rf'\s{self.pid}\s+\d+\s', line))

    def wait_log(self, pattern, offset, timeout=35):
        end = time.monotonic() + timeout
        while time.monotonic() < end:
            lines = self.logs(offset)
            match = re.search(pattern, lines)
            if match:
                return match
            if 'FATAL EXCEPTION' in lines or 'Recording failed' in lines:
                break
            time.sleep(.5)
        raise AssertionError('No fresh match for ' + pattern)

    def nodes(self):
        self.sequence += 1
        path = '/data/local/tmp/iris-beta-qa.xml'
        require('dumped to' in self.shell('uiautomator', 'dump', path), 'UI dump failed')
        xml = self.shell('cat', path)
        (self.run / f'{self.sequence:03d}.xml').write_text(xml, encoding='utf-8')
        labels = {}
        for node in ET.fromstring(xml).iter('node'):
            if node.get('package') != PKG or node.get('enabled') != 'true':
                continue
            left, top, right, bottom = map(int, re.findall(r'-?\d+', node.get('bounds')))
            for name in (node.get('content-desc'), node.get('text')):
                if name:
                    labels[name] = (str((left + right) // 2), str((top + bottom) // 2))
        return labels

    def wait_ui(self, label):
        for _ in range(5):
            nodes = self.nodes()
            if label in nodes:
                return nodes
            time.sleep(.8)
        raise AssertionError(f'Expected enabled control {label}')

    def tap(self, label, nodes=None):
        self.shell('input', 'tap', *(nodes or self.wait_ui(label))[label])
        time.sleep(.45)

    def still(self, label, suffix):
        self.tap('Photo format')
        self.tap(label)
        nodes = self.wait_ui('Capture ' + label)
        offset = self.log.stat().st_size
        self.tap('Capture ' + label, nodes)
        self.wait_log('Still TotalCaptureResult', offset)
        saved = self.wait_log(r'Saved file=(DCIM/Iris1/[\w.-]+\.' + suffix + r') bytes=(\d+).*', offset)
        require(int(saved[2]) > 0 and self.shell('stat', '-c', '%s', '/sdcard/' + saved[1]) == saved[2],
                'Saved file size mismatch')
        if suffix == 'dng':
            require('dngDirect=true' in saved[0], 'DNG metadata missing')
        else:
            self.tap('Quick review')
            self.wait_ui(Path(saved[1]).name)
            self.shell('input', 'keyevent', 'KEYCODE_BACK')
        self.wait_ui('Photo format')
        return saved[0]

    def switches(self, rounds):
        for _ in range(rounds):
            self.tap('VIDEO')
            nodes = self.wait_ui('Start recording')
            self.tap('PHOTO', nodes)
            self.wait_ui('Photo format')
            require(self.shell('pidof', PKG) == self.pid, 'Process restarted')
        return f'{rounds} settled Video to Photo round trips in PID {self.pid}'

    def video(self, pipeline, seconds):
        self.tap('VIDEO')
        try:
            self.tap('Pipeline and audio')
            self.tap('Pipeline')
            self.tap(pipeline.replace('_', ' '))
            nodes = self.wait_ui('Start recording')
            offset = self.log.stat().st_size
            self.tap('Start recording', nodes)
            time.sleep(seconds)
            self.shell('input', 'keyevent', 'KEYCODE_CAMERA')
            name = self.wait_log(r'Saved video file=Movies/Iris1/([\w.-]+\.mp4)', offset, 60)[1]
            row = self.wait_log('Inspection file=' + re.escape(name) + ' .*', offset)[0]
            fields = dict(re.findall(r'(\w+)=(\S+)', row))
            require(fields['pipeline'] == pipeline and fields['nonBlack'] == fields['ptsMonotonic'] == 'true'
                    and int(fields['audioPackets']) > 0 and int(fields['frames']) > 0, row)
            delta = int(fields['audioOffsetUs']) + int(fields['audioDurationUs']) - int(fields['durationUs'])
            require(delta == int(fields['audioEndDeltaUs']) and abs(delta) <= 250000, row)
            require(abs(int(fields['durationUs']) / 1e6 - seconds) <= 3, row)
            require(int(self.shell('stat', '-c', '%s', '/sdcard/Movies/Iris1/' + name)) > 0, name)
            self.wait_log('Inspection passed file=' + re.escape(name), offset)
            self.wait_ui('Start recording')
            return row
        finally:
            self.tap('PHOTO')

    def paint(self):
        self.tap('LIGHT_PAINT')
        nodes = self.wait_ui('Start light painting')
        offset = self.log.stat().st_size
        self.tap('Start light painting', nodes)
        self.wait_log('LightPaint TotalCaptureResult .*aeLocked=true awbLocked=true', offset)
        self.tap('Pause light painting')
        paused = self.wait_ui('Resume light painting')
        count = next(key for key in paused if 'PAUSED' in key)
        time.sleep(2)
        self.wait_ui(count)
        self.tap('Resume light painting')
        self.tap('Save light painting')
        self.wait_log('LightPaint JPEG .*nonBlack=true', offset)
        saved = self.wait_log(r'LightPaint saved .*path=(DCIM/Iris1/[\w.-]+\.jpg).*', offset)
        require(int(self.shell('stat', '-c', '%s', '/sdcard/' + saved[1])) > 0, saved[1])
        self.wait_ui('Start light painting')
        self.tap('PHOTO')
        return saved[0]


def matrix_report(report):
    """Seed an editable checklist from the suite without overwriting an agent's annotations."""
    suite = (ROOT / 'docs/FULL_TEST_SUITE.md').read_text(encoding='utf-8')
    cases = re.findall(r'^\| ([A-Z]\d\d) \| ([^|]+) \| ([^|]+) \|$', suite, re.M)
    require(cases and len({row[0] for row in cases}) == len(cases), 'Missing or duplicate suite IDs')
    raw = report.read_text(encoding='utf-8')
    results = dict(re.findall(r'^\| ([A-Z]\d\d) \| ([A-Z]+) \|', raw, re.M))
    require(results and results.keys() <= {row[0] for row in cases}, 'Unexpected runner IDs')
    totals = Counter(results.get(name, 'UNVERIFIED') for name, _, _ in cases)
    lines = ['# IrisI full QA report', '', raw.split('Runner results')[0].strip(), '',
             '## Decision and scope', '', 'Pending agent review. Physical verification outstanding.',
             f'Initial coverage across {len(cases)} cases {dict(totals)}.', '',
             '| ID | Status | Action | Acceptance | Observation and evidence |', '|---|---|---|---|---|']
    for name, action, expected in cases:
        evidence = f'[Runner {name}](REPORT.md)' if name in results else 'Pending'
        lines.append(f"| {name} | {results.get(name, 'UNVERIFIED')} | {action} | {expected} | {evidence} |")
    lines.extend(['', '## Media measurements', '', '## Findings', '', '## Outstanding checks and cleanup', ''])
    with report.with_name('FULL_REPORT.md').open('x', encoding='utf-8') as stream:
        stream.write('\n'.join(lines))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', help='Disposable emulator serial. Omit for host checks only.')
    parser.add_argument('--avd', help='Exact expected AVD name')
    parser.add_argument('--apk', type=Path, help='Verified APK to install with permissions on the AVD')
    parser.add_argument('--rounds', type=int, default=20)
    parser.add_argument('--seconds', type=int, default=90)
    args = parser.parse_args()
    if any((args.serial, args.avd, args.apk)) and not all((args.serial, args.avd, args.apk)):
        parser.error('Provide --serial, --avd and --apk together')
    if args.rounds < 1 or args.seconds < 10:
        parser.error('Use at least one round and ten seconds')
    run = ROOT / 'build' / 'iris-qa' / datetime.now(timezone.utc).strftime('%Y%m%dT%H%M%S%fZ')
    run.mkdir(parents=True)
    print(run, flush=True)
    revision = output('git', 'rev-parse', 'HEAD')
    if output('git', 'status', '--porcelain'):
        revision += ' + working changes'
    report = run / 'REPORT.md'
    info = [f'# IrisI QA {run.name}', '', f'Checkout {revision}',
            f'Target {args.avd or "host only"}. Physical verification pending.', '']
    results = {}

    def save():
        rows = ['| ID | Result | Observation |', '|---|---|---|']
        for name, (status, detail) in results.items():
            clean = str(detail).replace('|', r'\|').replace('\n', ' ')
            rows.append(f'| {name} | {status} | {clean} |')
        counts = dict(Counter(status for status, _ in results.values()))
        report.write_text('\n'.join(info + [f'Runner results {counts}', ''] + rows + [
            '', 'See camera.log and numbered UI dumps when present. All omitted checks are UNVERIFIED.',
            'Complete the remaining matrix in docs/FULL_TEST_SUITE.md before making a release decision.', '']),
            encoding='utf-8')

    def case(name, action):
        print('Running', name, flush=True)
        try:
            results[name] = 'PASS', action()
        except Exception as exc:
            (run / f'{name}.txt').write_text(traceback.format_exc(), encoding='utf-8')
            results[name] = 'FAIL' if isinstance(exc, AssertionError) else 'BLOCKED', f'{exc} [{name}]({name}.txt)'
        save()
        print(name, *results[name], flush=True)
        return results[name][0] == 'PASS'

    if not case('A01', lambda: host(run)):
        matrix_report(report)
        return 1
    if not args.serial:
        matrix_report(report)
        return 0

    def device():
        apk = args.apk.resolve(strict=True)
        info.append(f'APK {apk.name} SHA-256 {hashlib.sha256(apk.read_bytes()).hexdigest()}')
        emu = Emulator(args, run)
        with emu.log.open('wb') as stream:
            logger = sp.Popen(emu.adb + ['logcat', '-T', '1', '-v', 'threadtime', 'CAM_VERIFY:V',
                                         'AndroidRuntime:E', 'ActivityManager:E', '*:S'], stdout=stream)
            try:
                if not case('A02', lambda: emu.start(apk)):
                    raise RuntimeError('Startup incomplete')
                checks = [('A03', lambda: emu.still('JPEG', 'jpg')),
                          ('A04', lambda: emu.still('DNG', 'dng')),
                          ('A05', lambda: emu.switches(args.rounds)),
                          ('A06', lambda: emu.video('CLEAN_GPU', args.seconds)),
                          ('A07', lambda: emu.video('RAW_ISP', 12)),
                          ('A08', emu.paint)]
                for name, action in checks:
                    case(name, action)
                    require(emu.shell('pidof', PKG) == emu.pid, 'Unexpected process restart')
                    if results[name][0] != 'PASS':
                        emu.shell('am', 'force-stop', PKG)
                        emu.shell('am', 'start', '-W', '-n', PKG + '/.MainActivity')
                        emu.pid = emu.shell('pidof', PKG)
                        emu.wait_ui('Photo format')
                require(logger.poll() is None, 'Log collection interrupted')
                logs = emu.log.read_text(errors='replace')
                require('ANR in ' + PKG not in logs and 'Process: ' + PKG + ',' not in logs,
                        'Possible crash or ANR. Inspect camera.log')
                return 'No unexpected PID change, app crash or ANR detected. [Log](camera.log)'
            finally:
                logger.terminate()
                logger.wait(timeout=10)
                emu.shell('input', 'keyevent', 'KEYCODE_HOME')

    case('A09', device)
    matrix_report(report)
    return int(any(status != 'PASS' for status, _ in results.values()))


if __name__ == '__main__':
    raise SystemExit(main())
