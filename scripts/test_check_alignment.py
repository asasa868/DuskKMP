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


if __name__ == "__main__":
    unittest.main()
