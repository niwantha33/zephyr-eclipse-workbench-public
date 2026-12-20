# SPDX-License-Identifier: Apache-2.0
import hashlib
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

from native_report_discovery import MAX_BYTES, inspect


class NativeReportDiscoveryTest(unittest.TestCase):
    def states(self, raw):
        return {row["target"]: row["state"] for row in inspect(raw)["targets"]}

    def test_exact_native_targets(self):
        raw = b"ram_report: phony\r\nrom_report: phony\ntraceconfig: CUSTOM_COMMAND\n"
        report = inspect(raw)
        self.assertEqual(self.states(raw), {
            "ram_report": "listed", "rom_report": "listed",
            "traceconfig": "listed", "hardenconfig": "not-listed"})
        self.assertEqual(report["sha256"], hashlib.sha256(raw).hexdigest())
        self.assertEqual(report["build_identity"], "unverified")
        self.assertTrue(all(t["readiness"] == "unknown" for t in report["targets"]))
        self.assertEqual(report, inspect(raw))

    def test_no_inference_from_similar_names_or_injected_text(self):
        raw = (b"app/ram_report: phony\nfoo: rom_report\n"
               b"hardenconfig: phony; bad-command\ntraceconfig: \n")
        self.assertTrue(all(s == "not-listed" for s in self.states(raw).values()))

    def test_duplicate_is_ambiguous(self):
        self.assertEqual(self.states(b"ram_report: phony\nram_report: other\n")
                         ["ram_report"], "ambiguous")

    def test_invalid_input(self):
        for raw in (b"\xff", b"\x00", b"x" * (MAX_BYTES + 1)):
            with self.subTest(length=len(raw)), self.assertRaises(ValueError):
                inspect(raw)

    def test_cli_and_missing_file(self):
        script = Path(__file__).with_name("native_report_discovery.py")
        with tempfile.TemporaryDirectory() as folder:
            listing = Path(folder) / "target list.txt"
            listing.write_bytes(b"ram_report: phony\n")
            command = [sys.executable, str(script), "--listing", str(listing)]
            result = subprocess.run(command, capture_output=True, check=True)
            self.assertIn(b'"listed"', result.stdout)
            listing.unlink()
            result = subprocess.run(command, capture_output=True)
            self.assertEqual(result.returncode, 2)
            self.assertEqual(result.stdout, b"")


if __name__ == "__main__":
    unittest.main()
