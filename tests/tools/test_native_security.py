# SPDX-License-Identifier: Apache-2.0
import contextlib
import hashlib
import io
import json
from pathlib import Path
import tempfile
import subprocess
import sys
import unittest

from zew import main
from zew_evidence.collector import InputError
from zew_evidence.native_security import inspect_security


class NativeSecurityTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        (self.root / "zephyr").mkdir()
        self.config = self.root / "zephyr/.config"
        self.config.write_bytes(b"CONFIG_BUILD_OUTPUT_META=y\nCONFIG_TEST=y\n# CONFIG_OTHER is not set\n")
        self.expected = hashlib.sha256(self.config.read_bytes()).hexdigest()
        self.report = self.root / "hardening.json"
        self.doc = {"profile": "strict", "fail_count": 1, "options": [
            {"name": "TEST", "current": "y", "visible": True,
             "origin": "database", "result": "PASS", "rationale": "PRIVATE"},
            {"name": "OTHER", "current": "n", "visible": True,
             "origin": "marker", "result": "FAIL", "source": "/private/file"},
            {"name": "MISSING", "current": None, "visible": False,
             "origin": "database", "result": "NA"}]}

    def run_report(self):
        self.report.write_text(json.dumps(self.doc), encoding="utf-8")
        return inspect_security(self.root, self.report, self.expected)

    def test_preserve_status_and_existing_sbom(self):
        result = self.run_report()
        self.assertEqual(result["reported_counts"], {"PASS": 1, "FAIL": 1, "NA": 1})
        self.assertEqual(result["security_verdict"], "unknown")
        self.assertEqual(result["sbom"]["images"][0]["status"], "missing-build-sbom")
        self.assertEqual(result["options"][0]["current_value_comparison"], "unknown")
        self.assertEqual(result["options"][2]["current_value_comparison"], "matching")
        self.assertNotIn("PRIVATE", json.dumps(result))
        self.assertNotIn("/private/file", json.dumps(result))

    def test_wrong_capture_hash(self):
        self.expected = "0" * 64
        with self.assertRaises(InputError):
            self.run_report()

    def test_value_mismatch(self):
        self.doc["options"][0]["current"] = "n"
        self.assertEqual(self.run_report()["status"], "configuration-values-differ")

    def test_duplicate_and_bad_count(self):
        self.doc["fail_count"] = 0
        with self.assertRaises(InputError):
            self.run_report()
        self.doc["fail_count"] = 1
        self.doc["options"].append(self.doc["options"][0].copy())
        with self.assertRaises(InputError):
            self.run_report()

    def test_unknown_status_rejected(self):
        self.doc["options"][0]["result"] = "future"
        with self.assertRaises(InputError):
            self.run_report()

    def test_duplicate_json_key(self):
        self.report.write_bytes(b'{"profile":"strict","profile":"base"}')
        with self.assertRaises(InputError):
            inspect_security(self.root, self.report, self.expected)

    def test_cli(self):
        self.run_report()
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            rc = main(["security-evidence", "--build", str(self.root),
                       "--hardening-report", str(self.report),
                       "--expected-config-sha256", self.expected])
        self.assertEqual(rc, 0)
        self.assertTrue(json.loads(output.getvalue())["review_required"])

    def test_bundled_preview_matches_core_and_refuses_mismatch(self):
        full = self.run_report()
        scripts = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/scripts"
        bootstrap = ("import os,sys,runpy;source=sys.argv.pop(1);"
                     "sys.path.insert(0,os.path.dirname(source));"
                     "runpy.run_path(source,run_name='__main__')")
        cmd = [sys.executable, "-I", "-X", "utf8", "-c", bootstrap,
               str(scripts / "security_preview.py"), "--build", str(self.root),
               "--hardening-report", str(self.report), "--expected-config-sha256",
               self.expected]
        run = subprocess.run(cmd, capture_output=True, cwd=self.root, timeout=15)
        self.assertEqual(run.returncode, 0, run.stderr)
        preview = json.loads(run.stdout)
        self.assertEqual(preview["reported_counts"], full["reported_counts"])
        self.assertEqual(preview["sbom"], full["sbom"])
        self.assertEqual(preview["security_verdict"], "unknown")
        self.assertEqual(preview["preview_omitted_options"], 0)
        self.doc["options"][0]["current"] = "n"
        self.run_report()
        mismatch = subprocess.run(cmd, capture_output=True, cwd=self.root, timeout=15)
        self.assertEqual(mismatch.returncode, 1)
        self.assertEqual(json.loads(mismatch.stdout)["status"], "configuration-values-differ")
        invalid = subprocess.run(cmd[:-1] + ["0" * 64], capture_output=True,
                                 cwd=self.root, timeout=15)
        self.assertEqual(invalid.returncode, 2)
        self.assertEqual(invalid.stdout, b"")

    def test_preview_row_limit_keeps_failures_and_counts(self):
        self.doc["options"] += [
            {"name": "EXTRA_" + str(i), "current": None, "visible": False,
             "origin": "database", "result": "NA"} for i in range(510)]
        self.run_report()
        scripts = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/scripts"
        run = subprocess.run([sys.executable, str(scripts / "security_preview.py"),
                              "--build", str(self.root), "--hardening-report",
                              str(self.report), "--expected-config-sha256", self.expected],
                             capture_output=True, cwd=self.root, timeout=15, check=True)
        preview = json.loads(run.stdout)
        self.assertEqual(preview["preview_total_options"], 513)
        self.assertEqual(preview["preview_omitted_options"], 13)
        self.assertEqual(len(preview["options"]), 500)
        self.assertEqual(preview["options"][0]["upstream_result"], "FAIL")
        self.assertEqual(preview["reported_counts"]["NA"], 511)
