# SPDX-License-Identifier: Apache-2.0
import importlib
import json
from pathlib import Path
import subprocess
import sys
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
try:
    check = importlib.import_module("check_clean_source_candidate")
finally:
    sys.path.pop(0)


class SecretScanTests(unittest.TestCase):
    def test_report_consistency_and_redacted_output(self):
        for code, rows, expected in ((0, [], 0), (10, [{"Secret": "synthetic"}], 1),
                                    (0, [{}], None), (10, [], None), (2, [], None)):
            def fake_run(args, **kwargs):
                self.assertIn("--redact=100", args)
                self.assertIn("--ignore-gitleaks-allow", args)
                self.assertEqual(kwargs["stdout"], subprocess.DEVNULL)
                report = Path(args[args.index("--report-path") + 1])
                report.write_text(json.dumps(rows), encoding="utf-8")
                return subprocess.CompletedProcess(args, code)
            with self.subTest(code=code, rows=len(rows)), patch.object(check.subprocess, "run", side_effect=fake_run):
                if expected is None:
                    with self.assertRaises(ValueError):
                        check.run_scan(Path("scanner"), Path("candidate"))
                else:
                    self.assertEqual(check.run_scan(Path("scanner"), Path("candidate")), expected)

    def test_missing_report_fails_closed(self):
        with patch.object(check.subprocess, "run", return_value=subprocess.CompletedProcess([], 0)):
            with self.assertRaises(ValueError):
                check.run_scan(Path("scanner"), Path("candidate"))


if __name__ == "__main__":
    unittest.main()
