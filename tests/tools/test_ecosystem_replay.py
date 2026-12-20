# SPDX-License-Identifier: Apache-2.0
"""Synthetic end-to-end replay; not native Zephyr execution evidence."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from test_zephyr_ctf_binary import METADATA, raw_event
from test_spdx_evidence import doc

ROOT = Path(__file__).resolve().parents[2]
SCRIPT = ROOT / "scripts/qualify_ecosystem_replay.py"
sys.path.insert(0, str(ROOT / "scripts"))
from qualify_ecosystem_replay import compare_perfetto, compare_twister


class EcosystemReplayTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(prefix="eco replay ")
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        ctf = self.root / "ctf"
        ctf.mkdir()
        (ctf / "metadata").write_text(METADATA, encoding="utf-8")
        (ctf / "channel0_0").write_bytes(raw_event(100, 0x11, 1) +
                                          raw_event(200, 0x10, 1))
        elf = self.root / "zephyr.elf"
        elf.write_bytes(b"synthetic ELF")
        design = self.root / "system.zewsystem"
        design.write_bytes(b"synthetic design")
        export = self.root / "trace.json"
        export.write_text('{"traceEvents":[]}', encoding="utf-8")
        build = self.root / "build"
        (build / "zephyr").mkdir(parents=True)
        (build / "spdx").mkdir()
        config = build / "zephyr/.config"
        config.write_bytes(b"CONFIG_BUILD_OUTPUT_META=y\nCONFIG_TEST=y\n")
        self.write_json(build / "spdx/build.jsonld", doc())
        hardening = self.root / "hardening.json"
        self.write_json(hardening, {"profile": "strict", "fail_count": 1,
            "options": [{"name": "TEST", "current": "y", "visible": True,
                         "origin": "database", "result": "FAIL"}]})
        self.command = [sys.executable, "-B", str(SCRIPT),
            "--ctf", str(ctf), "--elf", str(elf), "--export", str(export),
            "--design", str(design), "--build", str(build),
            "--hardening", str(hardening), "--elf-sha256", self.digest(elf),
            "--config-sha256", self.digest(config), "--thread-uuid",
            "12345678-1234-1234-1234-123456789abc", "--tag", "7",
            "--period-us", "100", "--deadline-us", "50"]
        for option, platform in (("qemu", "qemu_cortex_m3"),
                                 ("native-sim", "native_sim/native/64")):
            report = self.root / (option + ".json")
            mapping = self.root / (option + "-mapping.json")
            self.write_json(report, {"testsuites": [{"platform": platform,
                "name": "app.test", "toolchain": "zephyr", "status": "passed",
                "runnable": True, "testcases": [{"identifier": "app.test.case",
                                                "status": "passed"}]}]})
            self.write_json(mapping, {"schema_version": 1, "links": [{
                "platform": platform, "name": "app.test", "toolchain": "zephyr",
                "testcase": "app.test.case", "requirement": "REQ-1",
                "thread_uuid": "12345678-1234-1234-1234-123456789abc"}]})
            self.command.extend(["--" + option, str(report), str(mapping)])

    @staticmethod
    def write_json(path, value):
        path.write_text(json.dumps(value), encoding="utf-8")

    @staticmethod
    def digest(path):
        return hashlib.sha256(path.read_bytes()).hexdigest()

    def test_end_to_end_preserves_unknown_timing_and_native_failure(self):
        before = {p: self.digest(p) for p in self.root.rglob("*") if p.is_file()}
        run = subprocess.run(self.command, cwd=self.root, capture_output=True, timeout=90)
        self.assertEqual(run.returncode, 1, run.stderr)
        report = json.loads(run.stdout)
        self.assertEqual(report["status"], "replay-incomplete")
        self.assertEqual(report["ecosystem_qualification"], "open")
        self.assertEqual(report["perfetto"]["evaluated_deadlines"], 0)
        self.assertTrue(report["perfetto"]["wrong_elf_refused"])
        self.assertEqual(report["twister"]["qemu"]["status"], "observed")
        self.assertEqual(report["twister"]["native_sim"]["status"], "observed")
        self.assertEqual(report["security"]["hardening_counts"]["FAIL"], 1)
        self.assertEqual(report["security"]["security_verdict"], "unknown")
        self.assertTrue(report["security"]["wrong_config_refused"])
        self.assertEqual(before, {p: self.digest(p) for p in self.root.rglob("*")
                                  if p.is_file()})
        self.assertNotIn(str(self.root), json.dumps(report))

    def test_wrong_capture_identity_refuses_entire_replay(self):
        command = self.command.copy()
        command[command.index("--elf-sha256") + 1] = "0" * 64
        run = subprocess.run(command, cwd=self.root, capture_output=True, timeout=30)
        self.assertEqual(run.returncode, 2)
        self.assertEqual(run.stdout, b"")

    def test_compare_rejects_preview_divergence(self):
        with self.assertRaises(ValueError):
            compare_perfetto({"kind": "perfetto-handoff"}, {})
        with self.assertRaises(ValueError):
            compare_twister({"kind": "twister-requirement-observations"}, {}, "qemu")
