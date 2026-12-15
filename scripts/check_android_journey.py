#!/usr/bin/env python3
# @projectName DuskKMP
# @author Lzq
# @date "Created by Lzq on 2026/12/15 09:06"
# @version 0.1.0-alpha01
# @description 在专用空模拟器上运行依赖 HTTP 夹具的用例，核对检查点和设备报告。
"""在构建机的专用空模拟器上运行一个依赖 HTTP 夹具的设备用例。"""
import argparse
from contextlib import contextmanager, ExitStack
import json
import os
from pathlib import Path
import socket
import subprocess
import sys
import time
import urllib.request
import uuid
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APP = 'io.github.asasa868.dusk.samples.android'
CASES = {
    'journey-final': 'AndroidJourneyTest#realControlsRecoverCancelAndReleaseHost',
    'session-file': 'AndroidSessionTest#contentUriRoundTrip',
    'session-restart': 'AndroidSessionTest#deviceCipherAndRestart',
}
PHASES = ('initial', 'success', 'failure', 'retry', 'cancelled', 'stop-service',
          'disconnected', 'start-service', 'reconnected', 'host-closed')


@contextmanager
def fixture(log):
    with socket.socket() as probe:
        probe.bind(('127.0.0.1', 18891))
    proc = subprocess.Popen([sys.executable, '-u', 'samples/http-fixture/server.py', '--ports', '18891'],
                            cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)
    try:
        for _ in range(40):
            time.sleep(.15)
            if proc.poll() is not None:
                raise RuntimeError('HTTP 夹具启动失败')
            try:
                with urllib.request.urlopen('http://127.0.0.1:18891/metrics', timeout=1) as response:
                    if response.status == 200:
                        break
            except OSError:
                continue
        else:
            raise TimeoutError('HTTP 夹具未就绪')
        yield
    finally:
        if proc.poll() is None:
            proc.terminate()
        proc.wait(10)


def verify_report(raw, case, serial):
    report = ET.fromstring(raw)
    suites = report.findall('testsuite')
    tests = report.findall('.//testcase')
    cls, method = CASES[case].split('#')
    if (report.tag != 'testsuites' or len(suites) != 1 or len(tests) != 1 or list(tests[0]) or
            suites[0].findall('testcase') != tests or
            any(node.get('tests') != '1' or any(node.get(k) != '0' for k in ('failures', 'errors', 'skipped'))
                for node in (report, suites[0])) or
            tests[0].get('classname') != f'{APP}.{cls}' or tests[0].get('name') != method or
            {p.get('value') for p in report.findall(".//property[@name='device']")} != {serial}):
        raise ValueError('设备、用例或执行结果不符合预期')


def run(args):
    def adb(*command, required=True):
        result = subprocess.run(['adb', '-s', args.serial, *command], capture_output=True, timeout=8, check=required)
        return result.stdout.strip() if not result.returncode else b''

    if adb('emu', 'avd', 'name').splitlines()[0].decode() != args.avd:
        raise RuntimeError('模拟器名称不匹配')
    if adb('shell', 'pm', 'list', 'packages', '-u', APP):
        raise RuntimeError('设备已有同包名应用，请选用空模拟器以保留原有数据和签名')
    token = 'journey-' + uuid.uuid4().hex
    folder = 'files/' + token + '/'
    out = ROOT / 'build/reports/alignment/m6' / token
    out.mkdir(parents=True)
    print(out, flush=True)
    flags = {'class': APP + '.' + CASES[args.case], 'checkpointRun': token, 'disconnectCategory': args.disconnect}
    cmd = [str(ROOT / ('gradlew.bat' if os.name == 'nt' else 'gradlew')), '--no-daemon', '--max-workers=2',
           '--console=plain', *[f'-Pandroid.testInstrumentationRunnerArguments.{k}={v}' for k, v in flags.items()],
           ':androidApp:connectedDebugAndroidTest']
    logfile = out / (args.case + '.log')
    with logfile.open('xb', buffering=0) as log, ExitStack() as service:
        service.enter_context(fixture(log))
        started = time.time()
        process = subprocess.Popen(cmd, env=dict(os.environ, ANDROID_SERIAL=args.serial), cwd=ROOT,
                                   stdout=log, stderr=subprocess.STDOUT)
        seen = []
        try:
            deadline = time.monotonic() + 360
            while process.poll() is None:
                if time.monotonic() > deadline:
                    raise TimeoutError('设备用例超时')
                time.sleep(.35)
                if args.case != 'journey-final':
                    continue
                raw = adb('exec-out', 'run-as', APP, 'cat', folder + 'phase.json', required=False)
                if not raw.startswith(b'{') or not raw.endswith(b'}'):
                    continue
                phase = json.loads(raw)
                name = phase['name']
                if name in seen:
                    continue
                if len(seen) >= len(PHASES) or name != PHASES[len(seen)]:
                    raise ValueError(name)
                control = {'stop-service': 'stop', 'start-service': 'start'}.get(name, 'capture')
                if phase['closed'] != (name == 'host-closed') or (phase['control'] or None) != control:
                    raise ValueError(name)
                filename = 'host-release.json' if phase['closed'] else name + '-semantics.txt'
                data = adb('exec-out', 'run-as', APP, 'cat', folder + filename)
                if phase['closed']:
                    if json.loads(data)['after']['active'] != 0:
                        raise ValueError('任务未释放')
                elif phase['expected'].encode() not in data:
                    raise ValueError(name)
                (out / filename).write_bytes(data)
                if phase['control'] == 'stop':
                    service.close()
                if phase['control'] == 'start':
                    service.enter_context(fixture(log))
                log.write(f'CHECKPOINT {name}\n'.encode())
                seen.append(name)
                adb('shell', 'run-as', APP, 'touch', folder + name + '.ack')
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(15)
    if process.returncode or (args.case == 'journey-final' and tuple(seen) != PHASES):
        raise RuntimeError(logfile)
    results = ROOT / 'apps/androidApp/build/outputs/androidTest-results/connected/debug'
    report, = [p for p in results.rglob('TEST-*.xml') if p.stat().st_mtime >= started]
    raw = report.read_bytes()
    verify_report(raw, args.case, args.serial)
    (out / (args.case + '.xml')).write_bytes(raw)


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--avd', required=True)
    parser.add_argument('--case', choices=CASES, required=True)
    parser.add_argument('--disconnect', choices=['TIMEOUT', 'TRANSPORT'], default='TIMEOUT')
    run(parser.parse_args())
