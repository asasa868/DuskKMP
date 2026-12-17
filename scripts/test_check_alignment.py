"""验证逐期证据门禁与全量对齐清单的成功、待验和拒绝边界。"""
import copy
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
import zipfile

import check_alignment as gate


class AlignmentTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.report = Path(directory.name) / "TEST-example.xml"

    def test_matrix_reports_match_project_directories(self):
        self.assertEqual(gate.test_results("composeApp"), gate.ROOT / "apps/composeApp/build/test-results")
        self.assertEqual(gate.test_results("dusk-core"), gate.ROOT / "modules/dusk-core/build/test-results")
        matrix = (gate.ROOT / "gradle/alignment.json").read_text(encoding="utf-8")
        reports = [value for value in matrix.split('"') if "/build/test-results/" in value]
        self.assertTrue(reports)
        for report in reports:
            with self.subTest(report=report):
                folder, module, _ = report.split("/", 2)
                self.assertEqual((gate.ROOT / report).parents[1], gate.test_results(module))
                self.assertTrue((gate.ROOT / folder / module / "build.gradle.kts").is_file())

    def test_missing_or_empty_report_fails(self):
        with self.assertRaises(FileNotFoundError):
            gate.junit(self.report)
        self.report.touch()
        with self.assertRaises(ValueError):
            gate.junit(self.report)

    def test_success_counters_cannot_hide_failure_skip_or_missing_case(self):
        for body in ("<failure/>", "<error/>", "<skipped/>", None, ""):
            with self.subTest(body=body):
                case = '' if body is None else f'<testcase classname="Test" name="check">{body}</testcase>'
                self.report.write_text('<testsuite tests="1" failures="0" errors="0" skipped="0">'
                                       + case + '</testsuite>', encoding="utf-8")
                if body == "":
                    self.assertEqual(len(gate.junit(self.report)), 1)
                else:
                    with self.assertRaises(ValueError):
                        gate.junit(self.report)

    def test_repeat_listener_or_fake_browser_fails(self):
        for device, count in [("Chrome/159", 2), ("mock", 1)]:
            path = self.report.parent / "reload.json"
            path.write_text(json.dumps(dict(device=device, initial=dict(visibilitychange=1, pagehide=1),
                                            reloaded=dict(visibilitychange=count, pagehide=1))), encoding="utf-8")
            with self.assertRaises(ValueError):
                gate.browser(path.parent)

    def test_tampered_evidence_or_revision_fails(self):
        record = dict(commit="a", sources="b", files={"xml": "c"}, rows=[{"id": "C01"}])
        gate.verify(record, record)
        for key in record:
            with self.subTest(key=key), self.assertRaises(ValueError):
                gate.verify(record, {**record, key: "changed"})

    def test_quota_requires_real_restriction_and_preserved_value(self):
        sample = dict(browser="Chrome/158", host=dict(secure=True, canvas=1),
                      origin="http://127.0.0.1:8080", network=[["http://127.0.0.1:8080/app.wasm", 200]],
                      before=dict(quota=100), restricted=dict(quota=30, overrideActive=True),
                      probe=dict(error="QuotaExceededError", retained=True))
        gate.check_quota(sample)
        for field, fake in [("browser", "mock"), ("restricted", dict(quota=100, overrideActive=True)),
                            ("probe", dict(error="QuotaExceededError", retained=False)), ("network", [])]:
            with self.subTest(field=field), self.assertRaises(ValueError):
                gate.check_quota({**sample, field: fake})

    def test_host_cannot_replace_device_and_web_cannot_claim_cookie_access(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        for key, platform, field, fake in [
            ("N05", "Android", "devices", ["androidHost"]),
            ("S03", "Android", "tests", {"AndroidSessionTest.deviceCipherAndRestart": "host.xml"}),
            ("S02", "Wasm", "devices", ["browser"]),
            ("X02", "Wasm", "status", "通"),
            ("X02", "Wasm", "tests", {}),
        ]:
            record = next(row for row in matrix["items"] if row["id"] == key)["platforms"][platform]
            with self.subTest(key=key, field=field), self.assertRaises(ValueError):
                gate.check_platform(key, platform, {**record, field: fake})

    def test_cache_report_must_match_tasks_and_have_zero_problems(self):
        command = './gradlew -Pdir="$candidate" :a:test :b:test 2>&1 | tee tests.log'
        report = dict(requestedTasks=":a:test :b:test", totalProblemCount=0, cacheAction="storing")
        gate.check_cache_report(json.dumps(report).encode(), command)
        for field, fake in [("totalProblemCount", 1), ("requestedTasks", ":a:test"), ("cacheAction", "loading")]:
            with self.subTest(field=field), self.assertRaises(ValueError):
                gate.check_cache_report(json.dumps({**report, field: fake}).encode(), command)

    def test_m3_requires_platform_cases_and_all_emulators(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        for key, platform, field, fake in [
            ("A01", "Android", "devices", ["androidHost"]),
            ("A02", "Wasm", "status", "通"),
            ("A02", "Desktop", "tests", {}),
            ("R02", "Android", "deviceTest", "GuardTest.onceAfterRestore"),
            ("R03", "Wasm", "tests", {"DispatchTest.detachedAndUnsafe": "fake.xml"}),
        ]:
            record = next(row for row in matrix["items"] if row["id"] == key)["platforms"][platform]
            with self.subTest(key=key, field=field), self.assertRaises(ValueError):
                gate.check_m3_platform(key, platform, {**record, field: fake})


    def test_m4_rejects_missing_devices_and_wrong_cases(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        rows = {item["id"]: item["platforms"] for item in matrix["items"] if item["id"] in gate.M4_TESTS}
        for key, platform, field, fake in [
            ("F04", "Android", "devices", ["androidHost", "api34"]),
            ("R06", "Desktop", "status", "通"),
            ("U01", "Desktop", "cancel", "原生选择器已实测"),
            ("U01", "Wasm", "cancel", "系统选择器返回"),
            ("U02", "Android", "deviceTest", "ThemeTest.localeAndRestart"),
            ("U05", "Wasm", "tests", {"ExposureTest.continuousOnly": "fake.xml"}),
            ("X08", "Desktop", "tests", {}),
            ("X09", "Wasm", "status", "通"),
        ]:
            record = rows[key][platform]
            with self.subTest(key=key, platform=platform, field=field):
                gate.check_m4_platform(key, platform, record)
                with self.assertRaises(ValueError):
                    gate.check_m4_platform(key, platform, {**record, field: fake})

    def test_m4_rejects_gradle_success_without_device_evidence(self):
        devices = json.loads((gate.ROOT / "gradle/alignment.json").read_text())["m4Devices"]
        with self.assertRaises(FileNotFoundError):
            gate.check_m4_hosts(lambda name: (self.report.parent / name).read_bytes(), devices, self.report.parent)
        with self.assertRaisesRegex(ValueError, "设备不符"):
            gate.check_m4_hosts(lambda name: b"INSTALL_FAILED_UPDATE_INCOMPATIBLE\nBUILD SUCCESSFUL",
                                devices, self.report.parent)

    def test_m5_requires_three_devices_and_honest_hardware_limits(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        rows = {row["id"]: row["platforms"] for row in matrix["items"] if row["id"] in gate.M5_TESTS}
        for key, platform, field, fake in [
            ("P01", "Android", "devices", ["androidHost"]),
            ("P02", "Android", "deviceTest", "MediaDeviceTest.captureFramesAndCopies"),
            ("P03", "Wasm", "status", "通"),
            ("K02", "Desktop", "limits", "实摄通过"),
            ("K03", "Wasm", "limits", "实摄通过"),
            ("X06", "Desktop", "tests", {}),
        ]:
            record = rows[key][platform]
            with self.subTest(key=key, platform=platform):
                gate.check_m5_platform(key, platform, record)
                with self.assertRaises(ValueError):
                    gate.check_m5_platform(key, platform, {**record, field: fake})
        with self.assertRaisesRegex(ValueError, "设备不符"):
            gate.check_m5_hosts(lambda name: b"INSTALL_FAILED_UPDATE_INCOMPATIBLE\nBUILD SUCCESSFUL",
                                matrix["m5Devices"], self.report.parent)

    def test_m5_rejects_stale_counts_changed_original_and_missing_frames(self):
        events = ["front=Unsupported frames=3", f"photo={'a'*64} after={'a'*64} orientation=6"]
        events.extend(ext + " first=1 replay=0" for ext in ("mp4", "m3u8", "mpd"))
        lines = [" I DuskM5 : " + value for value in events]
        gate.check_m5_capture(lines)
        for old, new in [("frames=3", "frames=1"), ("after=a", "after=b"), ("first=1", "first=0"),
                         ("replay=0", "replay=1"), ("m3u8", "mp4")]:
            with self.subTest(old=old), self.assertRaises(ValueError):
                gate.check_m5_capture(lines + [line.replace(old, new) for line in lines])

    def test_m5_requires_two_playbacks_per_format_and_one_download_per_segment(self):
        events = ["DuskM5 session=Value(value=kotlin.Unit)", "DuskM5 camera=READY",
                  "DuskM5 image=true type=image/jpeg", "DuskM5 frame=RGBA bytes=307200",
                  "DuskM5 video=video/webm;codecs=vp8 duration=1800", "DuskM5 playback=ENDED error=null position=1750"]
        for ext in ("mp4", "m3u8", "mpd"):
            for i in range(2):
                events.extend([f"DuskM5 format={ext} round={i}", "DuskM5 playback=ENDED error=null position=3000"])
        events.append("DuskM5 complete")
        names = ["clip.mp4", "clip.m3u8", "clip0.ts", "clip1.ts", "clip2.ts", "clip.mpd", "init-stream0.m4s",
                 "chunk-stream0-00001.m4s", "chunk-stream0-00002.m4s", "chunk-stream0-00003.m4s"]
        server = "\n".join(f'"GET /{name} HTTP/1.1" 200' for name in names)
        data = dict(browser="Chrome/158", device="Chrome simulated camera", secure=True, events=events,
                    network=[("http://127.0.0.1:18953/" + name, 200) for name in names])
        gate.check_m5_browser(data, server)
        for change, trace in [({"secure": False}, server), ({"events": events[:9] + events[11:]}, server),
                              ({"events": events[:-2] + ["DuskM5 playback=ERROR", events[-1]]}, server),
                              ({"network": []}, server), ({}, server + server), ({}, "")]:
            with self.assertRaises(ValueError):
                gate.check_m5_browser({**data, **change}, trace)

    def test_m6_rejects_duplicate_execution_and_online_reopen(self):
        events = ["DuskM6 saved=abc", "DuskM6 complete", "DuskM6 reopened=abc online=false",
                  "DuskM6 restored=abc calls=1", "DuskM6 complete"]
        gate.check_m6_journey(events)
        for index, value in [(2, "DuskM6 reopened=abc online=true"), (3, "DuskM6 restored=abc calls=2"),
                             (3, "DuskM6 restored=other calls=1")]:
            with self.assertRaises(ValueError):
                gate.check_m6_journey(events[:index] + [value] + events[index + 1:])

    def test_m6_requires_two_distinct_processes_in_order(self):
        events = ["DuskM6 pid=17", "DuskM6 saved=abc", "DuskM6 complete", "DuskM6 pid=24",
                  "DuskM6 reopened=abc online=true", "DuskM6 restored=abc calls=1", "DuskM6 complete"]
        gate.check_m6_journey(events, desktop=True)
        for invalid in (events[:3] + events[:1] + events[4:], [events[0], events[3]] + events[1:3] + events[4:]):
            with self.assertRaises(ValueError):
                gate.check_m6_journey(invalid, desktop=True)

    def test_m6_rejects_missing_cases_and_installation_failure(self):
        with self.assertRaises(ValueError):
            gate.check_connected(lambda _: b'<testsuites tests="0"/>')
        names = [*gate.M6_CASES, "contentUriRoundTrip", *[f"other{i}" for i in range(11)]]

        def report(names, failures, timestamp):
            cases = []
            for name in names:
                cls = "M6DeviceTest" if name in gate.M6_CASES else "AndroidSessionTest"
                failure = '<failure/>' if name == 'contentUriRoundTrip' and failures else ''
                cases.append(f'<testcase classname="{gate.journey.APP}.{cls}" name="{name}">{failure}</testcase>')
            return (f'<testsuites tests="{len(names)}" failures="{failures}" errors="0" skipped="0" '
                    f'timestamp="{timestamp}"><testsuite tests="{len(names)}" failures="{failures}" errors="0" skipped="0">'
                    f'<properties><property name="device" value="emulator-5558"/>'
                    f'</properties>{"".join(cases)}</testsuite></testsuites>').encode()

        data = {"connected-first.xml": report(names, 1, "2026-12-15T00:00:00"),
                "session-file.xml": report(["contentUriRoundTrip"], 0, "2026-12-15T00:01:00"),
                "session-file.log": b"INSTALL_FAILED_UPDATE_INCOMPATIBLE, BUILD SUCCESSFUL"}
        with self.assertRaises(ValueError):
            gate.check_connected(data.__getitem__)
        data["session-file.log"] = b"BUILD SUCCESSFUL"
        gate.check_connected(data.__getitem__)
        for before, after in [(b"5558", b"5560"), (b"00:01:00", b"00:00:00"), (b"RoundTrip", b"Other"),
                              (b'<testsuite tests="1"', b'<testsuite tests="0"'),
                              (b"</testcase>", b"<skipped/></testcase>")]:
            with self.subTest(after=after), self.assertRaises(ValueError):
                changed = data["session-file.xml"].replace(before, after)
                gate.check_connected({**data, "session-file.xml": changed}.__getitem__)


    def test_m7_rejects_wrong_status_devices_limits_and_cases(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        rows = {row["id"]: row["platforms"] for row in matrix["items"] if row["id"] in gate.M7_TESTS}
        for key, platform, field, fake in [
            ("V01", "Android", "devices", ["androidHost"]),
            ("V02", "Desktop", "status", "通"),
            ("V03", "Wasm", "limits", "无限制"),
            ("V04", "Desktop", "tests", {"DuskWebViewContractTest.hooksAndOpenerErrors": "fake.xml"}),
            ("R07", "Android", "deviceTest", "M7DeviceTest.webViewSecurityAndCrash"),
            ("X10", "Wasm", "tests", {}),
            ("X11", "Android", "deviceTest", "M7DeviceTest.pushDeferredClickAndH5"),
        ]:
            record = rows[key][platform]
            with self.subTest(key=key, platform=platform, field=field):
                gate.check_m7_platform(key, platform, record)
                with self.assertRaises(ValueError):
                    gate.check_m7_platform(key, platform, {**record, field: fake})

    def test_m7_browser_requires_real_sw_duplicate_clicks_and_explicit_failure(self):
        events = [*sorted(gate.M7_BROWSER_EVENTS - {"DuskM7 complete"}),
                  "DuskM7 real web sw=Value(value=http://127.0.0.1:8080/) describe=sw=true secure=true "
                  "notification=granted push=failed:网页推送订阅失败 outcome=Failure(failure=DuskFailure("
                  "message=网页推送订阅失败, code=push_subscribe_failed, category=UNKNOWN, correlationId=null))",
                  "DuskM7 complete"]
        data = dict(browser="159.0.8154.59", secureContext=True, notificationPermission="granted",
                    serviceWorker=dict(active=True, scriptURL="http://127.0.0.1:8080/service-worker.js",
                                       scope="http://127.0.0.1:8080/"),
                    serviceWorkerClicks=["dusk://push/web", "dusk://push/web"],
                    subscriptions={"subscriptions": []}, events=events)
        gate.check_m7_browser(data)
        for change in [
            {"secureContext": False}, {"notificationPermission": "default"}, {"browser": "Chrome/159"},
            {"serviceWorkerClicks": ["dusk://push/web"]},
            {"serviceWorker": dict(active=True, scriptURL="http://evil/service-worker.js",
                                   scope="http://127.0.0.1:8080/")},
            {"events": events[:-2] + [events[-1]]},
            {"events": events[:-3] + ["DuskM7 real web sw=Value(value=http://127.0.0.1:8080/)"
                                      " describe=sw=true secure=true notification=granted push=ok", events[-1]]},
            {"subscriptions": {"subscriptions": ["fake"]}},
        ]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.check_m7_browser({**data, **change})

    def _m7_evidence(self, devices):
        files = {}
        package = "io.github.asasa868.dusk.samples.android"
        for name in ("api26", "api33", "api37"):
            serial, avd, fingerprint = devices[name]["name"].split(" / ")
            files[name + "-device.txt"] = f"{fingerprint}\nsdk_gphone_x86_64\n".encode()
            files[name + "-connected.log"] = (
                f"> Task :androidApp:connectedDebugAndroidTest\nRunning tests on devices: {avd}(AVD) - 8.0.0\n"
                "BUILD SUCCESSFUL in 1s\n").encode()
            cases = "".join(f'<testcase name="{case}" classname="{package}.M7DeviceTest" />'
                            for case in sorted(gate.M7_CASES))
            files[name + ".xml"] = (
                f'<testsuites tests="3" failures="0" errors="0" skipped="0"><testsuite '
                f'name="{package}.M7DeviceTest" tests="3" failures="0" errors="0" skipped="0">'
                f'<properties><property name="device" value="{serial}" /></properties>{cases}'
                '</testsuite></testsuites>').encode()
            files[name + ".png"] = b"\x89PNG\r\n\x1a\n"
            events = sorted(gate.M7_DEVICE_EVENTS - {
                "device real android token=android-local-vendor-real deliver=Value(value=kotlin.Unit)"})
            if name == "api26":
                events.append("device permission api=26 mode=NOT_REQUIRED calls=0 outcome=Value(value=GRANTED)")
            else:
                api = 33 if name == "api33" else 37
                events.append(f"device permission api={api} mode=REQUIRED calls=1 outcome=Value(value=GRANTED)")
                events.append("device notification denied=Failure(failure=DuskFailure(message=通知不可用, "
                              "code=notification_unavailable, category=UNKNOWN, correlationId=null))")
            events.append("device real android token=android-local-vendor-real deliver=Value(value=kotlin.Unit)")
            files[name + "-logcat.log"] = "".join(
                f"12-15 04:00:00.000 1 1 I DuskM7  : {event}\n" for event in events).encode()
        desktop = [*sorted(gate.M7_DESKTOP_EVENTS), "DuskM7 window visible=true pid=10",
                   "DuskKMP 窗口关闭 CLOSED", "[SKIKO] error: Render exception", "org.jetbrains.skiko.RenderException"]
        files["desktop.log"] = ("\n".join(desktop) + "\n").encode("utf-8")
        real = ("DuskM7 real web sw=Value(value=http://127.0.0.1:8080/) describe=sw=true secure=true "
                "notification=granted push=failed:网页推送订阅失败 outcome=Failure(failure=DuskFailure("
                "message=网页推送订阅失败, code=push_subscribe_failed, category=UNKNOWN, correlationId=null))")
        events = [*sorted(gate.M7_BROWSER_EVENTS - {"DuskM7 real web externalNoGesture=external_requires_gesture",
                                                    "DuskM7 complete"}),
                  "DuskM7 real web externalNoGesture=external_requires_gesture", real, "DuskM7 complete"]
        files["browser.json"] = json.dumps(dict(
            browser="159.0.8154.59", secureContext=True, notificationPermission="granted",
            serviceWorker=dict(active=True, scriptURL="http://127.0.0.1:8080/service-worker.js",
                               scope="http://127.0.0.1:8080/"),
            serviceWorkerClicks=["dusk://push/web", "dusk://push/web"],
            subscriptions={"subscriptions": []}, events=events), ensure_ascii=False).encode()
        files["browser.png"] = b"\x89PNG\r\n\x1a\n"
        files["fixture-browser.log"] = b"HTTP-01_READY 18891,18892\n"
        return files

    def test_m7_devices_reject_missing_or_forged_runtime_evidence(self):
        devices = json.loads((gate.ROOT / "gradle/alignment.json").read_text())["m7Devices"]
        files = self._m7_evidence(devices)
        gate.check_m7_devices(files.__getitem__, devices, self.report.parent)
        mutations = {
            "api26.png": files["api26.png"][:-1],
            "api26-device.txt": b"other/fingerprint\nsdk_gphone\n",
            "api26-connected.log": files["api26-connected.log"].replace(b"BUILD SUCCESSFUL", b"BUILD FAILED"),
            "api26.xml": files["api26.xml"].replace(b'value="emulator-5558"', b'value="emulator-9999"'),
            "api33.xml": files["api33.xml"].replace(b'name="pushDeferredClickAndH5"', b'name="other"'),
            "api33-logcat.log": files["api33-logcat.log"].replace(b"device notification denied=", b"device denied="),
            "api37-logcat.log": files["api37-logcat.log"] + b"12-15 04:00:00.000 1 1 I DuskM7  : web crash\n",
            "desktop.log": b"\n".join(line for line in files["desktop.log"].splitlines()
                                      if b"SKIKO" not in line and b"RenderException" not in line),
            "browser.json": files["browser.json"].replace(b'"granted"', b'"denied"'),
        }
        for name, content in mutations.items():
            with self.subTest(name=name):
                changed = {**files, name: content}
                with self.assertRaises(ValueError):
                    gate.check_m7_devices(changed.__getitem__, devices, self.report.parent)


    def test_m8_rejects_missing_panel_or_fake_browser(self):
        web = dict(secure=True, browser="HeadlessChrome/159", url="http://localhost/?m8",
                   events=["DuskM8 cors=blocked", gate.M8_PANEL], requests=[
                       f"http://127.0.0.1:{port}/fixture/debug/{route}" for port, route in
                       [(18891, "host"), (18892, "host"), (18891, "host"), (18891, "no-cors"), (18891, "text")]])
        gate.check_m8_browser(web)
        for change in (dict(secure=False), dict(browser="mock"), dict(events=[gate.M8_PANEL]),
                       dict(events=[]), dict(requests=web["requests"][1:])):
            with self.subTest(change=change), self.assertRaises(ValueError):
                gate.check_m8_browser({**web, **change})

    def test_m8_device_counters_cannot_hide_skips(self):
        cls = "io.github.asasa868.dusk.samples.android.M8DeviceTest"
        totals = 'tests="3" failures="0" errors="0" skipped="0"'
        cases = ''.join(f'<testcase classname="{cls}" name="{name}"><skipped/></testcase>' for name in
                        ("harnessAndFakes", "debugNetworkControlPanel", "localDataAndReleaseDisabled"))
        report = (f'<testsuites {totals}><testsuite name="{cls}" {totals}>'
                  f'<properties><property name="device" value="emulator-5560"/></properties>'
                  f'{cases}</testsuite></testsuites>')
        with self.assertRaisesRegex(ValueError, "M8DeviceTest"):
            gate.check_m8_device(report, "emulator-5560", "")


class M9AlignmentTest(unittest.TestCase):
    """使用隔离证据检查拒绝路径，不运行构建或设备。"""

    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name).resolve()
        self.folder = self.root / "build/reports/alignment"
        (self.folder / "m9").mkdir(parents=True)
        self.matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        self.manifest = dict(schemaVersion=1, files={}, builds={}, rows=[])
        self.environment = dict(schemaVersion=2, capturedAtEpochMs=1, packageBytes=100,
            benchmarkPackageBytes=50, fingerprint="google/emulator/device:17/test", model="sdk_gphone",
            sdk=37, abi="x86_64", supportedAbis=["x86_64"], pageBytes=4096, page16k="pending",
            page16kScope="runtime-page-size-only", native16kCompatibility="not-measured",
            packageSizeComparison="not-measured", packageSizeScope="installed-base-and-split-apks")

    def add(self, name, content, kind, **extra):
        raw = content if isinstance(content, bytes) else content.encode()
        path = self.folder / "m9" / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(raw)
        self.manifest["files"][name] = dict(kind=kind, sha256=gate.digest(raw), **extra)
        return name

    def store(self, engine):
        return dict(schemaVersion=2, engine=engine, dataset="m9-v1", count=100, verifiedCount=100,
            reopened=True, removeVerified=True, clearReopened=True, persistenceScope="same-process-reopen",
            writeNs=[1] * 100, readNs=[1] * 100, openNs=1, reopenNs=1)

    def benchmark(self, platform):
        desktop = platform == "Desktop"
        samples = [dict(index=i, start=1.5, store=self.store("SQLite" if desktop else "IndexedDB"),
                        **(dict(pid=i+1) if desktop else dict(targetId=str(i), origin=i+1))) for i in range(10)]
        return dict(schemaVersion=2, complete=True, iterationsRequested=10, samples=samples,
            firstPresentedFrame="not-measured", page16k="not-measured", capturedAt="2026-12-16",
            runner=dict(os="win32", arch="x64", node="v22"), browser="Chrome/159", url="http://localhost/?m9",
            startupBoundary="fresh-jvm-uptime-to-host-frame-callback" if desktop else "navigation-time-origin-to-host-frame-callback",
            coldScope="new-process-per-sample-os-file-cache-not-cleared" if desktop else "fresh-browser-context-and-navigation-shared-browser-process")

    def junit(self, names, platform):
        suffix = {"Android": "", "Desktop": "[jvm]", "Wasm": "[wasmJs, browser, ChromeHeadless159.0.0.0, test]"}[platform]
        cases = ''.join('<testcase classname="io.github.asasa868.dusk.' + name.split('.')[0] +
                        '" name="' + name.split('.')[1] + suffix + '"/>' for name in sorted(names))
        return f'<testsuite tests="{len(names)}" failures="0" errors="0" skipped="0">{cases}</testsuite>'

    def fixture(self):
        history = b"historical raw evidence"
        (self.root / "history.log").write_bytes(history)
        previous = dict(commit="a"*40, sources="b"*64, files={"history.log": gate.digest(history)}, rows=[
            dict(id=item["id"], platform=platform) for item in self.matrix["items"][:82] for platform in gate.TARGETS])
        archive = json.dumps(previous).encode()
        (self.folder / "M8.json").write_bytes(archive)
        self.matrix["m9Evidence"]["previousArchiveSha256"] = gate.digest(archive)
        build_tasks = sorted(set().union(*(gate.m9_build_tasks(task) for task in gate.M9_BUILD_TASKS)))
        build = self.add("full.log", "\n".join("> Task " + task for task in build_tasks) +
                         "\nBUILD SUCCESSFUL in 1s\n", "gradle", tasks=build_tasks)
        self.manifest["builds"] = dict.fromkeys(gate.M9_BUILD_TASKS, build)
        self.add("dependencies.json", json.dumps(dict(result="通过", negativeOptionalModule="已拒绝",
                 negativeCycle="已拒绝", starterExports=["dusk-core", "dusk-state", "dusk-network", "dusk-logging"])),
                 "json", check="dependencies")
        archive_buffer = io.BytesIO()
        with zipfile.ZipFile(archive_buffer, "w") as output:
            output.writestr("AndroidManifest.xml", b"manifest")
            output.writestr("classes.dex", b"dex")
            output.writestr("META-INF/MANIFEST.MF", b"Main-Class: example.Main")
        for role in ("android-debug", "android-release", "desktop"):
            self.add(role + ".zip", archive_buffer.getvalue(), "artifact", format="zip", role=role)
        self.add("web.wasm", b"\0asm\1\0\0\0", "artifact", format="wasm", role="web")
        consumer = dict(result="通过", version="test", matrix=True, checks=[dict(
            name="consumer-matrix-" + profile, profile=profile, expectedFailure=False, exitCode=0,
            android=[dict(variant=variant, sha256=gate.digest(archive_buffer.getvalue()), permissions=[])
                     for variant in ("debug", "release")], releaseRuntime=dict(verified=True))
            for profile in ("starter", "small", "full", "state", "debug", "testing")])
        consumer["checks"] += [dict(name=name, expectedFailure=True, exitCode=1) for name in
            ("consumer-wrong-coordinate", "missing-jvm-artifact", "wrong-module-link")]
        self.add("consumers.json", json.dumps(consumer), "json", check="consumers")
        self.manifest["consumerEvidence"] = {}
        for profile in ("starter", "small", "full", "state", "debug", "testing"):
            log = self.add("consumer-" + profile + ".log", "BUILD SUCCESSFUL\n" +
                "DUSK_GRAPH_OK " + profile + " mobile\nDUSK_GRAPH_OK " + profile + " multiplatform", "text")
            runtime = self.add("runtime-" + profile + ".log", "Status: ok\nDUSK_CONSUMER_" +
                ("STATE" if profile == "debug" else profile.upper()) + "_OK", "text")
            tests = {}
            for target in ("AndroidDebug", "AndroidRelease", "Desktop", "Wasm"):
                methods = {"EntryTest.opens"}
                if profile == "testing":
                    methods |= {"TestingConsumerTest." + name for name in (
                        "advancesAndResets", "acceptsZeroAtUpperBound", "rejectsInvalidAdvanceWithoutChangingTime")}
                platform = "Android" if target.startswith("Android") else target
                tests[target] = self.add(profile + "-" + target + ".xml", self.junit(methods, platform),
                                         "junit", platform=platform)
            self.manifest["consumerEvidence"][profile] = dict(log=log, runtime=runtime, tests=tests)
        self.manifest["negativeConsumers"] = {
            name: self.add(name + ".log", trace, "text") for name, trace in (
                ("consumer-wrong-coordinate", "BUILD FAILED dusk-starter:99.99.99-missing"),
                ("missing-jvm-artifact", "dusk-network 制品阶段：缺少"),
                ("wrong-module-link", "dusk-network 变体链接阶段：缺少"))}
        environment = self.add("environment.json", json.dumps(self.environment), "json", check="android-environment")
        for platform in gate.TARGETS:
            names = set().union(*(gate.m9_platform_tests(key, platform) for key in gate.M9_IDS))
            names -= {"StartupScenario.measureColdStart", "StoreBenchmark.run"}
            report = self.add(platform + ".xml", self.junit(names, platform), "junit", platform=platform)
            benchmark = None
            if platform != "Android":
                benchmark = self.add(platform + "-raw.json", json.dumps(self.benchmark(platform)), "json",
                                     check="benchmark", platform=platform)
            for item in self.matrix["items"][-6:]:
                key = item["id"]
                tests = {test: benchmark if platform != "Android" and key in {"E01", "E02"} else report
                         for test in gate.m9_platform_tests(key, platform)}
                pending = {reason: "明确的环境限制，尚未验证" for reason in gate.M9_PENDING.get((key, platform), ())
                           if not (key == "E03" and reason == "physical-device")}
                evidence = sorted(set(tests.values()))
                if platform == "Android" and key in {"E01", "E02"}:
                    evidence.append(environment)
                self.manifest["rows"].append(dict(id=key, platform=platform, tests=tests, evidence=evidence,
                    capability=item["platforms"][platform]["status"], pending=pending,
                    verification="pending" if pending else "passed", hosts=["test-host"], limits="明确采样范围"))
        for platform in gate.TARGETS:
            self.reader_evidence(platform)
        self.save()
        return gate.digest(archive)

    def reader_evidence(self, platform):
        target = gate.READER_PLATFORMS[platform]
        folder = "reader-" + target + "/"
        events = [dict(kind="request", code=code, status=200, businessCode=0, contractValid=True)
                  for code in sorted(set().union(*gate.reader_journey.REQUIRED.values()))]
        events.append(dict(kind="original", status=200))
        for sequence, event in enumerate(events, 1):
            event["sequence"] = sequence
        events_name = self.add(folder + "events.jsonl", "\n".join(json.dumps(event) for event in events), "text")
        screenshot = self.add(folder + "screen.png", b"\x89PNG\r\n\x1a\n", "artifact", format="png")
        audit = dict(schemaVersion=1, platform=target, scope="local-fixture-ui", verification="passed",
            productionServiceVerified=False, limitations=["仅本地夹具，不代表线上服务"], steps=[
                dict(step=step, verification="passed", evidence=[screenshot], observation="已核对实际界面")
                for step in range(1, 10)])
        audit_name = self.add(folder + "ui-audit.json", json.dumps(audit), "json")
        summary = self.add(folder + "verify-journey.json", json.dumps(gate.reader_journey.validate_events(events, target)),
                           "json", check="reader-journey", platform=platform, events=events_name, uiAudit=audit_name)
        row = next(row for row in self.manifest["rows"] if row["id"] == "E05" and row["platform"] == platform)
        row["evidence"] = sorted(set(row["evidence"]) | {summary, events_name, audit_name})

    def device_storage_evidence(self):
        report = "device-real/junit/KeyValueStoreBenchmark.xml"
        environment = "device-real/benchmark/m9-storage-environment.json"
        storage = "device-real/benchmark/m9-storage.json"
        summary = "device-real/junit/instrument-summary.xml"
        self.add(report, '<testsuite hostname="OPPO-PESM10-api31" tests="1" failures="0" errors="0" skipped="0">'
                 '<testcase classname="io.github.asasa868.dusk.benchmark.storage.KeyValueStoreBenchmark" '
                 'name="mmkvAndDataStore" status="run"/></testsuite>', "junit", platform="Android",
                 check="android-storage-device", environment=environment, storage=storage, failureSummary=summary)
        env = dict(evidenceKind="environment-only", fingerprint="OPPO/PESM10/API31",
                   capturedAtEpochMs=1, benchmarkSuppressErrors="", pageBytes=4096, page16k="pending")
        values = dict(env, evidenceKind="storage-samples", measurementComplete=True)
        self.add(environment, json.dumps(env), "json", check="android-environment")
        self.add(storage, json.dumps(values), "json", check="android-storage")
        failed = {"BaselineProfileGenerator.startup", "BaselineProfileGenerator.startupAndHomeScroll",
                  "StartupBenchmark.coldStart"}
        cases = "<testsuites>" + "".join('<testcase classname="x.' + name.split('.')[0] + '" name="' +
                        name.split('.')[1] + '"><failure>EMULATOR</failure></testcase>' if name in failed else
                        '<testcase classname="x.Other" name="pass' + str(index) + '"/>'
                        for index, name in enumerate(sorted(failed | {"Other." + str(i) for i in range(9)}))) + "</testsuites>"
        self.add(summary, cases, "text")
        manifest = {"files": self.manifest["files"]}
        parsed = {report: {"KeyValueStoreBenchmark.mmkvAndDataStore": True},
                  summary: {name: False for name in failed}}
        return manifest, report, environment, storage, summary, parsed

    def test_android_storage_device_evidence_is_bound_to_single_success_and_page_size(self):
        manifest, report, environment, storage, summary, parsed = self.device_storage_evidence()
        gate.m9_android_storage_device_evidence(manifest, self.folder / "m9", parsed)

        parsed[report] = {"KeyValueStoreBenchmark.mmkvAndDataStore": False}
        with self.assertRaisesRegex(ValueError, "单项成功"):
            gate.m9_android_storage_device_evidence(manifest, self.folder / "m9", parsed)

        parsed[report] = {"KeyValueStoreBenchmark.mmkvAndDataStore": True}
        spec = manifest["files"][report]
        spec["failureSummary"] = environment
        with self.assertRaisesRegex(ValueError, "绑定专用证据"):
            gate.m9_android_storage_device_evidence(manifest, self.folder / "m9", parsed)

    def change_json(self, name, change):
        spec = self.manifest["files"][name]
        path = self.folder / "m9" / name
        data = json.loads(path.read_text())
        change(data)
        self.add(name, json.dumps(data), **{key: value for key, value in spec.items() if key != "sha256"})

    def save(self):
        (self.folder / "m9/manifest.json").write_text(json.dumps(self.manifest), encoding="utf-8")

    def collect(self, anchor):
        self.save()
        with patch.object(gate, "ROOT", self.root), patch.object(gate, "M8_ARCHIVE_SHA256", anchor), \
                patch.object(gate, "revision", return_value=dict(commit="a"*40, sources="b"*64)):
            return gate.collect_m9(self.folder, self.matrix)

    def test_full_evidence_has_264_rows_and_pending_is_separate(self):
        anchor = self.fixture()
        result = self.collect(anchor)
        self.assertEqual(len(result["rows"]), 264)
        self.assertEqual(sum(row.get("verification") == "pending" for row in result["rows"]), 8)
        self.assertEqual(result["rows"][:246], json.loads((self.folder / "M8.json").read_text())["rows"])

    def test_missing_report_and_changed_bytes_are_rejected(self):
        anchor = self.fixture()
        path = self.folder / "m9/Android.xml"
        original = path.read_bytes()
        path.rename(path.with_suffix(".saved"))
        with self.assertRaises(FileNotFoundError):
            self.collect(anchor)
        path.write_bytes(original + b" ")
        with self.assertRaisesRegex(ValueError, "摘要"):
            self.collect(anchor)

    def test_changed_history_and_archive_cannot_be_resealed(self):
        anchor = self.fixture()
        (self.root / "history.log").write_bytes(b"forged")
        with self.assertRaisesRegex(ValueError, "历史证据"):
            self.collect(anchor)
        (self.folder / "M8.json").write_bytes(b"forged")
        with self.assertRaisesRegex(ValueError, "历史归档"):
            self.collect(anchor)

    def test_missing_duplicate_or_extra_rows_are_rejected(self):
        anchor = self.fixture()
        rows = self.manifest["rows"]
        for changed in (rows[:-1], rows + [rows[0]], rows[:-1] + [rows[0]]):
            with self.subTest(count=len(changed)):
                self.manifest["rows"] = changed
                with self.assertRaisesRegex(ValueError, "十八行"):
                    self.collect(anchor)

    def test_pending_cannot_claim_pass_or_hide_failed_contracts(self):
        anchor = self.fixture()
        row = self.manifest["rows"][0]
        row["verification"] = "passed"
        with self.assertRaisesRegex(ValueError, "待验冒充"):
            self.collect(anchor)
        row["verification"] = "pending"
        row["pending"] = {}
        with self.assertRaisesRegex(ValueError, "待验原因"):
            self.collect(anchor)
        row["pending"] = {"physical-device": "没有真机"}
        row["unverifiedTests"] = {test: "physical-device" for test in row["tests"] if not test.startswith("BenchmarkContractTest.")}
        row["tests"] = {test: name for test, name in row["tests"].items() if test.startswith("BenchmarkContractTest.")}
        self.collect(anchor)
        reader = next(r for r in self.manifest["rows"] if r["id"] == "E05")
        test = next(iter(reader["tests"]))
        reader["tests"].pop(test)
        reader["unverifiedTests"] = {test: "real-service-writes"}
        with self.assertRaisesRegex(ValueError, "豁免普通契约"):
            self.collect(anchor)

    def test_junit_counters_and_environment_rejections_are_checked(self):
        raw = b'<testsuite tests="1" failures="1" errors="0" skipped="0"><testcase classname="StartupBenchmark" name="coldStart"><failure>EMULATOR</failure></testcase></testsuite>'
        self.assertFalse(gate.m9_junit(raw, rejection=True)["StartupBenchmark.coldStart"])
        for changed in (raw.replace(b'failures="1"', b'failures="0"'), raw.replace(b"EMULATOR", b"other error"),
                        raw.replace(b"StartupBenchmark", b"WanContractTest"), raw.replace(b"failure", b"skipped")):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                gate.m9_junit(changed, rejection=True)
        with self.assertRaises(ValueError):
            gate.m9_junit(raw)

    def test_report_cannot_switch_platform_or_replace_a_test_with_text(self):
        anchor = self.fixture()
        row = next(r for r in self.manifest["rows"] if r["id"] == "E06" and r["platform"] == "Desktop")
        row["tests"] = dict.fromkeys(row["tests"], "Android.xml")
        row["evidence"] = ["Android.xml"]
        with self.assertRaisesRegex(ValueError, "平台不符"):
            self.collect(anchor)
        row["tests"] = dict.fromkeys(row["tests"], "full.log")
        row["evidence"] = ["full.log"]
        with self.assertRaisesRegex(ValueError, "真实成功证据"):
            self.collect(anchor)

    def test_gradle_success_requires_real_tasks_and_understands_utf16(self):
        raw = "> Task :allTests\nBUILD SUCCESSFUL in 1s\n".encode("utf-16")
        spec = dict(kind="gradle", sha256=gate.digest(raw), tasks=[":allTests"])
        gate.m9_file(raw, spec)
        for changed in ("BUILD SUCCESSFUL", "> Task :allTests SKIPPED\nBUILD SUCCESSFUL", "> Task :allTests\nBUILD SUCCESSFUL\nBUILD FAILED"):
            raw = changed.encode()
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                gate.m9_file(raw, {**spec, "sha256": gate.digest(raw)})

    def test_raw_samples_reject_repeated_processes_partial_runs_and_fake_persistence(self):
        for platform in ("Desktop", "Wasm"):
            good = self.benchmark(platform)
            gate.m9_benchmark(good, platform)
            changes = [dict(complete=False), dict(samples=good["samples"][:1]), dict(firstPresentedFrame="measured")]
            repeated = copy.deepcopy(good)
            repeated["samples"][1]["pid" if platform == "Desktop" else "targetId"] = good["samples"][0]["pid" if platform == "Desktop" else "targetId"]
            changes.append(dict(samples=repeated["samples"]))
            for changed in changes:
                with self.subTest(platform=platform, changed=changed), self.assertRaises(ValueError):
                    gate.m9_benchmark({**good, **changed}, platform)
            for field, value in (("clearReopened", False), ("verifiedCount", 0), ("readNs", [0]), ("writeNs", [-1] * 100)):
                broken = copy.deepcopy(good)
                broken["samples"][0]["store"][field] = value
                with self.subTest(field=field), self.assertRaises(ValueError):
                    gate.m9_benchmark(broken, platform)

    def test_android_page_size_and_native_compatibility_cannot_be_inferred(self):
        gate.m9_android_environment(self.environment)
        for changed in (dict(page16k="measured"), dict(native16kCompatibility="measured"), dict(packageBytes=0)):
            with self.subTest(changed=changed), self.assertRaises(ValueError):
                gate.m9_android_environment({**self.environment, **changed})

    def test_paths_cannot_escape_or_use_a_symlink_to_external_files(self):
        for name in ("../outside", "/etc/hosts", "C:/outside", "m9\\outside"):
            with self.subTest(name=name), self.assertRaises(ValueError):
                gate.contained_file(self.folder, name)
        (self.folder / "link").symlink_to(self.root)
        with self.assertRaises(ValueError):
            gate.contained_file(self.folder, "link/file")

    def test_missing_build_or_consumers_cannot_be_hidden_by_other_success(self):
        anchor = self.fixture()
        self.manifest["builds"].pop(":allTests")
        with self.assertRaisesRegex(ValueError, "全量构建"):
            self.collect(anchor)
        self.manifest["builds"][":allTests"] = "full.log"
        self.manifest["files"]["consumers.json"].pop("check")
        with self.assertRaisesRegex(ValueError, "结构化门禁"):
            self.collect(anchor)

    def test_actual_matrix_and_anchored_history_have_complete_identifiers(self):
        matrix = json.loads((gate.ROOT / "gradle/alignment.json").read_text())
        self.assertEqual(matrix["milestone"], "M9")
        self.assertEqual(len(matrix["items"]), 88)
        self.assertEqual([r["id"] for r in matrix["items"][-6:]], gate.M9_IDS)
        for item in matrix["items"][-6:]:
            for platform in gate.TARGETS:
                self.assertEqual(set(item["platforms"][platform]["tests"]), gate.m9_platform_tests(item["id"], platform))

    def test_artifacts_and_consumer_apk_hashes_must_have_original_bytes(self):
        anchor = self.fixture()
        self.manifest["files"]["web.wasm"].pop("role")
        with self.assertRaisesRegex(ValueError, "实际发行制品"):
            self.collect(anchor)
        self.manifest["files"]["web.wasm"]["role"] = "web"
        path = self.folder / "m9/consumers.json"
        data = json.loads(path.read_text())
        data["checks"][0]["android"][0]["sha256"] = "0" * 64
        self.add("consumers.json", json.dumps(data), "json", check="consumers")
        with self.assertRaisesRegex(ValueError, "原始安装包"):
            self.collect(anchor)

    def test_consumer_summary_cannot_replace_missing_platform_tests_or_runtime(self):
        anchor = self.fixture()
        record = self.manifest["consumerEvidence"]["testing"]
        record["tests"].pop("Wasm")
        with self.assertRaisesRegex(ValueError, "三端四任务"):
            self.collect(anchor)
        record["tests"]["Wasm"] = "starter-Wasm.xml"
        with self.assertRaisesRegex(ValueError, "重复使用|边界断言"):
            self.collect(anchor)
        record["tests"]["Wasm"] = "testing-Wasm.xml"
        record["runtime"] = "consumer-testing.log"
        with self.assertRaisesRegex(ValueError, "实际执行"):
            self.collect(anchor)

    def test_reader_summary_is_recomputed_from_raw_events(self):
        anchor = self.fixture()
        self.change_json("reader-web/verify-journey.json", lambda data: data.update(requestCount=999))
        with self.assertRaisesRegex(ValueError, "摘要与原始事件"):
            self.collect(anchor)
        self.reader_evidence("Wasm")
        events_name = "reader-web/events.jsonl"
        path = self.folder / "m9" / events_name
        events = [json.loads(line) for line in path.read_text().splitlines()]
        events = [event for event in events if event.get("code") != "B10"]
        self.add(events_name, "\n".join(json.dumps(event) for event in events), "text")
        with self.assertRaisesRegex(ValueError, "摘要与原始事件"):
            self.collect(anchor)

    def test_reader_requires_registered_ui_audit_and_e05_binding(self):
        anchor = self.fixture()
        audit_name = "reader-android/ui-audit.json"
        audit = self.manifest["files"].pop(audit_name)
        with self.assertRaisesRegex(ValueError, "证据引用缺失|原始事件、界面审计"):
            self.collect(anchor)
        self.manifest["files"][audit_name] = audit
        row = next(row for row in self.manifest["rows"] if row["id"] == "E05" and row["platform"] == "Android")
        row["evidence"].remove(audit_name)
        with self.assertRaisesRegex(ValueError, "原始事件、界面审计"):
            self.collect(anchor)

    def test_transport_success_does_not_hide_partial_ui_verification(self):
        anchor = self.fixture()
        audit_name = "reader-desktop/ui-audit.json"
        self.change_json(audit_name, lambda audit: audit["steps"][7].update(verification="unverified", evidence=[]))
        with self.assertRaisesRegex(ValueError, "不能冒充完整界面"):
            self.collect(anchor)
        self.change_json(audit_name, lambda audit: audit.update(verification="partial"))
        result = self.collect(anchor)
        row = next(row for row in result["rows"] if row["id"] == "E05" and row["platform"] == "Desktop")
        self.assertEqual(row["transportVerification"], "passed")
        self.assertEqual(row["uiVerification"], "partial")
        self.assertEqual(row["verification"], "pending")
        self.assertEqual(row["uiAudit"], audit_name)
        self.change_json(audit_name, lambda audit: audit.update(productionServiceVerified=True))
        with self.assertRaisesRegex(ValueError, "线上未验证边界"):
            self.collect(anchor)

    def test_reader_rejects_missing_screenshots_and_repeated_event_sequences(self):
        anchor = self.fixture()
        self.change_json("reader-web/ui-audit.json", lambda audit: audit["steps"][0].update(evidence=[]))
        with self.assertRaisesRegex(ValueError, "缺少实际截图"):
            self.collect(anchor)
        self.reader_evidence("Wasm")
        name = "reader-web/events.jsonl"
        path = self.folder / "m9" / name
        events = [json.loads(line) for line in path.read_text().splitlines()]
        events[1]["sequence"] = events[0]["sequence"]
        self.add(name, "\n".join(json.dumps(event) for event in events), "text")
        with self.assertRaisesRegex(ValueError, "依序且不重复"):
            self.collect(anchor)

    def test_reader_requires_three_platforms_and_same_directory_event_snapshot(self):
        anchor = self.fixture()
        summary = self.manifest["files"]["reader-web/verify-journey.json"]
        summary["platform"] = "Desktop"
        with self.assertRaisesRegex(ValueError, "三端独立"):
            self.collect(anchor)
        summary["platform"] = "Wasm"
        summary["events"] = "reader-desktop/events.jsonl"
        with self.assertRaisesRegex(ValueError, "同目录"):
            self.collect(anchor)


if __name__ == "__main__":
    unittest.main()
