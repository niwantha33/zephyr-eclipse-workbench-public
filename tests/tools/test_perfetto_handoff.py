# SPDX-License-Identifier: Apache-2.0
import hashlib
import subprocess
from pathlib import Path
import sys
import tempfile
import unittest

TOOLS = Path(__file__).resolve().parents[2] / "plugins/io.github.niwantha33.zew.ui/tools/rtos_analysis"
sys.path.insert(0, str(TOOLS))
from perfetto_handoff import inspect, summary
from semantic_trace import SemanticTraceParser


def marker(phase, ts, seq):
    return {"kind": "event", "name": "named_event", "named_event_name": phase,
            "timestamp_ns": ts, "arg0": 7, "arg1": seq, "stream": 0}


class PerfettoHandoffTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        root = Path(self.tmp.name)
        self.ctf = root / "ctf"
        self.ctf.mkdir()
        (self.ctf / "metadata").write_bytes(b"synthetic metadata")
        (self.ctf / "channel0_0").write_bytes(b"synthetic stream")
        self.elf = root / "zephyr.elf"
        self.elf.write_bytes(b"synthetic ELF")
        self.export = root / "trace.json"
        self.export.write_text('{"traceEvents":[]}', encoding="utf-8")
        self.design = root / "system.zewsystem"
        self.design.write_bytes(b"synthetic design")
        self.options = dict(expected_elf_sha256=hashlib.sha256(b"synthetic ELF").hexdigest(),
                            thread_uuid="12345678-1234-1234-1234-123456789abc",
                            tag=7, period_us=100, deadline_us=50)

    def report(self, records=(), **overrides):
        args = {**self.options, **overrides}
        args.setdefault("parse", lambda _: SemanticTraceParser().parse(records))
        return inspect(self.ctf, self.elf, self.export, self.design, **args)

    def test_original_cycle_timing(self):
        report = self.report([
            marker("zew_cycle_release", 1000, 0),
            marker("zew_cycle_start", 2000, 0),
            marker("zew_cycle_finish", 52000, 0),
            marker("zew_cycle_start", 102000, 1),
            marker("zew_cycle_finish", 103000, 1)])
        self.assertEqual(report["observed_deadline_misses"], 1)
        self.assertEqual(report["evaluated_deadlines"], 1)
        self.assertEqual(report["unknown_deadlines"], 1)
        self.assertEqual(report["schedulability"], "unknown")
        self.assertEqual(report["export_relationship"], "user-associated-not-converter-verified")

    def test_no_markers_unknown(self):
        report = self.report()
        self.assertIsNone(report["observed_deadline_misses"])
        self.assertEqual(report["evaluated_deadlines"], 0)

    def test_wrong_elf_refused_before_parsing(self):
        with self.assertRaises(ValueError):
            self.report(expected_elf_sha256="0" * 64,
                        parse=lambda _: self.fail("must not parse"))

    def test_changed_export_refused(self):
        def changed(_):
            self.export.write_bytes(b"changed")
            return SemanticTraceParser().parse([])
        with self.assertRaises(ValueError):
            self.report(parse=changed)

    def test_extra_stream_refused(self):
        (self.ctf / "channel0_1").write_bytes(b"extra")
        with self.assertRaises(ValueError):
            self.report()

    def test_invalid_mapping_and_budget(self):
        for override in ({"thread_uuid": "not UUID"}, {"period_us": 0}, {"tag": -1}):
            with self.assertRaises(ValueError):
                self.report(**override)

    def test_summary_retains_identity_and_unknowns(self):
        full = self.report()
        preview = summary(full)
        self.assertIn("cycles", full)
        self.assertNotIn("cycles", preview)
        self.assertEqual(preview, {k: v for k, v in full.items() if k != "cycles"})
        self.assertIsNone(preview["observed_deadline_misses"])
        self.assertEqual(preview["timing_source"], "original-ctf-not-perfetto")

    def test_isolated_summary_cli_refuses_wrong_elf(self):
        # Same bootstrap as the installed TracePythonLaunch, including explicit
        # trusted helper directory for Windows embedded Python.
        bootstrap = ("import os,sys,runpy;source=sys.argv.pop(1);"
                     "sys.path.insert(0,os.path.dirname(source));"
                     "runpy.run_path(source,run_name='__main__')")
        command = [sys.executable, "-I", "-X", "utf8", "-c", bootstrap,
                   str(TOOLS / "perfetto_handoff.py"),
                   "--ctf", str(self.ctf), "--elf", str(self.elf),
                   "--export", str(self.export), "--design", str(self.design),
                   "--expected-elf-sha256", "0" * 64,
                   "--thread-uuid", self.options["thread_uuid"],
                   "--tag", "7", "--period-us", "100", "--deadline-us", "50",
                   "--summary-only"]
        result = subprocess.run(command, cwd=self.tmp.name, capture_output=True,
                                timeout=15)
        self.assertEqual(result.returncode, 2)
        self.assertEqual(result.stdout, b"")

    def test_capture_receipt_presence_and_digest(self):
        absent = self.report()
        self.assertIsNone(absent["artifact_sha256"]["capture_receipt"])
        self.assertEqual(absent["capture_receipt"], "absent-buffer-loss-unknown")
        receipt = self.ctf.parent / "capture.json"
        raw = b'{"capture_full":true}'
        receipt.write_bytes(raw)
        present = self.report()
        self.assertEqual(present["artifact_sha256"]["capture_receipt"],
                         hashlib.sha256(raw).hexdigest())
        self.assertEqual(present["capture_receipt"], "present-not-attested")

    def test_receipt_changes_refused(self):
        receipt = self.ctf.parent / "capture.json"
        for operation in ("added", "modified", "removed"):
            with self.subTest(operation=operation):
                receipt.unlink(missing_ok=True)
                if operation != "added":
                    receipt.write_bytes(b'{"capture_full":true}')
                def changed(_):
                    if operation == "removed":
                        receipt.unlink()
                    else:
                        receipt.write_bytes(b'{"capture_full":false}')
                    return SemanticTraceParser().parse([])
                with self.assertRaises(ValueError):
                    self.report(parse=changed)

    def test_oversized_capture_receipt_refused_before_parse(self):
        receipt = self.ctf.parent / "capture.json"
        receipt.write_bytes(b"x" * (256 * 1024 + 1))
        with self.assertRaises(ValueError):
            self.report(parse=lambda _: self.fail("must not parse oversized receipt"))

    def test_capture_receipt_cannot_alias_other_evidence(self):
        receipt = self.ctf.parent / "capture.json"
        try:
            receipt.symlink_to(self.export)
        except (OSError, NotImplementedError):
            self.skipTest("Symlink unavailable")
        with self.assertRaises(ValueError):
            self.report()
