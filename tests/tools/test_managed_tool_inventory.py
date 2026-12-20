# SPDX-License-Identifier: Apache-2.0
import hashlib
from pathlib import Path
import tempfile
import unittest

from scripts import managed_tool_inventory as inventory


class ManagedToolInventoryTests(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name).resolve()
        (self.root / ".zew-ready").touch()
        for name in inventory.REQUIRED_ROOTS:
            directory = self.root / name
            directory.mkdir()
            (directory / "LICENSE.txt").write_bytes(b"fixture")

    def test_hashes_files_and_reports_optional_absence(self):
        (self.root / "python" / "tool.exe").write_bytes(b"binary")
        (self.root / "projects").mkdir()
        (self.root / "projects" / "private.txt").touch()
        report = inventory.collect(self.root, "a" * 40)
        python = report["installations"][0]
        self.assertEqual(python["files"], [
            {"path": "LICENSE.txt", "kind": "notice", "bytes": 7,
             "sha256": hashlib.sha256(b"fixture").hexdigest()},
            {"path": "tool.exe", "kind": "native", "bytes": 6,
             "sha256": hashlib.sha256(b"binary").hexdigest()},
        ])
        self.assertEqual(report["installations"][-1]["status"], "not-observed")
        self.assertNotIn("private.txt", str(report))
        self.assertEqual(report["redistribution_review"], "open")

    def test_rejects_missing_required_installation(self):
        (self.root / "sdk" / "LICENSE.txt").unlink()
        with self.assertRaisesRegex(ValueError, "Empty managed tool directory"):
            inventory.collect(self.root, "a" * 40)

    def test_rejects_link_to_outside_inventory_scope(self):
        link = self.root / "git" / "redirect"
        try:
            link.symlink_to(self.root / ".zew-ready")
        except OSError as error:
            self.skipTest(f"Symlinks unavailable: {error}")
        with self.assertRaisesRegex(ValueError, "Linked installation"):
            inventory.collect(self.root, "a" * 40)


    def test_exact_notice_comparison_does_not_infer_rights(self):
        digest = hashlib.sha256(b"fixture").hexdigest()
        records = [{"path": "LICENSE.txt", "sha256": digest}]
        files = {"LICENSE.txt": {"path": "LICENSE.txt", "bytes": 7, "sha256": digest},
                 "other/LICENSE.txt": {"path": "other/LICENSE.txt", "bytes": 7, "sha256": digest}}
        compare = inventory.compare_notices
        self.assertEqual(compare(records, files, ("",), True)[0]["status"],
                         "matching-bytes-review-pending")
        self.assertEqual(compare(records, files, ("", "other/"), True)[0]["status"],
                         "ambiguous-installed-path")
        self.assertEqual(compare(records, files, ("missing/",), True)[0]["status"],
                         "not-observed-at-expected-path")
        self.assertEqual(compare(records, files, ("",), False)[0]["status"],
                         "installation-not-observed")
        self.assertEqual(compare([{"path": "LICENSE.txt", "sha256": "a" * 64}], files, ("",), True)[0]["status"],
                         "digest-mismatch")
        self.assertEqual(compare([{"path": "EMPTY", "sha256": inventory.EMPTY_SHA}],
                                 {"EMPTY": {"path": "EMPTY", "bytes": 0, "sha256": inventory.EMPTY_SHA}},
                                 ("",), True)[0]["status"], "empty-notice")
        with self.assertRaises(ValueError):
            compare([{"path": "../LICENSE", "sha256": digest}], files, ("",), True)

    def test_review_queue_retains_optional_absence_and_lock_gaps(self):
        report = inventory.collect(self.root, "a" * 40)["licence_review"]
        self.assertEqual(len(report["python_profiles"]), 3)
        self.assertEqual(len(report["external_archives"]), 4)
        self.assertGreater(report["summary"]["packages_without_notice_pins"], 0)
        self.assertTrue(all(p["status"] == "installation-not-observed"
                            for p in report["python_profiles"][1]["packages"]))
        self.assertTrue(all(not a["redistribution_approved"] for a in report["external_archives"]))
        self.assertTrue(any(n["locked_empty_notice"] for a in report["external_archives"]
                            for n in a["locked_notices"]))

    def test_python_metadata_and_unlocked_distribution(self):
        group = {"root": "python", "status": "observed",
                 "files": [{"path": "Lib/site-packages/example_pkg-1.2.dist-info/METADATA"},
                           {"path": "Lib/site-packages/extra-2.0.dist-info/METADATA"}]}
        lock = {"schema": 1, "packages": [{"name": "example-pkg", "version": "1.2",
                "file": "example_pkg-1.2.whl", "sha256": "b" * 64, "license": "MIT"}]}
        review = inventory.python_review(group, lock)
        self.assertEqual(review["packages"][0]["status"], "version-directory-match-review-pending")
        self.assertEqual(review["unlocked_distribution_metadata"][0]["name"], "extra")
        self.assertFalse(review["packages"][0]["redistribution_approved"])

    def test_gnu_sdk_notice_relocation(self):
        path = "x86_64-zephyr-elf/share/licenses/binutils/COPYING"
        sha = hashlib.sha256(b"fixture").hexdigest()
        files = {"gnu/" + path: {"path": "gnu/" + path, "sha256": sha, "bytes": 7}}
        records = [{"path": path, "sha256": sha}]
        self.assertEqual(inventory.compare_notices(records, files, ("", "gnu/"), True)[0]["status"],
                         "matching-bytes-review-pending")
