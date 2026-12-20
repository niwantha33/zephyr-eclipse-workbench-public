# SPDX-License-Identifier: Apache-2.0
"""Offline qualification runner contract tests, without Java downloads."""
import importlib.util
from pathlib import Path
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[2] / "scripts/vsd_qualify_local.py"
spec = importlib.util.spec_from_file_location("vsd_qualify_local", SCRIPT)
vsd = importlib.util.module_from_spec(spec)
spec.loader.exec_module(vsd)


class VisualLocalQualificationTests(unittest.TestCase):
    def test_junit_requires_real_success_summary_and_minimum_coverage(self):
        self.assertEqual(vsd.check_junit_result(0, "JUnit version 4.13.2\nOK (69 tests)\n"), 69)
        self.assertEqual(vsd.check_junit_result(0, "OK (70 tests)\n"), 70)
        for code, result in ((1, "OK (69 tests)\n"), (0, "OK (68 tests)\n"),
                             (0, "PASS\n"), (0, "OK (69 tests)\nOK (70 tests)\n")):
            with self.subTest(code=code, result=result):
                with self.assertRaises(ValueError):
                    vsd.check_junit_result(code, result)

    def test_source_inventory_fails_closed(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            for folder, names in ((vsd.CORE, vsd.REQUIRED_CORE), (vsd.TESTS, vsd.REQUIRED_TESTS)):
                path = root / folder
                path.mkdir(parents=True)
                for name in names:
                    (path / (name + ".java")).touch()
            core, tests = vsd.discover(root)
            self.assertEqual(len(core), 10)
            self.assertEqual(len(tests), 13)
            (root / vsd.TESTS / "VisualSystemIntegrationTest.java").unlink()
            with self.assertRaises(ValueError):
                vsd.discover(root)

    def test_missing_local_jar_does_not_download(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / "missing.jar"
            with self.assertRaises(ValueError):
                vsd.local_jar(None, path)
            self.assertFalse(path.exists())


if __name__ == "__main__":
    unittest.main()
