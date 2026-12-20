# SPDX-License-Identifier: Apache-2.0
import os
import subprocess
import tempfile
from pathlib import Path
import unittest
from unittest.mock import patch
from scripts.ci_evidence import audit_workflows, codeql, passes, quality_metrics


class EvidenceTests(unittest.TestCase):
    def test_threshold(self):
        first = "Percentage of calls with call target"
        second = "Percentage of expressions with known type"
        self.assertTrue(passes(quality_metrics(f"key,value\n{first},85\n{second},99\n")))
        self.assertFalse(passes(quality_metrics(f"{first},84\n{second},99\n")))
        self.assertFalse(passes(quality_metrics(f"{first},99\n{second},84\n")))
        for text in (f"{first},99\n", f"{first},101\n{second},99\n",
                     f"{first},99\n{first},99\n{second},99\n"):
            with self.assertRaises(ValueError):
                quality_metrics(text)

    def test_workflow_pins(self):
        with tempfile.TemporaryDirectory() as tmp:
            path = Path(tmp) / "test.yml"
            path.write_text("  - uses: actions/checkout@" + "a" * 40 +
                            "\n  - uses: ./local\n  image: python@sha256:" +
                            "b" * 64 + "\n")
            self.assertEqual([], audit_workflows(path.parent))
            path.write_text("  - uses: actions/checkout@v7\n  image: python:latest\n")
            self.assertEqual(2, len(audit_workflows(path.parent)))


    def test_codeql_end_to_end_gate(self):
        first = "Percentage of calls with call target"
        second = "Percentage of expressions with known type"
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            database = root / "db"
            telemetry = database / "results" / "Telemetry" / "ExtractorInformation.bqrs"
            telemetry.parent.mkdir(parents=True)
            telemetry.touch()
            summary = root / "summary.md"
            env = {"CODEQL_DATABASE": str(database), "CODEQL_CLI": "codeql",
                   "GITHUB_SHA": "a" * 40, "GITHUB_STEP_SUMMARY": str(summary)}
            with patch.dict(os.environ, env), patch("scripts.ci_evidence.subprocess.run") as decode:
                for a, b, expected in ((85, 85, 0), (84, 100, 1), (100, 84, 1)):
                    with self.subTest(a=a, b=b):
                        summary.write_text("", encoding="utf-8")
                        decode.return_value.stdout = f"{first},{a}\n{second},{b}\n"
                        self.assertEqual(expected, codeql())
                        decode.assert_called_with(
                            ["codeql", "bqrs", "decode", "--format=csv",
                             "--result-set=#select", str(telemetry)],
                            check=True, capture_output=True, text=True, encoding="utf-8")
                        report = summary.read_text(encoding="utf-8")
                        self.assertIn(env["GITHUB_SHA"], report)
                        self.assertIn("Thresholds met." if expected == 0 else
                                      "Quality gate failed.", report)
                summary.unlink()
                decode.return_value.stdout = f"{first},99\n"
                with self.assertRaises(ValueError):
                    codeql()
                self.assertFalse(summary.exists())
                decode.side_effect = subprocess.CalledProcessError(1, ["codeql"])
                with self.assertRaises(subprocess.CalledProcessError):
                    codeql()
                self.assertFalse(summary.exists())
                decode.reset_mock()
                telemetry.unlink()
                with self.assertRaises(ValueError):
                    codeql()
                decode.assert_not_called()
                telemetry.touch()
                duplicate = database / "results" / "other" / "Telemetry" / telemetry.name
                duplicate.parent.mkdir(parents=True)
                duplicate.touch()
                with self.assertRaises(ValueError):
                    codeql()
                decode.assert_not_called()


if __name__ == "__main__":
    unittest.main()
