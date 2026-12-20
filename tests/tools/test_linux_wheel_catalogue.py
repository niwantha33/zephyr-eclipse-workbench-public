# SPDX-License-Identifier: Apache-2.0
"""Synthetic wheel review tests. No network or executable wheel imports."""
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
import zipfile

from packaging.tags import Tag

sys.path.insert(0, str(Path(__file__).resolve().parents[2] / "scripts"))
import linux_wheel_catalogue as review


class CatalogueTests(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name).resolve()
        self.wheels = self.root / "wheels"
        self.wheels.mkdir()
        self.name = "fixture-1.0-cp312-cp312-manylinux_2_17_x86_64.whl"
        self.path = self.wheels / self.name
        self.notice = "fixture-1.0.dist-info/licenses/LICENSE"
        self.tag = Tag("cp312", "cp312", "manylinux_2_17_x86_64")

    def wheel(self, extra=None):
        with zipfile.ZipFile(self.path, "w") as archive:
            archive.writestr("fixture-1.0.dist-info/METADATA",
                             "Metadata-Version: 2.4\nName: fixture\nVersion: 1.0\nLicense-Expression: MIT\n\n")
            archive.writestr(self.notice, "synthetic MIT notice")
            archive.writestr("fixture.py", "raise RuntimeError('must never execute')")
            if extra:
                archive.writestr(extra, "unsafe")
        return {"name": "fixture", "version": "1.0", "file": self.name,
                "size": self.path.stat().st_size,
                "sha256": hashlib.sha256(self.path.read_bytes()).hexdigest(),
                "url": "https://files.pythonhosted.org/packages/fixture/" + self.name}

    def test_exact_compatible_native_metadata_only(self):
        item = self.wheel()
        row = {"filename": self.name, "packagetype": "bdist_wheel", "yanked": False,
               "url": item["url"], "size": item["size"], "digests": {"sha256": item["sha256"]}}
        data = {"info": {"name": "fixture", "version": "1.0"}, "urls": [row]}
        self.assertEqual(review.candidates(data, "fixture", "1.0", {self.tag}), [item])
        self.assertEqual(review.candidates(data, "fixture", "1.0", {Tag("cp313", "cp313", "win_amd64")}), [])
        row["yanked"] = True
        self.assertEqual(review.candidates(data, "fixture", "1.0", {self.tag}), [])
        row["yanked"] = False
        row["url"] = "https://example.invalid/" + self.name
        with self.assertRaisesRegex(ValueError, "origin"):
            review.candidates(data, "fixture", "1.0", {self.tag})

    def test_windows_review_accepts_compatible_pure_python_and_native_tags(self):
        name = "fixture-1.0-py3-none-any.whl"
        row = {"filename": name, "packagetype": "bdist_wheel", "yanked": False,
               "url": "https://files.pythonhosted.org/packages/fixture/" + name,
               "size": 123, "digests": {"sha256": "a" * 64}}
        data = {"info": {"name": "fixture", "version": "1.0"}, "urls": [row]}
        tags = review.windows_tags()
        self.assertIn(Tag("cp313", "cp313", "win_amd64"), tags)
        self.assertNotIn(Tag("cp312", "cp312", "win_amd64"), tags)
        self.assertEqual(review.candidates(data, "fixture", "1.0", tags), [])
        self.assertEqual(len(review.candidates(data, "fixture", "1.0", tags,
                                               include_universal=True)), 1)

    def test_windows_promotion_requires_exact_host_and_review(self):
        self.name = "fixture-1.0-py3-none-any.whl"
        self.path = self.wheels / self.name
        item = self.wheel()
        row = review.inspect_wheel(self.path, item)
        report = {"schema": 1, "kind": "windows-wheel-review-evidence",
                  "host": "windows-x86_64", "status": "REVIEW_REQUIRED",
                  "rows": [row], "missing": []}
        evidence = self.root / "evidence.json"
        review.life.write_once(evidence, report)
        decisions = self.root / "decisions.json"
        decision = {"schema": 1, "evidence_sha256": review.life.fingerprint(report),
                    "reviewer": "fixture reviewer", "approvals": []}
        decisions.write_text(json.dumps(decision), encoding="utf-8")
        output = self.root / "catalogue.json"
        with self.assertRaisesRegex(ValueError, "exact evidence"):
            review.promote(evidence, decisions, output)
        with self.assertRaisesRegex(ValueError, "No independently approved"):
            review.promote(evidence, decisions, output, host="windows-x86_64")
        decision["approvals"] = [{"sha256": item["sha256"], "review": "approved-build-use",
                                  "mandatory_fees": False, "rationale": "synthetic fixture",
                                  "license_paths": [self.notice]}]
        decisions.write_text(json.dumps(decision), encoding="utf-8")
        result = review.promote(evidence, decisions, output, host="windows-x86_64")
        self.assertEqual(result["host"], "windows-x86_64")
        self.assertEqual(result["packages"][0]["file"], self.name)

    def test_inspection_hashes_actual_notice_without_execution(self):
        item = self.wheel()
        row = review.inspect_wheel(self.path, item)
        self.assertEqual(row["review"], "pending")
        self.assertEqual(row["license_expression"], "MIT")
        self.assertEqual(row["notice_candidates"][0]["sha256"],
                         hashlib.sha256(b"synthetic MIT notice").hexdigest())
        self.path.write_bytes(b"changed")
        with self.assertRaises(ValueError):
            review.inspect_wheel(self.path, item)

    def test_unsafe_wheel_member_rejected(self):
        item = self.wheel("../escape")
        with self.assertRaisesRegex(ValueError, "Unsafe"):
            review.inspect_wheel(self.path, item)

    def evidence(self):
        item = self.wheel()
        row = review.inspect_wheel(self.path, item)
        report = {"schema": 1, "kind": "linux-wheel-review-evidence", "host": "linux-x86_64",
                  "status": "REVIEW_REQUIRED", "rows": [row], "missing": []}
        evidence = self.root / "evidence.json"
        review.life.write_once(evidence, report)
        decision = {"schema": 1, "evidence_sha256": review.life.fingerprint(report),
                    "reviewer": "fixture reviewer", "approvals": [
                        {"sha256": item["sha256"], "review": "approved-build-use",
                         "mandatory_fees": False, "rationale": "synthetic fixture only",
                         "license_paths": [self.notice]}]}
        return evidence, decision

    def test_explicit_promotion_and_no_overwrite(self):
        evidence, decision = self.evidence()
        approvals = self.root / "decisions.json"
        review.life.write_once(approvals, decision)
        output = self.root / "catalogue.json"
        result = review.promote(evidence, approvals, output)
        self.assertEqual(json.loads(output.read_text()), result)
        self.assertEqual(result["packages"][0]["review"], "approved-build-use")
        self.assertEqual(result["packages"][0]["license_files"][0]["path"], self.notice)
        with self.assertRaises(FileExistsError):
            review.promote(evidence, approvals, output)

    def test_stale_review_or_missing_notice_cannot_promote(self):
        evidence, decision = self.evidence()
        approvals = self.root / "decisions.json"
        output = self.root / "catalogue.json"
        stale = {**decision, "evidence_sha256": "0" * 64}
        approvals.write_text(json.dumps(stale))
        with self.assertRaisesRegex(ValueError, "exact evidence"):
            review.promote(evidence, approvals, output)
        decision["approvals"][0]["license_paths"] = []
        approvals.write_text(json.dumps(decision))
        with self.assertRaisesRegex(ValueError, "notice"):
            review.promote(evidence, approvals, output)
        self.assertFalse(output.exists())


if __name__ == "__main__":
    unittest.main()
