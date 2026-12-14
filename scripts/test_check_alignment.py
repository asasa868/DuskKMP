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


if __name__ == "__main__":
    unittest.main()
