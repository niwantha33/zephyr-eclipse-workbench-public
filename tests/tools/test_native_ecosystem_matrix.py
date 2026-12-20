# SPDX-License-Identifier: Apache-2.0
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest

SCRIPTS = Path(__file__).resolve().parents[2] / "scripts"
sys.path.insert(0, str(SCRIPTS))
from qualify_native_ecosystem import qualify, HOSTS, IMAGES


class NativeEcosystemMatrixTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        self.manifest = {"schema_version": 1, "lts": "3.7.0",
                         "latest": "4.5.0", "captures": []}

    def add(self, host, version, image, raw):
        name = "capture-" + str(len(self.manifest["captures"])) + ".txt"
        (self.root / name).write_bytes(raw)
        self.manifest["captures"].append(
            {"host": host, "version": version, "image": image,
             "listing": name, "sha256": hashlib.sha256(raw).hexdigest()})

    def matrix(self):
        for host in HOSTS:
            for version in ("3.7.0", "4.5.0"):
                for image in IMAGES:
                    raw = b"ram_report: phony\n"
                    if version == "4.5.0":
                        raw += b"traceconfig: CUSTOM_COMMAND\n"
                    self.add(host, version, image, raw)
        return qualify(self.manifest, self.root)

    def test_complete_inventory_not_qualification(self):
        report = self.matrix()
        self.assertEqual(report["status"], "inventory-complete")
        self.assertEqual(report["observed_cells"], 8)
        self.assertEqual(report["ecosystem_qualification"], "open")
        self.assertEqual(report["native_execution"], "not-qualified")
        self.assertEqual(report["physical_hardware"], "not-tested")
        self.assertEqual(sum(d["change"] == "newly-listed"
                             for d in report["differences"]), 4)
        self.assertTrue(all(t["readiness"] == "unknown"
                            for r in report["rows"] for t in r["targets"]))
        self.assertEqual(report, qualify(self.manifest, self.root))

    def test_missing_and_ambiguous_cells(self):
        self.add("linux", "3.7.0", "single", b"ram_report: phony\nram_report: other\n")
        report = qualify(self.manifest, self.root)
        self.assertEqual(report["status"], "inventory-incomplete")
        self.assertEqual(sum(r["state"] == "missing" for r in report["rows"]), 7)
        self.assertEqual(sum(r["state"] == "ambiguous" for r in report["rows"]), 1)
        self.assertTrue(all(d["change"] == "unknown" for d in report["differences"]))

    def test_changed_listing_rejected(self):
        self.add("linux", "3.7.0", "single", b"ram_report: phony\n")
        (self.root / "capture-0.txt").write_bytes(b"rom_report: phony\n")
        with self.assertRaises(ValueError):
            qualify(self.manifest, self.root)

    def test_duplicate_cell_or_capture_rejected(self):
        self.add("linux", "3.7.0", "single", b"ram_report: phony\n")
        original = self.manifest["captures"][0]
        self.manifest["captures"].append(dict(original))
        with self.assertRaises(ValueError):
            qualify(self.manifest, self.root)
        self.manifest["captures"][1]["host"] = "windows"
        with self.assertRaises(ValueError):
            qualify(self.manifest, self.root)

    def test_invalid_path_and_version(self):
        self.add("linux", "3.7.0", "single", b"ram_report: phony\n")
        row = self.manifest["captures"][0]
        for path in ("../capture.txt", "/capture.txt", "C:/capture.txt",
                     "foo\\bar.txt", "foo//bar.txt"):
            row["listing"] = path
            with self.assertRaises(ValueError):
                qualify(self.manifest, self.root)
        row["listing"] = "capture-0.txt"
        self.manifest["latest"] = "3.7.0"
        with self.assertRaises(ValueError):
            qualify(self.manifest, self.root)

    def test_empty_capture_rejected(self):
        self.add("linux", "3.7.0", "single", b"")
        with self.assertRaises(ValueError):
            qualify(self.manifest, self.root)

    def test_cli_exit_codes_and_duplicate_json_keys(self):
        manifest = self.root / "matrix.json"
        command = [sys.executable, str(SCRIPTS / "qualify_native_ecosystem.py"),
                   "--matrix", str(manifest)]
        manifest.write_text(json.dumps(self.manifest), encoding="utf-8")
        partial = subprocess.run(command, capture_output=True, timeout=15)
        self.assertEqual(partial.returncode, 1)
        self.assertEqual(json.loads(partial.stdout)["observed_cells"], 0)
        self.matrix()
        manifest.write_text(json.dumps(self.manifest), encoding="utf-8")
        complete = subprocess.run(command, capture_output=True, timeout=15)
        self.assertEqual(complete.returncode, 0)
        self.assertEqual(json.loads(complete.stdout)["ecosystem_qualification"], "open")
        manifest.write_text('{"schema_version":1,"schema_version":1}', encoding="utf-8")
        invalid = subprocess.run(command, capture_output=True, timeout=15)
        self.assertEqual(invalid.returncode, 2)
        self.assertEqual(invalid.stdout, b"")
