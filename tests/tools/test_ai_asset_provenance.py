# SPDX-License-Identifier: Apache-2.0
import hashlib
import os
import stat
from pathlib import Path
import sys
import tempfile
import unittest
from types import SimpleNamespace
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import ai_asset_provenance as provenance


class AssetProvenanceTests(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name).resolve()
        self.request = {"schema": 1, "release": "v4.5.0", "assets": []}

    def asset(self, name, kind, **extra):
        data = ("synthetic fixture: " + name).encode()
        path = name + ".txt"
        (self.root / path).write_bytes(data)
        row = {"id": name, "kind": kind, "scope": "local-review", "path": path,
               "size": len(data), "sha256": hashlib.sha256(data).hexdigest(),
               "origin_statement": "Original test fixture"}
        row.update(extra)
        self.request["assets"].append(row)
        return row

    def test_declared_model_to_firmware_chain(self):
        self.asset("firmware", "firmware", derived_from=["quantized"],
                   licence_evidence=["terms"], supporting_evidence=["build"])
        self.asset("quantized", "generated-model", derived_from=["model", "calibration"],
                   licence_evidence=["terms"])
        self.asset("model", "model", licence_evidence=["terms"], supporting_evidence=["card"])
        self.asset("calibration", "calibration")
        self.asset("card", "model-card")
        self.asset("build", "build-record")
        self.asset("terms", "licence")
        report = provenance.collect(self.root, self.request)
        rows = {row["id"]: row for row in report["assets"]}
        order = list(rows)
        self.assertLess(order.index("model"), order.index("quantized"))
        self.assertLess(order.index("quantized"), order.index("firmware"))
        self.assertIn("actual-link-inputs-not-verified", rows["firmware"]["review_flags"])
        self.assertIn("data-rights-and-privacy-review-required", rows["calibration"]["review_flags"])
        self.assertNotIn("model-card-missing", rows["model"]["review_flags"])
        for flag in ("origin_verified", "derivation_verified", "licence_approved",
                     "data_rights_verified", "linked_firmware_verified", "vendor_terms_accepted",
                     "distribution_approved", "firmware_built", "hardware_tested"):
            self.assertIs(report[flag], False)

    def test_windows_path_and_descriptor_ctime_are_not_interchangeable(self):
        info = dict(st_dev=1, st_ino=2, st_mode=stat.S_IFREG | 0o600,
                    st_nlink=1, st_size=4, st_mtime_ns=300,
                    st_birthtime_ns=100, st_ctime_ns=100)
        path = SimpleNamespace(**info)
        handle = SimpleNamespace(**dict(info, st_ctime_ns=200))
        stamp = provenance.shared_stamp
        self.assertEqual(stamp(path, windows=True), stamp(handle, windows=True))
        self.assertNotEqual(stamp(path, windows=False), stamp(handle, windows=False))
        for change in ({"st_ino": 3}, {"st_dev": 2}, {"st_size": 5},
                       {"st_mtime_ns": 301}, {"st_birthtime_ns": 101},
                       {"st_nlink": 2}, {"st_mode": stat.S_IFDIR}):
            with self.subTest(change=change):
                altered = SimpleNamespace(**(vars(handle) | change))
                self.assertNotEqual(stamp(path, windows=True), stamp(altered, windows=True))
        with self.assertRaisesRegex(ValueError, "identity unavailable"):
            stamp(SimpleNamespace(**dict(info, st_ino=0)), windows=True)

    def test_rewritten_but_stable_file_can_be_inspected(self):
        row = self.asset("model", "model")
        path = self.root / row["path"]
        previous = path.stat()
        data = b"x" * row["size"]
        path.write_bytes(data)
        os.utime(path, ns=(previous.st_atime_ns, previous.st_mtime_ns + 1_000_000_000))
        self.assertEqual(provenance.identity(self.root, row["path"], row["size"]),
                         {"size": len(data), "sha256": hashlib.sha256(data).hexdigest()})

    def test_descriptor_change_time_mutation_is_still_rejected(self):
        row = self.asset("model", "model")
        real_fstat = os.fstat
        calls = 0

        def changed(fd):
            nonlocal calls
            info = real_fstat(fd)
            calls += 1
            if calls == 1:
                return info
            fields = ("st_dev", "st_ino", "st_mode", "st_nlink", "st_size",
                      "st_mtime_ns", "st_ctime_ns", "st_birthtime_ns")
            values = {name: getattr(info, name) for name in fields if hasattr(info, name)}
            values["st_ctime_ns"] += 1
            return SimpleNamespace(**values)

        with patch.object(provenance.os, "fstat", side_effect=changed):
            with self.assertRaisesRegex(ValueError, "changed during inspection"):
                provenance.identity(self.root, row["path"], row["size"])
        self.assertEqual(calls, 2)

    def test_missing_evidence_is_explicit(self):
        self.asset("model", "model")
        self.asset("firmware", "firmware")
        rows = {r["id"]: r for r in provenance.collect(self.root, self.request)["assets"]}
        self.assertIn("model-card-missing", rows["model"]["review_flags"])
        self.assertIn("licence-evidence-missing", rows["model"]["review_flags"])
        self.assertIn("derivation-missing", rows["firmware"]["review_flags"])
        self.assertIn("build-record-missing", rows["firmware"]["review_flags"])

    def test_unknown_and_wrong_kind_reference(self):
        row = self.asset("model", "model", licence_evidence=["missing"])
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)
        self.asset("card", "model-card")
        row["licence_evidence"] = ["card"]
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)

    def test_cycle_rejected(self):
        self.asset("first", "generated-model", derived_from=["second"])
        self.asset("second", "generated-model", derived_from=["first"])
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)

    def test_changed_bytes_and_duplicate_paths_rejected(self):
        row = self.asset("model", "model")
        second = dict(row, id="alias")
        self.request["assets"].append(second)
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)
        self.request["assets"].pop()
        path = self.root / row["path"]
        path.write_bytes(b"x" * row["size"])
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)

    def test_unsafe_paths(self):
        for path in ("../model", "/model", "C:/model", "a\\model", "a//model",
                     "NUL.txt", "a/./model", "model."):
            with self.subTest(path=path), self.assertRaises(ValueError):
                provenance.safe_path(self.root, path)

    def test_links_rejected(self):
        row = self.asset("model", "model")
        alias = self.root / "alias.txt"
        try:
            os.link(self.root / row["path"], alias)
        except (OSError, NotImplementedError):
            self.skipTest("Hard links unavailable")
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)

    def test_vendor_external_boundary(self):
        row = self.asset("pack", "vendor-pack", vendor_version="fixture 1.0",
                         scope="proposed-distribution")
        with self.assertRaises(ValueError):
            provenance.collect(self.root, self.request)
        row["scope"] = "external-only"
        report = provenance.collect(self.root, self.request)
        self.assertIn("pdsc-evidence-missing", report["assets"][0]["review_flags"])
        self.assertFalse(report["vendor_terms_accepted"])
        self.asset("descriptor", "vendor-pdsc", scope="external-only", vendor_version="fixture 1.0")
        row["supporting_evidence"] = ["descriptor"]
        rows = {r["id"]: r for r in provenance.collect(self.root, self.request)["assets"]}
        self.assertNotIn("pdsc-evidence-missing", rows["pack"]["review_flags"])
        self.assertIn("vendor-terms-review-required", rows["pack"]["review_flags"])


if __name__ == "__main__":
    unittest.main()
