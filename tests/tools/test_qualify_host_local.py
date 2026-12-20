# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from scripts import qualify_host_local as qualification


class HostQualificationTests(unittest.TestCase):
    def test_stage_exit_status_and_dependency_short_circuit(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            result = qualification.execute_stage(root, "fixture",
                [("-c", "raise SystemExit(3)"), ("-c", "raise SystemExit(9)")], 10)
            self.assertEqual(result["status"], "FAIL")
            self.assertEqual(result["exit_code"], 3)
            result = qualification.execute_stage(root, "fixture",
                [("-c", "pass")], 10)
            self.assertEqual(result["status"], "PASS")

    def test_timeout_and_launch_error(self):
        for error, status in ((subprocess.TimeoutExpired("fixture", 1), "TIMEOUT"),
                              (OSError("fixture"), "NOT_RUN")):
            with self.subTest(status=status), patch.object(
                    qualification.subprocess, "run", side_effect=error):
                result = qualification.execute_stage(Path("."), "fixture", [("fixture",)], 1)
                self.assertEqual(result["status"], status)
                self.assertIsNone(result["exit_code"])

    def test_plan_covers_all_python_contracts(self):
        stages = qualification.plan(Path("fixture.pyz"))
        self.assertEqual(len(stages), 8)
        self.assertIn(("scripts/qualify_cli_local.py",), stages[2][1])
        self.assertEqual(len(stages[-1][1]), 2)

    def test_receipt_is_not_release_approval(self):
        for fail, changed, expected in ((False, False, 0), (True, False, 1),
                                        (False, True, 1)):
            with self.subTest(fail=fail, changed=changed), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp) / "checkout"
                root.mkdir()
                output = Path(tmp) / "receipt.json"
                def stage(root, name, commands, timeout):
                    return {"stage": name, "status": "FAIL" if fail and
                            name == "python-contracts" else "PASS", "exit_code": 0}
                with patch.object(qualification, "head", side_effect=["a"*40,
                        "b"*40 if changed else "a"*40]), patch.object(
                        qualification, "git", return_value=b""), patch.object(
                        qualification, "execute_stage", side_effect=stage) as runner, patch.object(
                        qualification, "preflight"):
                    self.assertEqual(qualification.qualify(root, output), expected)
                report = json.loads(output.read_text())
                self.assertEqual(runner.call_count, 8)
                self.assertEqual(report["release_qualification"], "NOT_QUALIFIED")
                self.assertEqual(report["physical_hardware"], "NOT_RUN")
                self.assertEqual(report["host_regression"],
                                 "PASS" if expected == 0 else "INCOMPLETE_OR_FAILED")

    def test_preflight_rejects_unreadable_interpreter(self):
        with patch.object(Path, "open", side_effect=OSError("alias")), patch.object(
                qualification.sys, "version_info", (3, 13)):
            with self.assertRaisesRegex(ValueError, "Python executable is unreadable"):
                qualification.preflight()

    def test_preflight_reports_missing_isolated_dependencies(self):
        with patch.object(qualification.sys, "version_info", (3, 13)), patch.object(
                qualification.subprocess, "run", return_value=subprocess.CompletedProcess([], 1)):
            with self.assertRaisesRegex(ValueError, "Isolated Python prerequisites missing"):
                qualification.preflight()

    def test_dirty_or_existing_receipt_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "checkout"
            root.mkdir()
            output = Path(tmp) / "receipt.json"
            with patch.object(qualification, "head", return_value="a"*40), patch.object(
                    qualification, "git", return_value=b"?? fixture\n"), patch.object(
                    qualification, "execute_stage") as runner:
                with self.assertRaises(ValueError):
                    qualification.qualify(root, output)
                runner.assert_not_called()
            self.assertFalse(output.exists())
            output.write_text("old")
            with self.assertRaises(ValueError):
                qualification.qualify(root, output)
            self.assertEqual(output.read_text(), "old")


if __name__ == "__main__":
    unittest.main()
