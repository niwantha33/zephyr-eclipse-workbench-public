# SPDX-License-Identifier: Apache-2.0
"""Reject incomplete or misleading private SAST evidence."""
import importlib.util
from pathlib import Path
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("private_sast", ROOT / "scripts/private_sast.py")
module = importlib.util.module_from_spec(spec)
spec.loader.exec_module(module)


class PrivateSastTests(unittest.TestCase):
    def test_reports_fail_closed(self):
        with tempfile.TemporaryDirectory() as tmp:
            cwd = Path(tmp)
            report = {"errors": [], "paths": {"scanned": ["a.py"]}, "results": []}
            self.assertEqual(module.validate_report(report, ["a.py"], {"rule"}, 0, cwd), [])
            for broken, status in [
                ({**report, "paths": {"scanned": []}}, 0),
                ({**report, "errors": [{"type": "ParseError"}]}, 0),
                ({**report, "results": None}, 0),
                (report, 2),
                (report, 1),
                ({**report, "results": [{"check_id": "unknown", "path": "a.py"}]}, 1),
            ]:
                with self.subTest(broken=broken, status=status), self.assertRaises(ValueError):
                    module.validate_report(broken, ["a.py"], {"rule"}, status, cwd)

    def test_findings_are_not_a_pass(self):
        with tempfile.TemporaryDirectory() as tmp:
            report = {"errors": [], "paths": {"scanned": ["a.py"]},
                      "results": [{"check_id": "rule", "path": "a.py", "start": {"line": 1}}]}
            self.assertEqual(len(module.validate_report(report, ["a.py"], {"rule"}, 1, Path(tmp))), 1)
            with self.assertRaises(ValueError):
                module.validate_report(report, ["a.py"], {"rule"}, 0, Path(tmp))

    def test_workflows_do_not_run_codeql_on_private_source(self):
        for name in ("codeql.yml", "security.yml"):
            source = (ROOT / ".github/workflows" / name).read_text(encoding="utf-8")
            for block in source.split("\n      - ")[1:]:
                if "uses: github/codeql-action/" in block:
                    self.assertIn("toJSON(github.event.repository.private) == 'false'", block)
            self.assertIn("toJSON(github.event.repository.private) == 'true'", source)
            self.assertIn("Require known repository visibility", source)
            self.assertIn("scripts/private_sast.py", source)

    def test_skipped_codeql_output_is_safe_to_expand(self):
        source = (ROOT / '.github/workflows/codeql.yml').read_text(encoding='utf-8')
        self.assertIn("fromJSON(steps.analysis.outputs.db-locations || '{}').java", source)
        self.assertNotIn('fromJSON(steps.analysis.outputs.db-locations).java', source)
        self.assertIn('run: python3 scripts/ci_evidence.py codeql', source)
