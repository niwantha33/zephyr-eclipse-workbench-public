# SPDX-License-Identifier: Apache-2.0
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
from twister_evidence import inspect, load


class TwisterEvidenceTests(unittest.TestCase):
    def setUp(self):
        self.suite = {"name": "app.motor", "platform": "qemu_cortex_m3",
                      "toolchain": "zephyr", "runnable": True, "status": "passed",
                      "testcases": [{"identifier": "app.motor.deadline", "status": "passed"}]}
        self.report = {"environment": {"options": {}}, "testsuites": [self.suite]}
        self.link = {"requirement": "VSD-MOTOR-01",
                     "thread_uuid": "12345678-1234-1234-1234-123456789abc",
                     "platform": "qemu_cortex_m3", "name": "app.motor",
                     "testcase": "app.motor.deadline", "toolchain": "zephyr"}
        self.mapping = {"schema_version": 1, "links": [self.link]}

    def row(self):
        return inspect(self.report, self.mapping)["links"][0]

    def test_exact_runnable_pass(self):
        self.assertEqual(self.row()["state"], "reported-runnable-pass")
        self.assertEqual(self.row()["platform_hint"], "qemu")
        self.assertEqual(inspect(self.report, self.mapping)["physical_hardware_qualification"], "unknown")

    def test_build_only_not_a_runtime_pass(self):
        self.suite["runnable"] = False
        self.assertEqual(self.row()["state"], "no-runtime-pass-evidence")

    def test_explicit_build_only_request(self):
        self.report['environment']['options']['build_only'] = True
        self.assertEqual(self.row()['state'], 'no-runtime-pass-evidence')

    def test_skipped_and_failed(self):
        self.suite["testcases"][0]["status"] = "skipped"
        self.assertEqual(self.row()["state"], "not-established")
        self.suite["status"] = "failed"
        self.assertEqual(self.row()["state"], "reported-failure")

    def test_exact_platform_and_toolchain(self):
        self.link["platform"] = "native_sim/native/64"
        self.assertEqual(self.row()["state"], "missing")
        self.suite["platform"] = self.link["platform"]
        self.assertEqual(self.row()["platform_hint"], "native_sim")
        self.link["toolchain"] = "other"
        self.assertEqual(self.row()["state"], "missing")

    def test_duplicate_result_ambiguous(self):
        self.report["testsuites"].append(self.suite.copy())
        self.assertEqual(self.row()["state"], "ambiguous")

    def test_device_request_not_inferred_simulation(self):
        self.report["environment"]["options"]["device_testing"] = True
        self.assertEqual(self.row()["platform_hint"], "device-testing-requested")

    def test_unknown_and_malformed(self):
        self.suite["status"] = "future-status"
        self.assertEqual(self.row()["state"], "not-established")
        self.suite["runnable"] = 1
        with self.assertRaises(ValueError):
            self.row()

    def test_logs_excluded_and_duplicate_mapping_rejected(self):
        self.suite["log"] = "PRIVATE"
        self.assertNotIn("PRIVATE", json.dumps(inspect(self.report, self.mapping)))
        self.mapping["links"].append(self.link.copy())
        with self.assertRaises(ValueError):
            self.row()

    def test_cli_and_invalid_json(self):
        with tempfile.TemporaryDirectory() as folder:
            report = Path(folder) / "twister.json"
            mapping = Path(folder) / "mapping.json"
            report.write_text(json.dumps(self.report), encoding="utf-8")
            mapping.write_text(json.dumps(self.mapping), encoding="utf-8")
            command = [sys.executable, str(Path(__file__).resolve().parents[2] /
                       "scripts/twister_evidence.py"), "--report", str(report),
                       "--mapping", str(mapping)]
            run = subprocess.run(command, capture_output=True, check=True)
            self.assertIn("artifact_sha256", json.loads(run.stdout))
            report.write_text('{"testsuites":[],"testsuites":[]}', encoding="utf-8")
            with self.assertRaises(ValueError):
                load(report)
            self.assertEqual(subprocess.run(command, capture_output=True).returncode, 2)

    def test_installed_helper_matches_repository_cli(self):
        root = Path(__file__).resolve().parents[2]
        bundled = root / ("plugins/io.github.niwantha33.zew.ui/tools/"
                          "rtos_analysis/twister_evidence.py")
        with tempfile.TemporaryDirectory() as folder:
            report = Path(folder) / "report with spaces.json"
            mapping = Path(folder) / "mapping with spaces.json"
            report.write_text(json.dumps(self.report), encoding="utf-8")
            mapping.write_text(json.dumps(self.mapping), encoding="utf-8")
            args = ["--report", str(report), "--mapping", str(mapping)]
            cli = subprocess.run([sys.executable, str(root / "scripts/twister_evidence.py"), *args],
                                 capture_output=True, check=True)
            installed = subprocess.run([sys.executable, "-I", "-X", "utf8", str(bundled),
                                        *args, "--pretty"],
                                       capture_output=True, check=True, cwd=folder)
            self.assertEqual(json.loads(cli.stdout), json.loads(installed.stdout))
            self.assertIn(b"\n  ", installed.stdout)
            mapping.write_text("not json", encoding="utf-8")
            failed = subprocess.run([sys.executable, "-I", str(bundled), *args],
                                    capture_output=True, cwd=folder)
            self.assertEqual(failed.returncode, 2)
            self.assertEqual(failed.stdout, b"")

