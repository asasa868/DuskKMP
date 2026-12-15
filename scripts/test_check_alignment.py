import json
from pathlib import Path
import tempfile
import unittest

import check_alignment as gate


class AlignmentTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.report = Path(directory.name) / "TEST-example.xml"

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


if __name__ == "__main__":
    unittest.main()
