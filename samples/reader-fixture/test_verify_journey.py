# @projectName DuskKMP
# @author Lzq
# @date 2026/12/16
# @version 0.1.0-alpha02
# @description 固定传输证据门禁，拒绝不完整旅程、失败冒充成功与旧状态污染。

import unittest

from verify_journey import REQUIRED, validate_events


class JourneyEvidenceTest(unittest.TestCase):
    def complete(self):
        return [dict(kind="request", code=code, status=200, businessCode=0, contractValid=True)
                for code in sorted(set().union(*REQUIRED.values()))] + [dict(kind="original", status=200)]

    def test_complete_http_evidence_still_requires_host_and_production_verification(self):
        result = validate_events(self.complete(), "android")
        self.assertTrue(result["passed"])
        self.assertIn("实际验证", result["uiVerification"])
        self.assertIn("未验证", result["productionServiceVerification"])

    def test_empty_and_failed_responses_cannot_pass_as_complete_journey(self):
        self.assertFalse(validate_events([], "web")["passed"])
        rows = self.complete()
        rows[0]["businessCode"] = -1001
        self.assertFalse(validate_events(rows, "web")["passed"])
        rows = self.complete()
        rows[0]["status"] = 503
        self.assertFalse(validate_events(rows, "web")["passed"])

    def test_reset_excludes_old_evidence_and_invalid_contract_fails(self):
        rows = self.complete() + [dict(kind="reset")]
        self.assertFalse(validate_events(rows, "desktop")["passed"])
        rows = self.complete() + [dict(kind="request", code="B01", sequence=50, contractValid=False, status=400)]
        result = validate_events(rows, "desktop")
        self.assertFalse(result["passed"])
        self.assertEqual([50], result["invalidContractSequences"])


if __name__ == "__main__":
    unittest.main()
